'use strict';

const assert = require('node:assert/strict');
const {test} = require('node:test');
const Confidence = require('../reference-confidence.js');
const Coverage = require('../route-led-coverage.js');
const Network = require('../independent-road-network.js');

const xy = (x, y = 0) => [x / 111320, y / 111320];
const way = (id, kind, nodes, coords, tags = {}) => ({id, kind, nodes, coords, ...tags});
const pack = (refs, status = 'loaded', extra = {}) => ({
  refs, footprint: () => [status], profile: 'confidence-v1', ...extra
});
const trace = (parts, refs = []) => ({
  parts: [parts], recorded: [parts], refs: [], independentRoadReferences: refs,
  source: 'saved match', sourceType: 'timeline_import', onFoot: true
});
const options = (route, sets, competing = false) => ({confidence: Confidence.create(route, sets, competing)});
const empty = () => Coverage.createLedger();
const keys = coverage => coverage.novel.concat(coverage.repeat).map(edge => edge.id).sort();

test('an edge tile is a positive availability observation and a missing seam is reported separately', async () => {
  const shared = way(1, 'footway', [1,2], [[.0199, 0],[.0201, 0]]);
  const index = {schema:1,cellsPerDegree:50,tiles:['0_0']};
  const network = Network.create(async url => {
    if (url.endsWith('r9-index.json')) return Response.json(index);
    if (url.endsWith('0_0.json.gz')) return Response.json([shared]);
    return new Response(null,{status:404});
  });
  const result = await network.neighbourhood(trace(shared.coords));
  assert.equal(result.tiles.get('0_0'), 'loaded');
  assert.equal(result.tiles.get('1_0'), 'outside-index');
  assert.deepEqual(new Set(result.footprint(...shared.coords,24)),new Set(['outside-index','loaded']));
});

test('missing references preserve the same solid geometry as provisional display', () => {
  const route = trace([xy(0),xy(55)]);
  const base = Coverage.accumulate(empty(), route);
  const candidate = Coverage.accumulate(empty(), route, options(route,[pack([], 'outside-index')]));
  assert.deepEqual(keys(candidate),keys(base));
  assert(candidate.novel.every(edge => edge.coverageState === 'provisional'));
  assert.equal(candidate.next.roads.size, 0);
  assert.equal(candidate.confidence.verifiedNew, 0);
  assert(Math.abs(candidate.confidence.provisionalDisplay - 55) < 1e-6);
});

const path = way(1,'path',[1,2],[xy(0),xy(80)]);
const extension = way(2,'path',[2,3],[xy(80),xy(95)]);
test('reference refresh replaces provisional credit with repeat-safe partial fractions', () => {
  const a = xy(8,.4), b = xy(32,.4), c = xy(56,.4);
  const full = trace([a,c]);
  const missing = Coverage.accumulate(empty(),full,options(full,[pack([], 'tile-unavailable')]));
  assert.equal(missing.next.roads.size,0);
  const run = (history, line) => {
    const route = trace(line);
    return Coverage.accumulate(history, route, options(route,[pack([path,extension])]));
  };
  // A replay from the same input after reference refresh produces no
  // provisional overlay for the portions now verified.
  const refreshed = run(empty(),[a,c]);
  assert.equal(refreshed.confidence.provisionalDisplay,0);
  assert(Math.abs(refreshed.confidence.verifiedNew-48)<1e-6);
  const both = run(run(empty(),[a,b]).next,[b,c]);
  const reversed = run(run(empty(),[c,b]).next,[b,a]);
  const compare = value => [...value.next.roads].map(([id,ranges])=>[id,ranges.map(r=>r.map(x=>x.toFixed(7)))]);
  assert.deepEqual(compare(both),compare(reversed));
  assert.deepEqual(compare(both),compare(refreshed));
  assert.equal(run(refreshed.next,[c,a]).confidence.verifiedNew,0);
});

test('a plausible parallel span or missing reference adjacency holds the saved geometry', () => {
  const route = trace([xy(8,.3),xy(40,.3)]);
  const parallel = way(3,'footway',[4,5,6],[xy(0,.6),xy(80,.6),xy(95,.6)]);
  for (const refs of [[path], [path,extension,parallel]]) {
    const result = Coverage.accumulate(empty(),route,options(route,[pack(refs)]));
    assert.equal(result.confidence.verifiedNew,0);
    assert(result.novel.every(part=>part.coverageState==='provisional'));
  }
});

test('sparse already-keyed cycleway is ambiguous only with a connected same-level road competitor', () => {
  const a=xy(0), b=xy(18), c=xy(36), upper=xy(19,10);
  const cycle=way(7,'cycleway',[1,2,3],[a,b,c]);
  const road=way(8,'residential',[1,4,3],[a,upper,c]);
  const selected=trace([a,b,c],[cycle,road]);
  selected.recorded=[[a,c]];
  const base=Coverage.accumulate(empty(),selected);
  assert(base.novel.every(part=>part.id.startsWith('footway:')));
  const better=Coverage.accumulate(empty(),selected,options(selected,[pack([cycle,road])],true));
  assert(better.novel.every(part=>part.coverageState==='ambiguous'));
  assert.equal(better.next.roads.size,0);
  for(const rival of [{...road,nodes:[11,4,13]},{...road,bridge:'yes'}]){
    const unchanged=Coverage.accumulate(empty(),selected,options(selected,[pack([cycle,rival])],true));
    assert.deepEqual(keys(unchanged),keys(base));
  }
});

test('mapped station parking can be excluded while a public approach and remote service travel remain represented', () => {
  const parking=way(11,'service',[1,2],[xy(0),xy(40)],{service:'parking_aisle'});
  const continuation=way(12,'footway',[2,3,4],[xy(40),xy(70),xy(80)]);
  const route=trace([xy(1),xy(40),xy(70)],[continuation]);
  const base=Coverage.accumulate(empty(),route);
  const remote=Coverage.accumulate(empty(),route,options(route,[pack([parking,continuation])],true));
  assert.deepEqual(keys(remote),keys(base));
  const adjacent=Coverage.accumulate(empty(),route,options(route,[pack([parking,continuation],'loaded',{stations:[xy(35)]})],true));
  assert(adjacent.held.some(item=>item.reason==='station-parking-aisle'));
  assert(adjacent.novel.some(part=>part.id.startsWith('footway:')));
  assert.deepEqual(route.parts,[[xy(1),xy(40),xy(70)]]);
  const publicWalk={...parking,foot:'designated'};
  const through=Coverage.accumulate(empty(),route,options(route,[pack([publicWalk,continuation],'loaded',{stations:[xy(35)]})],true));
  assert.equal(through.confidence.excluded,0);
  const interior = trace([xy(-24),xy(0),xy(40),xy(70)],[continuation]);
  const retained = Coverage.accumulate(empty(),interior,
    options(interior,[pack([parking,continuation],'loaded',{stations:[xy(35)]})],true));
  assert.equal(retained.confidence.excluded,0);
  assert(retained.novel.some(part=>part.coverageState==='provisional'));
  assert.deepEqual(keys(retained),keys(Coverage.accumulate(empty(),interior)));
});
