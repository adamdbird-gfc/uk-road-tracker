// Rebuild with Node 22+, from the repository root. Source is the ODbL OSM
// national snapshot shared with Android. Never use personal travel to build the denominator.
const fs=require('node:fs'), zip=require('node:zlib'), path=require('node:path'), assert=require('node:assert/strict');
const lab=path.resolve(process.argv[2]||'map-laboratory');
// Access the pinned internal r511 predicates without changing the LAB distribution.
const file=path.join(lab,'rail-coverage.js');
const code=fs.readFileSync(file,'utf8');
assert.equal(require('node:crypto').createHash('sha256').update(code).digest('hex'),'06beddb0e939ab110a3f1e5df357d808bc8eba70ae2fc35a3eccd5707e36b54c');
const compiled=new (require('node:module').Module)(file);
compiled.filename=file;
compiled._compile(code.replace('reconstruct, nationalCorridorSpans};','reconstruct, nationalCorridorSpans, parallelAlternatives, lineReference, compatibleService, nearby, structurePair, point, metres};'),file);
const Rail=compiled.exports;
const base=path.join(lab,'reference-network');
const source='cea7233a920bdc90130da19a4c2d5ac82e7e7001d4213c996d171c95abd4f48f';
const index=JSON.parse(fs.readFileSync(path.join(base,'rail-uk-v1/index.json')));
assert.equal(index.sourceSha256,source);
const read=name=>JSON.parse(zip.gunzipSync(fs.readFileSync(path.join(base,name))));
const N=400969;
function network() {
 const data={revision:index.revision,nodes:[],nodeIds:[],ways:{},stations:[],edges:[],axes:{}};
 const ids=new Map(), seen=new Set();
 for(const tile of index.tiles){
  const d=read('rail-uk-v1/'+tile+'.json.gz');
  assert.equal(d.revision,index.revision);
  Object.assign(data.ways,d.ways);
  const id=d.nodeIds.map((n,i)=>{
   if(!ids.has(n)){ids.set(n,data.nodes.length);data.nodeIds.push(n);data.nodes.push(d.nodes[i]);}
   return ids.get(n);
  });
  for(const [key,w,a,b,tunnel,alias] of d.edges){
   if(seen.has(key))continue;
   seen.add(key);
   data.edges.push([key,w,id[a],id[b],tunnel,alias]);
  }
 }
 assert.equal(seen.size,N);
 data.edges.sort((a,b)=>b[0]-a[0]);
 const graph=Rail.index(data);
 graph.grades=new Map(read('rail-grade-v1.json.gz').ways.map(g=>[g[0],g]));
 return graph;
}
const graph=network();
const mm=e=>Math.round(e.length*1000);
// Split each axis at every mapped boundary, so overlapping partial intervals
// and tracks with dissimilar segmentation share only their common length.
// An exact tile alias can itself point at a non-final axis. Apply the same
// partition to the target, clipped to the actual overlap, before allocating IDs.
const cuts=new Map(), rows=new Map(), mapping=new Map();
for(let i=1;i<=N;i++){
 const edge=graph.edges.get(-i);
 assert(edge);
 const spans=Rail.nationalCorridorSpans(graph,[edge,0,1],true);
 if(spans.length===1 && spans[0].edge===edge)continue;
 mapping.set(i,spans);
}
function resolve(i,from,to,path){
 const spans=mapping.get(i), edge=graph.edges.get(-i);
 if(!spans)return [{edge,from,to}];
 assert(!path.includes(i),'cyclic axis '+i);
 const result=[];
 let cursor=0;
 for(const s of spans){
  const lo=Math.min(s.from,s.to),hi=Math.max(s.from,s.to);
  const end=cursor+(s.track?distance(...s.track)/edge.length:hi-lo);
  const a=Math.max(cursor,from),b=Math.min(end,to);
  if(b>a){
   const pos=v=>s.from+(s.to-s.from)*(v-cursor)/(end-cursor);
   const start=Math.min(pos(a),pos(b)),finish=Math.max(pos(a),pos(b));
   if(s.edge===edge)result.push({edge,from:start,to:finish});
   else result.push(...resolve(-s.edge.physical,start,finish,[...path,i]));
  }
  cursor=end;
 }
 return result;
}
function distance(a,b){return Math.hypot((a[0]-b[0])*111320*Math.cos((a[1]+b[1])*Math.PI/360),(a[1]-b[1])*111320);}
for(const i of mapping.keys()){
 const spans=resolve(i,0,1,[]);
 const row=[];
 for(const s of spans){
  const axis=-s.edge.physical;
  const lo=Math.round(Math.min(s.from,s.to)*mm(s.edge)),hi=Math.round(Math.max(s.from,s.to)*mm(s.edge));
  if(lo===hi) continue;
  assert(lo>=0 && hi<=mm(s.edge));
  if(!cuts.has(axis))cuts.set(axis,new Set([0,mm(s.edge)]));
  cuts.get(axis).add(lo).add(hi);
  row.push([axis,lo,hi]);
 }
 assert(row.length);
 rows.set(i,row);
}
const lengths=[],boundaries=new Map(),refs=[],offsets=[0];
for(let i=1;i<=N;i++){
 const values=Array.from(cuts.get(i)||[0,mm(graph.edges.get(-i))]).sort((a,b)=>a-b);
 boundaries.set(i,[lengths.length,values]);
 for(let j=1;j<values.length;j++)lengths.push(values[j]-values[j-1]);
}
const used=new Uint8Array(lengths.length);
for(let i=1;i<=N;i++){
 for(const [axis,lo,hi] of rows.get(i)||[[i,0,mm(graph.edges.get(-i))]]){
  const [start,values]=boundaries.get(axis);
  const first=values.indexOf(lo),end=values.indexOf(hi);
  assert(first>=0 && end>first);
  for(let j=first;j<end;j++){refs.push(start+j);used[start+j]=1;}
 }
 offsets.push(refs.length);
}
// Resolve only the portion shared by two surviving axes. As in r511's
// eligibleRail, competing evidence is withheld, never assigned to a new line.
// Sweep in stable graph order, independent of journey order.
// The general 30 m conflict search misses twin bores where the spacing
// varies. Use the r511 tunnel envelope only for a matching public line,
// name and underground grade. This is a conflict, never an inferred path.
function tunnelConflicts(edge) {
 if(!edge.tunnel || edge.crossover || edge.length<35)return [];
 const grade=graph.grades.get(edge.wayId);
 const ref=Rail.lineReference(grade?.[2]);
 if(!ref)return [];
 const result=[];
 const a=edge.a,b=edge.b,scale=Math.cos(a[1]*Math.PI/180);
 const x=(b[0]-a[0])*scale,y=b[1]-a[1],den=x*x+y*y;
 const along=p=>((p[0]-a[0])*scale*x+(p[1]-a[1])*y)/den;
 for(const {edge:axis} of Rail.nearby(graph,Rail.point(a,b,.5),edge.length/2+36)){
  if(!axis.tunnel || axis.crossover || axis.length<35 || axis.wayId===edge.wayId)continue;
  const other=graph.grades.get(axis.wayId);
  if(Rail.structurePair(grade,other,ref,Rail.lineReference(other?.[2]))!=='same-tunnel')continue;
  const u=(axis.b[0]-axis.a[0])*scale,v=axis.b[1]-axis.a[1];
  if(Math.abs(x*u+y*v)<.992*Math.sqrt(den)*Math.hypot(u,v))continue;
  const p=along(axis.a),q=along(axis.b);
  const start=Math.max(0,Math.min(p,q)),end=Math.min(1,Math.max(p,q));
  if((end-start)*edge.length<35)continue;
  const from=(start-p)/(q-p),to=(end-p)/(q-p);
  const offsets=[Rail.metres(Rail.point(a,b,start),Rail.point(axis.a,axis.b,from)),
                 Rail.metres(Rail.point(a,b,end),Rail.point(axis.a,axis.b,to))];
  if(Math.max(...offsets)<=36 && Math.min(...offsets)>=.7)result.push({edge:axis,start,end,from,to});
 }
 return result;
}
const conflicts=[];
const atom=(axis,t)=>{
 const [base,values]=boundaries.get(axis);
 const v=t*values.at(-1);
 return base+Math.max(0,values.findLastIndex(x=>x<=v));
};
for(let i=1;i<=N;i++){
 const [base,values]=boundaries.get(i);
 if(!used.subarray(base,base+values.length-1).some(Boolean)) continue;
 const edge=graph.edges.get(-i);
 const options=Rail.parallelAlternatives(graph,edge,0,1).concat(tunnelConflicts(edge));
 const cuts=new Set(values);
 const spans=[];
 for(const opt of options){
  const j=-opt.edge.physical;
  if(j>=i||opt.from===opt.to)continue;
  const grade=graph.grades.get(edge.wayId),other=graph.grades.get(opt.edge.wayId);
  const a=Rail.lineReference(grade?.[2]||edge.ref),b=Rail.lineReference(other?.[2]||opt.edge.ref);
  if(a&&b&&a!==b || !Rail.compatibleService(edge,opt.edge))continue;
  const pos=t=>Math.round((opt.start+(opt.end-opt.start)*(t-opt.from)/(opt.to-opt.from))*values.at(-1));
  const [offset,steps]=boundaries.get(j);
  for(let k=0;k<steps.length-1;k++){
   if(!used[offset+k])continue;
   const begin=Math.max(steps[k]/steps.at(-1),Math.min(opt.from,opt.to));
   const end=Math.min(steps[k+1]/steps.at(-1),Math.max(opt.from,opt.to));
   if(end<=begin)continue;
   const lo=Math.min(pos(begin),pos(end)),hi=Math.max(pos(begin),pos(end));
   if(hi<=lo)continue;
   cuts.add(lo).add(hi);
   spans.push([lo,hi,offset+k]);
  }
 }
 if(!spans.length)continue;
 const sorted=Array.from(cuts).sort((a,b)=>a-b);
 for(let k=1;k<sorted.length;k++){
  const lo=sorted[k-1],hi=sorted[k],id=atom(i,(lo+hi)/2/values.at(-1));
  if(!used[id])continue;
  const other=[...new Set(spans.filter(s=>s[0]<=lo&&s[1]>=hi).map(s=>s[2]))];
  if(other.length)conflicts.push(id,hi-lo,other.length,...other);
 }
}
// Compute the minimum withheld length over subsets of the observed intervals.
// Omitting an observed interval costs its length. Retaining conflicting intervals
// costs exactly their common span once. Adding evidence can always retain the
// old solution, so earned coverage cannot decrease. Min-degree elimination
// compiles small tables offline; Android just executes the two choices per row.
function compileSettlement(conflicts) {
 const links=new Map(),factors=new Map(),program=[];
 function add(scope,value) {
  const f={scope,value};
  for(const id of scope) {
   if(!links.has(id)){links.set(id,new Set());factors.set(id,new Set());}
   for(const j of scope)if(j!==id)links.get(id).add(j);
   factors.get(id).add(f);
  }
 }
 for(let i=0;i<conflicts.length;){
  const id=conflicts[i++],mm=conflicts[i++],n=conflicts[i++];
  add([id,...conflicts.slice(i,i+n)],mask=>({fee:(mask&1)&&mask>1?mm:0}));
  i+=n;
 }
 const buckets=[];
 function enqueue(id){(buckets[links.get(id).size]??=new Set()).add(id);}
 for(const id of links.keys())enqueue(id);
 let rows=0;
 while(links.size){
  const bucket=buckets.find(s=>s?.size);
  const id=bucket.values().next().value;
  bucket.delete(id);
  const near=[...links.get(id)],inputs=[...factors.get(id)];
  assert(near.length<=10);
  const count=1<<near.length,base=rows;
  program.push(id,count);
  const order=[id,...near];
  const positions=inputs.map(f=>f.scope.map(v=>order.indexOf(v)));
  for(let mask=0;mask<2*count;mask++){
   let fee=0;
   const refs=[];
   inputs.forEach((f,k)=>{
    let index=0;
    positions[k].forEach((p,j)=>{index|=((mask>>p)&1)<<j;});
    const value=f.value(index);
    if(value.ref===undefined)fee+=value.fee;
    else refs.push(value.ref);
   });
   program.push(fee,refs.length,...refs);
  }
  rows+=count;
  for(const j of near){
   buckets[links.get(j).size].delete(j);
   links.get(j).delete(id);
   for(const f of inputs)factors.get(j).delete(f);
  }
  links.delete(id);factors.delete(id);
  if(near.length)add(near,index=>({ref:base+index}));
  for(const j of near)enqueue(j);
 }
 return [rows,...program];
}
const program=compileSettlement(conflicts);
const out=Buffer.alloc(16+32+4*(offsets.length+refs.length+lengths.length+program.length));
let pos=0;
function write(v){out.writeInt32BE(v,pos);pos+=4;}
write(0x52504332);write(N);write(lengths.length);write(refs.length);
Buffer.from(source,'hex').copy(out,pos);pos+=32;
for(let i=0;i<N;i++) write(offsets[i+1]-offsets[i]);
let prev=0;
for(const id of refs){write(id-prev);prev=id;}
let total=0;
for(let j=0;j<lengths.length;j++){
 const value=lengths[j]*used[j];write(value);total+=value;
}
write(program.length);
for(const n of program)write(n);
console.log(program.length);
fs.writeFileSync(process.argv[3]||'android-prototype/app/src/main/assets/railway/corridors-v1.gzip',zip.gzipSync(out.subarray(0,pos),{level:9}));
console.log({edges:N,mapped:rows.size,intervals:lengths.length,refs:refs.length,totalMm:total});
