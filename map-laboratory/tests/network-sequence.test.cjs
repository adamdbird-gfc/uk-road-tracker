'use strict';

const assert = require('node:assert/strict');
const {test} = require('node:test');
const NetworkSequence = require('../network-sequence.js');
const Coverage = require('../route-led-coverage.js');

const coordinate = (x, y = 0) => [x / 111320, y / 111320];
const edge = (from, to, a, b, ref = {}) => ({
  id: 'road:' + from + ':' + to, from, to, a, b,
  ref: {kind: 'residential', nodes: [from, to], ...ref}
});

function infer(line, network) {
  const spans = [];
  const unresolved = NetworkSequence.infer([line], network, span => spans.push(span));
  return {spans, unresolved};
}

test('a genuine short public connection is used at the correct mapped junction', () => {
  const a = coordinate(0), b = coordinate(18), c = coordinate(18, 4), d = coordinate(36, 4);
  const source = [a, b, c, d];
  const result = infer(source, [
    edge(1, 2, a, b), edge(2, 3, b, c, {kind: 'footway'}), edge(3, 4, c, d)
  ]);
  assert(result.spans.some(({edge}) => edge.id === 'road:2:3'));
  assert(result.spans.some(({edge}) => edge.id === 'road:3:4'));
  assert(result.unresolved.metres < 4);
});

test('a coincident crossing on a different level supplies no connection', () => {
  const a = coordinate(-24), b = coordinate(0), c = coordinate(0, 24);
  const result = infer([a, b, c], [
    edge(1, 2, a, b), edge(3, 4, b, c, {kind: 'footway', bridge: 'yes', layer: '1'})
  ]);
  assert(result.spans.some(({edge}) => edge.id === 'road:1:2'));
  assert(result.spans.some(({edge}) => edge.id === 'road:3:4'));
  assert(result.unresolved.metres >= 6);
});

test('parallel equally supported corridors are unresolved regardless of edge order', () => {
  const line = [coordinate(0), coordinate(24)];
  const network = [edge(1, 2, coordinate(0, 3), coordinate(24, 3)),
    edge(3, 4, coordinate(0, -3), coordinate(24, -3))];
  for (const edges of [network, network.toReversed()]) {
    const result = infer(line, edges);
    assert.equal(result.spans.length, 0);
    assert.equal(result.unresolved.reasons['competing-connected-corridors'], 24);
  }
});

test('private access and pedestrian one-way restrictions apply before credit', () => {
  const a = coordinate(0), b = coordinate(24);
  const privateWay = edge(1, 2, a, b, {kind: 'footway', access: 'private'});
  assert.equal(infer([a, b], [privateWay]).spans.length, 0);
  const oneWay = edge(1, 2, a, b, {kind: 'footway', 'oneway:foot': 'yes'});
  assert(infer([a, b], [oneWay]).spans.length > 0);
  assert.equal(infer([b, a], [oneWay]).spans.length, 0);
});

const route = line => ({
  parts: [line], recorded: [line], refs: [], source: 'saved match', sourceType: 'timeline_import',
  onFoot: true, independentRoadReferences: [
    {id: 10, name: '', kind: 'path', nodes: [1, 2], coords: [coordinate(0), coordinate(80)]}
  ]
});
const options = {networkSequence: true};
const empty = () => Coverage.createLedger();

test('fallback projections union the same fractional coverage in either order or direction', () => {
  const a = coordinate(0, 2), b = coordinate(24, 2), c = coordinate(48, 2), d = coordinate(72, 2);
  const first = route([a, b, c]), second = route([d, b]);
  const ordinary = Coverage.accumulate(empty(), first);
  assert(ordinary.novel.every(item => item.id.startsWith('saved:')));
  const replay = journeys => journeys.reduce((history, record) =>
    Coverage.accumulate(history, record, options).next, empty()).roads;
  const fractions = ledger => [...ledger].map(([id, ranges]) => [
    id, ranges.map(range => range.map(t => t.toFixed(7)))
  ]);
  const full = replay([route([a, d])]);
  assert.equal(full.size, 1);
  assert.deepEqual(fractions(replay([first, second])), fractions(full));
  assert.deepEqual(fractions(replay([second, first])), fractions(full));
  assert.deepEqual(fractions(replay([route([d, c, b, a])])), fractions(full));
});

test('ambiguous evidence is withheld while correction and missing-reference behaviour still follow r504', () => {
  const source = route([coordinate(0, 30), coordinate(48, 30)]);
  const baseline = Coverage.accumulate(empty(), source);
  const candidate = Coverage.accumulate(empty(), source, options);
  assert(baseline.novel.length > 0);
  assert.equal(candidate.novel.length, 0);
  assert(Math.abs(candidate.reconciliation.fallbackValidation.reasons['no-eligible-reference'] - 48) < 1e-6);
  for (const flags of [{corrected: true}, {networkUnavailable: true}, {railTransitions: [{}]}]) {
    const preserved = {...source, ...flags};
    const {next: candidateLedger, ...actual} = Coverage.accumulate(empty(), preserved, options);
    const {next: baselineLedger, ...expected} = Coverage.accumulate(empty(), preserved);
    assert.deepEqual(actual, expected);
    assert.deepEqual(candidateLedger.sources, baselineLedger.sources);
    assert.deepEqual(candidateLedger.roads, baselineLedger.roads);
  }
});
