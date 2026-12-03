/* Opt-in laboratory attribution. Each chain is inferred from one route,
 * without access to the archive or the cumulative ledger. */
const NetworkSequence = (() => {
  const metresPerDegree = 111320;
  const spacing = 6;
  const radius = 9;
  const cellSize = 24;
  const choiceLimit = 6;
  const sampleLimit = 2400;
  const edgeLimit = 12000;
  const transitionLimit = 40;
  const uncertainty = 1.2;
  const point = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
  const clamp = t => Math.min(1, Math.max(0, t));
  const eligible = ref => ref.indoor !== 'yes' && ref.indoor !== 'room' &&
    !['private', 'no'].includes(ref.foot) &&
    (!['private', 'no'].includes(ref.access) || ['yes', 'designated', 'permissive'].includes(ref.foot)) &&
    !/^(motorway|trunk)(?:_link)?$/.test(ref.kind) && ref.kind !== 'corridor' && !ref.displayOnly;

  function geometry(origin) {
    const scale = metresPerDegree * Math.cos(origin[1] * Math.PI / 180);
    const xy = p => [(p[0] - origin[0]) * scale, (p[1] - origin[1]) * metresPerDegree];
    const distance = (a, b) => Math.hypot((b[0] - a[0]) * scale, (b[1] - a[1]) * metresPerDegree);
    function project(p, a, b) {
      const u = (b[0] - a[0]) * scale, v = (b[1] - a[1]) * metresPerDegree;
      const x = (p[0] - a[0]) * scale, y = (p[1] - a[1]) * metresPerDegree;
      const t = clamp((x * u + y * v) / (u * u + v * v || 1));
      return {t, offset: Math.hypot(x - u * t, y - v * t)};
    }
    return {xy, distance, project};
  }

  function build(edges, physical) {
    const {xy, distance, project} = physical;
    const cells = new Map(), nodes = new Map();
    const cell = (x, y) => Math.floor(x / cellSize) + ':' + Math.floor(y / cellSize);
    for (const input of edges) {
      if (!eligible(input.ref)) continue;
      const edge = {...input, length: distance(input.a, input.b)};
      // Node IDs encode actual intersections. A geometric crossing by itself
      // confers no adjacency, including at different levels.
      for (const [node, t] of [[edge.from, 0], [edge.to, 1]]) {
        if (!nodes.has(node)) nodes.set(node, []);
        nodes.get(node).push({edge, t});
      }
      const [x, y] = xy(edge.a), [u, v] = xy(edge.b);
      const count = Math.ceil(edge.length / (cellSize / 2));
      const visited = new Set();
      for (let i = 0; i <= count; i++) {
        const key = cell(x + (u - x) * i / count, y + (v - y) * i / count);
        if (visited.has(key)) continue;
        visited.add(key);
        if (!cells.has(key)) cells.set(key, []);
        cells.get(key).push(edge);
      }
    }
    function candidates(p) {
      const [x, y] = xy(p), nearby = new Set();
      // Include the index sampling step in the query halo.
      const halo = radius + cellSize / 2;
      for (let i = Math.floor((x - halo) / cellSize); i <= Math.floor((x + halo) / cellSize); i++)
        for (let j = Math.floor((y - halo) / cellSize); j <= Math.floor((y + halo) / cellSize); j++)
          for (const edge of cells.get(i + ':' + j) || []) nearby.add(edge);
      return [...nearby].map(edge => ({edge, ...project(p, edge.a, edge.b)}))
        .filter(item => item.offset <= radius)
        .sort((a, b) => a.offset - b.offset || a.edge.id.localeCompare(b.edge.id)).slice(0, choiceLimit);
    }
    return {candidates, nodes};
  }

  function samples(line, distance, limit) {
    const output = [line[0]];
    let carry = spacing;
    for (let i = 1; i < line.length; i++) {
      const a = line[i - 1], b = line[i], length = distance(a, b);
      if (length > 500) return null;
      while (carry <= length) {
        output.push(point(a, b, carry / length));
        if (output.length > limit) return null;
        carry += spacing;
      }
      carry -= length;
      // Keep real turns between regular probes. Straight densification does
      // not change the probe sequence or add evidence.
      const c = line[i + 1];
      if (c && length > .05 && distance(b, c) > .05 &&
          length + distance(b, c) - distance(a, c) > .7 &&
          distance(output.at(-1), b) > .05) output.push(b);
      if (output.length > limit) return null;
    }
    if (distance(output.at(-1), line.at(-1)) > .05) output.push(line.at(-1));
    return output;
  }

  function permitted(edge, from, to) {
    const direction = edge.ref['oneway:foot'];
    if (!['yes', '1', '-1'].includes(direction)) return true;
    const original = edge.ref.nodes.indexOf(edge.from) < edge.ref.nodes.indexOf(edge.to);
    return (to > from) === (original === (direction !== '-1'));
  }

  function transition(before, after, a, b, graph, physical) {
    const {distance, project} = physical;
    const length = distance(a, b);
    const maximum = Math.min(transitionLimit, length * 1.8 + 5);
    const midpoint = point(a, b, .5);
    let best = null, rival = null;
    const start = before.edge, end = after.edge;
    function consider(steps) {
      const spans = steps.filter(({from, to}) => Math.abs(to - from) > 1e-7);
      let travelled = 0, middleOffset = Infinity, lastProgress = 0;
      for (const {edge, from, to} of spans) {
        if (!permitted(edge, from, to)) return;
        const p = point(edge.a, edge.b, from), q = point(edge.a, edge.b, to);
        travelled += Math.abs(to - from) * edge.length;
        const u = project(p, a, b), v = project(q, a, b);
        if (Math.max(u.offset, v.offset) > radius || v.t + .38 < Math.max(u.t, lastProgress)) return;
        lastProgress = Math.max(lastProgress, v.t);
        middleOffset = Math.min(middleOffset, project(midpoint, p, q).offset);
      }
      if (travelled > maximum || travelled < length * .42) return;
      if (!spans.length) return;
      const score = middleOffset * .8 + Math.abs(travelled - length) * .8;
      const key = spans.map(p => p.edge.id).join('/');
      const choice = {score, spans, key};
      if (!best || score < best.score) {
        if (best?.key !== key) rival = best;
        best = choice;
      } else if (best.key !== key && (!rival || score < rival.score)) rival = choice;
    }
    const span = (edge, from, to) => ({edge, from, to});
    if (start.id === end.id) consider([span(start, before.t, after.t)]);
    // Resolve short junction seams by actual public edges. Restrict search
    // depth and constrain every intermediate vertex to the evidence tube.
    for (const t of [0, 1]) {
      if (Math.abs(t - before.t) * start.length > maximum) continue;
      const node = t ? start.to : start.from;
      const first = span(start, before.t, t);
      for (const u of [0, 1]) {
        if (Math.abs(u - after.t) * end.length > maximum) continue;
        const target = u ? end.to : end.from;
        const last = span(end, u, after.t);
        if (node === target) consider([first, last]);
        else for (const {edge, t: side} of graph.nodes.get(node) || []) {
          if (edge.id !== start.id && edge.id !== end.id && edge.length <= maximum &&
              (side ? edge.from : edge.to) === target)
            consider([first, span(edge, side, 1 - side), last]);
        }
      }
    }
    return best && (!rival || rival.score - best.score >= uncertainty) ? best : null;
  }

  function inferLine(points, graph, physical, interval, unresolved) {
    // Dynamic programme with an explicit unresolved state at every probe.
    // Retain forward/backward costs so a near tie remains unresolved even
    // when insertion order would produce a deterministic winning path.
    const layers = points.map(p => [null, ...graph.candidates(p)]);
    const matrix = [];
    const emission = state => state ? state.offset * .6 : 0;
    const forward = [layers[0].map(emission)];
    for (let i = 1; i < layers.length; i++) {
      const a = points[i - 1], b = points[i], length = physical.distance(a, b);
      const links = layers[i - 1].map(before => layers[i].map(after => {
        const gap = {score: 4 + length * .5};
        return (before && after && transition(before, after, a, b, graph, physical)) || gap;
      }));
      matrix.push(links);
      forward.push(layers[i].map((state, k) => emission(state) +
        Math.min(...links.map((row, j) => forward[i - 1][j] + (row[k]?.score ?? Infinity)))));
    }
    let backward = layers.at(-1).map(() => 0);
    for (let i = layers.length - 1; i > 0; i--) {
      const alternatives = new Map(), suffix = layers[i].map((state, k) => emission(state) + backward[k]);
      backward = matrix[i - 1].map((row, j) => Math.min(...row.map((move, k) => {
        const next = move.score + suffix[k];
        const score = next + forward[i - 1][j];
        const key = move.key || '';
        if (!alternatives.has(key) || score < alternatives.get(key).score)
          alternatives.set(key, {score, spans: move.spans});
        return next;
      })));
      const [best, rival] = [...alternatives.values()].sort((a, b) => a.score - b.score);
      if (best?.spans && (!rival || rival.score - best.score >= uncertainty)) {
        for (const span of best.spans) interval(span);
      } else {
        unresolved.sections++;
        unresolved.metres += physical.distance(points[i - 1], points[i]);
        const reason = best?.spans ? 'competing-connected-corridors' :
          layers[i - 1].length === 1 || layers[i].length === 1 ? 'no-eligible-reference' : 'no-supported-connected-transition';
        unresolved.reasons[reason] = (unresolved.reasons[reason] || 0) + physical.distance(points[i - 1], points[i]);
      }
    }
  }

  function infer(parts, edges, interval) {
    const lines = parts.filter(line => line?.length >= 2);
    if (!lines.length || !edges.length || edges.length > edgeLimit) return null;
    const physical = geometry(lines[0][0]), sampled = [];
    let budget = sampleLimit;
    for (const line of lines) {
      const probes = samples(line, physical.distance, budget);
      if (!probes || probes.length > budget) return null;
      budget -= probes.length;
      sampled.push(probes);
    }
    const graph = build(edges, physical);
    const unresolved = {sections: 0, metres: 0, reason: 'network-sequence', reasons: {}};
    for (const probes of sampled) inferLine(probes, graph, physical, interval, unresolved);
    return unresolved;
  }

  return {infer};
})();
if (typeof module !== 'undefined') module.exports = NetworkSequence;
