/* Pinned LAB r511 surface adapter. One owner-effective record per call.
 * Settlement against history is separate: keep both new and repeat sources. */
const Surface511 = (() => {
  function create(data,request) {
    const primary=IndependentRoadNetwork.create(request);
    const supplement=IndependentRoadNetwork.create(request,'./reference-network/confidence-v1/',Date.now,false,{confidencePack:true});
    const driving=IndependentRoadNetwork.create(request,'./reference-network/driving-v1/',Date.now,true);
    const transition=RailTransition.create(request);
    const mileage=RoadMileage.create(request);
    const ledger=LogicalCorridors.create(data);
    let batch;
    const wrapped={...ledger,settle(claims,evidence,mode,meta) {
      const items=Array.from(claims);
      batch.push(...items);
      return ledger.settle(items,evidence,mode,meta);
    }};
    const engine=UnifiedCoverage.create(wrapped,ExplorationFirst.create(ledger),RouteLedCoverage);
    async function prepare(journey,context={}) {
      batch=[];
      ledger.clear();
      const mode=journey.mode;
      const route={...RouteFirst.reconstruct(journey),provenance:{id:journey.journey_id,revision:journey.revision,startedAt:journey.started_at}};
      const refs=route.onFoot&&(route.source==='saved match'||route.ownerRedraw)?await primary.lookup(route):{refs:[]};
      const drive=route.roadSteps?.length&&route.sourceType==='timeline_import'?await driving.lookup(route):null;
      if(refs.unavailable||drive?.unavailable)throw Error('incomplete network');
      const active=await transition({...route,independentRoadReferences:refs.refs,displayRoadReferences:refs.displayRoads,
        forkContext:refs.forkContext,drivingReferences:drive?.refs,roadMileageEvidence:RoadMileage.evidence(journey)},context,journey);
      const selected=active.surfaceParts?{...active,parts:active.surfaceParts}:active;
      let confidence=null;
      if(ReferenceConfidence.eligible(selected)){
        const packs=[];
        for(const network of [primary,supplement]){
          const pack=await network.neighbourhood(selected,selected.independentRoadReferences);
          if(pack.unavailable||[...pack.tiles.values()].includes('tile-unavailable'))throw Error('incomplete confidence pack');
          packs.push(pack);
        }
        confidence=ReferenceConfidence.create(selected,packs,true);
      }
      const result=engine.apply(selected,confidence,mode,{choose:ExplorationFirst.choose,referenceVersion:'logical-corridors-v1',
        provenance:selected.provenance,resolveDriving:await mileage.prepare(selected,mode)});
      const evidence=(result.evidence||[]).filter(p=>UnifiedCoverage.evidenceVisibility(p,false,!result.novel.length&&!result.repeat.length));
      const axes=new Map(batch.map(c=>[c.axis.key,c.axis]));
      const claims=[];
      for(const [,key,intervals] of ledger.snapshot().rows){
        const axis=axes.get(key);
        if(!axis)throw Error("unresolved axis");
        for(const [from,to] of intervals)claims.push({axis,from,to});
      }
      const existing=new Set(claims.map(c=>c.axis.key.split(":").slice(-2).join(":")));
      const ways=new Map(refs.refs.map(w=>[String(w.id),w]));
      const exact=(p,q)=>p&&q&&Math.round(p[0]*1e7)===Math.round(q[0]*1e7)&&Math.round(p[1]*1e7)===Math.round(q[1]*1e7);
      for(const [key,a,b,from,to,way,verifiedLink] of context.protectedSpans||[]){
        const w=ways.get(way);
        if(!verifiedLink){
          if(!w||!['path','cycleway','steps','bridleway'].includes(w.kind)||w.footway==='sidewalk'||
              ['no','private'].includes(w.foot)||['no','private'].includes(w.access))continue;
          const [lo,hi]=key.split(':').map(Number);
          if(!w.nodes?.some((n,i)=>n===lo&&exact(w.coords[i],a)&&
             [i-1,i+1].some(t=>w.nodes[t]===hi&&exact(w.coords[t],b))))continue;
        }
        if(existing.has(key)||ledger.sources.has(key)||ledger.axes.has(key))continue;
        const id="public:footway:"+key;
        claims.push({axis:{id,key:id,a,b,independent:true},from,to,displayOnly:true});
      }
      batch=null;
      ledger.clear();
      return {claims,evidence,indexed:!!refs.refs.length && route.source==='saved match' &&
        !route.removedRoadIds?.size && !evidence.some(p=>p.coverageReason==='outside-index'),accessLinks:result.accessLinks||[],mode};
    }
    return {prepare};
  }
  return {create};
})();
