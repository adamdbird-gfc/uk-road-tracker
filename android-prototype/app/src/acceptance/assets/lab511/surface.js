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
      const claims=batch;
      batch=null;
      ledger.clear();
      return {claims,evidence,accessLinks:result.accessLinks||[],mode};
    }
    return {prepare};
  }
  return {create};
})();
