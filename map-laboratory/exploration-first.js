/* Attribute observed fractions before selecting a physical route. Historical
 * coverage enters only after the current journey's decisions are complete. */
const ExplorationFirst = (() => {
  const metres = 111320;
  const distance = (a, b) => Math.hypot((a[0] - b[0]) * metres *
    Math.cos((a[1] + b[1]) * Math.PI / 360), (a[1] - b[1]) * metres);
  const key = edge => edge.id.split(':').slice(1).join(':');
  const point = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
  const clamp = t => Math.max(0, Math.min(1, t));
  const ground = ref => (!ref.layer || ref.layer === '0') &&
    (!ref.bridge || ref.bridge === 'no') && (!ref.tunnel || ref.tunnel === 'no');
  const road = /^(primary|secondary|tertiary|residential|unclassified|living_street|road)$/;
  const fixedAccess = /^(parking_aisle|driveway|drive-through)$/;

  function project(p, a, b) {
    const x = (b[0] - a[0]) * Math.cos(a[1] * Math.PI / 180), y = b[1] - a[1];
    return ((p[0] - a[0]) * x * Math.cos(a[1] * Math.PI / 180) + (p[1] - a[1]) * y) / (x * x + y * y);
  }

  function align(a, b, edge, tolerance) {
    const start = project(a, edge.a, edge.b), end = project(b, edge.a, edge.b);
    if (!Number.isFinite(start) || !Number.isFinite(end) || Math.abs(end - start) < 1e-8 ||
        Math.abs(start - end) * distance(edge.a, edge.b) < .88 * distance(a, b)) return null;
    const lo = clamp(Math.min(-start / (end - start), (1 - start) / (end - start)));
    const hi = clamp(Math.max(-start / (end - start), (1 - start) / (end - start)));
    if (hi - lo < .015) return null;
    const from = start + lo * (end - start), to = start + hi * (end - start);
    const offset = Math.max(distance(point(a, b, lo), point(edge.a, edge.b, from)),
      distance(point(a, b, hi), point(edge.a, edge.b, to)));
    return offset <= tolerance ? {lo, hi, from, to, offset} : null;
  }

  function correspondence(segment, lower, upper, axis, from, to) {
    const low = Math.max(Math.min(segment.from, segment.to), lower);
    const high = Math.min(Math.max(segment.from, segment.to), upper);
    if (high <= low + 1e-7) return null;
    const sourceAt = x => segment.lo + (segment.hi - segment.lo) *
      (x - segment.from) / (segment.to - segment.from);
    const targetAt = x => from + (x - lower) * (to - from) / (upper - lower);
    const a = segment.from < segment.to ? low : high;
    const b = segment.from < segment.to ? high : low;
    return {...segment, lo:sourceAt(a), hi:sourceAt(b), axis, from:targetAt(a), to:targetAt(b)};
  }

  function create(ledger) {
    function attribute(route, confidence, mode) {
      if (!confidence?.inspection || !route.onFoot || route.rail || route.ownerRedraw || route.corrected ||
          route.reviewedRoute || route.removedRoadIds?.size || route.removedEdges?.length ||
          route.railTransitions?.length || route.pairedWalk) return null;
      const {near, edgesAt, loaded, directionAllowed} = confidence.inspection;
      const claims = [], evidence = [], decisions = [];
      const metrics = {verifiedMetres:0, independentMetres:0, provisionalMetres:0,
        excludedMetres:0, commonMetres:0, unsupportedTerminalMetres:0, sourceMetres:0};
      const revisions = new Map();

      function independent(edge) {
        const id = key(edge);
        return {id:'public:'+edge.id, key:'public:'+edge.id, a:edge.a, b:edge.b,
          label:edge.ref.name || edge.ref.kind, metres:edge.length, independent:true};
      }

      function frontage(edge, candidates) {
        const ref = edge.ref;
        if (ref.kind !== 'footway' || ref.name || ref.footway === 'crossing' ||
            ref.barrier || !ground(ref)) return [];
        if (revisions.has(edge.id)) return revisions.get(edge.id);
        const matches = [];
        for (const other of candidates) {
          const axis = ledger.axes.get(key(other));
          if (!axis || !ground(other.ref) || !road.test(other.ref.kind)) continue;
          // A tagless paved connection must actually meet this street
          // at two distinct public attachment nodes. Nearby independent
          // park, station and parallel routes remain separate.
          const anchors = ref.nodes.filter(node => edgesAt(node).some(link =>
            ledger.axes.get(key(link))?.id === axis.id));
          if (new Set(anchors).size < 2) continue;
          const overlap = align(edge.a, edge.b, axis, 9);
          if (overlap && overlap.hi - overlap.lo >= .93) matches.push({axis, overlap});
        }
        const unique = new Set(matches.map(hit => hit.axis.id)).size === 1 ? matches : [];
        revisions.set(edge.id, unique);
        return unique;
      }

      function propose(a, b, local) {
        const alternatives = [];
        for (const edge of local) {
          const segment = align(a, b, edge, 4);
          if (!segment || !directionAllowed(edge, segment.from, segment.to)) continue;
          let mappings = [];
          if (edge.status === 'eligible') {
            const axis = ground(edge.ref) && ledger.axes.get(key(edge));
            if (axis) mappings.push({...segment, axis});
            const aliases = ground(edge.ref) && ledger.sources.get(key(edge));
            if (aliases) mappings.push(...aliases.spans.map(alias => correspondence(segment,
              alias.start, alias.end, alias.axis, alias.from, alias.to)).filter(Boolean));
            if (!mappings.length) mappings = frontage(edge, local).map(({axis, overlap}) =>
              correspondence(segment, overlap.lo, overlap.hi, axis, overlap.from, overlap.to)).filter(Boolean);
          }
          alternatives.push({edge, segment, mappings});
        }
        return alternatives;
      }

      function common(alternatives, lo, hi) {
        const choices = alternatives.map(({edge, segment, mappings}) => {
          const association = mappings.filter(span => span.lo <= lo + 1e-6 && span.hi >= hi - 1e-6);
          if (association.length) return association;
          if (segment.offset > .9) return [];
          const connected = edgesAt(edge.from).length > 1 || edgesAt(edge.to).length > 1;
          return edge.status === 'eligible' && connected && segment.offset <= .9 ?
            [{...segment, axis:independent(edge)}] : [];
        });
        if (!choices[0]?.length) return null;
        for (const first of choices[0]) {
          const sets = choices.map(group => group.filter(choice => choice.axis.key === first.axis.key));
          if (sets.some(set => set.length !== 1)) continue;
          const ranges = sets.map(([span]) => {
            const at = t => span.from + (span.to - span.from) * (t - span.lo) / (span.hi - span.lo);
            return [at(lo), at(hi)];
          });
          const low = Math.max(...ranges.map(([a, b]) => Math.min(a, b)));
          const high = Math.min(...ranges.map(([a, b]) => Math.max(a, b)));
          if (high <= low + 1e-7) continue;
          const forward = ranges[0][0] < ranges[0][1];
          if (ranges.some(([a,b]) => (a < b) !== forward)) continue;
          const [from,to] = forward ? [low,high] : [high,low];
          const portion = x => ranges.map(([a,b]) => (x-a)/(b-a));
          return {axis:first.axis,from,to,
            prefix:clamp(Math.max(...portion(from))), suffix:clamp(Math.min(...portion(to)))};
        }
        return null;
      }

      function inspect(a, b) {
        if (!loaded(a, b)) return [{a,b,reason:'incomplete-reference-window'}];
        const local = near(a, b, 13);
        const alternatives = propose(a, b, local);
        const cuts = new Set([0, 1]);
        for (const {segment, mappings} of alternatives) for (const span of [segment, ...mappings]) {
          cuts.add(Math.round(span.lo * 1e7) / 1e7);
          cuts.add(Math.round(span.hi * 1e7) / 1e7);
        }
        const stops = [...cuts].sort((a, b) => a - b);
        const sections = [];
        for (let i = 1; i < stops.length; i++) {
          const lo = stops[i-1], hi = stops[i], p = point(a,b,lo), q = point(a,b,hi);
          if (distance(p,q) <= .03) continue;
          const plausible = alternatives.filter(({segment}) => segment.lo <= lo+1e-6 && segment.hi >= hi-1e-6);
          const best = Math.min(...plausible.map(({segment}) => segment.offset));
          const matched = plausible.filter(({segment}) => segment.offset <= best + 1.5);
          // An exact path association plus another admissible alignment
          // can confirm the street. Nearby unrelated paths can veto it.
          const competition = matched.length > 1;
          const choice = common(matched, lo, hi);
          const competing = matched.some(({edge,segment}) => confidence.keyed({edge,from:segment.from,to:segment.to}));
          const established = competing ? null : choice;
          const exclusion = !established && confidence.fallback(p,q).exclude;
          const incidentalRole = matched.length > 0 && matched.every(({edge}) =>
            edge.ref.indoor === 'yes' || fixedAccess.test(edge.ref.service || ''));
          sections.push({a:p,b:q,choice:established,competition:competition||competing,exclusion,incidentalRole,
            reason:established ? (competition ? 'common-corridor-extent' : 'reference-aligned-extent') :
              (competition || competing ? 'competing-reference-movements' : 'unresolved-public-extent')});
        }
        return sections;
      }

      function terminalEligibility(sections, fixes, reverse) {
        const ordered = reverse ? sections.toReversed() : sections;
        const end = reverse ? 'b' : 'a';
        const usable = ordered.findIndex(s => s.choice);
        if (usable <= 0 || !fixes.length) return;
        const approach = ordered[usable][end];
        for (const item of ordered.slice(0, usable)) {
          if (item.exclusion || !item.incidentalRole) continue;
          const position = item[end];
          const approachOffset = Math.min(...fixes.map(fix => distance(fix,approach)));
          const positionOffset = Math.min(...fixes.map(fix => distance(fix,position)));
          if (approachOffset + 3 < positionOffset) item.terminal = true;
        }
      }

      for (const line of route.parts || []) {
        const sections = [];
        for (let i = 1; i < line.length; i++) {
          const a = line[i-1], b = line[i], length = distance(a,b);
          if (length < .03) continue;
          metrics.sourceMetres += length;
          // A long saved segment has no intermediate observation. Keep
          // it in the fallback rather than manufacturing progress fixes.
          if (length > 64) sections.push({a,b,reason:'long-observation-gap'});
          else sections.push(...inspect(a,b));
        }
        const fixes = (route.recorded || []).flat();
        if (route.parts.length === 1) {
          terminalEligibility(sections,fixes,false);
          terminalEligibility(sections,fixes,true);
        }
        for (const item of sections) {
          const {a,b,choice,reason} = item, length = distance(a,b);
          decisions.push(item);
          if (item.exclusion) {
            metrics.excludedMetres += length;
            continue;
          }
          if (choice) {
            const residuals = choice.prefix <= choice.suffix ? [[0,choice.prefix],[choice.suffix,1]] : [[0,1]];
            for (const [start,end] of residuals) if (end-start>1e-6) {
              metrics.provisionalMetres += length*(end-start);
              evidence.push({id:'exploration:evidence:'+evidence.length,a:point(a,b,start),b:point(a,b,end),
                coverageState:'ambiguous',coverageReason:'divergent-corridor-extent'});
            }
            const sourceMetres = length*Math.max(0,choice.suffix-choice.prefix);
            metrics[choice.axis.independent ? 'independentMetres' : 'verifiedMetres'] += sourceMetres;
            if (item.competition) metrics.commonMetres += Math.abs(choice.from-choice.to)*choice.axis.metres;
            claims.push({...choice,sourceMetres});
          } else {
            if (item.terminal) metrics.unsupportedTerminalMetres += length;
            metrics.provisionalMetres += length;
            evidence.push({id:'exploration:evidence:'+evidence.length,a,b,coverageState:item.competition?'ambiguous':'provisional',
              coverageReason:item.terminal?'incidental-terminal-access':reason});
          }
        }
      }
      if (!claims.length && !metrics.excludedMetres) return null;
      return {claims, evidence, metrics, decisions, accept: () => ({
        ...ledger.settle(claims, evidence, mode), exploration:metrics
      })};
    }
    return {attribute};
  }
  return {create};
})();
if (typeof module !== 'undefined') module.exports = ExplorationFirst;
