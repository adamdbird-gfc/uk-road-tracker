/* A rail record supplies timing context only. Walking geometry comes from
 * the selected journey plus the explicit public station entrance graph. */
const RailTransition = (() => {
  const M = 111320;
  const valid = p => Array.isArray(p) && p.length === 2 && p.every(Number.isFinite);
  const distance = (a,b) => Math.hypot((a[0]-b[0])*M*Math.cos((a[1]+b[1])*Math.PI/360),(a[1]-b[1])*M);
  const lerp = (a,b,t) => [a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t];

  function offset(p,a,b) {
    const scale = Math.cos(p[1]*Math.PI/180);
    const x=(p[0]-a[0])*scale,y=p[1]-a[1],u=(b[0]-a[0])*scale,v=b[1]-a[1];
    const t=Math.max(0,Math.min(1,(x*u+y*v)/(u*u+v*v||1)));
    return distance(p,lerp(a,b,t));
  }

  function follows(a,b,edges) {
    const samples = Math.max(1,Math.ceil(distance(a,b)/3));
    for(let k=0;k<=samples;k++) {
      const p=lerp(a,b,k/samples);
      if(!edges.some(edge=>offset(p,edge.a,edge.b)<=1))return false;
    }
    return true;
  }

  function entranceOnApproach(line,entrances,refs,arrival) {
    const indoor=[],outside=[];
    for(const ref of refs) {
      if(!ref.nodes||!ref.coords?.every(valid))continue;
      if(ref.indoor!=='yes'&&(ref.tunnel==='yes'||Number(ref.layer)<0))continue;
      const edges=ref.indoor==='yes'?indoor:outside;
      for(let i=1;i<ref.coords.length;i++)
        edges.push({a:ref.coords[i-1],b:ref.coords[i],nodes:[ref.nodes[i-1],ref.nodes[i]]});
    }
    if(!indoor.length)return null;
    const candidates=[];
    for(const entrance of entrances) {
      if((entrance.exitOnly&&!arrival)||distance(line.at(-1),entrance.point)>150)continue;
      const enters=indoor.filter(edge=>edge.nodes.includes(entrance.id));
      const approaches=outside.filter(edge=>edge.nodes.includes(entrance.id));
      if(!enters.length||!approaches.length)continue;
      for(let i=1;i<line.length-2;i++) {
        if(distance(line[i],entrance.point)>.75||!follows(line[i-1],line[i],approaches)||
           !follows(line[i],line[i+1],enters))continue;
        let walked=0;
        for(let j=i+1;j<line.length&&walked<12;j++){
          if(!follows(line[j-1],line[j],indoor))break;
          walked+=distance(line[j-1],line[j]);
        }
        if(walked>=12)candidates.push({point:entrance.point,index:i});
      }
    }
    return candidates.length===1?candidates[0]:null;
  }

  // A transfer can start at an entrance, record a short interior
  // retrace, then leave at the same door. Keep the street continuation.
  function sampledAlong(points,edges) {
    return points.slice(1).every((b,k)=>follows(points[k],b,edges));
  }

  function entranceRetrace(line,entrances,refs) {
    const doors=entrances.filter(item=>distance(line[0],item.point)<=.75);
    if(doors.length!==1)return null;
    const [door]=doors;
    const interior=refs.filter(ref=>ref.indoor==='yes'||ref.kind==='steps'&&Number(ref.layer)<0);
    const exterior=refs.filter(ref=>ref.indoor!=='yes'&&(!ref.layer||ref.layer==='0')&&ref.tunnel!=='yes');
    const incident=ways=>ways.filter(ref=>ref.nodes?.includes(door.id)).flatMap(ref=>
      ref.coords.slice(1).map((b,i)=>({a:ref.coords[i],b})));
    const inside=incident(interior),outside=incident(exterior);
    if(!inside.length||!outside.length||!follows(line[0],line[1],inside))return null;
    let walked=0;
    for(let i=1;i<Math.min(45,line.length-2);i++){
      walked+=distance(line[i-1],line[i]);
      if(walked>110)break;
      if(walked<16||distance(line[i],door.point)>.75||!follows(line[i],line[i+1],outside))continue;
      const rise=line.slice(0,Math.floor(i/2)+1);
      const returning=line.slice(Math.ceil(i/2),i+1).toReversed();
      const edges=points=>points.slice(1).map((b,k)=>({a:points[k],b}));
      if(sampledAlong(rise,edges(returning))&&sampledAlong(returning,edges(rise)))
        return {index:i,point:door.point};
    }
    return null;
  }

  function arrivalRetrace(line,raw,entrances,refs) {
    if(raw?.length<4||!raw.slice(0,3).every(valid)||
       distance(raw[0],raw[2])>4||distance(raw[0],raw[1])<50||
       distance(raw[0],line[0])>5)return null;
    const indoorNodes=new Set(refs.filter(ref=>ref.indoor==='yes').flatMap(ref=>ref.nodes||[]));
    const stationDoors=entrances.filter(door=>indoorNodes.has(door.id));
    for(let end=Math.min(120,line.length-3);end>=10;end--){
      if(distance(line[end],raw[2])>5)continue;
      const mid=Math.floor(end/2);
      const prefix=line.slice(0,end+1);
      if(prefix.some((p,i)=>distance(p,prefix[end-i])>5)||
         distance(line[mid],raw[1])>30||
         !stationDoors.some(door=>prefix.some(p=>distance(p,door.point)<1)))continue;
      return {index:end,point:line[end]};
    }
    return null;
  }

  function apply(route,context,entrances) {
    if(!route.onFoot||route.corrected||route.source!=='saved match'||
       route.parts.length!==1||!entrances.length)return route;
    const [line]=route.parts,refs=route.independentRoadReferences||[];
    if(line.length<4||!line.every(valid))return route;
    const out=context.railAfter?entranceOnApproach(line,entrances,refs,false):null;
    const back=context.railBefore?entranceOnApproach(line.toReversed(),entrances,refs,true):null;
    const retrace=context.railBefore&&!back&&route.sourceType==='timeline_import'?
      entranceRetrace(line,entrances,refs)||arrivalRetrace(line,route.recorded?.[0],entrances,refs):null;
    const first=back?line.length-1-back.index:(retrace?.index??0),last=out?out.index:line.length-1;
    if((!out&&!back&&!retrace)||last<=first)return route;
    const surface=line.slice(first,last+1);
    if(back)surface[0]=back.point;
    if(out)surface[surface.length-1]=out.point;
    const marks=[];
    if(back)marks.push({point:back.point,label:'Likely transfer from rail'});
    if(retrace){
      surface[0]=retrace.point;
      marks.push({point:retrace.point,label:'Likely transfer from rail',kind:'arrival-retrace'});
    }
    if(out)marks.push({point:out.point,label:'Likely transfer to rail'});
    return {...route,surfaceParts:[surface],railTransitions:marks};
  }

  function contains(point, area) {
    const [x,y]=point,[west,south,east,north]=area.bounds;
    if(x<west||x>east||y<south||y>north)return false;
    const inRing=ring=>{
      let inside=false;
      for(let i=1;i<ring.length;i++){
        const [a,b]=ring[i-1],[c,d]=ring[i];
        if((b>y)!==(d>y)&&x<a+(c-a)*(y-b)/(d-b))inside=!inside;
      }
      return inside;
    };
    return inRing(area.rings[0])&&!area.rings.slice(1).some(inRing);
  }

  // A complete transfer can be mapped around the outside of the station
  // by a street matcher. Require the retained observations and the path
  // between them to stay in one mapped station area, with a small boundary
  // tolerance. A mapped public through path still takes precedence.
  function internalStationTransfer(route,areas) {
    const line=route.recorded?.length===1?route.recorded[0]:null;
    if(!line||line.length<2||!line.every(valid))return route;
    const length=line.slice(1).reduce((sum,b,i)=>sum+distance(line[i],b),0);
    if(length>450)return route;
    const near=(p,area,limit)=>contains(p,area)||area.rings[0].slice(1)
      .some((b,i)=>offset(p,area.rings[0][i],b)<=limit);
    const samples=line.slice(1).flatMap((b,i)=>{
      const a=line[i],steps=Math.ceil(distance(a,b)/6);
      return Array.from({length:steps},(_,j)=>lerp(a,b,j/steps));
    }).concat([line.at(-1)]);
    const witnessed=areas.filter(area=>line.some(p=>contains(p,area)));
    if(!witnessed.length)return route;
    const publicWays=(route.independentRoadReferences||[]).filter(ref=>
      ref.indoor!=='yes'&&ref.access!=='private'&&ref.access!=='no'&&
      ref.tunnel!=='yes'&&Number(ref.layer||0)>=0);
    const edges=publicWays.flatMap(ref=>ref.coords.slice(1).map((b,i)=>({a:ref.coords[i],b})));
    if(sampledAlong(line,edges))return route;
    const internal=witnessed.some(area=>samples.every(p=>near(p,area,8)));
    // A short boundary-to-boundary transfer with no observed street
    // approach can remain unresolved when the covered footprint is partial.
    const uncertain=!internal&&line.length===2&&length<=220&&witnessed.some(area=>
      samples.every(p=>near(p,area,42))&&
      line.every(p=>contains(p,area)||edges.every(edge=>offset(p,edge.a,edge.b)>4)));
    if(!internal&&!uncertain)return route;
    const stationAreaMetres=route.parts.reduce((sum,part)=>sum+
      part.slice(1).reduce((n,b,i)=>n+distance(part[i],b),0),0);
    return {...route,surfaceParts:[],stationAreaParts:route.parts,stationAreaMetres,
      stationAreaReason:internal?'internal-station-transfer':'unresolved-station-transfer'};
  }

  function clipStationAreas(route,areas,stationTransfer=false) {
    if(!route.onFoot||route.corrected||route.removedRoadIds?.size||route.source!=='saved match'||
       route.sourceType!=='timeline_import'&&!stationTransfer)return route;
    const fixes=(route.recorded||[]).flat().filter(valid);
    const witnessed=areas.filter(area=>fixes.some(p=>contains(p,area)));
    if(!witnessed.length)return route;
    const publicWays=(route.independentRoadReferences||[]).filter(ref=>
      ref.indoor!=='yes'&&ref.access!=='no'&&ref.access!=='private'&&
      (ref.bridge==='yes'||ref.kind==='pedestrian'||ref.kind==='path'||
       ref.kind==='footway'&&ref.footway==='sidewalk')&&
      ref.coords?.length>=2&&witnessed.some(area=>[ref.coords[0],ref.coords.at(-1)]
       .every(endpoint=>!contains(endpoint,area)&&
        fixes.some(fix=>!contains(fix,area)&&distance(fix,endpoint)<=25))));
    const publicEdges=publicWays.flatMap(ref=>ref.coords.slice(1).map((b,i)=>({a:ref.coords[i],b})));
    const parts=[],stationAreaParts=[];
    let held=0;
    for(const line of route.surfaceParts||route.parts){
      let part=[];
      for(let i=1;i<line.length;i++){
        const a=line[i-1],b=line[i],dx=b[0]-a[0],dy=b[1]-a[1],cuts=[0,1];
        const candidates=witnessed.filter(({bounds:[w,s,e,n]})=>
          Math.max(a[0],b[0])>=w&&Math.min(a[0],b[0])<=e&&
          Math.max(a[1],b[1])>=s&&Math.min(a[1],b[1])<=n);
        for(const {rings} of candidates)for(const ring of rings)for(let j=1;j<ring.length;j++){
          const c=ring[j-1],d=ring[j],ux=d[0]-c[0],uy=d[1]-c[1];
          const determinant=dx*uy-dy*ux;
          if(!determinant)continue;
          const x=c[0]-a[0],y=c[1]-a[1];
          const t=(x*uy-y*ux)/determinant, u=(x*dy-y*dx)/determinant;
          if(t>0&&t<1&&u>=0&&u<=1)cuts.push(t);
        }
        cuts.sort((x,y)=>x-y);
        for(let j=1;j<cuts.length;j++){
          const lo=cuts[j-1],hi=cuts[j];
          if(hi-lo<1e-7)continue;
          if(candidates.some(area=>contains(lerp(a,b,(lo+hi)/2),area))&&
             !follows(lerp(a,b,lo),lerp(a,b,hi),publicEdges)){
            held+=(hi-lo)*distance(a,b);
            stationAreaParts.push([lerp(a,b,lo),lerp(a,b,hi)]);
            if(part.length>1)parts.push(part);
            part=[];
          }else {
            if(!part.length)part.push(lo===0?a:lerp(a,b,lo));
            part.push(hi===1?b:lerp(a,b,hi));
          }
        }
      }
      if(part.length>1)parts.push(part);
    }
    if(!held)return route;
    return {...route,surfaceParts:parts,stationAreaParts,stationAreaMetres:held};
  }

  function sameStationTransfer(journey) {
    if(journey?.source?.type!=='android_activity_capture')return false;
    const stops=Array.isArray(journey.stops)?journey.stops:[];
    const station=role=>stops.find(stop=>stop.role===role&&stop.kind==='station'&&
      stop.identity?.position_supported&&stop.classification==='supported')?.place_id;
    const departure=station('departure');
    return Boolean(departure&&departure===station('arrival'));
  }

  function create(request=fetch,url='./reference-network/v1/station-entrances.json',
    areaUrl='./reference-network/v1/station-areas.json') {
    let cached, areas;
    return async (route,context,journey)=>{
      if(!route.onFoot||route.corrected||route.removedRoadIds?.size||
         !route.independentRoadReferences?.length)return route;
      if((context?.railBefore||context?.railAfter)&&
         route.independentRoadReferences.some(ref=>ref.indoor==='yes')){
        cached??=request(url,{signal:AbortSignal.timeout(5000)}).then(async response=>{
          if(!response.ok)return [];
          const data=await response.json();
          return data.schema===1&&Array.isArray(data.entrances)?data.entrances.filter(e=>
            Number.isSafeInteger(e.id)&&valid(e.point)):[];
        }).catch(()=>[]);
        route=apply(route,context,await cached);
      }
      const stationTransfer=sameStationTransfer(journey);
      if(route.railTransitions?.length||(!context?.railBefore&&!context?.railAfter&&!stationTransfer)||
         route.sourceType!=='timeline_import'&&!stationTransfer||route.source!=='saved match')return route;
      areas??=request(areaUrl,{signal:AbortSignal.timeout(5000)}).then(async response=>{
        if(!response.ok)return [];
        const data=await response.json();
        return data.schema===1&&Array.isArray(data.areas)?data.areas.filter(area=>
          area.bounds?.length===4&&area.bounds.every(Number.isFinite)&&
          area.rings?.length&&area.rings.every(ring=>ring.length>3&&ring.every(valid))):[];
      }).catch(()=>{areas=undefined;return [];});
      const footprints=await areas;
      const classified=internalStationTransfer(route,footprints);
      return classified===route?clipStationAreas(route,footprints,stationTransfer):classified;
    };
  }
  return {apply,create,clipStationAreas,internalStationTransfer};
})();
if(typeof module!=='undefined')module.exports=RailTransition;
