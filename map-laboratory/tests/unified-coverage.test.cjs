'use strict';

const {test}=require('node:test');
const assert=require('node:assert/strict');
const Logical=require('../logical-corridors.js');
const Unified=require('../unified-coverage.js');

const p=(x,y=0)=>[x/111320,y/111320];
const centre={id:'road:1:2',a:p(0),b:p(100),ref:{kind:'residential',name:'Public Street'}};
const pavement={id:'footway:3:4',a:p(0,4),b:p(100,4),ref:{kind:'footway',footway:'sidewalk'}};
const nearBridge={id:'footway:5:6',a:p(0,4),b:p(100,4),ref:{kind:'footway',bridge:'yes',layer:'1'}};
const catalogue={
 schema:1,version:'logical-corridors-v1',referenceDigest:'5'.repeat(64),
 corridors:[['street:1:2','Public Street',[['1:2',centre.a,centre.b]]]],
 aliases:[['3:4',pavement.a,pavement.b,0,1,'1:2',0,1,'sidewalk']]
};
const span=(edge,from,to)=>({edge,from,to});
const route=(kind,spans,props={})=>({kind,spans,onFoot:true,...props});
const short=(n,expected)=>assert(Math.abs(n-expected)<1e-5,`${n} ≠ ${expected}`);

function setup(data=catalogue) {
 const ledger=Logical.create(data);
 const direct={attribute(r) {
  if(r.kind!=='direct')return null;
  return {claims:r.spans.map(({edge,from,to})=>({axis:ledger.axes.get('1:2'),from,to,
   sourceMetres:Math.abs(to-from)*100})),evidence:[],metrics:{}};
 }};
 const physical={contributions(r) {
  return {spans:r.spans,novel:r.source||[],repeat:[],held:[],links:[]};
 }};
 const engine=Unified.create(ledger,direct,physical);
 const apply=(r,mode='walking')=>engine.apply(r,{},mode,{
  choose:(route,plan)=>({route,direct:!!plan,terminalEvidence:[]}),
  referenceVersion:'logical-corridors-v1',provenance:{id:'synthetic',revision:1}
 });
 return {ledger,apply};
}

test('direct, fallback pavement and explicit redraw settle through one coordinate system',()=>{
 const {apply}=setup();
 const trips=[
  [route('direct',[span(centre,.10,.65)]),'walking',55],
  [route('fallback',[span(pavement,.70,.30)]),'running',5],
  [route('redraw',[span(centre,.30,.85)],{ownerRedraw:true}),'walking',15],
  [route('direct',[span(centre,.8,.1)]),'walking',0]
 ];
 for(const [input,mode,expected] of trips)short(apply(input,mode).corridor.uniqueNew,expected);
 const reverse=setup();
 const replay=setup();
 for(const [input,mode] of trips.toReversed())reverse.apply(input,mode);
 for(const [input,mode] of trips)replay.apply(input,mode);
 assert.deepEqual(reverse.ledger.snapshot().rows,replay.ledger.snapshot().rows);
 short(replay.ledger.snapshot().unique,75);
 short(replay.ledger.snapshot().modeMetres.walking,75);
 short(replay.ledger.snapshot().modeMetres.running,40);
});

test('disjoint and split intervals are deterministic and same-level evidence is required',()=>{
 const {apply,ledger}=setup();
 apply(route('fallback',[span(pavement,.10,.28),span(pavement,.28,.40),span(pavement,.6,.7)]));
 short(ledger.snapshot().unique,40);
 short(apply(route('direct',[span(centre,.68,.18)])).corridor.uniqueNew,20);
 short(apply(route('fallback',[span(nearBridge,.18,.38)])).corridor.uniqueNew,20);
 short(ledger.snapshot().unique,80);
});

test('unkeyed evidence cannot award new credit, and an edit replay removes superseded spans',()=>{
 const {apply,ledger}=setup();
 const source={id:'synthetic-evidence',a:p(12),b:p(22)};
 const unresolved=apply(route('fallback',[],{source:[source]}));
 short(unresolved.corridor.uniqueNew,0);
 assert.equal(unresolved.evidence[0].coverageState,'provisional');
 apply(route('direct',[span(centre,.12,.22)]));
 short(ledger.snapshot().unique,10);
 ledger.clear();
 // Invalidating the prefix replaces the old contribution instead of
 // matching against a second physical ledger or retaining old mileage.
 apply(route('redraw',[span(centre,.18,.21)],{ownerRedraw:true,corrected:true}));
 short(ledger.snapshot().unique,3);
 const version=setup({...catalogue,referenceDigest:'4'.repeat(64)});
 short(version.ledger.snapshot().unique,0);
 assert.notEqual(version.ledger.snapshot().referenceDigest,ledger.snapshot().referenceDigest);
});

test('uncredited terminal extents are only shown on inspection',()=>{
 const endpoint={coverageState:'provisional',coverageReason:'outside-observed-terminal-extent',a:p(1),b:p(2)};
 const alternate={...endpoint,coverageState:'ambiguous',coverageReason:'competing-corridor'};
 assert.equal(Unified.evidenceVisibility(endpoint,false,true),false);
 assert.equal(Unified.evidenceVisibility(endpoint,true,false),true);
 assert.equal(Unified.evidenceVisibility(alternate,false,true),true);
 assert.equal(Unified.evidenceVisibility(alternate,false,false),false);
 const rendered=setup().apply(route('fallback',[],{source:[endpoint,alternate]}));
 assert.equal(rendered.novel.length,0);
 assert.equal(rendered.evidence.length,2);
 short(rendered.corridor.uniqueNew,0);
});

test('an edited trace holds conflicting ground-level frontage without flattening an elevated path',()=>{
 const alternate={...pavement,id:'footway:7:8',a:p(0,16),b:p(100,16),ref:{kind:'footway'}};
 const overpass={...nearBridge,a:p(0,17),b:p(100,17)};
 const input=route('fallback',[span(centre,0,1),span(alternate,.2,.3),span(overpass,.2,.3)],{
  editedRecorded:true,recorded:[Array.from({length:21},(_,index)=>p(index*5))]
 });
 const result=setup().apply(input);
 assert(result.evidence.some(span=>span.coverageReason==='conflicts-with-owner-trace'));
 assert(result.novel.some(span=>span.id.startsWith('public:footway:5:6')));
 assert(!result.novel.some(span=>span.id.startsWith('public:footway:7:8')));
 assert.equal(setup().apply({...input,editedRecorded:false}).evidence.length,0);
 assert.equal(setup().apply({...input,spans:[span(alternate,.2,.3)]}).evidence.length,0);
});


test('unverified driving stays visible without restoring excluded terminal geometry',()=>{
 assert.equal(Unified.evidenceVisibility({coverageReason:'corridor-identity-unverified'},false,false),true);
 assert.equal(Unified.evidenceVisibility({coverageReason:'outside-observed-terminal-extent'},false,true),false);
});

test('parallel railway uncertainty withholds only the shared verified extent',()=>{
 const {apply,ledger}=setup();
 const outbound={id:'rail:out',a:p(0),b:p(100)};
 const returning={id:'rail:return',a:p(0,10),b:p(100,10)};
 apply(route('fallback',[span(outbound,.2,.7)],{onFoot:false,rail:{}}),'train');
 const result=apply(route('fallback',[span(returning,1,0)],{onFoot:false,rail:{
  parallelAlternatives:()=>[{edge:outbound,from:0,to:1,start:0,end:1}]
 }}),'train');
 short(result.corridor.uniqueNew,50);
 short(ledger.snapshot().unique,100);
 assert.equal(result.evidence.length,1);
 assert.equal(result.evidence[0].coverageReason,'unresolved-parallel-rail-corridor');
 short(result.evidence[0].a[0]*111320,20);
 short(result.evidence[0].b[0]*111320,70);
});
