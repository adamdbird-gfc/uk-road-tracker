const assert=require('node:assert/strict');
const {test}=require('node:test');
const RoadMileage=require('../road-mileage.js');
const p=(x,y=0)=>[x/111320,y/111320];
const row=coords=>({properties:{road_region:'GB',road_ref:'A1',distance_m:100},
 geometry:{type:'LineString',coordinates:coords}});
const collect=geometry=>({novel:geometry.slice(1).map((b,i)=>({a:geometry[i],b})),repeat:[]});
test('a pinned road axis unions opposing carriageways with reversed and partial overlap',async()=>{
 const request=async()=>Response.json({id:'GB:A1',source:'OS Open Roads',paths:[[p(0),p(50),p(150)]]});
 const apply=RoadMileage.create(request),ledger=new Map();
 const run=async line=>apply(ledger,RoadMileage.evidence({mode:'driving',
  processing_result:{a_road_geojson:{features:[row(line)]}}}),collect(line));
 const first=await run([p(0,5),p(100,5)]);
 assert(Math.abs(first.newMetres-100)<.01);
 const second=await run([p(140,-5),p(60,-5)]);
 assert(Math.abs(second.newMetres-40)<.01);
 assert(Math.abs(second.repeatedMetres-40)<.01);
 const slip=await run([p(100),p(125,30)]);
 assert.equal(slip.newMetres,0);
 assert(slip.unresolvedMetres>30);
});

test('opposite motorway carriageways share nationwide reference sections without connecting anchors',async()=>{
 const request=async()=>Response.json({roads:{M1:{anchors:[p(20),p(120),p(220)]}}});
 const apply=RoadMileage.create(request),ledger=new Map();
 const run=async line=>{
  const feature=row(line);
  feature.properties.road_ref='M1';
  return apply(ledger,RoadMileage.evidence({mode:'driving',
   processing_result:{motorway_geojson:{features:[feature]}}}),collect(line));
 };
 const first=await run([p(0,8),p(165,8)]);
 assert.deepEqual([first.motorway.newSections,first.motorway.repeatedSections],[2,0]);
 const reverse=await run([p(170,-8),p(0,-8)]);
 assert.deepEqual([reverse.motorway.newSections,reverse.motorway.repeatedSections],[0,2]);
 const extension=await run([p(130,-8),p(250,-8)]);
 assert.equal(extension.motorway.newSections,1);
});

test('the shared ledger settles exact motorway fractions and holds uncertain source evidence', async()=>{
 const Logical=require('../logical-corridors.js');
 const {gzipSync}=require('node:zlib');
 const ways=[
  [100,true,['0','no','no'],[[1,...p(0)],[2,...p(60)],[3,...p(150)]]],
  [200,true,['0','no','no'],[[4,...p(150,12)],[5,...p(85,12)]]],
  [205,true,['0','no','no'],[[5,...p(85,12)],[6,...p(0,12)]]],
  [400,true,['1','yes','no'],[[7,...p(150,20)],[8,...p(0,20)]]],
 ];
 const request=async()=>new Response(gzipSync(JSON.stringify({version:1,source:'OpenStreetMap contributors',
  roads:{'GB:M1':ways}})));
 const mileage=RoadMileage.create(request),ledger=Logical.create({schema:1,version:'logical-corridors-v1',
  referenceDigest:'a'.repeat(64),corridors:[],aliases:[]});
 const settle=async (line,ref='M1')=>{
  const feature=row(line);
  feature.properties.road_ref=ref;
  const roadMileageEvidence=RoadMileage.evidence({mode:'driving',
   processing_result:{motorway_geojson:{features:[feature]}}});
  const resolve=await mileage.prepare({source:'saved match',roadMileageEvidence},'driving');
  const {claims,evidence}=resolve(collect(line).novel,ledger.axes);
  return {...ledger.settle(claims,[],'driving'),evidence};
 };
 const first=await settle([p(10),p(100)]);
 assert(Math.abs(first.corridor.uniqueNew-90)<.01);
 const returned=await settle([p(140,12),p(55,12)]);
 assert(Math.abs(returned.corridor.uniqueNew-40)<.01);
 assert(Math.abs(returned.repeat.reduce((sum,p)=>sum+(p.b[0]-p.a[0])*111320,0)-45)<.01);
 const independent=await settle([p(100,20),p(20,20)]);
 assert(Math.abs(independent.corridor.uniqueNew-80)<.01);
 const unresolved=await settle([p(0,50),p(100,50)],'M2');
 assert.equal(unresolved.corridor.uniqueNew,0);
 assert.equal(unresolved.evidence.length,1);
 assert.equal(unresolved.evidence[0].coverageReason,'corridor-identity-unverified');
});
