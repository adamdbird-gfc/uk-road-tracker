'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const Logical = require('../logical-corridors.js');
const Confidence = require('../reference-confidence.js');
const Exploration = require('../exploration-first.js');

const p = (x,y=0) => [x/111320,y/111320];
const street = {id:1,kind:'residential',name:'High Street',nodes:[1,2,3],coords:[p(0),p(60),p(80)]};
const near = {id:2,kind:'footway',footway:'sidewalk',nodes:[4,5,6],coords:[p(0,2),p(60,2),p(80,2)]};
const far = {id:3,kind:'footway',footway:'sidewalk',nodes:[7,8,9],coords:[p(0,3),p(60,3),p(80,3)]};
const model = {
  schema:1,version:'logical-corridors-v1',referenceDigest:'1'.repeat(64),
  corridors:[['gr1','High Street',[['1:2',p(0),p(60)],['2:3',p(60),p(80)]]]],
  aliases:[['4:5',p(0,2),p(60,2),0,1,'1:2',0,1,'sidewalk'],
    ['7:8',p(0,3),p(60,3),0,1,'1:2',.05,1,'sidewalk']]
};
function route(line, recorded=line) {
  return {parts:[line],recorded:[recorded],source:'saved match',sourceType:'timeline_import',onFoot:true};
}
function plan(ledger,trace,refs,mode='walking',footprint='loaded') {
  const confidence = Confidence.create(trace,[{refs,footprint:()=>[footprint],profile:'confidence-v1'}],true);
  return Exploration.create(ledger).attribute(trace,confidence,mode);
}

test('ordered ambiguous pavement alternatives credit only their common street fraction',()=>{
  const ledger=Logical.create(model);
  const trace=route([p(10,2.5),p(22,2.5),p(40,2.5)]);
  const attributed=plan(ledger,trace,[street,near,far]);
  assert(attributed.metrics.commonMetres>23 && attributed.metrics.commonMetres<30);
  assert(attributed.evidence.some(span=>span.coverageReason==='divergent-corridor-extent'));
  const first=attributed.accept();
  assert(first.novel.some(span=>span.corridorId==='gr1'));
  const repeat=plan(ledger,route([p(40,2.5),p(22,2.5),p(10,2.5)]),[street,near,far],'running').accept();
  assert.equal(repeat.corridor.uniqueNew,0);
  assert(Math.abs(repeat.corridor.modeNew-first.corridor.uniqueNew)<1e-5);
});

test('a plausible grade separated or independent parallel movement can veto a corridor',()=>{
  const trace=route([p(10,2.65),p(25,2.65)]);
  const bridge={...far,id:30,bridge:'yes',layer:'1'};
  assert.equal(plan(Logical.create(model),trace,[street,near,bridge]),null);
  const parallel={...far,id:31,kind:'residential',name:'Other Street'};
  assert.equal(plan(Logical.create(model),trace,[street,near,parallel]),null);
  assert.equal(plan(Logical.create(model),trace,[street,near,far],'walking','outside-index'),null);
});

test('tagless path can attest to a street via two public attachment nodes',()=>{
  const local={...near,nodes:[1,5,2],coords:[p(0),p(12,3),p(60)],footway:undefined};
  const trace=route([p(14,2.875),p(24,2.25)]);
  const plain={...model,aliases:[]};
  const result=plan(Logical.create(plain),trace,[street,local]);
  assert(result?.claims.some(claim=>claim.axis.id==='gr1'));
  const branch={...local,nodes:[1,5,6]};
  const distinct=plan(Logical.create(plain),trace,[street,branch]);
  assert(!distinct?.claims.some(claim=>claim.axis.id==='gr1'));
});

test('a clearly extrapolated terminal fraction is retained as provisional without clipping the journey evidence',()=>{
  const trace=route([p(0),p(10),p(30),p(60)],[p(8),p(38)]);
  const before=JSON.stringify(trace);
  const result=plan(Logical.create(model),trace,[street]);
  assert.equal(result.terminals.length,1);
  assert(Math.abs(result.metrics.unsupportedTerminalMetres-8)<.07);
  assert(result.evidence.some(span=>span.coverageReason==='outside-observed-terminal-extent'));
  assert.equal(JSON.stringify(trace),before);
  const protectedEdit={...trace,ownerRedraw:true};
  assert.equal(plan(Logical.create(model),protectedEdit,[street]),null);
  const supported=plan(Logical.create(model),route([p(0),p(4),p(10)],[p(0),p(10)]),[street]);
  assert.equal(supported.metrics.unsupportedTerminalMetres,0);
});

test('observed terminal eligibility can preserve a split edited walk without reopening interior cuts',()=>{
  const trace={...route([p(0),p(10),p(25)],[p(8),p(45)]),
    parts:[[p(0),p(10),p(25)],[p(32),p(45)]],
    removedEdges:[[p(25),p(32)]],corrected:true};
  const prior=JSON.stringify(trace);
  const policy=Exploration.choose(trace,null,0);
  assert.equal(policy.direct,false);
  assert.deepEqual(policy.route.parts,[[p(8),p(10),p(25)],[p(32),p(45)]]);
  assert.equal(policy.terminalEvidence.length,1);
  assert.deepEqual(policy.terminalEvidence[0].b,p(8));
  assert.equal(policy.terminalEvidence[0].coverageState,'provisional');
  assert.equal(JSON.stringify(trace),prior);
  const authored={...trace,ownerRedraw:true};
  assert.equal(Exploration.choose(authored,null,0).route,authored);
});
