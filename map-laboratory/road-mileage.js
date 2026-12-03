/* Route-independent mileage on pinned OS Open Roads centrelines. */
const RoadMileage=(()=>{
 const M=111320,R=Math.PI/180,CELL=.002;
 const point=(a,b,t)=>[a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t];
 const length=(a,b)=>Math.hypot((b[0]-a[0])*Math.cos((a[1]+b[1])*R/2),b[1]-a[1])*M;
 const fraction=(p,a,b)=>{
  const s=Math.cos(a[1]*R)**2,x=b[0]-a[0],y=b[1]-a[1];
  return ((p[0]-a[0])*x*s+(p[1]-a[1])*y)/(x*x*s+y*y);
 };
 function cells(a,b,pad,visit){
  const dy=pad/M,dx=dy/Math.max(.1,Math.cos(a[1]*R));
  for(let x=Math.floor((Math.min(a[0],b[0])-dx)/CELL);x<=Math.floor((Math.max(a[0],b[0])+dx)/CELL);x++)
   for(let y=Math.floor((Math.min(a[1],b[1])-dy)/CELL);y<=Math.floor((Math.max(a[1],b[1])+dy)/CELL);y++)
    visit(x+':'+y);
 }
 function index(paths,id){
  const grid=new Map();
  for(let n=0;n<paths.length;n++)for(let i=1;i<paths[n].length;i++){
   const a=paths[n][i-1],b=paths[n][i],metres=length(a,b);
   if(!Number.isFinite(metres)||metres<.1)continue;
   const axis={id:id+':'+n+':'+i,a,b,metres};
   cells(a,b,0,key=>{
    if(!grid.has(key))grid.set(key,[]);
    grid.get(key).push(axis);
   });
  }
  return grid;
 }
 function overlapping(a,b,grid,tolerance,heading=.965){
  const nearby=new Set(),out=[],s=Math.cos(a[1]*R);
  cells(a,b,tolerance,key=>{for(const axis of grid.get(key)||[])nearby.add(axis);});
  const x=(b[0]-a[0])*s,y=b[1]-a[1],den=Math.hypot(x,y);
  for(const axis of nearby){
   const u=(axis.b[0]-axis.a[0])*s,v=axis.b[1]-axis.a[1];
   if(Math.abs(x*u+y*v)<heading*den*Math.hypot(u,v))continue;
   const first=fraction(axis.a,a,b),last=fraction(axis.b,a,b);
   const start=Math.max(0,Math.min(first,last)),end=Math.min(1,Math.max(first,last));
   if(end<=start)continue;
   const from=(start-first)/(last-first),to=(end-first)/(last-first);
   const p=length(point(a,b,start),point(axis.a,axis.b,from));
   const q=length(point(a,b,end),point(axis.a,axis.b,to));
   if(Math.max(p,q)<=tolerance)out.push({axis,start,end,from,to,offset:(p+q)/2});
  }
  return out;
 }
 function add(ledger,axis,from,to){
  const lo=Math.min(from,to),hi=Math.max(from,to),past=ledger.get(axis.id)||[];
  const covered=past.reduce((sum,[a,b])=>sum+Math.max(0,Math.min(b,hi)-Math.max(a,lo)),0);
  const union=[];
  for(const [a,b] of [...past,[lo,hi]].sort((x,y)=>x[0]-y[0])){
   const last=union.at(-1);
   if(last&&a<=last[1]+1e-8)last[1]=Math.max(last[1],b);
   else union.push([a,b]);
  }
  ledger.set(axis.id,union);
  return Math.max(0,hi-lo-covered)*axis.metres;
 }
 function evidence(journey){
  if(!/^(driving|car|bus|motorcycling|truck)$/.test(journey.mode)||
     journey.journey_corrections?.removed_matched_segments?.length||
     journey.journey_corrections?.removed_road_ids?.length)return [];
  const result=journey.processing_result;
  const rows=[];
  for(const [type,features] of [['A-road',result?.a_road_geojson?.features],
   ['motorway',result?.motorway_geojson?.features]]){
   if(!Array.isArray(features))continue;
   for(const row of features){
    const p=row?.properties,g=row?.geometry;
    const format=type==='motorway'?/^(?:M\d+|A\d+\(M\))$/:/^A\d+$/;
    const region=p?.road_region||(type==='motorway'?'GB':null);
    if((type==='motorway'?['GB','NI'].includes(region):region==='GB')&&
       typeof p?.road_ref==='string'&&format.test(p.road_ref)&&p.distance_m>0&&
       !/_link$/.test(p.highway||p.reference_kind||'')&&
       g?.type==='LineString'&&Array.isArray(g.coordinates)&&g.coordinates.every(point=>
        Array.isArray(point)&&point.length>=2&&Number.isFinite(point[0])&&Number.isFinite(point[1])))
     rows.push({...row,type,region});
   }
  }
  return rows;
 }
 function motorwayIndex(data){
  const refs=new Map();
  for(const [key,road] of Object.entries(data?.roads||{})){
   const anchors=road?.anchors;
   if(!Array.isArray(anchors))continue;
   const qualified=key.includes(':')?key:'GB:'+key;
   const grid=new Map();
   for(const [i,p] of anchors.entries()){
    if(!Array.isArray(p)||!p.every(Number.isFinite))continue;
    cells(p,p,0,key=>{
     if(!grid.has(key))grid.set(key,[]);
     grid.get(key).push({id:'motorway:'+qualified+':'+i,p});
    });
   }
   refs.set(qualified,grid);
  }
  return refs;
 }
 function motorwayCoverage(ledger,coveredAnchors,grid,a,b){
  cells(a,b,24,key=>{
   for(const anchor of grid?.get(key)||[]){
    const t=fraction(anchor.p,a,b);
    if(t<0||t>1||length(anchor.p,point(a,b,t))>24)continue;
    if(!coveredAnchors.has(anchor.id))coveredAnchors.set(anchor.id,ledger.has(anchor.id));
   }
  });
 }
 function create(request=fetch){
  const cache=new Map();
  let motorways;
  async function reference(ref){
   let pending=cache.get(ref);
   if(pending)cache.delete(ref);
   else pending=request('../canonical-a-roads-v5/GB-'+ref+'.json',{signal:AbortSignal.timeout(5000)})
    .then(response=>response.ok?response.json():null).then(data=>
     data?.source==='OS Open Roads'&&data.id==='GB:'+ref&&Array.isArray(data.paths)?
     index(data.paths,data.id):null).catch(()=>null);
   cache.set(ref,pending);
   if(cache.size>24)cache.delete(cache.keys().next().value);
   return pending;
  }
  return async (ledger,eligible,coverage)=>{
   const totals={newMetres:0,repeatedMetres:0,unresolvedMetres:0,classifiedMetres:0};
   const motorway={newSections:0,repeatedSections:0,classifiedMetres:0};
   const coveredAnchors=new Map();
   if(!eligible?.length)return totals;
   const travelled=index([...coverage.novel,...coverage.repeat,...(coverage.evidence||[])].filter(v=>length(v.a,v.b)>.1)
    .map(v=>[v.a,v.b]),'matched');
   for(const rows of Map.groupBy(eligible,row=>row.type+':'+row.region+':'+row.properties.road_ref).values()){
    const [{type,region,properties:{road_ref:ref}}]=rows;
    let axis,grid;
    if(type==='motorway'){
     motorways??=request('../canonical-motorways-v1.json',{signal:AbortSignal.timeout(8000)})
      .then(response=>{
       if(!response.ok)throw Error('Motorway reference unavailable');
       return response.json();
      }).then(motorwayIndex).catch(()=>{motorways=null;return new Map();});
     grid=(await motorways).get(region+':'+ref);
    }else axis=await reference(ref);
    for(const {geometry:{coordinates}} of rows)for(let i=1;i<coordinates.length;i++){
     const a=coordinates[i-1],b=coordinates[i],metres=length(a,b);
     if(metres<.1||metres>5000)continue;
     const supported=overlapping(a,b,travelled,1,.992);
     const sourceIntervals=[];
     for(const {start,end} of supported.sort((x,y)=>x.start-y.start)){
      const last=sourceIntervals.at(-1);
      if(last&&start<=last[1]+1e-8)last[1]=Math.max(last[1],end);
      else sourceIntervals.push([start,end]);
     }
     for(const [lo,hi] of sourceIntervals){
      const u=point(a,b,lo),v=point(a,b,hi),d=length(u,v);
      if(type==='motorway'){
       motorway.classifiedMetres+=d;
       motorwayCoverage(ledger,coveredAnchors,grid,u,v);
       continue;
      }
      totals.classifiedMetres+=d;
      const hits=axis?overlapping(u,v,axis,14):[];
      let covered=0;
      const cuts=[...new Set(hits.flatMap(hit=>[hit.start,hit.end]))].sort((x,y)=>x-y);
      for(let j=1;j<cuts.length;j++){
       const start=cuts[j-1],end=cuts[j],mid=(start+end)/2;
       const [best,rival]=hits.filter(hit=>hit.start<=mid&&hit.end>=mid)
        .sort((x,y)=>x.offset-y.offset);
       if(!best||rival&&rival.offset-best.offset<1)continue;
       const t=x=>best.from+(best.to-best.from)*(x-best.start)/(best.end-best.start);
       const from=t(start),to=t(end),distance=Math.abs(from-to)*best.axis.metres;
       const novel=add(ledger,best.axis,from,to);
       totals.newMetres+=novel;
       totals.repeatedMetres+=distance-novel;
       covered+=(end-start)*d;
      }
      totals.unresolvedMetres+=Math.max(0,d-covered);
     }
    }
   }
   for(const [id,seen] of coveredAnchors){
    motorway[seen?'repeatedSections':'newSections']++;
    ledger.set(id,[]);
   }
   return motorway.classifiedMetres?{...totals,motorway}:totals;
  };
 }
 return {create,evidence};
})();
if(typeof module!=='undefined')module.exports=RoadMileage;
