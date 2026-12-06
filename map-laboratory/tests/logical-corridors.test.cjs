'use strict';

const assert=require('node:assert/strict');
const {test}=require('node:test');
const {build}=require('../tools/build-logical-corridors.cjs');
const {create,union}=require('../logical-corridors.js');

const xy=(x,y=0)=>[x/111320,y/111320];
const way=(id,kind,nodes,coords,tags={})=>({id,kind,nodes,coords,...tags});
const digest='0'.repeat(64);
const street=way(10,'residential',[1,2,3],[xy(0),xy(40),xy(80)],{name:'High Street'});
const sidewalk=way(11,'footway',[4,5,6,7],[xy(0,4),xy(40,4),xy(60,4),xy(80,30)],{footway:'sidewalk'});
const restricted=way(12,'footway',[8,9],[xy(0,-4),xy(70,-4)],{footway:'sidewalk',access:'private'});
const bridge=way(13,'footway',[10,11],[xy(0,5),xy(80,5)],{footway:'sidewalk',bridge:'yes',layer:'1'});
const park=way(14,'cycleway',[12,13],[xy(0,6),xy(80,6)],{name:'Park Cycle Route'});
const other=way(15,'residential',[14,15],[xy(0,-10),xy(80,-10)],{name:'Other Street'});
const feature=(id,a,b,tags={})=>({id,a,b,...tags});
const display=(...novel)=>({novel,repeat:[],held:[]});
const model=()=>build([street,sidewalk,restricted,bridge,park,other],digest);
const foot={onFoot:true};
const apply=(ledger,segments,mode='walking')=>ledger.apply(segments,foot,mode);
const close=(value,expected)=>assert(Math.abs(value-expected)<1e-6,`${value} versus ${expected}`);

test('physical topology gives stable corridor and axis identities through reference-way splits',()=>{
  const data=model();
  assert.deepEqual(data.corridors.map(([,label])=>label),['High Street']);
  assert(data.aliases.some(row=>row[0]==='4:5'));
  assert(data.aliases.some(row=>row[0]==='5:6'));
  for(const key of ['6:7','8:9','10:11','12:13','14:15'])assert(!data.aliases.some(row=>row[0]===key),key);
  const parts=[way(91,'residential',[1,2],street.coords.slice(0,2),{name:'High Street'}),
    way(43,'residential',[2,3],street.coords.slice(1),{name:'High Street'})];
  assert.deepEqual(build([...parts,sidewalk,restricted,bridge,park,other].reverse(),digest),data);
});

test('fractions survive trip reversal, chronology and segmentation with explicit per-mode totals',()=>{
  const a=create(model()),b=create(model());
  const centre=display(feature('road:1:2:0:1',xy(0),xy(40)));
  const pavement=display(feature('footway:4:5:0:1',xy(0,4),xy(40,4)));
  const reverse=display(feature('footway:4:5:.5:1',xy(40,4),xy(20,4)),
    feature('footway:4:5:0:.5',xy(20,4),xy(0,4)));
  close(apply(a,centre).corridor.uniqueNew,40);
  const reused=apply(a,pavement,'running');
  close(reused.corridor.uniqueNew,0);
  close(reused.corridor.modeNew,40);
  assert(reused.repeat.every(row=>row.corridorLabel==='High Street'));
  apply(b,reverse,'running');apply(b,centre);
  const ranges=s=>s.rows.map(([id,key,intervals,modes])=>[id,key,intervals,modes]);
  assert.deepEqual(ranges(a.snapshot()),ranges(b.snapshot()));
  close(a.snapshot().unique,40);
  assert.deepEqual(a.snapshot().modeMetres,{walking:40,running:40});
});

test('provisional is replaced only by positive reference evidence and exactly once',()=>{
  const ledger=create(model());
  const a=xy(2,4),b=xy(8,4);
  const outside=display(feature('saved:outside',a,b,{coverageState:'provisional',coverageReason:'outside-index'}),
    feature('saved:ambiguous',a,b,{coverageState:'ambiguous'}));
  assert.deepEqual(apply(ledger,outside).novel,outside.novel);
  close(ledger.snapshot().unique,0);
  const known=display(feature('saved:partial',a,b,{coverageState:'provisional',coverageReason:'no-directional-full-fraction'}));
  close(apply(ledger,known).corridor.mappedMetres,6);
  const settled=apply(ledger,display(feature('footway:4:5:.05:.2',a,b)));
  assert.equal(settled.novel.length,0);
  close(settled.corridor.uniqueNew,0);
  close(ledger.snapshot().unique,6);
});

test('a perpendicular saved segment cannot yield non-finite intersections',()=>{
  const ledger=create(model());
  const spur=display(feature('saved:spur',xy(15,3),xy(15,5),{coverageState:'provisional'}));
  assert.deepEqual(apply(ledger,spur).novel,spur.novel);
  close(ledger.snapshot().unique,0);
});

test('a named sidewalk follows a bend between connected road sections at a fork',()=>{
  const tags={name:'Market Street'};
  const before=way(21,'tertiary',[21,22],[xy(0),xy(30)],tags);
  const bend=way(22,'tertiary',[22,23],[xy(30),xy(42,6)],tags);
  const after=way(23,'tertiary',[23,24],[xy(42,6),xy(72,6)],tags);
  const fork=way(24,'tertiary',[23,25],[xy(42,6),xy(62,35)],tags);
  const pavement=way(25,'footway',[26,27],[xy(0,-3),xy(72,-3)],{...tags,footway:'sidewalk'});
  const crossing=way(26,'footway',[27,24],[xy(72,-3),xy(72,6)],{footway:'crossing'});
  const reference=[before,bend,after,fork,pavement,crossing];
  const catalogue=build(reference,digest);
  assert(catalogue.aliases.some(row=>row[0]==='26:27'&&row[5]==='22:23'));
  assert(!catalogue.aliases.some(row=>row[5]==='23:25'||row[0]==='24:27'));
  const disconnected={...after,nodes:[28,24]};
  assert(!build([before,bend,disconnected,fork,pavement,crossing],digest)
    .aliases.some(row=>row[5]==='22:23'));

  const ledger=create(catalogue);
  apply(ledger,display(...[before,bend,after].map(road=>
    feature('road:'+road.nodes.join(':')+':0:1',...road.coords))));
  const result=apply(ledger,display(feature('footway:26:27:0:1',...pavement.coords)));
  close(result.corridor.uniqueNew,0);
  assert(result.repeat.some(row=>row.id.includes('@22:23:')));
  assert.equal(result.novel.length,0);
});

test('edits, rail and independent short connections retain their physical geometry',()=>{
  const engine=create(model()),source=display(feature('footway:4:5:0:1',xy(0,4),xy(40,4)));
  for(const route of [{...foot,ownerRedraw:true},{...foot,corrected:true},{...foot,rail:{}},{onFoot:false}])
    assert.equal(engine.apply(source,route,'walking'),source);
  const independent=display(feature('footway:6:7:0:1',xy(60,4),xy(80,30)));
  assert.deepEqual(apply(engine,independent).novel,independent.novel);
});

test('the paired alignment abstraction unions precision fractions while preserving a disjoint gap',()=>{
  assert.deepEqual(union([[.05,.35],[.55,.88],[.80,.55],[.30,.10]])
    .map(span=>span.map(t=>t.toFixed(2))),[['0.05','0.35'],['0.55','0.88']]);
  assert.deepEqual(union([[.1,.25]]).map(span=>span.map(t=>t.toFixed(2))),[['0.10','0.25']]);
});

test('named sidewalks on the same bridge share deck credit while parallel crossings retain their identity',()=>{
  const deck={name:'Main Bridge',bridge:'yes',layer:'1'};
  const roadDeck=way(81,'primary',[101,102],[xy(0),xy(180)],deck);
  const west=way(82,'footway',[103,104],[xy(0,7),xy(180,7)],{...deck,footway:'sidewalk'});
  const east=way(83,'footway',[105,106],[xy(0,-7),xy(180,-7)],{...deck,footway:'sidewalk'});
  const separate=way(84,'footway',[107,108],[xy(0,12),xy(180,12)],
    {...deck,name:'Independent Bridge',footway:'sidewalk'});
  const differentGrade=way(85,'footway',[109,110],[xy(0,8),xy(180,8)],{...deck,layer:'2',footway:'sidewalk'});
  const catalogue=build([roadDeck,west,east,separate,differentGrade],digest);
  assert.deepEqual(catalogue.aliases.map(row=>row[0]),['103:104','105:106']);
  const ledger=create(catalogue);
  close(apply(ledger,display(feature('footway:103:104:0:1',...west.coords))).corridor.uniqueNew,180);
  close(apply(ledger,display(feature('footway:105:106:0:1',...east.coords))).corridor.uniqueNew,0);
});

test('classified and named road geometry share only the supported fractional extent',()=>{
  const a=xy(0),b=xy(80);
  const roadKey='road:os:GB:A1:0:1';
  const ledger=create({...model(),classifiedAxes:[[roadKey,'GB:A1',a,b]],
    classifiedAliases:[['1:2',xy(0),xy(40),0,1,roadKey,0,.5]]});
  const street=ledger.axes.get('1:2');
  const walking=[...ledger.roadClaims({axis:street,from:0,to:1,sourceMetres:40})];
  close(ledger.settle(walking,[],'walking').corridor.uniqueNew,40);
  const driving={axis:{id:'road:A-road:GB:A1',key:roadKey,a,b,metres:80,roadClass:'A-road'},
    from:.25,to:.75,sourceMetres:40};
  const result=ledger.settle([driving],[],'driving');
  close(result.corridor.uniqueNew,20);
  close(result.roadIntervals['A-road'].repeatedMetres,20);
});

test('opposing carriageways share a bridge when both mapped landings connect',()=>{
 const tags={name:'Main Bridge',oneway:'yes',bridge:'yes',layer:'1'};
 const east=way(91,'primary',[201,202],[xy(0),xy(180)],tags);
 const west=way(92,'primary',[204,203],[xy(180,9),xy(0,9)],tags);
 const crossing=way(93,'footway',[202,204],[xy(180),xy(180,9)],
   {footway:'crossing',bridge:'yes',layer:'1'});
 const approach=way(94,'primary',[201,203],[xy(0),xy(0,9)],{name:'Approach'});
 const catalogue=build([east,west,crossing,approach],digest);
 assert.equal(catalogue.roadAliases.length,1);
 assert.equal(catalogue.roadAliases[0][7],1);
 assert.deepEqual(build([east,west,crossing],digest).roadAliases,[]);
});
