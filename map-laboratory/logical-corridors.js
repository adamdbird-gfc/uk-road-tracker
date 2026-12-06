/* Public corridor axes are selected before any archive is opened. The
 * derived ledger never feeds back into route matching or physical mileage. */
const LogicalCorridors=(()=>{
  const scale=111320, epsilon=1e-7, cell=.00025;
  const distance=(a,b)=>Math.hypot((b[0]-a[0])*scale*Math.cos((a[1]+b[1])*Math.PI/360),(b[1]-a[1])*scale);
  const point=(a,b,t)=>[a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t];
  const snap=t=>Math.max(0,Math.min(1,Math.round(t/epsilon)*epsilon));
  const pattern=/^(road|footway):(\d+:\d+):([0-9.]+):([0-9.]+)$/;
  const outside=new Set(['outside-index','reference-unavailable','reference-budget','ineligible-reference','tile-boundary']);
  function fraction(p,a,b){
    const c=Math.cos(a[1]*Math.PI/180)**2,x=b[0]-a[0],y=b[1]-a[1];
    return ((p[0]-a[0])*x*c+(p[1]-a[1])*y)/(x*x*c+y*y);
  }
  function tiles(a,b,pad){
    const dy=pad/scale,dx=dy/Math.max(.1,Math.cos(a[1]*Math.PI/180)),keys=[];
    for(let x=Math.floor((Math.min(a[0],b[0])-dx)/cell);x<=Math.floor((Math.max(a[0],b[0])+dx)/cell);x++)
      for(let y=Math.floor((Math.min(a[1],b[1])-dy)/cell);y<=Math.floor((Math.max(a[1],b[1])+dy)/cell);y++)keys.push(x+':'+y);
    return keys;
  }
  function union(spans){
    const result=[];
    for(const [a,b] of spans.map(([u,v])=>[snap(Math.min(u,v)),snap(Math.max(u,v))]).sort((x,y)=>x[0]-y[0])){
      if(b-a<epsilon*.9)continue;
      const last=result.at(-1);
      if(last&&a<=last[1]+epsilon*.1)last[1]=Math.max(last[1],b);
      else result.push([a,b]);
    }
    return result;
  }
  function difference(spans,past){
    const output=[];
    for(const [lo,hi] of spans){
      let at=lo;
      for(const [u,v] of past){
        if(v<=at+epsilon*.1)continue;
        if(u>=hi-epsilon*.1)break;
        if(u>at+epsilon*.1)output.push([at,u,false]);
        output.push([Math.max(at,u),Math.min(v,hi),true]);
        at=Math.min(v,hi);
        if(at>=hi-epsilon*.1)break;
      }
      if(at<hi-epsilon*.1)output.push([at,hi,false]);
    }
    return output;
  }
  function create(data){
    if(data?.schema!==1||data.version!=='logical-corridors-v1'||
      !/^[a-f0-9]{64}$/.test(data.referenceDigest)||!Array.isArray(data.corridors)||data.corridors.length>4000||
      !Array.isArray(data.aliases)||data.aliases.length>65000)throw Error('Unsupported logical corridor catalogue');
    const axes=new Map(),sources=new Map(),grid=new Map(), state=new Map();
    const classifiedAxes=new Map(),classifiedAliases=new Map(),roadAliases=new Map();
    for(const [id,label,edges] of data.corridors)for(const [key,a,b] of edges){
      if(axes.has(key)||!(distance(a,b)>0))throw Error('Invalid logical corridor axis');
      axes.set(key,{key,a,b,id,label,metres:distance(a,b)});
    }
    for(const [key,a,b,start,end,target,from,to,reason] of data.aliases){
      if(!axes.has(target)||!(end>start)||!(Math.abs(to-from)>epsilon))throw Error('Invalid corridor alias');
      if(!sources.has(key)){
        const source={key,a,b,spans:[]};
        sources.set(key,source);
        for(const tile of tiles(a,b,0)){
          if(!grid.has(tile))grid.set(tile,[]);
          grid.get(tile).push(source);
        }
      }
      sources.get(key).spans.push({start,end,axis:axes.get(target),from,to,reason});
    }
    for(const [key,ref,a,b] of data.classifiedAxes||[]){
      classifiedAxes.set(key,{key,id:'road:A-road:'+ref,label:ref.split(':').at(-1),
        a,b,metres:distance(a,b),family:'road'});
    }
    function loadAliases(rows,targets,aliases){
      for(const [key,a,b,start,end,target,from,to] of rows||[]){
        const axis=targets.get(target);
        if(!axis||!(end>start)||!(Math.abs(to-from)>epsilon))throw Error('Invalid road alias');
        if(!aliases.has(key))aliases.set(key,{a,b,spans:[]});
        aliases.get(key).spans.push({start,end,axis,from,to});
      }
    }
    loadAliases(data.roadAliases,axes,roadAliases);
    loadAliases(data.classifiedAliases,classifiedAxes,classifiedAliases);
    function* projectRoadClaim(claim,lookup){
      const {axis,from,to,sourceMetres}=claim;
      const key=axis.key.replace(/^public:road:/,'');
      const aliases=lookup.get(key);
      if(!aliases||distance(axis.a,aliases.a)>.65||distance(axis.b,aliases.b)>.65){
        yield claim;
        return;
      }
      const lo=Math.min(from,to),hi=Math.max(from,to),reverse=from>to;
      const projected=(a,b,axis,project)=>({axis,from:project(reverse?b:a),to:project(reverse?a:b),
        sourceMetres:sourceMetres*(b-a)/(hi-lo)});
      const identity=t=>t;
      let cursor=lo;
      for(const alias of aliases.spans){
        const start=Math.max(cursor,alias.start),end=Math.min(hi,alias.end);
        if(end-start<=epsilon)continue;
        if(start>cursor+epsilon)yield projected(cursor,start,axis,identity);
        yield projected(start,end,alias.axis,t=>alias.from+(t-alias.start)*(alias.to-alias.from)/(alias.end-alias.start));
        cursor=end;
      }
      if(hi>cursor+epsilon)yield projected(cursor,hi,axis,identity);
    }
    function* roadClaims(claim,includeClassified=true){
      for(const part of projectRoadClaim(claim,roadAliases)){
        if(includeClassified)yield* projectRoadClaim(part,classifiedAliases);
        else yield part;
      }
    }
    function locateSaved(part){
      if(part.coverageState!=='provisional'||!part.id.startsWith('saved:')||outside.has(part.coverageReason))return [];
      const length=distance(part.a,part.b);
      if(length<.4||length>10)return [];
      const nearby=new Set(tiles(part.a,part.b,.65).flatMap(k=>grid.get(k)||[]));
      const hits=[];
      for(const source of nearby){
        const u=fraction(source.a,part.a,part.b),v=fraction(source.b,part.a,part.b);
        // Perpendicular edges cannot supply a fractional correspondence.
        if(!Number.isFinite(u)||!Number.isFinite(v)||Math.abs(v-u)<1e-8)continue;
        const start=Math.max(0,Math.min(u,v)),end=Math.min(1,Math.max(u,v));
        if(end-start<.001)continue;
        const from=(start-u)/(v-u),to=(end-u)/(v-u);
        if(Math.abs(to-from)*distance(source.a,source.b)<(end-start)*length*.94)continue;
        if(Math.max(distance(point(part.a,part.b,start),point(source.a,source.b,from)),
           distance(point(part.a,part.b,end),point(source.a,source.b,to)))>.65)continue;
        hits.push({source,start,end,from,to});
      }
      hits.sort((a,b)=>a.start-b.start);
      return hits.some((h,i)=>i&&h.start<hits[i-1].end-1e-4)?[]:hits;
    }
    function projectedEndpoints(part,edge){
      const u=fraction(part.a,edge.a,edge.b),v=fraction(part.b,edge.a,edge.b);
      if(!Number.isFinite(u)||!Number.isFinite(v)||Math.abs(snap(u)-snap(v))<epsilon*.9)return null;
      if(Math.max(distance(part.a,point(edge.a,edge.b,snap(u))),
          distance(part.b,point(edge.a,edge.b,snap(v))))>.65)return null;
      return [snap(u),snap(v)];
    }
    function apply(coverage,route,mode){
      if(!route.onFoot||route.rail||route.ownerRedraw||route.corrected||route.removedEdges?.length||
         route.removedRoadIds?.size||route.reviewedRoute)return coverage;
      return attribute(coverage, mode, (record, novel, repeat, metrics) => {
        function project(part,target){
          const match=pattern.exec(part.id), axis=match?.[1]==='road'&&axes.get(match[2]);
          if(axis){
            const endpoints=projectedEndpoints(part,axis);
            if(endpoints&&record(axis,...endpoints))return;
          }
          const foot=match?.[1]==='footway'&&sources.get(match[2]);
          const endpoints=foot&&projectedEndpoints(part,foot);
          const hits=endpoints?[{source:foot,start:0,end:1,from:endpoints[0],to:endpoints[1]}]:locateSaved(part);
          const projected=[];
          for(const {source,start,end,from,to} of hits)for(const alias of source.spans){
            const lo=Math.max(Math.min(from,to),alias.start),hi=Math.min(Math.max(from,to),alias.end);
            if(hi-lo<=epsilon)continue;
            const at=t=>alias.from+(alias.to-alias.from)*(t-alias.start)/(alias.end-alias.start);
            const u=start+(end-start)*(lo-from)/(to-from),v=start+(end-start)*(hi-from)/(to-from);
            if(record(alias.axis,at(from<to?lo:hi),at(from<to?hi:lo)))projected.push([u,v]);
          }
          if(!projected.length){target.push(part);return;}
          const length=distance(part.a,part.b), portions=union(projected);
          metrics.sourceAxes++;
          metrics.mappedMetres+=portions.reduce((n,[a,b])=>n+(b-a)*length,0);
          for(const [from,to,used] of difference([[0,1]],portions))if(!used&&(to-from)*length>1e-4)
            target.push({...part,id:part.id+'@'+from+'-'+to,a:point(part.a,part.b,from),b:point(part.a,part.b,to)});
        }
        for(const part of coverage.novel)project(part,novel);
        for(const part of coverage.repeat)project(part,repeat);
      });
    }
    function attribute(coverage,mode,collect){
      const novel=[],repeat=[];
      const walk=new Map();
      const metrics={mappedMetres:0,projectedMetres:0,duplicateMetres:0,uniqueNew:0,modeNew:0,sourceAxes:0,logicalCorridors:0};
      function record(axis,from,to){
        const length=Math.abs(to-from)*axis.metres;
        if(!Number.isFinite(length))throw Error('Non-finite corridor fraction');
        if(length<.0001)return false;
        if(!walk.has(axis.key))walk.set(axis.key,{axis,ranges:[],direction:new Set()});
        const entry=walk.get(axis.key);
        entry.ranges.push([from,to]);entry.direction.add(from<to?'+':'−');
        metrics.projectedMetres+=length;
        return true;
      }
      collect(record,novel,repeat,metrics);
      let within=0;
      const roads={};
      const touched=new Set();
      for(const [k,{axis,ranges,direction}] of walk){
        const spans=union(ranges),old=state.get(k)||{axis,all:[],modes:new Map(),direction:new Map()};
        const modal=old.modes.get(mode)||[], metres=(a,b)=>(b-a)*axis.metres;
        within+=spans.reduce((n,[a,b])=>n+metres(a,b),0);
        for(const [a,b,seen] of difference(spans,old.all)){
          const line={id:axis.id+'@'+axis.key+':'+a.toFixed(7)+':'+b.toFixed(7),corridorId:axis.independent?undefined:axis.id,
            corridorLabel:axis.label,a:point(axis.a,axis.b,a),b:point(axis.a,axis.b,b),
            ...(axis.roadClass?{roadClass:axis.roadClass}:{}),
            modes:[mode],directions:[...direction].sort(),
            ...(axis.family==='rail'?{type:'rail',networkId:axis.edgeId,from:a,to:b,lineRef:axis.label,routeRelations:axis.relations}:{})};
          if(axis.roadClass){
            const totals=roads[axis.roadClass]??={newMetres:0,repeatedMetres:0};
            totals[seen?'repeatedMetres':'newMetres']+=metres(a,b);
          }
          if(seen)repeat.push(line);
          else{novel.push(line);metrics.uniqueNew+=metres(a,b);}
        }
        metrics.modeNew+=difference(spans,modal).reduce((n,[a,b,seen])=>n+(seen?0:metres(a,b)),0);
        old.all=union(old.all.concat(spans));
        old.modes.set(mode,union(modal.concat(spans)));
        old.direction.set(mode,new Set([...(old.direction.get(mode)||[]),...direction]));
        state.set(k,old);touched.add(axis.id);
      }
      metrics.logicalCorridors=touched.size;
      metrics.duplicateMetres=Math.max(0,metrics.projectedMetres-within);
      return {...coverage,novel,repeat,corridor:metrics,
        ...(Object.keys(roads).length?{roadIntervals:roads}:{}),
        ...(coverage.confidence?{confidence:{...coverage.confidence,
          provisionalDisplay:novel.concat(repeat).reduce((n,p)=>n+(p.coverageState?distance(p.a,p.b):0),0)}}:{})};
    }
    function snapshot(){
      let unique=0;
      const modeMetres={};
      const rows=[...state].sort(([a],[b])=>a.localeCompare(b)).map(([key,entry])=>{
        const axis=entry.axis,length=ranges=>ranges.reduce((n,[a,b])=>n+(b-a)*axis.metres,0);
        unique+=length(entry.all);
        for(const [mode,ranges] of entry.modes)modeMetres[mode]=(modeMetres[mode]||0)+length(ranges);
        return [axis.id,key,entry.all,Object.fromEntries([...entry.modes].sort()),
          Object.fromEntries([...entry.direction].sort().map(([m,d])=>[m,[...d].sort()]))];
      });
      return {version:data.version,referenceDigest:data.referenceDigest,corridors:new Set(rows.map(row=>row[0])).size,
        unique,modeMetres,rows};
    }
    function settle(claims,evidence,mode,metadata={}){
      return attribute({novel:[],repeat:[],links:[],accessLinks:[],held:[],...metadata},mode,(record,novel,repeat,metrics)=>{
        novel.push(...evidence);
        for(const {axis,from,to,sourceMetres} of claims)if(record(axis,from,to)){
          metrics.mappedMetres+=sourceMetres;
          metrics.sourceAxes++;
        }
      });
    }
    function splits(key,from,to) {
      return difference(union([[from,to]]),state.get(key)?.all||[]);
    }
    return {apply,settle,splits,axes,sources,roadClaims,snapshot,clear:()=>state.clear()};
  }
  return {create,union};
})();
if(typeof module!=='undefined')module.exports=LogicalCorridors;
