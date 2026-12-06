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
const grade=r=>r.bridge==='yes'?'bridge:'+(r.layer||'0'):
  (!r.layer||r.layer==='0')&&r.tunnel!=='yes'?'surface':null;
const publicWay=r=>grade(r)&&(!r.level||r.level==='0')&&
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
function fit(source,axis,limit,requireParallel=true){
  const {a,b}=source,[x,y]=vector(a,b),[u,v]=vector(axis.a,axis.b);
  if(requireParallel&&Math.abs(x*u+y*v)<.94*source.metres*axis.metres)return null;
  const f=fraction(a,b,axis.a),t=fraction(a,b,axis.b);
  const start=Math.max(0,Math.min(f,t)),end=Math.min(1,Math.max(f,t));
  if(!(end>start)||(end-start)*source.metres<.12)return null;
  const from=(start-f)/(t-f),to=(end-f)/(t-f);
  const offset=Math.max(distance(point(a,b,start),point(axis.a,axis.b,from)),
    distance(point(a,b,end),point(axis.a,axis.b,to)));
  return offset<=limit?{axis,start,end,from,to,offset}:null;
}
function classifiedRoadAliases(ways, directory){
  const grid=new Map(), candidates=new Map(), references=new Map();
  for(const way of ways){
    if(!/^(primary|secondary)$/.test(way.kind)||!name(way)||grade(way)!=='surface'||
       ['yes','1','-1'].includes(way.oneway))continue;
    const parts=[...edges(way)];
    if(parts.reduce((n,e)=>n+e.metres,0)<20)continue;
    candidates.set(way.id,parts);
    for(const edge of parts)for(const k of cells(edge.a,edge.b,5)){
      if(!grid.has(k))grid.set(k,[]);
    }
  }
  for(const file of fs.readdirSync(directory).filter(n=>/^GB-A\d+\.json$/.test(n)).sort()){
    const data=JSON.parse(fs.readFileSync(path.join(directory,file)));
    if(data.source!=='OS Open Roads'||!/^GB:A\d+$/.test(data.id))continue;
    for(const [i,coords] of data.paths.entries())for(let j=1;j<coords.length;j++){
      const a=coords[j-1],b=coords[j],metres=distance(a,b);
      if(metres<.1||metres>1200)continue;
      const key='road:os:'+data.id+':'+i+':'+j;
      const axis={a,b,metres,key,ref:data.id};
      for(const tile of cells(a,b,0))if(grid.has(tile))grid.get(tile).push(axis);
    }
  }
  const output=[];
  for(const parts of candidates.values()){
    const matches=parts.map(edge=>{
      const nearby=new Set([...cells(edge.a,edge.b,5)].flatMap(k=>grid.get(k)||[]));
      return [edge,[...nearby].map(axis=>fit(edge,axis,5)).filter(Boolean)];
    });
    const selected=[];
    for(const [edge,hits] of matches){
      const cuts=[...new Set(hits.flatMap(hit=>[hit.start,hit.end]))].sort((a,b)=>a-b);
      for(let i=1;i<cuts.length;i++){
        const lo=cuts[i-1],hi=cuts[i];
        const [best,rival]=hits.filter(hit=>hit.start<=lo&&hit.end>=hi).sort((a,b)=>a.offset-b.offset);
        if(!best||(hi-lo)*edge.metres<.1||rival&&rival.offset-best.offset<1)continue;
        const at=t=>best.from+(best.to-best.from)*(t-best.start)/(best.end-best.start);
        selected.push({edge,lo,hi,axis:best.axis,from:at(lo),to:at(hi)});
      }
    }
    const labels=new Set(selected.map(item=>item.axis.ref));
    const supported=selected.reduce((sum,{edge,lo,hi})=>sum+edge.metres*(hi-lo),0);
    const length=parts.reduce((sum,e)=>sum+e.metres,0);
    if(labels.size!==1||supported<Math.max(17,length*.82))continue;
    for(const {edge,lo,hi,axis,from,to} of selected){
      references.set(axis.key,[axis.key,axis.ref,axis.a,axis.b]);
      output.push([edge.id,edge.a,edge.b,rounded(lo),rounded(hi),axis.key,rounded(from),rounded(to)]);
    }
  }
  return {classifiedAxes:[...references.values()].sort(([a],[b])=>a.localeCompare(b)),
    classifiedAliases:output.sort((a,b)=>a[0].localeCompare(b[0])||a[3]-b[3])};
}
function build(ways,referenceDigest){
  const roadEdges=new Map(),roadNodes=new Map(),walkNodes=new Map(),grid=new Map(),wayEdges=new Map();
  const append=(map,k,v)=>{if(!map.has(k))map.set(k,[]);map.get(k).push(v);};
  const sorted=[...ways].filter(publicWay).sort((a,b)=>a.id-b.id);
  for(const way of sorted){
    const parts=[...edges(way)];wayEdges.set(way.id,parts);
    for(const e of parts){
      if(road.test(way.kind)&&name(way)&&!roadEdges.has(e.id)){
        roadEdges.set(e.id,e);
        for(const n of [e.u,e.v])append(roadNodes,n,e);
        for(const k of cells(e.a,e.b,0))append(grid,k,e);
      }
      if(foot.test(way.kind)||way.kind==='service'||road.test(way.kind))
        for(const n of [e.u,e.v])append(walkNodes,n,e);
    }
  }
  const groupOf=new Map(),groups=new Map();
  for(const first of roadEdges.values()){
    if(groupOf.has(first.id))continue;
    const queue=[first],seen=new Set([first.id]);
    for(let i=0;i<queue.length;i++)for(const node of [queue[i].u,queue[i].v]){
      const adjacent=(roadNodes.get(node)||[]).filter(e=>name(e.way)===name(first.way)&&grade(e.way)===grade(first.way));
      // A genuine fork is a boundary between selectable corridors.
      if(adjacent.length!==2)continue;
      for(const e of adjacent)if(!seen.has(e.id)){seen.add(e.id);queue.push(e);}
    }
    const id='street:'+queue.map(e=>e.id).sort()[0];
    groups.set(id,{label:first.way.name,edges:queue});
    for(const e of queue)groupOf.set(e.id,id);
  }
  function attachment(origin,group,source,fromGroup,bridgeApproach=false){
    const queue=[[origin,0,0]],seen=new Set([origin]);
    for(let i=0;i<queue.length&&i<90;i++){
      const [n,metres,hops]=queue[i];
      if((roadNodes.get(n)||[]).some(e=>groupOf.get(e.id)===group))return true;
      if(hops>=6)continue;
      for(const e of walkNodes.get(n)||[]){
        const other=e.u===n?e.v:e.u;
        const sameStructure=grade(e.way)===grade(source);
        if(e.way===source||fromGroup&&groupOf.get(e.id)===fromGroup||
           !sameStructure&&!(bridgeApproach&&grade(e.way)==='surface')||
           seen.has(other)||metres+e.metres>38)continue;
        seen.add(other);queue.push([other,metres+e.metres,hops+1]);
      }
    }
    return false;
  }
  const aliases=[],roadAliases=[],used=new Set();
  const directed=edge=>['yes','1','-1'].includes(edge.way.oneway);
  const orientation=edge=>(edge.way.nodes.indexOf(edge.u)<edge.way.nodes.indexOf(edge.v)?1:-1)*
    (edge.way.oneway==='-1'?-1:1);
  const groupEnds=new Map([...groups].map(([id,group])=>{
    const counts=new Map();
    for(const e of group.edges)for(const [n,p] of [[e.u,e.a],[e.v,e.b]]){
      const prior=counts.get(n);
      counts.set(n,{p,degree:(prior?.degree||0)+1});
    }
    return [id,new Map([...counts].filter(([,item])=>item.degree===1).map(([n,item])=>[n,item.p]))];
  }));
  function sharedForkEnds(id,peer){
    const a=groupEnds.get(id),b=groupEnds.get(peer);
    const common=[...a].filter(([n])=>b.has(n));
    return common.length===2&&distance(common[0][1],common[1][1])>=22;
  }
  const paired=new Map();
  for(const [id,group] of groups){
    const matches=new Map(),commonEnds=new Map();
    for(const edge of group.edges.filter(directed)){
      const nearby=new Set([...cells(edge.a,edge.b,18)].flatMap(k=>grid.get(k)||[]));
      const [x,y]=vector(edge.a,edge.b);
      for(const axis of nearby){
        const peer=groupOf.get(axis.id);
        if(peer===id||!directed(axis)||name(axis.way)!==name(edge.way)||axis.way.kind!==edge.way.kind||
           grade(axis.way)!==grade(edge.way))continue;
        if(!commonEnds.has(peer))commonEnds.set(peer,sharedForkEnds(id,peer));
        const [u,v]=vector(axis.a,axis.b);
        const alignment=commonEnds.get(peer) ? .96 : .985;
        if((x*u+y*v)*orientation(edge)*orientation(axis)>-alignment*edge.metres*axis.metres)continue;
        const result=fit(edge,axis,18);
        if(result)append(matches,peer,{...result,edge});
      }
    }
    const qualified=[];
    const groupLength=group.edges.reduce((sum,e)=>sum+e.metres,0);
    for(const [peer,spans] of matches){
      const total=spans.reduce((n,f)=>n+(f.end-f.start)*f.edge.metres,0);
      const peerLength=groups.get(peer).edges.reduce((sum,e)=>sum+e.metres,0);
      const fork=commonEnds.get(peer);
      if(total<Math.max(30,Math.min(groupLength,peerLength)*(fork ? .60 : .67)))continue;
      const onBridge=grade(spans[0].edge.way)!=='surface';
      // The two lanes can meet at a mapped crossing on the deck or at
      // a joined approach. Require distinct ends before sharing a deck.
      const minimumSeparation=onBridge?Math.min(120,Math.min(groupLength,peerLength)*.5):22;
      const peerNodes=new Set(groups.get(peer).edges.flatMap(e=>[e.u,e.v]));
      const common=group.edges.filter(e=>peerNodes.has(e.u)||peerNodes.has(e.v));
      let first;
      const endpoints=onBridge?group.edges:spans.map(span=>span.edge).concat(common);
      const connected=fork||endpoints.some(edge=>[[edge.u,edge.a],[edge.v,edge.b]].some(([n,p])=>{
        if(first&&distance(first,p)<minimumSeparation)return false;
        if(!attachment(n,peer,edge.way,id,onBridge))return false;
        if(first)return true;
        first=p;
        return false;
      }));
      if(connected)qualified.push({peer,spans});
    }
    if(qualified.length===1)paired.set(id,qualified[0]);
  }
  for(const [id,{peer,spans}] of paired){
    if(id<=peer||paired.get(peer)?.peer!==id)continue;
    for(const [edge,options] of Map.groupBy(spans,span=>span.edge)){
      const marks=[...new Set(options.flatMap(f=>[f.start,f.end]))].sort((a,b)=>a-b);
      for(let i=1;i<marks.length;i++){
        const lo=marks[i-1],hi=marks[i];
        if((hi-lo)*edge.metres<.12)continue;
        const [best,rival]=options.filter(f=>f.start<=lo&&f.end>=hi).sort((a,b)=>a.offset-b.offset);
        if(!best||rival&&rival.offset-best.offset<.5)continue;
        const at=t=>best.from+(best.to-best.from)*(t-best.start)/(best.end-best.start);
        roadAliases.push([edge.id,edge.a,edge.b,rounded(lo),rounded(hi),best.axis.id,rounded(at(lo)),rounded(at(hi)),
          'connected-opposing-carriageways']);
        used.add(peer);
      }
    }
  }
  for(const way of sorted){
    const explicit=way.footway==='sidewalk';
    const deck=grade(way)!=='surface';
    if(!foot.test(way.kind)||way.footway==='crossing'||way.kind==='cycleway'&&!explicit)continue;
    if(deck&&(!explicit||!name(way)))continue;
    const portions=[],scores=new Map();
    for(const e of wayEdges.get(way.id)){
      const radius=deck?24:explicit&&name(way)?15:11;
      const nearby=new Set([...cells(e.a,e.b,radius)].flatMap(k=>grid.get(k)||[]));
      const matches=[];
      const unaligned=[];
      for(const axis of nearby){
        if(axis.way.kind==='pedestrian'||grade(way)!==grade(axis.way)||name(way)&&name(way)!==name(axis.way))continue;
        const f=fit(e,axis,radius);
        if(f)matches.push({...f,group:groupOf.get(axis.id)});
        else if(explicit&&!deck&&name(way))unaligned.push(axis);
      }
      portions.push([e,matches,unaligned,radius]);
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
    const namedPavement=explicit&&name(way);
    const bridgeSpan=deck&&(length>=15&&supported>=length*.62||length<15&&supported>=length*.8&&
      way.nodes.some(node=>(walkNodes.get(node)||[]).some(e=>e.way!==way&&
        e.way.footway==='sidewalk'&&grade(e.way)===grade(way)&&name(e.way)===name(way))));
    if(deck&&!bridgeSpan)continue;
    if(explicit&&(supported<Math.min(length*.8,5)||supported<length*.25||
       !namedPavement&&rival&&rival[1]>supported*.55))continue;
    const u=attachment(way.nodes[0],group,way),v=attachment(way.nodes.at(-1),group,way);
    const tagged=groups.get(group).edges.some(e=>['both','separate','yes','left','right'].includes(e.way.sidewalk));
    const pathEvidence=way.displayPavement||way.pavementSections?.some(section=>
      groups.get(group).edges.some(e=>section.roadWays.includes(e.way.id)));
    const inferred=new Set();
    if(!explicit){
      if(supported>=Math.max(15,length*.67)&&(u&&v||(u||v)&&tagged||pathEvidence))inferred.add(group);
      const connectedSections=new Map();
      if(!way.footway&&!way.name)for(const [id,total] of ranked){
        if(total<35)continue;
        const local=portions.filter(([,fits])=>fits.some(f=>f.group===id&&f.offset<=10));
        const origins=local.flatMap(([e])=>[[e.u,e.a],[e.v,e.b]]);
        let reached;
        if(origins.some(([n,p])=>{
          if(reached&&distance(reached,p)<24||!attachment(n,id,way))return false;
          if(reached)return true;
          reached=p;
          return false;
        }))inferred.add(id);
        if(reached||id===group&&(u||v))connectedSections.set(id,local);
      }
      // A single mapped pavement can turn around a road junction without
      // being split or named there. Both legs need a real attachment and
      // the streets must meet at the same corner.
      for(const [id,local] of connectedSections)for(const [peer,other] of connectedSections){
        if(peer<=id)continue;
        const overlaps=({edge,axis})=>[axis.u,axis.v].map(n=>[n,edge,axis,n===axis.u?axis.a:axis.b]);
        const junctions=group=>group.flatMap(([edge,fits])=>fits.map(f=>({...f,edge})));
        const witnesses=junctions(local).filter(f=>f.group===id).flatMap(overlaps);
        const others=junctions(other).filter(f=>f.group===peer).flatMap(overlaps);
        if(!witnesses.some(([node,edge,axis,p])=>others.some(([n,branch,road])=>{
          if(n!==node||Math.min(distance(edge.a,p),distance(edge.b,p))>14||
             Math.min(distance(branch.a,p),distance(branch.b,p))>14)return false;
          const [x,y]=vector(axis.a,axis.b),[a,b]=vector(road.a,road.b);
          return Math.abs(x*a+y*b)<.75*axis.metres*road.metres;
        })))continue;
        inferred.add(id);
        inferred.add(peer);
      }
      if(!inferred.size)continue;
    }
    for(const [e,candidates,unaligned,radius] of portions){
      const same=candidates.filter(f=>explicit?
        f.group===group||namedPavement&&scores.get(f.group)>=5:inferred.has(f.group));
      const bends=[];
      // A straight mapped sidewalk can span a bend at a carriageway fork.
      // Require the connected, already aligned sections on both ends of
      // the bend to follow this same sidewalk edge in traversal order.
      for(const axis of unaligned){
        const f=fit(e,axis,radius,false);
        if(!f)continue;
        const [entry,exit]=f.from<f.to?[axis.u,axis.v]:[axis.v,axis.u];
        const enters=same.some(a=>a.end===f.start&&
          (a.from<a.to?a.axis.v:a.axis.u)===entry);
        const leaves=same.some(a=>a.start===f.end&&
          (a.from<a.to?a.axis.u:a.axis.v)===exit);
        if(enters&&leaves)bends.push({...f,group:groupOf.get(axis.id)});
      }
      const marks=[...new Set(same.flatMap(f=>[f.start,f.end]))].sort((a,b)=>a-b);
      for(let i=1;i<marks.length;i++){
        const lo=marks[i-1],hi=marks[i];
        const best=options=>options.filter(f=>f.start<=lo+1e-9&&f.end>=hi-1e-9)
          .sort((a,b)=>a.offset-b.offset||a.axis.id.localeCompare(b.axis.id))[0];
        const parallel=(hi-lo)*e.metres>=.12?best(same):undefined;
        const f=parallel||best(bends);
        const alternatives=parallel?candidates:candidates.concat(bends);
        if(!f||rounded(lo)===rounded(hi)||alternatives.some(g=>g.group!==f.group&&paired.get(f.group)?.peer!==g.group&&
          g.start<hi&&g.end>lo&&g.offset<=f.offset+1.5))continue;
        const at=t=>f.from+(f.to-f.from)*(t-f.start)/(f.end-f.start);
        aliases.push([e.id,e.a,e.b,rounded(lo),rounded(hi),f.axis.id,rounded(at(lo)),rounded(at(hi)),
          deck?'same-road-bridge-deck':explicit?'mapped-sidewalk':'street-frontage-topology']);
        used.add(f.group);
      }
    }
  }
  const corridors=[...used].sort().map(id=>{
    const {label,edges}=groups.get(id);
    return [id,label,edges.map(e=>[e.id,e.a,e.b]).sort((a,b)=>a[0].localeCompare(b[0]))];
  });
  return {schema:1,version:'logical-corridors-v1',referenceDigest,
    attribution:'© OpenStreetMap contributors',license:'ODbL-1.0',corridors,
    aliases:aliases.sort((a,b)=>a[0].localeCompare(b[0])||a[3]-b[3]),
    roadAliases:roadAliases.sort((a,b)=>a[0].localeCompare(b[0])||a[3]-b[3])};
}
if(require.main===module){
  const [directory,dest,classifiedDirectory]=process.argv.slice(2);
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
  if(classifiedDirectory)Object.assign(result,classifiedRoadAliases(ways.values(),classifiedDirectory));
  fs.writeFileSync(dest,JSON.stringify(result)+'\n');
  process.stdout.write(JSON.stringify({inputWays:ways.size,corridors:result.corridors.length,
    aliases:result.aliases.length,referenceDigest:result.referenceDigest})+'\n');
}
module.exports={build};
