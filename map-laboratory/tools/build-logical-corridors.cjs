'use strict';

// Build only from immutable public reference ways. Journey data never enters
// corridor identity, axis selection or equivalence decisions.
const fs=require('node:fs');
const path=require('node:path');
const {gunzipSync}=require('node:zlib');
const {createHash}=require('node:crypto');
const unit=111320, cell=.00035;
const road=/^(primary|secondary|tertiary|unclassified|residential|living_street|road|pedestrian)$/;
const foot=/^(footway|cycleway)$/;
const name=r=>(r.name||'').trim().normalize('NFKC').toLowerCase();
const surface=r=>[r.layer||'0',r.level||'0',r.bridge==='yes',r.tunnel==='yes'].join('/')==='0/0/false/false' &&
  !['yes','room'].includes(r.indoor) && !['private','no','customers','destination'].includes(r.access) &&
  !['private','no'].includes(r.foot);
const key=(u,v)=>Math.min(u,v)+':'+Math.max(u,v);
const vector=(a,b)=>[(b[0]-a[0])*unit*Math.cos(a[1]*Math.PI/180),(b[1]-a[1])*unit];
const distance=(a,b)=>Math.hypot(...vector(a,b));
const point=(a,b,t)=>[a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t];
const rounded=t=>Math.round(t*1e7)/1e7;
const fraction=(a,b,p)=>{
  const [x,y]=vector(a,b),[u,v]=vector(a,p);
  return (x*u+y*v)/(x*x+y*y);
};
function* edges(way){
  for(let i=1;i<way.nodes.length;i++){
    let a=way.coords[i-1],b=way.coords[i],u=way.nodes[i-1],v=way.nodes[i];
    if(u>v)[a,b,u,v]=[b,a,v,u];
    const metres=distance(a,b);
    if(u!==v&&metres>=.15&&metres<=600)yield {id:key(u,v),a,b,u,v,way,metres};
  }
}
function* cells(a,b,padding){
  const x=padding/(unit*Math.max(.1,Math.cos(a[1]*Math.PI/180))),y=padding/unit;
  for(let i=Math.floor((Math.min(a[0],b[0])-x)/cell);i<=Math.floor((Math.max(a[0],b[0])+x)/cell);i++)
    for(let j=Math.floor((Math.min(a[1],b[1])-y)/cell);j<=Math.floor((Math.max(a[1],b[1])+y)/cell);j++)
      yield i+':'+j;
}
function fit(source,axis,limit){
  const {a,b}=source,[x,y]=vector(a,b),[u,v]=vector(axis.a,axis.b);
  if(Math.abs(x*u+y*v)<.94*source.metres*axis.metres)return null;
  const f=fraction(a,b,axis.a),t=fraction(a,b,axis.b);
  const start=Math.max(0,Math.min(f,t)),end=Math.min(1,Math.max(f,t));
  if((end-start)*source.metres<.12)return null;
  const from=(start-f)/(t-f),to=(end-f)/(t-f);
  const offset=Math.max(distance(point(a,b,start),point(axis.a,axis.b,from)),
    distance(point(a,b,end),point(axis.a,axis.b,to)));
  return offset<=limit?{axis,start,end,from,to,offset}:null;
}
function build(ways,referenceDigest){
  const roadEdges=new Map(),roadNodes=new Map(),walkNodes=new Map(),grid=new Map(),wayEdges=new Map();
  const append=(map,k,v)=>{if(!map.has(k))map.set(k,[]);map.get(k).push(v);};
  const sorted=[...ways].filter(surface).sort((a,b)=>a.id-b.id);
  for(const way of sorted){
    const parts=[...edges(way)];wayEdges.set(way.id,parts);
    for(const e of parts){
      if(road.test(way.kind)&&name(way)&&!roadEdges.has(e.id)){
        roadEdges.set(e.id,e);
        for(const n of [e.u,e.v])append(roadNodes,n,e);
        for(const k of cells(e.a,e.b,0))append(grid,k,e);
      }
      if(foot.test(way.kind))for(const n of [e.u,e.v])append(walkNodes,n,e);
    }
  }
  const groupOf=new Map(),groups=new Map();
  for(const first of roadEdges.values()){
    if(groupOf.has(first.id))continue;
    const queue=[first],seen=new Set([first.id]);
    for(let i=0;i<queue.length;i++)for(const node of [queue[i].u,queue[i].v]){
      const adjacent=(roadNodes.get(node)||[]).filter(e=>name(e.way)===name(first.way));
      // A genuine fork is a boundary between selectable corridors.
      if(adjacent.length!==2)continue;
      for(const e of adjacent)if(!seen.has(e.id)){seen.add(e.id);queue.push(e);}
    }
    const id='street:'+queue.map(e=>e.id).sort()[0];
    groups.set(id,{label:first.way.name,edges:queue});
    for(const e of queue)groupOf.set(e.id,id);
  }
  function attachment(origin,group,source){
    const queue=[[origin,0,0]],seen=new Set([origin]);
    for(let i=0;i<queue.length&&i<48;i++){
      const [n,metres,hops]=queue[i];
      if((roadNodes.get(n)||[]).some(e=>groupOf.get(e.id)===group))return true;
      if(hops>=4)continue;
      for(const e of walkNodes.get(n)||[]){
        const other=e.u===n?e.v:e.u;
        if(e.way===source||seen.has(other)||metres+e.metres>24)continue;
        seen.add(other);queue.push([other,metres+e.metres,hops+1]);
      }
    }
    return false;
  }
  const aliases=[],used=new Set();
  for(const way of sorted){
    const explicit=way.footway==='sidewalk';
    if(!foot.test(way.kind)||way.footway==='crossing'||way.kind==='cycleway'&&!explicit)continue;
    const portions=[],scores=new Map();
    for(const e of wayEdges.get(way.id)){
      const nearby=new Set([...cells(e.a,e.b,12)].flatMap(k=>grid.get(k)||[]));
      const matches=[];
      for(const axis of nearby){
        if(axis.way.kind==='pedestrian'||name(way)&&name(way)!==name(axis.way))continue;
        const f=fit(e,axis,explicit?12:7);
        if(f)matches.push({...f,group:groupOf.get(axis.id)});
      }
      portions.push([e,matches]);
      for(const group of new Set(matches.map(f=>f.group))){
        let end=0,covered=0;
        for(const f of matches.filter(f=>f.group===group).sort((a,b)=>a.start-b.start)){
          covered+=Math.max(0,f.end-Math.max(end,f.start));
          end=Math.max(end,f.end);
        }
        scores.set(group,(scores.get(group)||0)+e.metres*covered);
      }
    }
    const ranked=[...scores].sort((a,b)=>b[1]-a[1]||a[0].localeCompare(b[0]));
    if(!ranked.length)continue;
    const [[group,supported],rival]=ranked;
    const length=wayEdges.get(way.id).reduce((n,e)=>n+e.metres,0);
    if(supported<(explicit?5:15)||supported<length*(explicit?.25:.67)||rival&&rival[1]>supported*.55)continue;
    const u=attachment(way.nodes[0],group,way),v=attachment(way.nodes.at(-1),group,way);
    const tagged=groups.get(group).edges.some(e=>['both','separate','yes','left','right'].includes(e.way.sidewalk));
    if(!explicit&&!(u&&v||(u||v)&&tagged))continue;
    for(const [e,candidates] of portions){
      const same=candidates.filter(f=>f.group===group);
      const marks=[...new Set(same.flatMap(f=>[f.start,f.end]))].sort((a,b)=>a-b);
      for(let i=1;i<marks.length;i++){
        const lo=marks[i-1],hi=marks[i];
        if((hi-lo)*e.metres<.12)continue;
        const f=same.filter(f=>f.start<=lo+1e-9&&f.end>=hi-1e-9)
          .sort((a,b)=>a.offset-b.offset||a.axis.id.localeCompare(b.axis.id))[0];
        if(!f||candidates.some(g=>g.group!==group&&g.start<hi&&g.end>lo&&g.offset<=f.offset+1.5))continue;
        const at=t=>f.from+(f.to-f.from)*(t-f.start)/(f.end-f.start);
        aliases.push([e.id,e.a,e.b,rounded(lo),rounded(hi),f.axis.id,rounded(at(lo)),rounded(at(hi)),
          explicit?'mapped-sidewalk':'street-frontage-topology']);
        used.add(group);
      }
    }
  }
  const corridors=[...used].sort().map(id=>{
    const {label,edges}=groups.get(id);
    return [id,label,edges.map(e=>[e.id,e.a,e.b]).sort((a,b)=>a[0].localeCompare(b[0]))];
  });
  return {schema:1,version:'logical-corridors-v1',referenceDigest,
    attribution:'© OpenStreetMap contributors',license:'ODbL-1.0',corridors,
    aliases:aliases.sort((a,b)=>a[0].localeCompare(b[0])||a[3]-b[3])};
}
if(require.main===module){
  const [directory,dest]=process.argv.slice(2);
  if(!directory||!dest)throw Error('Usage: node build-logical-corridors.cjs PUBLIC_CONFIDENCE_PACK OUTPUT.json');
  const hash=createHash('sha256'),ways=new Map();
  const data=fs.readFileSync(path.join(directory,'index.json')), index=JSON.parse(data);
  if(index.profile!=='confidence-v1')throw Error('Expected the public confidence-v1 reference pack');
  hash.update(data);
  for(const key of index.tiles.slice().sort()){
    if(!/^-?\d+_-?\d+$/.test(key))throw Error('Invalid reference tile key');
    const bytes=fs.readFileSync(path.join(directory,key+'.json.gz'));
    hash.update(bytes);
    for(const way of JSON.parse(gunzipSync(bytes)))ways.set(way.id,way);
  }
  const result=build(ways.values(),hash.digest('hex'));
  fs.writeFileSync(dest,JSON.stringify(result)+'\n');
  process.stdout.write(JSON.stringify({inputWays:ways.size,corridors:result.corridors.length,
    aliases:result.aliases.length,referenceDigest:result.referenceDigest})+'\n');
}
module.exports={build};
