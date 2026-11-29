/* Route-local railway alignment against a pinned public passenger track graph. */
const RailCoverage = (() => {
 const revision = 'stage1-osm-20261112-r1-lab1';
 const nationalRevision = 'uk-osm-20261112-r2-lab1';
 const cell = .002;
 const metres = (a, b) => Math.hypot(
  (a[0] - b[0]) * 111320 * Math.cos((a[1] + b[1]) * Math.PI / 360),
  (a[1] - b[1]) * 111320);
 const point = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
 const key = (x, y) => `${x},${y}`;

 function projection(p, a, b) {
  const scale = Math.cos(p[1] * Math.PI / 180);
  const x = (b[0] - a[0]) * scale, y = b[1] - a[1];
  const t = Math.max(0, Math.min(1,
   ((p[0] - a[0]) * scale * x + (p[1] - a[1]) * y) / (x*x + y*y || 1)));
  return {t, offset: metres(p, point(a, b, t))};
 }

 function cells(a, b, visit) {
  for (let x = Math.floor(Math.min(a[0], b[0])/cell); x <= Math.floor(Math.max(a[0], b[0])/cell); x++)
   for (let y = Math.floor(Math.min(a[1], b[1])/cell); y <= Math.floor(Math.max(a[1], b[1])/cell); y++)
    visit(key(x, y));
 }

 function index(data) {
  const nodes = new Map(data.nodeIds.map((id,i)=>[id,data.nodes[i]]));
  const adjacency = new Map(data.nodeIds.map(id=>[id,[]]));
  const edges = new Map(), grid = new Map(), trackKeys = new Set();
  const stops = new Map();
  for (const [code, , index] of data.stations) {
   const node = data.nodeIds[index];
   if (!stops.has(node)) stops.set(node, new Set());
   stops.get(node).add(code);
  }
  for (const [physical, wayId, i, j, tunnel, alias] of data.edges) {
   const u = data.nodeIds[i], v = data.nodeIds[j];
   const a = nodes.get(u), b = nodes.get(v), length = metres(a, b);
   if (length < .01) continue;
   const [name, ref, kind, relations, crossover] = data.ways[wayId];
   const [first, last] = [u,v].sort((x, y) => x-y);
   const trackKey = `way:${wayId}:${first}:${last}`;
   const id = 'rail:' + (data.axes[physical] || trackKey);
   trackKeys.add(trackKey);
   const edge = {physical, id, trackKey, a, b, u, v, length, alias, name, ref, kind,
    tunnel: !!tunnel, relations, crossover};
   edges.set(physical, edge);
   adjacency.get(u).push([edge, 0, 1, v]);
   adjacency.get(v).push([edge, 1, 0, u]);
   if (crossover) continue;
   cells(a, b, cellId => {
    if (!grid.has(cellId)) grid.set(cellId, []);
    grid.get(cellId).push(edge);
   });
  }
  return {revision: data.revision, nodes, adjacency, edges, grid, stops, trackKeys};
 }

 function nearby(graph, p, radius) {
  const found = new Set(), matches = [];
  const y = radius / 111320, x = y/Math.max(.1, Math.cos(p[1]*Math.PI/180));
  cells([p[0]-x,p[1]-y], [p[0]+x,p[1]+y], cellId => {
   for (const edge of graph.grid.get(cellId) || []) found.add(edge);
  });
  for (const edge of found) {
   const here = projection(p, edge.a, edge.b);
   if (here.offset <= radius) matches.push({...here, edge});
  }
  return matches.sort((a, b) => a.offset-b.offset || a.edge.physical-b.edge.physical);
 }

 function canonical(graph, [edge, from, to]) {
  const [id, start, end] = edge.alias || [];
  const axis = graph.edges.get(id);
  return axis ? {edge: axis, from: start+(end-start)*from, to: start+(end-start)*to} : {edge, from, to};
 }

 class Queue {
  items = [];
  push(item) {
   const list = this.items;
   let i = list.length;
   list.push(item);
   while (i > 0) {
    const parent = (i-1) >> 1;
    if (list[parent].priority <= item.priority) break;
    list[i] = list[parent];
    i = parent;
   }
   list[i] = item;
  }
  pop() {
   const list = this.items, first = list[0], last = list.pop();
   if (!list.length) return first;
   let i = 0;
   while (i*2+1 < list.length) {
    let child = i*2+1;
    if (child+1 < list.length && list[child+1].priority < list[child].priority) child++;
    if (list[child].priority >= last.priority) break;
    list[i] = list[child];
    i = child;
   }
   list[i] = last;
   return first;
  }
 }

 function trace(state) {
  const result = [];
  for (let current = state; current; current = current.previous)
   if (Math.abs(current.leg[1]-current.leg[2])*current.leg[0].length >= .05) result.push(current.leg);
  return result.reverse();
 }

 function equivalent(graph, first, other) {
  const corridor = path => {
   const pieces = [];
   for (const leg of path) {
    const {edge, from, to} = canonical(graph, leg);
    // Ignore only terminal slivers when comparing two graph paths.
    if (edge.length*Math.abs(from-to) < 4) continue;
    if (pieces.at(-1) !== edge.id) pieces.push(edge.id);
   }
   return pieces;
  };
  const a = corridor(first), b = corridor(other);
  // Candidate endpoints can land on either side of a shared node.
  const short = a.length <= b.length ? a : b;
  const long = a.length <= b.length ? b : a;
  return short.length > 0 && long.length-short.length <= 2 &&
   long.some((_, i) => short.every((id, j) => id === long[i+j]));
 }

 function align(graph, a, b, starts, ends, allowance) {
  const distance = metres(a, b);
  const maxLength = distance * 1.25 + 35;
  const margin = 10 + distance*.025;
  const queue = new Queue(), goals = new Map(), visits = new Map();
  let winner, alternatives = [], work = 0;
  const penalty = (edge, from, to) => {
   const offset = projection(point(edge.a, edge.b, (from + to)/2), a, b).offset;
   // A tunnel can bend away from the straight chord between its observations.
   if (offset > allowance * (edge.tunnel ? 1.8 : 1)) return Infinity;
   return edge.length*Math.abs(to-from) * (1 + offset/(allowance*3) + (edge.crossover ? .3 : 0));
  };
  const finish = (cost, end, leg, previous) => {
   const score = cost + end.offset*3;
   if (!Number.isFinite(score) || winner && score > winner.score+margin) return;
   const path = trace({leg, previous});
   if (!path.length) return;
   const candidate = {score, path, end};
   if (!winner || score < winner.score) {
    if (winner) alternatives.push(winner);
    winner = candidate;
    alternatives = alternatives.filter(other => other.score <= score+margin);
   } else alternatives.push(candidate);
  };
  for (const end of ends) {
   for (const [node, from] of [[end.edge.u, 0], [end.edge.v, 1]]) {
    if (!goals.has(node)) goals.set(node, []);
    goals.get(node).push([end, from]);
   }
  }
  for (const start of starts) {
   for (const end of ends) {
    if (start.edge === end.edge)
     finish(start.offset*3+penalty(start.edge, start.t, end.t), end,
      [start.edge, start.t, end.t], null);
   }
   for (const [node, to] of [[start.edge.u, 0], [start.edge.v, 1]]) {
    const cost = start.offset*3+penalty(start.edge, start.t, to);
    const remaining = metres(graph.nodes.get(node), b);
    queue.push({node, cost, priority: cost+remaining, leg: [start.edge, start.t, to]});
   }
  }
  while (queue.items.length) {
   const state = queue.pop();
   if (state.priority > maxLength + 150 || winner && state.priority > winner.score+margin) break;
   if (++work > 4500) return {reason: 'search-limit'};
   const prior = visits.get(state.node) || 0;
   if (prior >= 5) continue;
   visits.set(state.node, prior+1);
   for (const [end, from] of goals.get(state.node) || []) {
    if (end.edge === state.leg[0]) continue;
    finish(state.cost+penalty(end.edge, from, end.t), end, [end.edge, from, end.t], state);
   }
   for (const [edge, from, to, node] of graph.adjacency.get(state.node)) {
    if (edge === state.leg[0]) continue;
    if (edge.crossover && distance > 170 && !edge.tunnel) continue;
    // Positive costs and bounded node visits keep cycle exploration bounded.
    let ancestor = state;
    while (ancestor && ancestor.node !== node) ancestor = ancestor.previous;
    if (ancestor) continue;
    const cost = state.cost+penalty(edge, from, to);
    if (Number.isFinite(cost))
     queue.push({node, cost, priority: cost+metres(graph.nodes.get(node), b),
      leg: [edge, from, to], previous: state});
   }
  }
  if (!winner) return {reason: 'no-connected-track'};
  const length = winner.path.reduce((sum, [edge, from, to]) => sum+edge.length*Math.abs(from-to), 0);
  if (length > maxLength || length < distance*.6) return {reason: 'unsupported-detour'};
  return alternatives.some(other => !equivalent(graph,winner.path,other.path)) ?
   {reason: 'competing-track'} : winner;
 }

 function evidence(journey) {
  const stationEvidence = Array.isArray(journey.station_evidence) ? journey.station_evidence :
   [journey.station_evidence];
  const stations = stationEvidence.filter(row => typeof row?.station_code === 'string').map(row => ({
   stationId: row.station_code, status: row.classification || 'unknown', reason: row.reason,
   event: /departure/.test(row.reason) ? 'boarding-candidate' :
    /alighting/.test(row.reason) ? 'alighting-or-transfer-candidate' : 'unknown'
  }));
  const start=Date.parse(journey.started_at), end=Date.parse(journey.ended_at);
  const duration=(end-start)/1000;
  const endpointSamples = new Map();
  if (stations.length && duration > 0 && duration <= 18*3600) {
   const samples=Array.isArray(journey.capture_route_samples)?journey.capture_route_samples:[];
   for (const sample of samples) {
    if (!Array.isArray(sample)) continue;
    const [lon,lat,accuracy,time,speed]=sample;
    if (accuracy > 0 && accuracy <= 40 && time >= start && time <= end &&
        (time-start < 90000 || end-time < 90000))
     endpointSamples.set(key(lon,lat), {time,speed});
   }
  }
  return {stations, duration, endpointSamples,
   pathReceipt: journey.railway_distance?.network_path_sha256 || null};
 }

 function walkingEndpoint(a,b,length,samples) {
  if (!samples?.size) return false;
  const start=samples.get(key(a[0],a[1])), end=samples.get(key(b[0],b[1]));
  const elapsed=(end?.time-start?.time)/1000;
  return elapsed>=3 && length/elapsed<=2 && start.speed>=0 && start.speed<=2 && end.speed>=0 && end.speed<=2;
 }

 function reconstruct(graph, route, metadata) {
  const spans = [], corrected = [], unresolved = [], stations = [...metadata.stations];
  const passed = new Set();
  const counts = {sourceMetres: 0, supportedSourceMetres: 0, unresolvedMetres: 0,
   excludedMetres: 0, sourceSections: 0, supportedSections: 0, unresolvedSections: 0,
   excludedSections: 0, newGaps: 0, reasons: {}, reasonMetres: {}};
  const reject = (a, b, reason, excluded = false) => {
   const length=metres(a,b);
   counts[excluded ? 'excludedMetres' : 'unresolvedMetres'] += length;
   counts[excluded ? 'excludedSections' : 'unresolvedSections']++;
   counts.reasons[reason] = (counts.reasons[reason] || 0)+1;
   counts.reasonMetres[reason] = (counts.reasonMetres[reason] || 0)+length;
   if (!excluded) {
    const previous = unresolved.at(-1);
    if (previous?.at(-1) === a) previous.push(b);
    else unresolved.push([a, b]);
   }
  };
  const duration = metadata.duration;
  let displacement = 0;
  for (const line of route.parts) {
   displacement += metres(line[0], line.at(-1));
  }
  const untrustworthy = duration > 18*3600 || duration > 0 && displacement/duration > 120;
  for (const line of route.parts) {
   let previous, part, previousLeg, pendingGap = false;
   const radius = route.source === 'saved match' ? 24 : 50;
   let candidates = [];
   for (let i = 1; i < line.length; i++) {
    const a = line[i-1], b = line[i], length = metres(a, b);
    if (length < .2) continue;
    counts.sourceMetres += length;
    counts.sourceSections++;
    const ends = graph && !untrustworthy ? nearby(graph, b, radius).slice(0, 10) : [];
    const starts = previous ? [previous] :
     graph && !untrustworthy ? (candidates.length ? candidates : nearby(graph, a, radius).slice(0, 10)) : [];
    candidates = ends;
    let result;
    if (untrustworthy) result = {reason: 'implausible-journey-timing', excluded: true};
    else if (line.length < 3 && route.source !== 'saved match') result = {reason: 'insufficient-observations', excluded: true};
    else if (!graph) result = {reason: 'reference-unavailable'};
    else if (length > 6500) result = {reason: 'observation-gap-limit'};
    else if (!starts.length || !ends.length) result = {reason: 'no-nearby-track'};
    else if (walkingEndpoint(a,b,length,metadata.endpointSamples))
     result = {reason: 'slow-station-endpoint', excluded: true};
    else if (length < 12 && starts[0].offset + ends[0].offset > length*2)
     result = {reason: 'station-or-gps-drift'};
    else result = align(graph, a, b, starts, ends, Math.min(170, 25+length*.045));
    if (!result.path) {
     reject(a, b, result.reason, result.excluded);
     previous = null;
     if (part) pendingGap = true;
     part = null;
     previousLeg = null;
     continue;
    }
    if (pendingGap) {
     counts.newGaps++;
     pendingGap = false;
    }
    counts.supportedSourceMetres += length;
    counts.supportedSections++;
    previous = result.end;
    for (const leg of result.path) {
     const [edge, from, to] = leg;
     const p = point(edge.a, edge.b, from), q = point(edge.a, edge.b, to);
     if (!part || metres(part.at(-1), p) > .2) {
      if (part) counts.newGaps++;
      part = [p];
      corrected.push(part);
      previousLeg = null;
     }
     part.push(q);
     const span = canonical(graph, leg);
     spans.push({...span, confidence: length > 400 || edge.tunnel ? 'inferred' : 'observed-alignment',
      trackId: edge.id});
     const start = from===0?edge.u:from===1?edge.v:null;
     const end = to===0?edge.u:to===1?edge.v:null;
     if(start!==null && previousLeg?.end===start && previousLeg.edge!==edge)
      for(const code of graph.stops.get(start) || []) passed.add(code);
     previousLeg = {edge,end};
    }
   }
  }
  for (const stationId of passed) stations.push({stationId, event: 'traversed', status: 'inferred'});
  return {parts: corrected, spans, unresolved, counts, stations, referenceRevision: graph?.revision,
   pathReceipt: metadata.pathReceipt};
 }

 async function readGraphResponse(response) {
  if (!response.ok) throw Error('Rail reference unavailable');
  const buffer = new Uint8Array(await response.arrayBuffer());
  return buffer[0] === 31 && buffer[1] === 139 ?
    new Response(new Blob([buffer]).stream().pipeThrough(new DecompressionStream('gzip'))).json() :
    JSON.parse(new TextDecoder().decode(buffer));
 }

 function create(request = fetch, url = './reference-network/rail-v1/network.json.gz') {
  let pending;
  return () => {
   pending ??= (async () => {
    const decoded = await readGraphResponse(await request(url));
    if (decoded.revision !== revision) throw Error('Unexpected rail reference revision');
    return index(decoded);
   })().catch(() => {pending = null; return null;});
   return pending;
  };
 }

 // Both public snapshots use shared OSM nodes. Prefer the regional edge
 // where the same physical edge occurs in both catalogues.
 function combined(regional, tiles) {
  const sources = [regional,...tiles].filter(Boolean);
  if (!sources.length) return null;
  if (sources.length === 1) return sources[0];
  const find = field => ({get: id => {
   for (const graph of sources) if (graph[field].has(id)) return graph[field].get(id);
  }});
  const nodes = find('nodes');
  const compatible = edge => metres(edge.a,nodes.get(edge.u))<=3 && metres(edge.b,nodes.get(edge.v))<=3;
  const tracks = (lists, unwrap) => {
   const found = new Set(), output = [];
   for (const list of lists) for (const item of list||[]) {
    const edge = unwrap(item);
    if (found.has(edge.trackKey) || edge.physical<0 && regional?.trackKeys.has(edge.trackKey) ||
        !compatible(edge)) continue;
    found.add(edge.trackKey);
    output.push(item);
   }
   return output;
  };
  return {revision:sources.map(graph=>graph.revision).filter((value,i,all)=>all.indexOf(value)===i).join('+'),
   nodes,edges:find('edges'),
   grid:{get:id=>tracks(sources.map(graph=>graph.grid.get(id)),edge=>edge)},
   adjacency:{get:id=>tracks(sources.map(graph=>graph.adjacency.get(id)),item=>item[0])},
   stops:{get:id=>new Set(sources.flatMap(graph=>[...(graph.stops.get(id)||[])]))}};
 }

 function createNetwork(request = fetch, root = './reference-network/rail-uk-v1/') {
  const region = create(request);
  const cache = new Map();
  let manifest;
  async function tile(id) {
   let entry = cache.get(id);
   if (entry) cache.delete(id);
   else entry = (async () => {
    const data = await readGraphResponse(await request(root+id+'.json.gz'));
    if (data.revision !== nationalRevision) throw Error('Unexpected national rail reference revision');
    return index(data);
   })().catch(() => {cache.delete(id);return null;});
   cache.set(id,entry);
   if (cache.size>8) cache.delete(cache.keys().next().value);
   return entry;
  }
  return async (route, metadata) => {
   if (metadata.duration > 18*3600) return {graph:null,unavailable:false};
   manifest ??= (async () => {
    const data = await readGraphResponse(await request(root+'index.json'));
    if (data.revision !== nationalRevision || !Array.isArray(data.tiles))
     throw Error('Unexpected national rail index revision');
    return new Set(data.tiles);
   })().catch(() => {manifest=null;return null;});
   const [regional, available] = await Promise.all([region(),manifest]);
   const selected = new Set();
   let limited = false;
   for (const line of route.parts) for (const [lon,lat] of line) {
    if (lat<49 || lat>61 || lon< -9 || lon>2) continue;
    for (const x of new Set([Math.floor(lon-.002),Math.floor(lon+.002)]))
     for (const y of new Set([Math.floor(lat-.002),Math.floor(lat+.002)])) {
      const id = x+'_'+y;
      if (!available?.has(id) || selected.has(id)) continue;
      if (selected.size<8) selected.add(id);
      else limited = true;
     }
   }
   const national = await Promise.all([...selected].map(tile));
   return {graph:combined(regional,national.filter(Boolean)), limited,
    unavailable:!regional||!available||national.some(value=>!value)};
  };
 }

 return {create, createNetwork, index, evidence, reconstruct};
})();
if (typeof module !== 'undefined') module.exports = RailCoverage;
