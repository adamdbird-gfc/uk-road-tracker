const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');
const {test} = require('node:test');
const Rail = require('../rail-coverage.js');
const Led = require('../route-led-coverage.js');
const Bulk = require('../bulk-diagnostics.js');
const {reconcile} = require('../tools/archive-audit.cjs');

const point = (x, y=0) => [x/111320,y/111320];
const source = (...parts) => ({parts, source:'recorded'});
const metadata = {duration:200, stations:[]};
const graph = Rail.index({
 revision:'synthetic', nodes:[point(0),point(100),point(200),point(300),
  point(0,15),point(100,15),point(200,15),point(300,15),point(260,-70),point(320,-130),
  point(140,70),point(70,110),point(150,110),point(50,110)],
 nodeIds:Array.from({length:14},(_,i)=>i+101),
 ways:{1:['Shared','EX','rail',[123],false],2:['Shared','EX','rail',[123],false],
  3:['Branch','BR','rail',[456],false],4:['Gap','GP','subway',[],false]},
 axes:{1:'ex:a',2:'ex:b',3:'ex:c'},
 edges:[[1,1,0,1,0,null],[2,1,1,2,0,null],[3,1,2,3,1,null],
  [4,2,4,5,0,[1,0,1]],[5,2,5,6,0,[2,0,1]],[6,2,6,7,1,[3,0,1]],
  [7,3,2,8,0,null],[8,3,8,9,0,null],[9,4,10,11,1,null],[10,4,12,13,1,null]],
 stations:[['ABC',123,2]]
});

test('rail appears in chronological order using the existing ZIP entries and transfer metadata', async () => {
 const rows = [
  {mode:'walking',ended_at:'2026-11-23T08:01:00Z'},
  {mode:'train',started_at:'2026-11-23T08:02:00Z',ended_at:'2026-11-23T08:30:00Z'},
  {mode:'walking',started_at:'2026-11-23T08:30:10Z'}
 ];
 const replay = Bulk.replay({journeys:rows,read:async i=>rows[i]});
 assert.deepEqual(replay.journeys.map(x=>[x.archiveOrdinal,x.isRail]),[[1,false],[2,true],[3,false]]);
 assert.equal((await replay.read(1)).mode,'train');
 assert.equal(replay.journeys[0].railAfter,true);
 assert.equal(replay.journeys[2].railBefore,true);
});

test('reversed use of an evidenced parallel track shares canonical intervals and keeps physical geometry continuous', () => {
 const first = Rail.reconstruct(graph,source([point(10),point(100),point(200),point(295)]),metadata);
 const second = Rail.reconstruct(graph,source([point(290,15),point(200,15),point(100,15),point(15,15)]),metadata);
 assert.equal(first.counts.unresolvedSections,0);
 assert.equal(second.counts.unresolvedSections,0);
 assert.equal(first.parts.length,1);
 assert.equal(second.parts.length,1);
 assert(first.parts[0].every(p=>p[1]===0));
 assert(second.parts[0].every(p=>Math.abs(p[1]-point(0,15)[1])<1e-10));
 const baseline = Led.accumulate(Led.createLedger(),{rail:first});
 const repeat = Led.accumulate(baseline.next,{rail:second});
 assert.equal(repeat.novel.length,0);
 assert.equal(repeat.repeat.length,3);
 assert(repeat.repeat.every(({type,networkId,routeRelations})=>
  type==='rail' && networkId.startsWith('rail:ex:') && routeRelations.includes(123)));
});

test('an observed diverging route stays distinct and traversing a station does not record a visit', () => {
 const through = Rail.reconstruct(graph,source([point(10),point(100),point(200),point(295)]),metadata);
 const branchRoute = source([point(10),point(100),point(200),point(260,-70),point(318,-128)]);
 const receipt = Rail.evidence({station_evidence:{station_code:'ABC',
  reason:'station_gps_alighting',classification:'suggested'}});
 const branch = Rail.reconstruct(graph,branchRoute,{...metadata,stations:receipt.stations});
 const first = Led.accumulate(Led.createLedger(),{rail:through});
 const result = Led.accumulate(first.next,{rail:branch});
 assert.equal(branch.parts.length,1);
 assert.equal(result.repeat.length,2);
 assert.equal(result.novel.length,2);
 assert(result.novel.every(x=>x.lineRef==='BR'));
 assert.deepEqual(branch.stations.map(({event,status})=>[event,status]),
  [['alighting-or-transfer-candidate','suggested'],['traversed','inferred']]);
});

test('holds unsupported straight lines, phantom timings and unobserved joins', () => {
 const two = source([point(10),point(295)]);
 for (const [route,evidence,reason] of [
  [two,metadata,'insufficient-observations'],
  [source([point(10),point(100),point(295)]),{...metadata,duration:49*3600},'implausible-journey-timing'],
 ]) {
  const result = Rail.reconstruct(graph,route,evidence);
  assert.equal(result.spans.length,0);
  assert(result.counts.reasons[reason]>0);
  assert.equal(result.counts.excludedMetres,result.counts.sourceMetres);
 }
 const route = source([point(10),point(100),point(110,110),point(140,70)]);
 const result = Rail.reconstruct(graph,route,metadata);
 assert(result.counts.unresolvedSections>0);
 assert.equal(result.counts.sourceSections,
  result.counts.supportedSections+result.counts.unresolvedSections+result.counts.excludedSections);
});

test('a reference outage stays unresolved and concurrent successful lookups reuse the pinned graph', async () => {
 const route=source([point(10),point(100),point(295)]);
 assert.equal(Rail.reconstruct(null,route,metadata).counts.reasons['reference-unavailable'],2);
 let requests = 0;
 const load = Rail.create(async () => {
  if (++requests===1) return new Response(null,{status:503});
  return new Response(await fs.readFile(path.join(__dirname,'../reference-network/rail-v1/network.json.gz')));
 });
 assert.equal(await load(),null);
 const [first,second] = await Promise.all([load(),load()]);
 assert.equal(first,second);
 assert.equal(requests,2);
 assert(first.edges.size>10000);
});

test('surface reconciliation detects an interior cumulative gap and honors displayed links', () => {
 const route = source([point(0),point(150)]);
 const novel = [{a:point(0),b:point(40)},{a:point(110),b:point(150)}];
 const broken = reconcile(route,{novel,repeat:[]});
 assert.equal(broken.interiorGaps,1);
 assert(broken.outOfToleranceMetres>25);
 const joined = reconcile(route,{novel,repeat:[],accessLinks:[[point(40),point(110)]]});
 assert.equal(joined.interiorGaps,0);
 assert.equal(joined.outOfToleranceMetres,0);
});

test('slow, timestamped station-endpoint observations are held separately from rail travel', () => {
 const line=[point(10),point(20),point(100),point(200),point(295)];
 const start=Date.parse('2026-11-23T09:00:00Z');
 const receipt=Rail.evidence({
  started_at:'2026-11-23T09:00:00Z', ended_at:'2026-11-23T09:04:00Z',
  station_evidence:{station_code:'ABC',reason:'station_departure_train_suggestion',classification:'suggested'},
  capture_route_samples:[[...line[0],5,start,1],[...line[1],5,start+10000,1]]
 });
 const result=Rail.reconstruct(graph,source(line),receipt);
 assert.equal(result.counts.reasons['slow-station-endpoint'],1);
 assert.equal(result.counts.excludedSections,1);
 assert(result.counts.supportedSections>=2);
 assert.equal(result.stations[0].event,'boarding-candidate');
});

test('loads pinned national cells on demand and shares them across journeys', async () => {
 const requests=[];
 const load=Rail.createNetwork(async filename=>{
  requests.push(filename);
  return new Response(await fs.readFile(path.join(__dirname,'..',filename)));
 });
 const route=source([[-2.24,53.47],[-2.23,53.47],[-2.22,53.48]]);
 const result=await load(route,metadata);
 assert.equal(result.unavailable,false);
 assert.match(result.graph.revision,/uk-osm-20261112-r2-lab1/);
 const count=requests.length;
 await load(route,metadata);
 assert.equal(requests.length,count);
 assert.equal(requests.filter(x=>x.includes('rail-uk-v1')&&x.endsWith('.gz')).length,1);
});

test('sparse Timeline evidence selects one connected corridor across long observation gaps', () => {
 const junctions = [point(0),point(1000),point(8000,650),point(8000,-650),point(16000),point(17000)];
 const branches = Rail.index({
  revision:'synthetic', nodes:junctions, nodeIds:[1,2,3,4,5,6], stations:[], axes:{},
  ways:{1:['Common','C','rail',[],false],2:['North','N','rail',[],false],3:['South','S','rail',[],false]},
  edges:[[1,1,0,1,0,null],[2,2,1,2,0,null],[3,2,2,4,0,null],
   [4,3,1,3,0,null],[5,3,3,4,0,null],[6,1,4,5,0,null]]
 });
 const timeline = {...metadata,duration:1000,sourceType:'timeline_import'};
 const observed = source([point(100),point(8000,850),point(16900)]);
 const resolved = Rail.reconstruct(branches,observed,timeline);
 assert.equal(resolved.counts.wholeRouteComponents,1);
 assert.equal(resolved.parts.length,1);
 assert.equal(resolved.counts.unresolvedMetres,0);
 assert.equal(resolved.ambiguous.length,0);
 assert(resolved.spans.some(({edge})=>edge.ref==='N'));
 assert(resolved.spans.every(span=>span.edge.ref!=='S' && span.confidence==='inferred'));
 assert.deepEqual(observed.parts,[[point(100),point(8000,850),point(16900)]]);

 const tied = Rail.reconstruct(branches,source([point(100),point(8000),point(16900)]),timeline);
 assert.equal(tied.ambiguous.length,1);
 assert(tied.counts.ambiguousTrackMetres>10000);
 assert.equal(tied.parts.length,2);
 assert(tied.spans.length>0 && tied.spans.every(({edge})=>edge.ref==='C'));
 assert.equal(Rail.reconstruct(branches,source([point(100),point(16900)]),timeline).spans.length,0);
 assert.equal(Rail.reconstruct(branches,observed,{...timeline,duration:49*3600}).spans.length,0);
 assert.equal(Rail.reconstruct(branches,observed,metadata).counts.wholeRouteComponents,undefined);
});

test('a spur that requires a reversal cannot withhold a continuous railway through a junction', () => {
 const junctions = Rail.index({
  revision:'synthetic',
  nodes:[point(0),point(600),point(1000),point(6000),point(9000),point(12000),
   point(4400,220),point(4550,220),point(6080,100)],
  nodeIds:[1,2,3,4,5,6,7,8,9], stations:[], axes:{},
  ways:{1:['Through railway','T','rail',[],false],2:['Reversing spur','S','rail',[],false]},
  edges:[[1,1,0,1,0,null],[2,1,1,2,0,null],[3,1,2,3,0,null],[4,1,3,4,0,null],[5,1,4,5,0,null],
   [6,2,2,6,0,null],[7,2,6,7,0,null],[8,2,7,8,0,null],[9,2,8,3,0,null]]
 });
 const timeline = {...metadata,duration:1000,sourceType:'timeline_import'};
 for (const line of [[point(100),point(600),point(9000),point(11900)],
  [point(11900),point(9000),point(600),point(100)]]) {
  const match = Rail.reconstruct(junctions,source(line),timeline);
  assert.equal(match.counts.wholeRouteComponents,1);
  assert.equal(match.parts.length,1);
  assert.equal(match.ambiguous.length,0);
  assert(match.spans.every(({edge})=>edge.ref==='T'));
 }
});

test('cumulative railway rendering keeps mixed alias sections joined and coverage canonical', () => {
 const approach = {id:'rail:approach',a:point(0),b:point(100)};
 const axis = {id:'rail:axis',a:point(200,12),b:point(100,12)};
 const exit = {id:'rail:exit',a:point(200),b:point(300)};
 const history = Led.accumulate(Led.createLedger(),{rail:{spans:[{edge:axis,from:.5,to:1}]}}).next;
 const rail = {spans:[
  {edge:approach,from:0,to:1},
  {edge:axis,from:1,to:0,track:[point(100),point(200)]},
  {edge:exit,from:0,to:1}
 ]};
 const result = Led.accumulate(history,{rail});
 const metres = segments => segments.map(({a,b})=>[a,b].map(p=>p.map(x=>Math.round(x*111320))));
 assert.deepEqual(metres(result.railDisplay.repeat),[[[100,0],[150,0]]]);
 assert.deepEqual(metres(result.railDisplay.novel),[
  [[0,0],[100,0]],[[150,0],[200,0]],[[200,0],[300,0]]
 ]);
 assert.deepEqual(result.railDisplay.repeat[0].b,result.railDisplay.novel[1].a);
 assert.equal(result.repeat[0].networkId,axis.id);
 assert.equal(result.repeat[0].a[1],axis.a[1]);
 assert.deepEqual(result.next.roads.get(axis.id),[[0,1]]);
});

test('preserved Timeline rail labels retain their subtype and native corrections take priority', () => {
 const Transport = require('../rail-transport.js');
 const examples = {IN_TRAIN:'heavy_rail',IN_SUBWAY:'metro',IN_TRAM:'tram',
  IN_LIGHT_RAIL:'light_rail',IN_HERITAGE_RAIL:'heritage',IN_RAIL:'rail'};
 for (const [original_activity_type, subtype] of Object.entries(examples)) {
  const source = {original_activity_type};
  assert.equal(Transport.classify({mode:'train',timeline_source_evidence:source}).subtype,subtype);
 }
 const tram = {original_activity_type:'IN_TRAM'};
 assert.equal(Transport.classify({mode:'train'}).basis,'unspecified');
 assert.equal(Transport.classify({mode:'light_rail',timeline_source_evidence:tram}).subtype,'light_rail');
 assert.equal(Transport.classify({mode:'walking',timeline_source_evidence:tram}),null);
 const archive = {journeys:[{mode:'walking'},{mode:'light_rail'},{mode:'heritage'},{mode:'underground'}]};
 assert.equal(Bulk.replay(archive).journeys.filter(row=>row.isRail).length,3);
 assert.equal(Bulk.roadReplay(archive).journeys.length,1);
});

test('a specific rail subtype can infer a unique connected stop-to-stop route from endpoints', () => {
 const short = Rail.index({
  revision:'synthetic',nodes:[point(0),point(500),point(1000)],nodeIds:[1,2,3],
  ways:{1:['Street tram','TR','tram',[],false]},axes:{},
  edges:[[1,1,0,1,0,null],[2,1,1,2,0,null]],
  stations:[['S',1,0,'Start Stop'],['E',3,2,'End Stop']]
 });
 const tram={...metadata,duration:240,sourceType:'timeline_import',transport:{subtype:'tram'}};
 const route=source([point(0),point(1000)]);
 assert.equal(Rail.reconstruct(short,route,tram).parts.length,1);
 assert.equal(Rail.reconstruct(short,route,{...tram,transport:{subtype:'rail'}}).spans.length,0);
 assert.equal(Rail.reconstruct({...short,stops:new Map()},route,tram).spans.length,0);
});

test('rail subtypes share physical coverage and report unique distance within each subtype', () => {
 const Transport = require('../rail-transport.js');
 const edge={id:'rail:shared',a:point(0),b:point(1000)};
 const rail=(subtype,from,to)=>({spans:[{edge,from,to}],transport:{subtype}});
 const light=Led.accumulate(Led.createLedger(),{rail:rail('light_rail',0,.7)});
 const tram=Led.accumulate(light.next,{rail:rail('tram',.1,1)});
 const repeated=Led.accumulate(tram.next,{rail:rail('tram',.1,1)});
 assert.deepEqual(tram.next.roads.get(edge.id),[[0,1]]);
 assert.equal(repeated.novel.length,0);
 const stats=Transport.statistics([light,tram,repeated]);
 assert.equal(stats.light_rail.metres,700);
 assert.equal(stats.tram.metres,900);
 assert.deepEqual([...tram.next.roads.keys()],['rail:shared'],'street running never awards a road');
});

test('endpoint-only metro evidence leaves plausible diverging networks unresolved', () => {
 const stationGraph = Rail.index({
  revision:'synthetic',nodes:[
   point(0),point(600,320),point(1200,320),point(1800),
   point(600,-320),point(1200,-320)
  ],nodeIds:[1,2,3,4,5,6],axes:{},
  ways:{1:['North','N','subway',[],false],2:['South','S','subway',[],false]},
  edges:[[1,1,0,1,0,null],[2,1,1,2,0,null],[3,1,2,3,0,null],
   [4,2,0,4,0,null],[5,2,4,5,0,null],[6,2,5,3,0,null]],
  stations:[['Start',1,0],['Finish',4,3]]
 });
 const metro={...metadata,duration:240,sourceType:'timeline_import',transport:{subtype:'metro'}};
 const result=Rail.reconstruct(stationGraph,source([point(0),point(1800)]),metro);
 assert.equal(result.spans.length,0);
 assert.equal(result.counts.excludedSections,1);
});

test('same OSM track referenced by different graphs maps to its existing physical ledger identity', () => {
 const common={
  revision:'synthetic',nodes:[point(0),point(500),point(1000)],nodeIds:[100,101,102],
  ways:{12:['Shared viaduct',null,'rail',[],false]},stations:[]
 };
 const reference=Rail.index({...common,axes:{1:'running:a',2:'running:b'},
  edges:[[1,12,0,1,0,null],[2,12,1,2,0,null]]});
 const extension=Rail.index({...common,axes:{},
  edges:[[-100,12,1,0,0,null],[-101,12,2,1,0,null]]});
 const stored = {parts:[[point(0),point(500),point(1000)]],source:'saved match'};
 const conventional=Rail.reconstruct(reference,stored,metadata);
 const local=Rail.reconstruct({...extension,canonicalReference:reference},stored,metadata);
 const heavy=Led.accumulate(Led.createLedger(),{rail:conventional});
 const shared=Led.accumulate(heavy.next,{rail:local});
 assert.equal(shared.novel.length,0);
 assert.equal(shared.repeat.length,2);
 assert.deepEqual(shared.next.roads,heavy.next.roads);
});

test('intercity gaps are recoverable only with ordered observations along a connected corridor', () => {
 const nodes = Array.from({length: 211}, (_, i) => point(i * 1000, Math.sin(i / 10) * 450));
 const graph = Rail.index({revision:'intercity', nodes, nodeIds:nodes.map((_, i) => i + 1),
  ways:{1:['Main line','ML','rail',[],false]}, axes:{}, stations:[],
  edges:nodes.slice(1).map((_, i) => [i + 1,1,i,i + 1,0,null])});
 const observed = nodes.filter((_, i) => i <= 95 && i % 5 === 0 || i >= 135 && i % 5 === 0);
 const evidence = {...metadata, duration:5000, sourceType:'timeline_import'};
 const result = Rail.reconstruct(graph, source(observed), evidence);
 assert.equal(result.counts.wholeRouteComponents, 1);
 assert.equal(result.parts.length, 1);
 assert.equal(result.counts.unresolvedMetres, 0);
 assert.equal(Rail.reconstruct(graph, source([nodes[0], nodes.at(-1)]), evidence).spans.length, 0);
});

test('national corridor mileage shares partial reverse traversal when segment boundaries differ',()=>{
 const nodes=[point(0),point(50),point(100),point(150),
  point(0,4),point(70,4),point(150,4),point(90,24),point(130,38)];
 const graph=Rail.index({revision:'synthetic national',nodes,nodeIds:nodes.map((_,i)=>i+1),
  ways:{10:[null,'MAIN','rail',[],false],20:[null,'MAIN','rail',[],false],30:[null,'ALT','rail',[],false]},
  stations:[],axes:{},edges:[[-1,10,0,1,0,null],[-2,10,1,2,0,null],[-3,10,2,3,0,null],
   [-4,20,4,5,0,null],[-5,20,5,6,0,null],[-6,30,5,7,0,null],[-7,30,7,8,0,null]]});
 const spans=(id,from,to)=>Rail.nationalCorridorSpans(graph,[graph.edges.get(id),from,to]);
 const credit=(history,spans)=>Led.accumulate(history,{rail:{spans}});
 const outward=credit(null,[-1,-2,-3].flatMap(id=>spans(id,0,1)));
 const reverse=credit(outward.next,spans(-5,.35,0));
 assert.equal(reverse.novel.length,0);
 assert(reverse.repeat.length>0);
 const partitioned=credit(outward.next,[...spans(-5,.35,.2),...spans(-5,.2,0)]);
 assert.deepEqual(partitioned.next.roads,reverse.next.roads);
 assert(credit(reverse.next,spans(-6,0,1)).novel.length>0);
});

test('adjacent same-line tracks reach one stable ledger key while independent routes stay separate',()=>{
 const data=Rail.index({
  revision:'synthetic',stations:[],axes:{},
  nodes:[0,8,16,21,24].flatMap(y=>[0,50,100,150].map(x=>point(x,y))),
  nodeIds:Array.from({length:20},(_,i)=>i+100),
  ways:{1:['Running line','SH3','rail',[],false],2:['Running line','SH3','rail',[],false],
   3:['Running line','SH 3','rail',[],false],4:['Branch','BR','rail',[],false],
   5:['Running line tunnel','SH3','rail',[],false]},
  edges:[1,2,3,4,5].flatMap((way,n)=>[0,1,2].map(i=>[
   -1-n*3-i,way,n*4+i,n*4+i+1,Number(way===5),null]))
 });
 const middle=way=>[...data.edges.values()].find(edge=>edge.wayId===way&&edge.u%4===1);
 const original=middle(1),parallel=middle(3),branch=middle(4),tunnel=middle(5);
 const spans=Rail.nationalCorridorSpans(data,[parallel,.8,.2],true);
 assert.equal(spans.length,1);
 assert.equal(spans[0].edge,original);
 assert(Math.abs(spans[0].from-.8)<.0001&&Math.abs(spans[0].to-.2)<.0001);
 assert(spans[0].track.every(p=>p[1]===point(0,16)[1]));
 assert.equal(Rail.nationalCorridorSpans(data,[branch,0,1],true)[0].edge,branch);
 assert.equal(Rail.nationalCorridorSpans(data,[tunnel,0,1],true)[0].edge,tunnel);
});

test('same signed running line on a different public structure retains separate coverage',()=>{
 const data=Rail.index({
  revision:'synthetic',stations:[],axes:{},
  nodes:[0,8].flatMap(y=>[0,50,100,150].map(x=>point(x,y))),
  nodeIds:Array.from({length:8},(_,i)=>i+100),
  ways:{1:['Main line','ML1','rail',[],false],2:['Main line','ML1','rail',[],false]},
  edges:[1,2].flatMap((way,n)=>[0,1,2].map(i=>[-1-n*3-i,way,n*4+i,n*4+i+1,0,null]))
 });
 data.grades=new Map([[1,[1,'0:0:0','ML1','Main line']],[2,[2,'1:1:0','ML1','Main line']]]);
 const track=[...data.edges.values()].find(edge=>edge.wayId===2&&edge.u===105);
 assert.equal(Rail.nationalCorridorSpans(data,[track,.25,.75],true)[0].edge,track);
});

test('regional running tracks share coverage only with public line and grade agreement',()=>{
 const data=Rail.index({
  revision:'synthetic regional',stations:[],axes:{},
  nodes:[0,10,12,16].flatMap(y=>[0,50,100,150].map(x=>point(x,y))),
  nodeIds:Array.from({length:16},(_,i)=>i+100),
  ways:{1:['Main line','MAIN','rail',[],false],2:['Main line','MAIN','rail',[],false],
   3:['Branch','SIDE','rail',[],false],4:['Main line','MAIN','rail',[],false]},
  edges:[1,2,3,4].flatMap((way,n)=>[0,1,2].map(i=>[1+n*3+i,way,n*4+i,n*4+i+1,0,null]))
 });
 data.grades=new Map([[1,[1,'0:0:0','MAIN','Main line']],[2,[2,'0:0:0','MAIN','Main line']],
  [3,[3,'0:0:0','SIDE','Branch']],[4,[4,'1:1:0','MAIN','Main line']]]);
 const base=data.edges.get(2),returnTrack=data.edges.get(5);
 const credit=(edge,reconcile)=>Rail.nationalCorridorSpans(data,[edge,.8,.2],reconcile);
 assert.equal(credit(returnTrack,false)[0].edge,returnTrack);
 const [merged]=credit(returnTrack,true);
 assert.equal(merged.edge,base);
 assert(merged.track.every(p=>p[1]===returnTrack.a[1]));
 for(const id of [8,11])assert.equal(credit(data.edges.get(id),true)[0].edge,data.edges.get(id));
 data.grades.delete(2);
 assert.equal(credit(returnTrack,true)[0].edge,returnTrack);
});

test('parallel metro services cannot borrow each other’s corridor key',()=>{
 const service=ref=>({profiles:['metro'],services:[{ref}]});
 const local=Rail.index({revision:'synthetic',nodes:[point(0),point(100),point(200),point(0,5),point(100,5),point(200,5)],
  nodeIds:[10,11,12,13,14,15],stations:[],axes:{},
  ways:{1:['Blue Line',null,'subway',[],false,service('Blue')],
   2:['Red Line',null,'subway',[],false,service('Red')]},
  edges:[[-1,1,0,1,0,null],[-2,1,1,2,0,null],[-3,2,3,4,0,[-1,0,1]],[-4,2,4,5,0,[-2,0,1]]]});
 const red=local.edges.get(-3);
 const [span]=Rail.nationalCorridorSpans(local,[red,0,1]);
 assert.equal(span.edge,red);
 assert.equal(span.from,0);
 assert.equal(span.to,1);
});
