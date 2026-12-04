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
   insert(grid,axis);
  }
  return grid;
 }
 function insert(grid,axis){
  cells(axis.a,axis.b,0,key=>{
   if(!grid.has(key))grid.set(key,[]);
   grid.get(key).push(axis);
  });
 }
 const axisFraction=(hit,t)=>hit.from+(hit.to-hit.from)*(t-hit.start)/(hit.end-hit.start);
 function uniqueSpans(hits,start=0,end=1,margin=1){
  if(!hits.length)return [];
  if(hits.length===1){
   const hit=hits[0],lo=Math.max(start,hit.start),hi=Math.min(end,hit.end);
   return hi>lo?[{axis:hit.axis,start:lo,end:hi,from:axisFraction(hit,lo),to:axisFraction(hit,hi)}]:[];
  }
  const cuts=[...new Set([start,end,...hits.flatMap(hit=>[hit.start,hit.end])
   .filter(t=>t>start&&t<end)])].sort((a,b)=>a-b);
  const spans=[];
  for(let i=1;i<cuts.length;i++){
   const lo=cuts[i-1],hi=cuts[i],mid=(lo+hi)/2;
   const candidates=hits.filter(hit=>hit.start<=mid&&hit.end>=mid).sort((a,b)=>a.offset-b.offset);
   const best=candidates[0],rival=best&&candidates.find(({axis})=>
    (axis.key||axis.id)!==(best.axis.key||best.axis.id));
   if(best&&(!rival||rival.offset-best.offset>=margin))
    spans.push({axis:best.axis,start:lo,end:hi,from:axisFraction(best,lo),to:axisFraction(best,hi)});
  }
  return spans;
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
   if(Math.max(p,q)<=tolerance)out.push({axis,start,end,from,to,offset:(p+q)/2,maxOffset:Math.max(p,q)});
  }
  return out;
 }
 function directedCorridor(ways,label){
  const grid=new Map(), links=new Map(), ends=new Map(), edges=[];
  const addEnd=(node,id,incoming)=>{
   if(!ends.has(node))ends.set(node,[]);
   ends.get(node).push({id,incoming});
  };
  const connect=(a,b,relative)=>{
   links.get(a).push([b,relative]);
   links.get(b).push([a,relative]);
  };
  for(const [id,oneway,grade,nodes] of ways){
   links.set(id,[]);
   addEnd(nodes[0][0],id,false);
   addEnd(nodes.at(-1)[0],id,true);
   for(let i=1;i<nodes.length;i++){
    const [u,...a]=nodes[i-1],[v,...b]=nodes[i],metres=length(a,b);
    if(metres<.1)continue;
    const axis={id:'road:osm:'+label,key:'road:osm:'+Math.min(u,v)+':'+Math.max(u,v),
     label,family:'road',a,b,metres,way:id,grade:grade.join('/'),oneway};
    insert(grid,axis);
    edges.push(axis);
   }
  }
  for(const entries of ends.values()){
   if(entries.length!==2||entries[0].id===entries[1].id||entries[0].incoming===entries[1].incoming)continue;
   connect(entries[0].id,entries[1].id,1);
  }
  for(const edge of edges){
   if(!edge.oneway)continue;
   const cos=Math.cos(edge.a[1]*R);
   const opposite=axis=>(edge.b[0]-edge.a[0])*(axis.b[0]-axis.a[0])*cos*cos+
    (edge.b[1]-edge.a[1])*(axis.b[1]-axis.a[1])<0;
   const hits=overlapping(edge.a,edge.b,grid,27,.992).filter(({axis})=>
    axis.way!==edge.way&&axis.grade===edge.grade&&axis.oneway&&opposite(axis));
   edge.pair=uniqueSpans(hits,0,1,2);
   for(const span of edge.pair){
    if((span.end-span.start)*edge.metres>=Math.min(10,edge.metres*.75))connect(edge.way,span.axis.way,-1);
   }
  }
  // A directed through route fixes the side consistently even when one
  // carriageway has more OSM way boundaries than the other.
  const side=new Map(), conflict=new Set();
  for(const id of [...links.keys()].sort((a,b)=>a-b)){
   if(side.has(id))continue;
   const component=[id]; side.set(id,1);
   let inconsistent=false;
   for(const way of component)for(const [other,relative] of links.get(way)){
    const sign=side.get(way)*relative;
    if(!side.has(other)){side.set(other,sign);component.push(other);}
    else if(side.get(other)!==sign)inconsistent=true;
   }
   if(inconsistent)for(const way of component)conflict.add(way);
  }
  for(const edge of edges){
   edge.canonical=conflict.has(edge.way)?[]:side.get(edge.way)===1?
    [{axis:edge,start:0,end:1,from:0,to:1}]:
    edge.pair.filter(({axis})=>side.get(axis.way)===1&&!conflict.has(axis.way)&&
     axis.pair.some(span=>span.axis===edge));
  }
  return grid;
 }
 function localRoads(refs){
  const grid=new Map();
  for(const ref of refs||[]){
   if(!['residential','unclassified','living_street','tertiary','secondary'].includes(ref.kind)||
      /^(?:[AM]\s?\d)/.test(ref.ref||'')||ref.oneway&&ref.oneway!=='no'||
      !ref.nodes||ref.nodes.length!==ref.coords?.length)continue;
   for(let i=1;i<ref.nodes.length;i++){
    let u=ref.nodes[i-1],v=ref.nodes[i],a=ref.coords[i-1],b=ref.coords[i];
    if(u>v)[u,v,a,b]=[v,u,b,a];
    const metres=length(a,b),edgeId='road:'+u+':'+v,key='public:'+edgeId;
    if(metres>=.1)insert(grid,{id:key,key,a,b,metres,edgeId,label:ref.name||ref.kind,independent:true});
   }
  }
  return grid;
 }
 function contributions(parts,classified,local,axes){
  const claims=[],evidence=[];
  for(const part of parts){
   if(part.coverageState==='ambiguous'){evidence.push(part);continue;}
   const {a,b}=part,metres=length(a,b);
   const labels=overlapping(a,b,classified,1,.992);
   const preferred=uniqueSpans(labels,0,1,.15);
   const hits=[];
   for(const {axis,start,end} of preferred){
    const {reference,directed,kind,id,label}=axis;
    // Where the directed public graph has a plausible road, that graph
    // decides the identity. An unclear carriageway stays evidence-only.
    const nearby=directed&&overlapping(a,b,directed,18,.992)
     .filter(hit=>hit.start<end&&hit.end>start);
    const useDirected=nearby?.length;
    const candidates=useDirected?nearby.filter(hit=>hit.maxOffset<=2):
     reference?overlapping(a,b,reference,14,.992):[];
    for(const hit of uniqueSpans(candidates,start,end)){
     if(!useDirected){
      hits.push({...hit,axis:{...hit.axis,id,key:'road:os:'+hit.axis.id,label,family:'road',roadClass:'A-road'}});
      continue;
     }
     for(const alias of hit.axis.canonical){
      const [lo,hi]=[hit.from,hit.to].sort((x,y)=>x-y);
      const first=Math.max(lo,alias.start),last=Math.min(hi,alias.end);
      if(first>=last)continue;
      const source=t=>hit.start+(hit.end-hit.start)*(t-hit.from)/(hit.to-hit.from);
      const [u,v]=hit.from<hit.to?[first,last]:[last,first];
      const axis=alias.axis;
      hits.push({axis:{id:axis.id,key:axis.key,a:axis.a,b:axis.b,metres:axis.metres,
       label:axis.label,family:axis.family,roadClass:kind},start:source(u),end:source(v),
       from:axisFraction(alias,u),to:axisFraction(alias,v)});
     }
    }
   }
   // Local roads require a coextensive, uniquely identified public edge.
   // The presence of classified evidence reserves that fraction for its
   // class even when the canonical reference is missing.
   if(!labels.length){
    for(const hit of uniqueSpans(overlapping(a,b,local,.65,.995))){
     const shared=axes.get(hit.axis.edgeId.slice(5));
     hits.push(shared&&length(shared.a,hit.axis.a)<.65&&length(shared.b,hit.axis.b)<.65?
      {...hit,axis:shared}:hit);
    }
   }
   let cursor=0;
   const preserve=end=>{
    if((end-cursor)*metres>.0001)evidence.push({...part,a:point(a,b,cursor),b:point(a,b,end),coverageState:'provisional',
     coverageReason:'corridor-identity-unverified'});
   };
   for(const {axis,start,end,from,to} of hits.sort((a,b)=>a.start-b.start)){
    if(end<=cursor)continue;
    if(start>cursor)preserve(start);
    const lo=Math.max(start,cursor),offset=(lo-start)/(end-start);
    claims.push({axis,from:from+(to-from)*offset,to,sourceMetres:(end-lo)*metres});
    cursor=end;
   }
   preserve(1);
  }
  return {claims,evidence};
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
  const compressedTiles=new Map(),tiles=new Map(),directedAxes=new Map();
  function retain(cache,key,value,limit){
   cache.delete(key);
   cache.set(key,value);
   if(cache.size>limit)cache.delete(cache.keys().next().value);
   return value;
  }
  async function directedReference(region,ref){
   const qualified=region+':'+ref;
   if(directedAxes.has(qualified))return retain(directedAxes,qualified,directedAxes.get(qualified),48);
   const bucket=(Number(ref.match(/\d+/)[0])+(ref.startsWith('M')?32:0))%64,key=region+'-'+bucket;
   if(!compressedTiles.has(key)){
    compressedTiles.set(key,request('./reference-network/driving-corridors-v1/'+key+'.json.gz',
     {signal:AbortSignal.timeout(5000)})
     .then(response=>response.ok?response.arrayBuffer():null)
     .catch(()=>null));
   }
   const source=retain(tiles,key,tiles.get(key)||compressedTiles.get(key).then(async bytes=>{
    if(!bytes)return null;
    const header=new Uint8Array(bytes,0,2),body=new Response(bytes);
    const data=await (header[0]===31&&header[1]===139?
     new Response(body.body.pipeThrough(new DecompressionStream('gzip'))):body).json();
    return data.version===1&&data.source==='OpenStreetMap contributors'?data.roads:null;
   }).catch(()=>null),12);
   const ways=(await source)?.[qualified];
   return retain(directedAxes,qualified,ways?directedCorridor(ways,qualified):null,48);
  }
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
  async function legacy(ledger,eligible,coverage){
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
  }
  legacy.prepare=async (route,mode)=>{
   if(!/^(driving|car|bus|motorcycling|truck)$/.test(mode)||route.source!=='saved match'||
      route.corrected||route.reviewedRoute||route.ownerRedraw)return null;
   const classified=new Map();
   for(const rows of Map.groupBy(route.roadMileageEvidence||[],row=>row.type+':'+row.region+':'+row.properties.road_ref).values()){
    const [{type:kind,region,properties:{road_ref:label}}]=rows;
    const directed=await directedReference(region,label);
    const grid=kind==='A-road'?await reference(label):null;
    const id='road:'+kind+':'+region+':'+label;
    for(const {geometry:{coordinates}} of rows)for(let i=1;i<coordinates.length;i++){
     const a=coordinates[i-1],b=coordinates[i],metres=length(a,b);
     if(metres>=.1&&metres<=5000)insert(classified,{a,b,metres,id,label,reference:grid,directed,kind});
    }
   }
   const local=localRoads(route.drivingReferences);
   return (parts,axes)=>contributions(parts,classified,local,axes);
  };
  return legacy;
 }
 return {create,evidence};
})();
if(typeof module!=='undefined')module.exports=RoadMileage;
