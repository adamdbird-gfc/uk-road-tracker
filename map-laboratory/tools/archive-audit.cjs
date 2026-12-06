'use strict';

// Read the owner archive and pinned reference tiles locally. The JSON report
// contains counts and ZIP ordinals, so it can be used without exporting traces.
const fs = require('node:fs');
const path = require('node:path');
const {createHash} = require('node:crypto');
const {performance} = require('node:perf_hooks');

const radians = Math.PI / 180;
function vector(a, b) {
 const scale = 111320 * Math.cos(a[1] * radians);
 return [(b[0] - a[0]) * scale, (b[1] - a[1]) * 111320];
}
const distance = (a, b) => Math.hypot(...vector(a, b));
const point = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
const length = edges => edges.reduce((sum, edge) => sum + distance(edge.a, edge.b), 0);
const metres = value => Math.round(value * 10) / 10;
const segments = lines => (lines || []).flatMap(line =>
 line.slice(1).map((b, i) => ({a: line[i], b})));

function offset(p, {a, b}) {
 const [x, y] = vector(a, b), [u, v] = vector(a, p);
 const t = Math.max(0, Math.min(1, (u * x + v * y) / (x * x + y * y || 1)));
 return Math.hypot(u - x * t, v - y * t);
}

function parallel(first, second) {
 const [x, y] = vector(first.a, first.b), [u, v] = vector(second.a, second.b);
 return Math.abs((x * u + y * v) / (Math.hypot(x, y) * Math.hypot(u, v) || 1)) >= .95;
}

class SegmentIndex {
 constructor() {
  this.cells = new Map();
 }
 visit(a, b, radius, fn) {
  const latitude = radius / 111320;
  const longitude = latitude / Math.max(.01, Math.cos(Math.max(Math.abs(a[1]), Math.abs(b[1])) * radians));
  const south = Math.floor((Math.min(a[1], b[1]) - latitude) * 2000);
  const north = Math.floor((Math.max(a[1], b[1]) + latitude) * 2000);
  const west = Math.floor((Math.min(a[0], b[0]) - longitude) * 2000);
  const east = Math.floor((Math.max(a[0], b[0]) + longitude) * 2000);
  for(let x = west; x <= east; x++)
   for(let y = south; y <= north; y++)fn(x * 1000000 + y);
 }
 add(edge) {
  // Index long edges by short slices to avoid filling the entire bounding box.
  const slices = Math.max(1, Math.ceil(distance(edge.a, edge.b) / 40));
  const cells = new Set();
  for(let i = 0; i < slices; i++)
   this.visit(point(edge.a, edge.b, i / slices), point(edge.a, edge.b, (i + 1) / slices), 0, key => cells.add(key));
  for(const key of cells) {
   if(!this.cells.has(key))this.cells.set(key, []);
   this.cells.get(key).push(edge);
  }
 }
 near(p, radius) {
  const found = new Set();
  this.visit(p, p, radius, key => {
   for(const edge of this.cells.get(key) || [])
    if(offset(p, edge) <= radius)found.add(edge);
  });
  return found;
 }
}

function topology(coverage) {
 const edges = [...coverage.novel, ...coverage.repeat,
  ...segments(coverage.links), ...segments(coverage.accessLinks)];
 const index = new SegmentIndex();
 const sets = edges.map((_, i) => i);
 function root(i) {
  while(sets[i] !== i) {
   sets[i] = sets[sets[i]];
   i = sets[i];
  }
  return i;
 }
 edges.forEach((edge, id) => index.add({...edge, id}));
 edges.forEach((edge, id) => {
  for(const p of [edge.a, edge.b])
   for(const next of index.near(p, 2))sets[root(id)] = root(next.id);
 });
 const components = new Map();
 edges.forEach((edge, id) => {
  const key = root(id);
  if(!components.has(key))components.set(key, {length: 0, novel: 0});
  const component = components.get(key), size = distance(edge.a, edge.b);
  component.length += size;
  if(id < coverage.novel.length)component.novel += size;
 });
 const detached = [...components.values()].sort((a, b) => b.length - a.length).slice(1);
 return {index, components: components.size, detachedNovel: detached.reduce((sum, item) => sum + item.novel, 0)};
}

function crossingCandidates(edges, refs) {
 const surface = ref => !ref.bridge && !ref.tunnel && Number(ref.layer || 0) === 0;
 const lanes = new SegmentIndex(), crossings = new SegmentIndex();
 for(const ref of refs) {
  if(ref.footway === 'crossing' && surface(ref)) {
   for(const edge of segments([ref.coords]))crossings.add(edge);
  }
  if(!surface(ref) || !ref.name || !/^(trunk|primary|secondary|tertiary)$/.test(ref.kind))continue;
  for(const edge of segments([ref.coords]))lanes.add({...edge, ref});
 }
 // Two distinct parallel ways of the same name may be divided carriageways.
 // Absence of a crossing in this snapshot is a review signal only.
 return edges.filter(edge => {
  if(distance(edge.a, edge.b) < 4)return false;
  const midpoint = point(edge.a, edge.b, .5);
  const nearby = [...lanes.near(midpoint, 35)].filter(lane => !parallel(edge, lane));
  const crossed = nearby.filter(lane => {
   const [u, v] = vector(lane.a, lane.b);
   const [x, y] = vector(lane.a, edge.a), [p, q] = vector(lane.a, edge.b);
   return (u * y - v * x) * (u * q - v * p) < 0 &&
    [0, .25, .5, .75, 1].some(t => offset(point(edge.a, edge.b, t), lane) < 2);
  });
  return crossed.some((a, i) => crossed.slice(i + 1).some(b =>
   a.ref.id !== b.ref.id && a.ref.name === b.ref.name && parallel(a, b) &&
   offset(point(a.a, a.b, .5), b) >= 3)) &&
   ![.25, .5, .75].some(t => crossings.near(point(edge.a, edge.b, t), 4).size);
 }).length;
}

function assess(route, coverage, history) {
 const rendered = [...coverage.novel, ...coverage.repeat];
 const structure = topology(coverage);
 const parallelNovel = coverage.novel.filter(edge => {
  const midpoint = point(edge.a, edge.b, .5);
  return [...history.near(midpoint, 22)].some(prior => parallel(edge, prior) &&
   [.2, .5, .8].every(t => {
    const delta = offset(point(edge.a, edge.b, t), prior);
    return delta >= 3 && delta <= 22;
   }));
 });
 const fixes = route.sourceType === 'timeline_import' ? [] : (route.recorded || []).flat();
 const missedFixes = fixes.length >= 10 ?
  fixes.filter(p => !structure.index.near(p, 25).size).length : 0;
 return {
  rendered: metres(length(rendered)),
  novel: metres(length(coverage.novel)),
  repeat: metres(length(coverage.repeat)),
  detached: Math.round(structure.detachedNovel * 1000) / 1000,
  components: structure.components,
  parallel: metres(length(parallelNovel)),
  crossingCandidates: route.onFoot ?
   crossingCandidates(rendered, route.independentRoadReferences || []) : 0,
  fixes: fixes.length >= 10 ? fixes.length : 0,
  missedFixes
 };
}

function reconcile(route, coverage) {
 const rendered = [...coverage.novel, ...coverage.repeat, ...(coverage.evidence||[]), ...segments(coverage.links),
  ...segments(coverage.accessLinks)];
 const index = new SegmentIndex();
 for (const edge of rendered) index.add(edge);
 let sourceMetres = 0, unexplainedMetres = 0, breaks = 0;
 for (const line of route.parts) {
  let seen = false, gap = false;
  for (const {a,b} of segments([line])) {
   const size = distance(a,b), count = Math.min(512,Math.ceil(size/10));
   sourceMetres += size;
   for (let i=0; i<count; i++) {
    if (index.near(point(a,b,(i+.5)/count),18).size) {
     if (gap) breaks++;
     seen = true;
     gap = false;
    } else {
     unexplainedMetres += size/count;
     gap = seen;
    }
   }
  }
 }
 return {sourceMetres, outOfToleranceMetres: unexplainedMetres, interiorGaps: breaks,
  unsupportedLegs: coverage.reconciliation?.sections || 0,
  unsupportedLegMetres: coverage.reconciliation?.metres || 0,
  held: (coverage.held||[]).reduce((counts,row) => {
   counts[row.reason] = (counts[row.reason] || 0)+1;
   return counts;
  }, {})};
}

async function run(archive, labRoot = path.resolve(__dirname, '..'), reconcileOnly = false, {
 confidenceMode = 'baseline', supplementRoot = null, checkpoint = null, journeyOverride = null, corridorCatalogue = null, throughOrdinal = Infinity, isolatedOrdinals = null, exploration = false, unified = false
} = {}) {
 const local = file => require(path.join(labRoot, file + '.js'));
 const [bulk, routeFirst, network, rail, routeLed] =
  ['bulk-diagnostics', 'route-first', 'independent-road-network', 'rail-transition', 'route-led-coverage'].map(local);
 const page = fs.readFileSync(path.join(labRoot, 'index.html'), 'utf8');
 const pair = page.includes('PairedWalk.forReplay(') ? local('paired-walk') : null;
 const confidence = confidenceMode === 'baseline' ? null : local('reference-confidence');
 const referenceReads = new Map();
 let referenceBytes = 0;
 const request = async file => {
  referenceReads.set(file,(referenceReads.get(file)||0)+1);
  try {
   const data = await fs.promises.readFile(path.resolve(labRoot, file));
   referenceBytes += data.length;
   return new Response(data);
  }
  catch(error) {
   if(error.code !== 'ENOENT')throw error;
   return new Response(null, {status: 404});
  }
 };
 const roads = network.create(request);
 const supplement = supplementRoot && network.create(request,
  path.resolve(supplementRoot) + '/', Date.now, false, {confidencePack:true});
 const roadMileage = fs.existsSync(path.join(labRoot,'road-mileage.js')) ? local('road-mileage') : null;
 const countRoadMileage = roadMileage?.create(request), mileageLedger = new Map();
 const driving = network.create(request, './reference-network/driving-v1/', Date.now, true);
 const transitions = rail.create(request);
 const hasRail = reconcileOnly && fs.existsSync(path.join(labRoot,'rail-coverage.js'));
 const railCoverage = hasRail ? local('rail-coverage') : null;
 const railNetwork = railCoverage?.createNetwork(request);
 const railMatcher = railCoverage?.createMatcher?.(request);
 const opened = await bulk.open(new Blob([await fs.promises.readFile(archive)]));
 const zip = hasRail ? bulk.replay(opened) : bulk.roadReplay(opened);
 const started = performance.now();
 let logical;
 if(corridorCatalogue){
  const response=await request(corridorCatalogue);
  if(!response.ok)throw Error('Logical corridor catalogue unavailable');
  const bytes=Buffer.from(await response.arrayBuffer());
  const text=bytes[0]===0x1f&&bytes[1]===0x8b?require('node:zlib').gunzipSync(bytes):bytes;
  logical=local('logical-corridors').create(JSON.parse(text));
  logical.initializationMs=performance.now()-started;
 }
 const directModel = (exploration || unified) && local('exploration-first');
 const direct = directModel && directModel.create(logical);
 const integrated = unified && local('unified-coverage').create(logical,direct,routeLed);
 let ledger = routeLed.createLedger();
 const history = new Map(), rows = [], groups = new Map();
 const hashes = new Map();
 const surface = route => route.surfaceParts ? {...route, parts: route.surfaceParts} : route;
 async function load(index) {
  const {journey: stored} = await zip.read(index);
  const override = journeyOverride?.journey_id === stored.journey_id ? journeyOverride : null;
  if (override && (!Number.isSafeInteger(override.revision) || override.revision <= stored.revision ||
      override.started_at !== stored.started_at)) throw Error('Invalid fixture revision override');
  const journey = override || stored;
  const provenance = {id: journey.journey_id || zip.journeys[index].journey_id,
   revision: journey.revision, startedAt: journey.started_at,
   fingerprint: createHash('sha256').update(JSON.stringify(journey)).digest('hex')};
  const route = routeFirst.reconstruct(journey);
  if (zip.journeys[index].isRail && railCoverage) {
   const evidence = railCoverage.evidence(journey);
   const {graph,rail,unavailable,limited} = await (railMatcher||railNetwork)(route,evidence,{reconcileCorridors:unified});
   return {...route,provenance,sourceType:journey.source?.type,networkUnavailable:unavailable,referenceLimited:!!limited,
    rail:rail||railCoverage.reconstruct(graph,route,evidence)};
  }
  const pinned = route.onFoot && (route.source === 'saved match' || route.ownerRedraw) ? await roads.lookup(route) : {refs: []};
  const drive = route.roadSteps?.length && route.sourceType === 'timeline_import' ?
   await driving.lookup(route) : null;
  return transitions({...route, provenance, independentRoadReferences: pinned.refs,
   displayRoadReferences: pinned.displayRoads, forkContext: pinned.forkContext,
   drivingReferences: drive?.refs, roadMileageEvidence:roadMileage?.evidence(journey), networkUnavailable: !!(pinned.unavailable || drive?.unavailable)}, zip.journeys[index],journey);
 }
 for(const [index, metadata] of zip.journeys.entries()) {
  if (metadata.archiveOrdinal > throughOrdinal) break;
  if (isolatedOrdinals && !isolatedOrdinals.has(metadata.archiveOrdinal)) continue;
  if(process.env.ROADPRINTS_AUDIT_PROGRESS && index % 100 === 0)
   process.stderr.write(`Audited ${index} / ${zip.journeys.length} journeys\n`);
  const journeyStarted = performance.now();
  const source = await load(index);
  const route = pair ? await pair.forReplay(index, surface(source), zip.journeys, load) : surface(source);
  let neighbourhoods = [];
  if (confidence?.eligible(route)) {
   neighbourhoods.push(await roads.neighbourhood(route, route.independentRoadReferences));
   if (supplement) neighbourhoods.push(await supplement.neighbourhood(route, route.independentRoadReferences));
  }
  const assessConfidence = neighbourhoods.length ? confidence.create(route, neighbourhoods, confidenceMode === 'competing') : null;
  let attribution, policy, physical, coverage, mileage;
  if (integrated) {
   coverage=integrated.apply(route,assessConfidence,metadata.mode,{choose:directModel.choose,
    referenceVersion:'logical-corridors-v1',provenance:source.provenance,
    resolveDriving:await countRoadMileage?.prepare(route,metadata.mode)});
   policy={direct:coverage.exploration?.replacement};
  } else {
   attribution = direct && assessConfidence && direct.attribute(route, assessConfidence, metadata.mode);
   policy = directModel ? directModel.choose(route, attribution) : {route,direct:false,terminalEvidence:[]};
   physical = policy.direct ? null : routeLed.accumulate(ledger, policy.route, {confidence: assessConfidence});
   if (physical) ledger = physical.next;
   mileage = physical && await countRoadMileage?.(mileageLedger,route.roadMileageEvidence,physical);
   coverage = policy.direct ? attribution.accept() : logical?.apply(physical,route,metadata.mode) || physical;
   if (attribution && !policy.direct) coverage = {...coverage, novel:[...coverage.novel,...policy.terminalEvidence],
     exploration:{...attribution.metrics,replacement:false,terminalPreserved:policy.terminalEvidence.length}};
   else if (policy.direct) coverage.exploration.replacement = true;
  }
  if (checkpoint) await checkpoint({index,metadata,source,route,coverage,physical,neighbourhoods,attribution,policy});
  const mode = metadata.mode || 'unknown';
  if (reconcileOnly) {
   if (!hashes.has(mode)) hashes.set(mode,createHash('sha256'));
   hashes.get(mode).update(JSON.stringify([metadata.archiveOrdinal,source.parts,
    coverage.novel,coverage.repeat,coverage.evidence,coverage.links,coverage.accessLinks,coverage.held]));
   rows.push({zip:metadata.archiveOrdinal,mode,source:source.source,sourceType:source.sourceType,networkUnavailable:!!route.networkUnavailable,
    mileage:mileage?.classifiedMetres||mileage?.motorway?mileage:undefined,
    roadIntervals:coverage.roadIntervals,
    novel:metres(length(coverage.novel)),repeat:metres(length(coverage.repeat)),
    novelSections:coverage.novel.length,repeatSections:coverage.repeat.length,
    elapsedMs:metres(performance.now()-journeyStarted),
    rendered:metres(length(coverage.novel)+length(coverage.repeat)+length(coverage.evidence||[])),
    ...(coverage.evidence?{evidence:metres(length(coverage.evidence)),
     ambiguous:metres(length(coverage.evidence.filter(s=>s.coverageState==='ambiguous')))}:{}),
    sourceComponents:source.parts.length,provenance:source.provenance,
    geometryFingerprint:createHash('sha256').update(JSON.stringify(
      [...coverage.novel,...coverage.repeat,...(coverage.evidence||[])].map(({a,b})=>[a,b]))).digest('hex'),
    pinnedWays: route.independentRoadReferences?.length || 0,
    confidence:coverage.confidence,corridor:coverage.corridor,exploration:coverage.exploration,referenceRevision:route.rail?.referenceRevision,
    ...(route.rail?{referenceLimited:route.referenceLimited,transport:route.rail.transport}:{}),
    reconciliation:route.rail ? {...route.rail.counts,
     correctedComponents:route.rail.parts.length, canonicalComponents:topology(coverage).components} :
     {...reconcile(source,coverage),heldMetres:Object.fromEntries(
       Object.entries(Object.groupBy(coverage.held||[],row=>row.reason)).map(([reason,items])=>
        [reason,metres(items.reduce((sum,item)=>sum+(item.metres||0),0))])),
      promotions:(coverage.centrelinePromotions||[]).map(row=>row.kind||'centreline'),
      ownerRedraw:!!source.ownerRedraw}});
   continue;
  }
  if(!history.has(mode))history.set(mode, new SegmentIndex());
  const spatial = history.get(mode);
  const metrics = assess(route, coverage, spatial);
  for(const edge of coverage.novel)spatial.add(edge);
  const start = route.parts[0]?.[0];
  // Rounded geographic groups keep overlapping repeated journeys together
  // substantially better than a random split per journey.
  const key = start?.map(value => Math.floor(value * 20)).join(':') || 'empty';
  if(!groups.has(key))groups.set(key, groups.size + 1);
  rows.push({zip: metadata.archiveOrdinal, group: groups.get(key), mode,
   source: route.source, pinnedWays: route.independentRoadReferences.length,
   drivingWays: route.drivingReferences?.length || 0,
   separateSourceParts: route.parts.length,
   networkUnavailable: !!route.networkUnavailable, paired: !!route.pairedWalk,
   ...metrics});
 }
 const snapshot=logical?.snapshot();
 return {archiveRecords: zip.archiveCount, hiddenRail: zip.railHidden,
  ...(snapshot?{logical:{...snapshot,rows:undefined,initializationMs:logical.initializationMs,
   fingerprint:createHash('sha256').update(JSON.stringify(snapshot.rows.map(([id,key,ranges,modes])=>[id,key,ranges,modes]))).digest('hex')}}:{}),
  elapsedSeconds: Math.round((performance.now() - started) / 1000),
  ...(reconcileOnly ? {referenceReads:{total:[...referenceReads.values()].reduce((sum,n)=>sum+n,0),
   distinctFiles:referenceReads.size,bytes:referenceBytes},peakRssMiB:Math.round(process.resourceUsage().maxRSS/1024),
   fingerprints:Object.fromEntries([...hashes].map(([mode,hash])=>[mode,hash.digest('hex')]))} : {}),
  rows};
}
// A group already used to tune a rule cannot serve as a holdout. Keep one
// candidate per failure type and group, plus geographically separate controls.
function reviewQueue(rows, knownOrdinals = []) {
 const excluded = new Set(rows.filter(row => knownOrdinals.includes(row.zip)).map(row => row.group));
 const walking = rows.filter(row => /^(walking|running)$/.test(row.mode) && row.pinnedWays);
 const order = row => row.crossingCandidates ? 4 : row.detached > 0 ? 3 :
  row.parallel >= 20 ? 2 : row.fixes && row.missedFixes / row.fixes > .2 ? 1 : 0;
 const ranked = walking.toSorted((a, b) => order(b) - order(a) ||
  b.crossingCandidates - a.crossingCandidates || b.detached - a.detached ||
  b.parallel - a.parallel || a.zip - b.zip);
 const seen = new Set(), flagged = [], controls = [];
 for(const row of ranked) {
  const severity = order(row), key = row.group + ':' + severity;
  if(excluded.has(row.group) || seen.has(key))continue;
  seen.add(key);
  (severity ? flagged : controls).push(row);
 }
 return {flagged, controls, excludedGroups: excluded.size};
}

if(require.main === module) {
 const [archive, labRoot, ...known] = process.argv.slice(2);
 if(!archive) {
  process.stderr.write('Usage: node archive-audit.cjs PRIVATE_ARCHIVE.zip [LAB_DIRECTORY] [KNOWN_ZIP_ORDINAL ...]\n');
  process.exitCode = 2;
 } else run(path.resolve(archive), labRoot && path.resolve(labRoot),process.env.ROADPRINTS_RECONCILE==='1',{
  confidenceMode:process.env.ROADPRINTS_CONFIDENCE || 'baseline',
  supplementRoot:process.env.ROADPRINTS_REFERENCE_PACK || null,
  corridorCatalogue:process.env.ROADPRINTS_CORRIDOR_CATALOGUE || null,
  journeyOverride:process.env.ROADPRINTS_JOURNEY_OVERRIDE ?
    JSON.parse(fs.readFileSync(process.env.ROADPRINTS_JOURNEY_OVERRIDE,'utf8')).journey : null
 }).then(report => {
  if (process.env.ROADPRINTS_RECONCILE==='1') {
   process.stdout.write(JSON.stringify(report)+'\n');
   return;
  }
  const review = reviewQueue(report.rows, known.map(Number));
  process.stdout.write(JSON.stringify({...report, review}) + '\n');
 }).catch(error => {
   process.stderr.write(String(error) + '\n');
   process.exitCode = 1;
  });
}
module.exports = {assess, SegmentIndex, reconcile, run, reviewQueue};
