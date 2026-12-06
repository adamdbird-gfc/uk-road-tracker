const assert=require('node:assert/strict');
const {test}=require('node:test');
const {apply,create,clipStationAreas,internalStationTransfer}=require('../rail-transition.js');
const {roadReplay}=require('../bulk-diagnostics.js');

const p=(x,y=0)=>[x/111320,y/111320];
const entrance={id:2,point:p(20)};
const surface={coords:[p(0),p(20)],nodes:[1,2]};
const indoor={coords:[p(20),p(22,8),p(22,17)],nodes:[2,3,4],indoor:'yes'};
const line=[p(0),p(20),p(22,8),p(22,17),p(35,15)];
const route={onFoot:true,source:'saved match',parts:[line],independentRoadReferences:[surface,indoor]};

test('a timed rail transition clips only the display at the connected mapped door',()=>{
 const result=apply(route,{railAfter:true},[entrance]);
 assert.deepEqual(result.surfaceParts,[[p(0),p(20)]]);
 assert.equal(result.railTransitions[0].label,'Likely transfer to rail');
 assert.strictEqual(result.parts,route.parts);
 const arriving={...route,parts:[[...line].reverse()]};
 assert.deepEqual(apply(arriving,{railBefore:true},[entrance]).surfaceParts,[[p(20),p(0)]]);
});

test('surface passers-by, ambiguous doors, corrections and disconnected topology keep their route',()=>{
 assert.strictEqual(apply(route,{},[entrance]),route);
 assert.strictEqual(apply(route,{railAfter:true},[entrance,entrance]),route);
 const corrected={...route,corrected:true};
 assert.strictEqual(apply(corrected,{railAfter:true},[entrance]),corrected);
 const disconnected={...route,independentRoadReferences:[surface,{...indoor,nodes:[99,3,4]}]};
 assert.strictEqual(apply(disconnected,{railAfter:true},[entrance]),disconnected);
 const passing={...route,parts:[[p(0),p(20),p(35),p(50)]]};
 assert.strictEqual(apply(passing,{railAfter:true},[entrance]),passing);
});

test('a mirrored arrival excursion with a repeated Timeline observation can be left unresolved',()=>{
 const out=[p(0),p(10),p(20),p(35),p(45),p(60)];
 const parts=[out.concat(out.slice(0,-1).toReversed(),[p(-15),p(-35)])];
 const individual={...route,parts,recorded:[[p(0),p(60),p(0),p(-35)]],
  sourceType:'timeline_import'};
 const replay=apply(individual,{railBefore:true},[entrance]);
 assert.deepEqual(replay.surfaceParts,[[p(0),p(-15),p(-35)]]);
 assert.equal(replay.railTransitions[0].kind,'arrival-retrace');
 assert.strictEqual(apply(individual,{},[entrance]),individual);
 assert.strictEqual(apply({...individual,recorded:[[p(0),p(60),p(15),p(-35)]]},
  {railBefore:true},[entrance]).surfaceParts,undefined);
});

test('the replay uses adjoining rail mode and time without reading its track',()=>{
 const at=(minute,seconds='00')=>'2026-01-01T12:'+minute+':'+seconds+'Z';
 const archive={journeys:[
  {mode:'walking',started_at:at('00'),ended_at:at('04')},
  {mode:'train',started_at:at('04','30'),ended_at:at('25')},
  {mode:'walking',started_at:at('26'),ended_at:at('30')},
  {mode:'train',started_at:at('43'),ended_at:at('51')},
  {mode:'walking',started_at:at('55'),ended_at:at('59')},
 ],read(){assert.fail('private track used as context');}};
 const view=roadReplay(archive);
 assert.deepEqual(view.journeys.map(j=>[j.archiveOrdinal,j.railBefore,j.railAfter]),
  [[1,false,true],[3,true,false],[5,false,false]]);
});

test('entrance lookup is cached and unavailable data leaves the route as it was',async()=>{
 let calls=0;
 const transition=create(async()=>{calls++;return new Response('',{status:503});});
 assert.strictEqual(await transition(route,{railAfter:true}),route);
 assert.strictEqual(await transition(route,{railBefore:true}),route);
 assert.equal(calls,1);
});

test('an indoor door retrace does not add road coverage to a rail arrival',()=>{
 const loop=[p(20),p(22,8),p(22,17),p(22,8),p(20),p(10),p(0)];
 const arriving={...route,parts:[loop],sourceType:'timeline_import',recorded:[[p(25,8),p(0)]]};
 const context={railBefore:true};
 assert.deepEqual(apply(arriving,context,[entrance]).surfaceParts,[[p(20),p(10),p(0)]]);
 assert.strictEqual(apply(arriving,{},[entrance]),arriving);
 const offDoor={...arriving,parts:[[...loop.slice(0,3),p(30,8),...loop.slice(4)]]};
 assert.equal(apply(offDoor,context,[entrance]).surfaceParts,undefined);
});

test('witnessed station footprints withhold interior coverage and retain outside approaches', () => {
 const ring = [p(20,-10),p(70,-10),p(70,10),p(20,10),p(20,-10)];
 const area = {bounds:[ring[0][0],ring[0][1],ring[2][0],ring[2][1]],rings:[ring]};
 const line = [p(0,0),p(30,0),p(55,0),p(100,0)];
 const route = {parts:[line],recorded:[[line[0],line[1],line.at(-1)]],onFoot:true,
  source:'saved match',sourceType:'timeline_import'};
 const result = clipStationAreas(route,[area]);
 assert.equal(result.surfaceParts.length,2);
 assert.equal(result.parts[0],line);
 assert(Math.abs(result.stationAreaMetres-50)<.01);
 assert.equal(result.surfaceParts[0][0],line[0]);
 assert.equal(result.surfaceParts[1].at(-1),line.at(-1));
 const exterior = {...route,recorded:[[line[0],line.at(-1)]]};
 assert.equal(clipStationAreas(exterior,[area]),exterior);
 const edited = {...route,corrected:true};
 assert.equal(clipStationAreas(edited,[area]),edited);
});

test('a station-confined transfer holds a false outside loop but preserves a mapped public passage',()=>{
 const ring=[p(0,-20),p(150,-20),p(150,20),p(0,20),p(0,-20)];
 const area={bounds:[ring[0][0],ring[0][1],ring[2][0],ring[2][1]],rings:[ring]};
 const recorded=[[p(10),p(125)]],parts=[[p(10),p(10,35),p(125,35),p(125)]];
 const route={recorded,parts,independentRoadReferences:[{coords:parts[0]}]};
 const result=internalStationTransfer(route,[area]);
 assert.deepEqual(result.surfaceParts,[]);
 assert.equal(result.stationAreaReason,'internal-station-transfer');
 assert.equal(result.parts,parts);
 const outdoors={...route,independentRoadReferences:[{coords:recorded[0]}]};
 assert.equal(internalStationTransfer(outdoors,[area]),outdoors);
 const outside={...route,recorded:[[p(10),p(200)]]};
 assert.equal(internalStationTransfer(outside,[area]),outside);
});

test('a public path across a witnessed station footprint retains its surface coverage',()=>{
 const ring=[p(0,-20),p(150,-20),p(150,20),p(0,20),p(0,-20)];
 const area={bounds:[ring[0][0],ring[0][1],ring[2][0],ring[2][1]],rings:[ring]};
 const line=[p(-10),p(45),p(100),p(160)];
 const route={onFoot:true,source:'saved match',sourceType:'timeline_import',
  recorded:[line],parts:[line],independentRoadReferences:[{kind:'path',coords:[line[0],line.at(-1)]}]};
 assert.equal(clipStationAreas(route,[area]),route);
 const closed={...route,independentRoadReferences:[{...route.independentRoadReferences[0],access:'no'}]};
 assert(clipStationAreas(closed,[area]).stationAreaMetres>100);
});

test('a native walk with supported stops at the same station clips only its witnessed footprint',async()=>{
 const ring=[p(20,-10),p(80,-10),p(80,10),p(20,10),p(20,-10)];
 const area={bounds:[ring[0][0],ring[0][1],ring[2][0],ring[2][1]],rings:[ring]};
 const transition=create(async()=>Response.json({schema:1,areas:[area]}));
 const native={parts:[[p(0),p(25),p(65),p(100)]],recorded:[[p(2),p(42,4),p(97)]],
  onFoot:true,sourceType:'android_activity_capture',source:'saved match',
  independentRoadReferences:[{kind:'footway',coords:[p(25),p(65)]}]};
 const stop=role=>({role,kind:'station',classification:'supported',place_id:'rail:XYZ',
  identity:{position_supported:true}});
 const journey={source:{type:native.sourceType},stops:[stop('departure'),stop('arrival')]};
 const result=await transition(native,{},journey);
 assert.equal(result.surfaceParts.length,2);
 assert(Math.abs(result.stationAreaMetres-60)<.001);
 assert.strictEqual(result.parts,native.parts);
 journey.stops[1].place_id='rail:ABC';
 assert.strictEqual(await transition(native,{},journey),native);
});
