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

  function evidenceVisibility(part,enabled,evidenceOnly) {
    return enabled||part.coverageReason==='corridor-identity-unverified'||
      (evidenceOnly&&part.coverageReason!=='outside-observed-terminal-extent'&&
      part.coverageReason!=='conflicts-with-owner-trace'&&part.coverageReason!=='station-infrastructure');
  }

  const vector=(a,b)=>[(b[0]-a[0])*111320*Math.cos(a[1]*Math.PI/180),(b[1]-a[1])*111320];
  function projection(p,a,b) {
    const [u,v]=vector(a,b),[x,y]=vector(a,p), t=(x*u+y*v)/(u*u+v*v);
    return {t,offset:Math.hypot(x-limit(t)*u,y-limit(t)*v)};
  }
  function parallel(a,b,c,d) {
    const [u,v]=vector(a,b),[x,y]=vector(c,d);
    return Math.abs(u*x+v*y)>=.82*Math.hypot(u,v)*Math.hypot(x,y);
  }
  function localOwnerRuns(recorded) {
    const runs=[];
    let start=0;
    for(let i=1;i<=recorded.length;i++){
      const spacing=i<recorded.length?distance(recorded[i-1],recorded[i]):Infinity;
      if(spacing>=1&&spacing<=12)continue;
      if(i-start>=7)runs.push(recorded.slice(start,i));
      start=i;
    }
    return runs;
  }
  function retainEditedFrontage(route,spans,evidence) {
    if(!route.editedRecorded||route.ownerRedraw||route.reviewedRoute)return spans;
    const recorded=route.recorded[0],runs=localOwnerRuns(recorded);
    const accepted=spans.map(({edge,from,to})=>({
      a:point(edge.a,edge.b,from),b:point(edge.a,edge.b,to),edge
    }));
    const ground=edge=>{
      const {bridge,tunnel,layer,level,indoor}=edge.ref||{};
      return (!bridge||bridge==='no')&&(!tunnel||tunnel==='no')&&
        (!layer||layer==='0')&&(!level||level==='0')&&(!indoor||indoor==='no');
    };
    const observations=runs.flatMap(run=>{
      const legs=run.slice(1).map((b,i)=>({a:run[i],b}));
      const anchors=legs.filter(({a,b})=>accepted.some(p=>ground(p.edge)&&parallel(a,b,p.a,p.b)&&
        projection(point(a,b,.5),p.a,p.b).offset<=3));
      // Several anchored positions are needed before an edited run can
      // contradict a saved frontage. Never introduce a replacement route.
      return anchors.length>=3?legs:[];
    });
    if(!observations.length)return spans;
    return spans.filter((span,i)=>{
      const {edge,a,b}=accepted[i];
      if(!edge.id.startsWith('footway:')||!ground(edge)||['crossing','sidewalk'].includes(edge.ref?.footway))return true;
      const mid=point(a,b,.5);
      if(recorded.some(p=>distance(mid,p)<=8)||observations.some(s=>projection(mid,s.a,s.b).offset<9))return true;
      const alternative=observations.some(s=>{
        const match=projection(mid,s.a,s.b);
        return match.t>=0&&match.t<=1&&match.offset<=30&&parallel(a,b,s.a,s.b);
      });
      if(!alternative)return true;
      evidence.push({a,b,id:`edited-frontage:${edge.id}:${span.from}:${span.to}`,
        coverageState:'ambiguous',coverageReason:'conflicts-with-owner-trace'});
      return false;
    });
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

    function eligibleRail(spans, alternatives, evidence) {
      const supported=[];
      for(const span of spans){
        const {edge,from,to,track}=span,axis=physicalAxis(edge);
        const lo=Math.min(from,to),hi=Math.max(from,to);
        const travelled=t=>track?point(track[0],track[1],(t-from)/(to-from)):point(edge.a,edge.b,t);
        const keep=(a,b)=>{
          if(b-a<1e-7)return;
          const [start,end]=from<to?[a,b]:[b,a];
          supported.push({...span,from:start,to:end,track:track?[travelled(start),travelled(end)]:null});
        };
        const conflicts=[];
        for(const [u,v,seen] of ledger.splits(axis.key,lo,hi)){
          if(seen)continue;
          for(const option of alternatives(edge,u,v)){
            if(option.from===option.to)continue;
            const source=t=>u+(v-u)*(option.start+(option.end-option.start)*(t-option.from)/(option.to-option.from));
            for(const [a,b,verified] of ledger.splits(physicalAxis(option.edge).key,option.from,option.to)){
              if(!verified)continue;
              const first=source(a),second=source(b);
              conflicts.push([Math.max(u,Math.min(first,second)),Math.min(v,Math.max(first,second))]);
            }
          }
        }
        if(!conflicts.length){supported.push(span);continue;}
        let cursor=lo;
        for(const [start,end] of conflicts.sort((a,b)=>a[0]-b[0])){
          const a=Math.max(cursor,start);
          if(end-a<1e-7)continue;
          keep(cursor,a);
          evidence.push({id:edge.id+':unresolved:'+a+':'+end,a:travelled(a),b:travelled(end),
            coverageState:'ambiguous',coverageReason:'unresolved-parallel-rail-corridor'});
          cursor=end;
        }
        keep(cursor,hi);
      }
      return supported;
    }

    function apply(route, confidence, mode, options={}) {
      const plan=confidence&&!route.stationAreaMetres&&exploration.attribute(route,confidence,mode);
      const aliases=route.onFoot&&!route.ownerRedraw&&!route.corrected&&!route.reviewedRoute&&
        !route.removedRoadIds?.size&&!route.removedEdges?.length;
      const projectRoad=claim=>{
        const alternatives=[...ledger.roadClaims(claim,aliases)];
        if(aliases)return alternatives;
        const allowed=!alternatives.some(({axis,from,to})=>{
          if(axis===claim.axis)return false;
          if(route.removedRoadIds?.has('name:'+String(axis.label||'').trim().toLowerCase()))return true;
          const a=point(axis.a,axis.b,from),b=point(axis.a,axis.b,to);
          return route.removedEdges?.some(([u,v])=>parallel(a,b,u,v)&&[a,point(a,b,.5),b]
            .some(p=>projection(p,u,v).offset<.5));
        });
        return allowed?alternatives:[claim];
      };
      const settle=(claims,metadata)=>ledger.settle(route.onFoot&&!route.reviewedRoute&&
        ledger.roadClaims?claims.flatMap(projectRoad):claims,[],mode,metadata);
      // A mostly matched route can still have an interior coverage hole.
      // For replacement, allow only the deliberately withheld terminal.
      const policy=options.choose(route,plan,0);
      let coverage,evidence;
      if(policy.direct) {
        evidence=plan.evidence;
        coverage=settle(plan.claims);
      } else {
        const {spans,novel,repeat,...metadata}=routeLed.contributions(policy.route,{confidence});
        evidence=[...novel,...repeat].map(item=>item.coverageState?item:
          {...item,coverageState:'provisional',coverageReason:'unkeyed-source-evidence'});
        const driving=options.resolveDriving?.(evidence,ledger.axes);
        if(driving)evidence=driving.evidence;
        evidence.push(...policy.terminalEvidence);
        for(const line of route.stationAreaParts||[])for(let i=1;i<line.length;i++)
          evidence.push({id:'station-evidence:'+evidence.length,a:line[i-1],b:line[i],
            coverageState:'ambiguous',coverageReason:'station-infrastructure'});
        const supported=route.rail?.parallelAlternatives?
          eligibleRail(spans,route.rail.parallelAlternatives,evidence):retainEditedFrontage(route,spans,evidence);
        const railDisplay=physicalRailDisplay(supported);
        coverage=settle(claimsFor(supported,aliases).concat(driving?.claims||[]),
          {...metadata,railDisplay});
      }
      const {corridor}=coverage;
      if(coverage.confidence){
        coverage.confidence.verifiedNew=corridor.uniqueNew;
        coverage.confidence.provisionalDisplay=evidence.reduce((n,s)=>n+distance(s.a,s.b),0);
      }
      return {...coverage,evidence,
        ...(plan||policy.terminalEvidence.length?{exploration:{...plan?.metrics,replacement:policy.direct,
          terminalEvidenceMetres:policy.terminalEvidence.reduce((n,p)=>n+distance(p.a,p.b),0)}}:{}),
        attribution:{mode,referenceVersion:options.referenceVersion,provenance:options.provenance}};
    }
    return {apply};
  }
  return {create,physicalAxis,evidenceVisibility};
})();
if(typeof module!=='undefined')module.exports=UnifiedCoverage;
