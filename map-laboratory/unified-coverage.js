/* One settlement history for positively established corridor and physical
 * fractions. Attribution receives only the current journey and references. */
const UnifiedCoverage = (() => {
  const distance = (a,b) => Math.hypot((a[0]-b[0])*111320*
    Math.cos((a[1]+b[1])*Math.PI/360),(a[1]-b[1])*111320);
  const point = (a,b,t) => [a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t];
  const key = edge => edge.id.split(':').slice(1).join(':');
  const limit = t => Math.min(1,Math.max(0,t));

  function physicalAxis(edge) {
    const rail=edge.id.startsWith('rail:');
    const key='public:'+edge.id;
    return {id:key,key,a:edge.a,b:edge.b,metres:distance(edge.a,edge.b),independent:true,
      label:rail?edge.ref:edge.ref?.name||edge.ref?.kind,
      family:rail?'rail':'surface',edgeId:edge.id,relations:edge.relations};
  }

  function create(ledger, exploration, routeLed) {
    function claimsFor(spans, aliases) {
      const claims=[];
      for(const {edge,from,to} of spans) {
        const edgesKey=key(edge);
        const axis=edge.id.startsWith('road:')&&ledger.axes.get(edgesKey);
        const measured=physicalAxis(edge);
        const coextensive=axis&&distance(edge.a,axis.a)<.65&&distance(edge.b,axis.b)<.65;
        if(coextensive) {
          claims.push({axis,from,to,sourceMetres:Math.abs(to-from)*measured.metres});
          continue;
        }
        const source=aliases&&edge.id.startsWith('footway:')&&ledger.sources.get(edgesKey);
        const portions=source&&distance(edge.a,source.a)<.65&&distance(edge.b,source.b)<.65?source.spans:[];
        const lo=Math.min(from,to),hi=Math.max(from,to),reverse=from>to;
        let cursor=lo;
        for(const alias of portions) {
          const start=Math.max(cursor,alias.start),end=Math.min(hi,alias.end);
          if(end<=start+1e-7)continue;
          if(start>cursor)claims.push({axis:measured,from:reverse?start:cursor,to:reverse?cursor:start,
            sourceMetres:(start-cursor)*measured.metres});
          const project=t=>limit(alias.from+(t-alias.start)*(alias.to-alias.from)/(alias.end-alias.start));
          claims.push({axis:alias.axis,from:project(reverse?end:start),to:project(reverse?start:end),
            sourceMetres:(end-start)*measured.metres});
          cursor=end;
        }
        if(hi>cursor+1e-7)claims.push({axis:measured,from:reverse?hi:cursor,to:reverse?cursor:hi,
          sourceMetres:(hi-cursor)*measured.metres});
      }
      return claims;
    }

    function physicalRailDisplay(spans) {
      if(!spans.some(span=>span.track))return undefined;
      const display={novel:[],repeat:[]};
      for(const {edge,from,to,track} of spans) {
        if(from===to)continue;
        const project=t=>track?point(track[0],track[1],(t-from)/(to-from)):point(edge.a,edge.b,t);
        for(const [a,b,seen] of ledger.splits(physicalAxis(edge).key,from,to))
          (seen?display.repeat:display.novel).push({a:project(from<to?a:b),b:project(from<to?b:a)});
      }
      return display;
    }

    function apply(route, confidence, mode, options={}) {
      const plan=confidence&&exploration.attribute(route,confidence,mode);
      // A mostly matched route can still have an interior coverage hole.
      // For replacement, allow only the deliberately withheld terminal.
      const policy=options.choose(route,plan,0);
      let coverage;
      if(policy.direct) {
        coverage=ledger.settle(plan.claims,plan.evidence,mode);
      } else {
        const {spans,novel,repeat,...metadata}=routeLed.contributions(policy.route,{confidence});
        const aliases=route.onFoot&&!route.ownerRedraw&&!route.corrected&&!route.reviewedRoute&&
          !route.removedRoadIds?.size&&!route.removedEdges?.length;
        const railDisplay=physicalRailDisplay(spans);
        const evidence=[...novel,...repeat].map(item=>item.coverageState?item:
          {...item,coverageState:'provisional',coverageReason:'unkeyed-source-evidence'});
        coverage=ledger.settle(claimsFor(spans,aliases),[...evidence,...policy.terminalEvidence],mode,
          {...metadata,railDisplay});
      }
      const {corridor}=coverage;
      if(coverage.confidence)coverage.confidence.verifiedNew=corridor.uniqueNew;
      return {...coverage,
        ...(plan||policy.terminalEvidence.length?{exploration:{...plan?.metrics,replacement:policy.direct,
          terminalEvidenceMetres:policy.terminalEvidence.reduce((n,p)=>n+distance(p.a,p.b),0)}}:{}),
        attribution:{mode,referenceVersion:options.referenceVersion,provenance:options.provenance}};
    }
    return {apply};
  }
  return {create,physicalAxis};
})();
if(typeof module!=='undefined')module.exports=UnifiedCoverage;
