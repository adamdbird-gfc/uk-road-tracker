/* Evidence and confidence for the isolated Lab. A published tile is an
 * extract footprint, not proof that all public routes exist in OSM. */
const ReferenceConfidence = (() => {
  const unit = 111320;
  const bucketSize = .00035;
  const road = /^(trunk|primary|secondary|tertiary|unclassified|residential|living_street|road)(?:_link)?$/;
  const denied = new Set(['no', 'private']);
  const granted = new Set(['yes', 'permissive', 'designated', 'official']);
  const distance = (a, b) => Math.hypot((b[0] - a[0]) * unit *
    Math.cos((a[1] + b[1]) * Math.PI / 360), (b[1] - a[1]) * unit);
  const point = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
  const inside = (t, tolerance = 1e-6) => t >= -tolerance && t <= 1 + tolerance;
  const clamp = t => Math.max(0, Math.min(1, t));

  function project(p, a, b) {
    const scale = Math.cos(a[1] * Math.PI / 180) * unit;
    const x = (p[0] - a[0]) * scale, y = (p[1] - a[1]) * unit;
    const u = (b[0] - a[0]) * scale, v = (b[1] - a[1]) * unit;
    const t = (x * u + y * v) / (u * u + v * v);
    return {t, offset: Math.hypot(x - u * clamp(t), y - v * clamp(t))};
  }

  function publicStatus(ref) {
    if (ref.indoor === 'yes' || ref.indoor === 'room' || ref.kind === 'corridor')
      return 'indoor-reference';
    if (denied.has(ref.foot) || denied.has(ref.access) && !granted.has(ref.foot))
      return 'explicit-access-restriction';
    if (/^(motorway|motorway_link)$/.test(ref.kind) || ref.area === 'yes')
      return 'mode-ineligible';
    if (/^(service|track|trunk|trunk_link)$/.test(ref.kind) && !granted.has(ref.foot))
      return 'access-unconfirmed';
    return 'eligible';
  }

  function build(references) {
    const cells = new Map(), nodes = new Map(), byId = new Map();
    function keys(a, b, margin) {
      const lon = margin / (unit * Math.max(.1, Math.cos(Math.max(Math.abs(a[1]), Math.abs(b[1])) * Math.PI / 180)));
      const lat = margin / unit;
      const west = Math.floor((Math.min(a[0], b[0]) - lon) / bucketSize);
      const east = Math.floor((Math.max(a[0], b[0]) + lon) / bucketSize);
      const south = Math.floor((Math.min(a[1], b[1]) - lat) / bucketSize);
      const north = Math.floor((Math.max(a[1], b[1]) + lat) / bucketSize);
      const result = [];
      for (let x = west; x <= east; x++)
        for (let y = south; y <= north; y++) result.push(x + ':' + y);
      return result;
    }
    for (const ref of references) {
      const status = publicStatus(ref);
      for (let i = 1; i < ref.coords.length; i++) {
        const a = ref.coords[i - 1], b = ref.coords[i], from = ref.nodes[i - 1], to = ref.nodes[i];
        const length = distance(a, b);
        if (length < .1 || length > 500 || from === to) continue;
        const canonicalRoad = road.test(ref.kind) || ref.kind === 'pedestrian' && ref.name || ref.sharedCrossing;
        const id = (canonicalRoad ? 'road:' : 'footway:') + Math.min(from, to) + ':' + Math.max(from, to);
        const edge = from < to ? {id, a, b, from, to, ref, length, status, forward: true} :
          {id, a: b, b: a, from: to, to: from, ref, length, status, forward: false};
        byId.set(id, edge);
        if (status === 'eligible') for (const node of [from, to]) {
          if (!nodes.has(node)) nodes.set(node, new Set());
          nodes.get(node).add(id);
        }
        const seen = new Set(), slices = Math.ceil(length / 24);
        for (let j = 0; j < slices; j++) for (const key of keys(point(a, b, j / slices), point(a, b, (j + 1) / slices), 0)) {
          if (seen.has(key)) continue;
          seen.add(key);
          if (!cells.has(key)) cells.set(key, []);
          cells.get(key).push(edge);
        }
      }
    }
    function near(a, b, radius) {
      return [...new Set(keys(a, b, radius).flatMap(key => cells.get(key) || []))];
    }
    return {near, nodes, byId};
  }

  function directionAllowed(edge, from, to) {
    const restriction = edge.ref['oneway:foot'];
    return !['yes', '1', '-1'].includes(restriction) ||
      (from < to) === (edge.forward === (restriction !== '-1'));
  }

  function neighbourhoodState(a, b, sets, padding) {
    const statuses = sets.map(set => set.footprint?.(a, b, padding) || ['index-unavailable']);
    if (statuses.some(values => values.every(value => value === 'loaded'))) return 'loaded';
    if (statuses.some(values => values.includes('tile-unavailable') || values.includes('index-unavailable'))) return 'reference-unavailable';
    if (statuses.some(values => values.includes('reference-budget'))) return 'reference-budget';
    if (statuses.some(values => values.includes('requested-no-exported-ways'))) return 'no-exported-ways';
    if (statuses.some(values => values.includes('loaded'))) return 'tile-boundary';
    if (statuses.some(values => values.includes('unsupported-window'))) return 'unsupported-window';
    return 'outside-index';
  }

  function eligible(route) {
    return route.onFoot && route.source === 'saved match' && !route.corrected &&
      !route.reviewedRoute && !route.removedRoadIds?.size && !route.removedEdges?.length &&
      !route.railTransitions?.length && !route.pairedWalk;
  }

  function create(route, neighbourhoods, compete = false) {
    const refs = new Map((route.independentRoadReferences || []).map(ref => [ref.id, ref]));
    const sizeLimit = 48000;
    let vertices = [...refs.values()].reduce((sum, ref) => sum + ref.coords.length, 0);
    let limited = vertices > sizeLimit;
    if (!limited) for (const set of neighbourhoods) for (const ref of set.refs) {
      const current = refs.get(ref.id);
      const size = vertices + ref.coords.length - (current?.coords.length || 0);
      if (size > sizeLimit) {
        limited = true;
        continue;
      }
      // Prefer eligibility tags from the certified extract without erasing
      // r504's explicitly published aliases for the same OSM IDs.
      refs.set(ref.id, {...current, ...ref});
      vertices = size;
    }
    const graph = build(limited ? [] : refs.values());
    const profiles = neighbourhoods.map(set => set.profile);
    const stations = neighbourhoods.flatMap(set => set.stations || []);
    const counts = {profiles, sections: {}, recovered: 0, excluded: 0, ambiguous: 0};
    const terminalParking = new Map();
    function endsInParking(ref) {
      if (terminalParking.has(ref.id)) return terminalParking.get(ref.id);
      const line = route.parts?.length === 1 ? route.parts[0] : [];
      const path = ref.coords;
      // A mapped aisle can still serve a public through-walk. Prefer the
      // credible display if it is used inside the retained route, or if
      // the same aisle is revisited after leaving it.
      const onAisle = line.map(p => path.slice(1).some((b, i) => project(p, path[i], b).offset <= .85));
      const runs = onAisle.reduce((sum, on, i) => sum + Number(on && !onAisle[i - 1]), 0);
      const terminal = runs === 1 && !(onAisle[0] && onAisle.at(-1)) &&
        (onAisle[0] && onAisle[1] || onAisle.at(-1) && onAisle.at(-2));
      terminalParking.set(ref.id, terminal);
      return terminal;
    }
    function record(reason, metres) {
      counts.sections[reason] = (counts.sections[reason] || 0) + metres;
    }
    function fallback(a, b) {
      const metres = distance(a, b);
      const footprint = neighbourhoodState(a, b, neighbourhoods, 24);
      if (limited) return {reason: 'reference-budget'};
      if (footprint !== 'loaded') return {reason: footprint};
      const nearby = graph.near(a, b, 8);
      const candidates = new Map();
      let near = false, disconnected = false, restricted = false, explicitlyExcluded = false;
      for (const edge of nearby) {
        const from = project(a, edge.a, edge.b), to = project(b, edge.a, edge.b);
        if (from.offset <= 8 && to.offset <= 8) near = true;
        // No graph routing across an unobserved transition. Require a
        // single physical fractional edge covering both observed ends.
        if (!inside(from.t, .002) || !inside(to.t, .002) ||
            Math.max(from.offset, to.offset) > .85 ||
            Math.abs(to.t - from.t) * edge.length < metres * .93 || metres < .4) continue;
        if (edge.status !== 'eligible' || !directionAllowed(edge, from.t, to.t)) {
          restricted = true;
          if (Math.max(from.offset, to.offset) <= .45 &&
              edge.ref.service === 'parking_aisle' && !granted.has(edge.ref.foot) && endsInParking(edge.ref) &&
              stations.some(p => distance(p, a) <= 120 && distance(p, b) <= 120))
            explicitlyExcluded = true;
          continue;
        }
        if ((graph.nodes.get(edge.from)?.size || 0) < 2 && (graph.nodes.get(edge.to)?.size || 0) < 2) {
          disconnected = true;
          continue;
        }
        candidates.set(edge.id, {edge, from: clamp(from.t), to: clamp(to.t)});
      }
      // Missing topology or competing windows may hide a parallel path.
      // They preserve display and can never award unique mileage here.
      if (candidates.size === 1 && !restricted && !disconnected) {
        const [span] = candidates.values();
        const reason = unwitnessedPath(span);
        return reason ? {reason} : {span, reason: 'connected-exact-reference'};
      }
      if (candidates.size > 1 || candidates.size && (disconnected || restricted))
        return {reason: 'competing-local-references'};
      if (compete && explicitlyExcluded && !disconnected && profiles.includes('confidence-v1'))
        return {reason: 'station-parking-aisle', exclude: true};
      if (restricted) return {reason: 'ineligible-reference'};
      if (disconnected) return {reason: 'missing-neighbour-topology'};
      return {reason: near ? 'no-directional-full-fraction' : 'no-eligible-nearby-reference'};
    }

    const fixes = (route.recorded || []).flat(), candidateCache = new Map();
    const terminal = route.parts?.at(-1)?.at(-1), lastFix = fixes.at(-1);
    function unwitnessedPath({edge,from,to}) {
      if (!compete || route.sourceType !== 'timeline_import' || fixes.length < 2 || fixes.length > 3 ||
          edge.ref.kind !== 'bridleway' || edge.ref.foot === 'designated') return null;
      const line=route.parts?.length===1?route.parts[0]:null;
      if(!line?.length)return null;
      const a=point(edge.a,edge.b,from),b=point(edge.a,edge.b,to);
      const boundaryOffPath=[line[0],line.at(-1)].some(endpoint=>
        fixes.every(fix=>distance(fix,endpoint)>45)&&
        edge.ref.coords.slice(1).some((p,i)=>project(endpoint,edge.ref.coords[i],p).offset<=1));
      return boundaryOffPath&&fixes.every(fix=>project(fix,a,b).offset>18)?
        'unwitnessed-sparse-path':null;
    }
    function keyed({edge, from, to}) {
      const pathHold=unwitnessedPath({edge,from,to});
      if(pathHold)return pathHold;
      if (!compete || limited || route.sourceType !== 'timeline_import' || fixes.length < 2 || fixes.length > 3 || !terminal ||
          edge.ref.kind !== 'cycleway' || edge.ref.name) return null;
      const a = point(edge.a, edge.b, from), b = point(edge.a, edge.b, to);
      if (neighbourhoodState(a, b, neighbourhoods, 35) !== 'loaded') return null;
      if (candidateCache.has(edge.ref.id)) return candidateCache.get(edge.ref.id);
      const selected = refs.get(edge.ref.id) || edge.ref;
      const reason = competeCycleway(selected);
      candidateCache.set(edge.ref.id, reason);
      return reason;
    }

    function competeCycleway(selected) {
      const coords = selected.coords, nodes = selected.nodes;
      const length = coords.slice(1).reduce((sum, p, i) => sum + distance(coords[i], p), 0);
      const level = ref => [ref.layer || '0', ref.bridge === 'yes', ref.tunnel === 'yes'].join(':');
      if (length < 8 || length > 65 || level(selected) !== '0:false:false') return null;
      const start = nodes[0], end = nodes.at(-1);
      const lastOffset = Math.min(...coords.slice(1).map((p, i) => project(lastFix, coords[i], p).offset));
      const terminalOffset = Math.min(...coords.slice(1).map((p, i) => project(terminal, coords[i], p).offset));
      const observed = fixes.slice(1, -1).some(fix => coords.some(p => distance(fix, p) <= 9));
      if (observed) return null;

      // Explore both real attachment nodes. A crossing at equal map
      // coordinates or across a different level supplies no adjacency.
      const queue = [{node:start, metres:0, depth:0, origin:start}, {node:end, metres:0, depth:0, origin:end}];
      const labels = new Map([[start, new Set([start])], [end, new Set([end])]]);
      for (let i = 0; i < queue.length && i < 108; i++) {
        const {node, metres, depth, origin} = queue[i];
        for (const id of graph.nodes.get(node) || []) {
          const other = graph.byId.get(id);
          if (!road.test(other.ref.kind) || level(other.ref) !== level(selected) ||
              other.length + metres > Math.min(95, 2.1 * length + 12)) continue;
          if (terminalOffset <= 1.5 && lastOffset < 22 &&
              Math.abs(project(lastFix, other.a, other.b).offset - lastOffset) <= 4)
            return 'sparse-terminal-competing-corridors';
          const next = other.from === node ? other.to : other.from;
          if (next !== origin && (next === start || next === end))
            return 'sparse-connected-alternative';
          if (depth >= 20 || labels.get(next)?.has(origin) || queue.length >= 108) continue;
          if (!labels.has(next)) labels.set(next, new Set());
          labels.get(next).add(origin);
          queue.push({node:next, metres:metres+other.length, depth:depth+1, origin});
        }
      }
      return null;
    }
    const inspection = {
      near: graph.near,
      edgesAt: node => [...(graph.nodes.get(node) || [])].map(id => graph.byId.get(id)),
      loaded: (a, b) => !limited && neighbourhoodState(a, b, neighbourhoods, 24) === 'loaded',
      directionAllowed
    };
    return {fallback, keyed, counts, record, inspection};
  }

  return {create, eligible, distance};
})();
if (typeof module !== 'undefined') module.exports = ReferenceConfidence;
