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
