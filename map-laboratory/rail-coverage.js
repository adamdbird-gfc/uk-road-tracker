/* Route-local railway alignment against a pinned public passenger track graph. */
const RailCoverage = (() => {
 const revision = 'stage1-osm-20261112-r1-lab1';
 const nationalRevision = 'uk-osm-20261112-r2-lab1';
 const urbanRevision = 'osm-urban-rail-20261129-r1';
 const transport = typeof module!=='undefined' ? require('./rail-transport.js') : RailTransport;
 const cell = .002;
 const metres = (a, b) => Math.hypot(
  (a[0] - b[0]) * 111320 * Math.cos((a[1] + b[1]) * Math.PI / 360),
  (a[1] - b[1]) * 111320);
 const point = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
 const key = (x, y) => `${x},${y}`;

 function projection(p, a, b) {
  const scale = Math.cos(p[1] * Math.PI / 180);
  const x = (b[0] - a[0]) * scale, y = b[1] - a[1];
  const t = Math.max(0, Math.min(1,
   ((p[0] - a[0]) * scale * x + (p[1] - a[1]) * y) / (x*x + y*y || 1)));
  return {t, offset: metres(p, point(a, b, t))};
 }

 function cells(a, b, visit) {
  for (let x = Math.floor(Math.min(a[0], b[0])/cell); x <= Math.floor(Math.max(a[0], b[0])/cell); x++)
   for (let y = Math.floor(Math.min(a[1], b[1])/cell); y <= Math.floor(Math.max(a[1], b[1])/cell); y++)
    visit(key(x, y));
 }

 function index(data) {
  const nodes = new Map(data.nodeIds.map((id,i)=>[id,data.nodes[i]]));
  const adjacency = new Map(data.nodeIds.map(id=>[id,[]]));
  const edges = new Map(), grid = new Map(), trackKeys = new Map();
  const stops = new Map(), stopNames = new Map();
  for (const [code, , index, name] of data.stations) {
   const node = data.nodeIds[index];
   if (!stops.has(node)) stops.set(node, new Set());
   stops.get(node).add(code);
   if (name) stopNames.set(code,name);
  }
  for (const [physical, wayId, i, j, tunnel, alias] of data.edges) {
   const u = data.nodeIds[i], v = data.nodeIds[j];
   const a = nodes.get(u), b = nodes.get(v), length = metres(a, b);
   if (length < .01) continue;
   const [name, ref, kind, relations, crossover, metadata] = data.ways[wayId];
   const [first, last] = [u,v].sort((x, y) => x-y);
   const trackKey = `way:${wayId}:${first}:${last}`;
   const id = 'rail:' + (data.axes[physical] || trackKey);
   const edge = {physical, wayId:Number(wayId), id, trackKey, a, b, u, v, length, alias, name, ref, kind,
    tunnel: !!tunnel, relations, crossover, metadata};
   trackKeys.set(trackKey,edge);
   edges.set(physical, edge);
   adjacency.get(u).push([edge, 0, 1, v]);
   adjacency.get(v).push([edge, 1, 0, u]);
   if (crossover) continue;
   cells(a, b, cellId => {
    if (!grid.has(cellId)) grid.set(cellId, []);
    grid.get(cellId).push(edge);
   });
  }
  return {revision: data.revision, nodes, adjacency, edges, grid, stops, stopNames, trackKeys};
 }

 function nearby(graph, p, radius) {
  const found = new Set(), matches = [];
  const y = radius / 111320, x = y/Math.max(.1, Math.cos(p[1]*Math.PI/180));
  cells([p[0]-x,p[1]-y], [p[0]+x,p[1]+y], cellId => {
   for (const edge of graph.grid.get(cellId) || []) found.add(edge);
  });
  for (const edge of found) {
   const here = projection(p, edge.a, edge.b);
   if (here.offset <= radius) matches.push({...here, edge});
  }
  return matches.sort((a, b) => a.offset-b.offset || a.edge.physical-b.edge.physical);
 }

 function compatibleService(first, second) {
  if (!(first.metadata || second.metadata)) return first.kind===second.kind ||
   (!first.kind || first.kind==='rail') && (!second.kind || second.kind==='rail');
  const profiles=edgeProfiles(first);
  if(!edgeProfiles(second).some(profile=>profiles.includes(profile)))return false;
  const lines=edge=>new Set((edge.metadata?.services||[]).map(service=>
   (service.ref||service.name?.split(':')[0])?.trim().toLowerCase()).filter(Boolean));
  const a=lines(first),b=lines(second);
  if(a.size&&b.size)return [...a].some(ref=>b.has(ref));
  return first.wayId===second.wayId||Boolean(first.name&&first.name===second.name);
 }

 function canonical(graph, [edge, from, to]) {
  const shared = graph.canonicalReference?.trackKeys.get(edge.trackKey);
  if (shared && metres(shared.a,shared.u===edge.u?edge.a:edge.b)<=3 &&
      metres(shared.b,shared.v===edge.v?edge.b:edge.a)<=3) {
   return canonical(graph.canonicalReference,shared.u===edge.u ?
    [shared,from,to] : [shared,1-from,1-to]);
  }
  const [id, start, end] = edge.alias || [];
  const axis = graph.edges.get(id);
  return axis && compatibleService(edge,axis) ?
   {edge: axis, from: start+(end-start)*from, to: start+(end-start)*to} : {edge, from, to};
 }

 // The tiles retain individual track IDs. Share only the portion
 // within one sustained, same-grade parallel corridor. Keep the travelled
 // track for rendering and route selection. Exact existing aliases win.
 function lineReference(ref) {
  const value=ref?.trim();
  return /^[A-Z]{2,4}(?:\s*\d{1,2}[A-Z]?)?$/.test(value)?value.replace(/\s+/g,''):null;
 }
 function structurePair(grade,otherGrade,ref,otherRef) {
  if(!grade||!otherGrade||!ref||ref!==otherRef||!grade[3]||grade[3]!==otherGrade[3])return null;
  const [a,ab,at]=grade[1].split(':').map(Number);
  const [b,bb,bt]=otherGrade[1].split(':').map(Number);
  if(ab!==bb||at!==bt)return null;
  if(at&&a===b&&a<0)return 'same-tunnel';
  if(at&&Math.abs(a-b)===1)return 'tunnel-tag-disagreement';
  if(Math.abs(a-b)===1)return 'layer-tag-disagreement';
  return null;
 }
 function nationalCorridorSpans(graph, leg, reconcile = false, anchor = null) {
  const [edge,from,to]=leg;
  const original=canonical(graph,leg);
  const regional = edge.physical >= 0;
  const grade = reconcile && graph.grades?.get(edge.wayId);
  if((regional&&!grade)||original.edge!==edge||!edge.wayId||edge.crossover||edge.length<3)
   return [{...original,track:original.edge===edge?null:[point(edge.a,edge.b,from),point(edge.a,edge.b,to)]}];
  const a=edge.a,b=edge.b,s=Math.cos(a[1]*Math.PI/180);
  const vector=(p,q)=>[(q[0]-p[0])*s,q[1]-p[1]];
  const [x,y]=vector(a,b),den=x*x+y*y;
  const along=p=>{const [u,v]=vector(a,p);return (x*u+y*v)/den;};
  const lo=Math.min(from,to),hi=Math.max(from,to),corridors=[];
  const mid=point(a,b,.5);
  const ref=reconcile?lineReference(grade?.[2]||edge.ref):edge.ref;
  for(const {edge:axis} of nearby(graph,mid,edge.length/2+(reconcile&&edge.tunnel?37:reconcile?19:7))){
   const otherGrade=reconcile&&graph.grades?.get(axis.wayId);
   const otherRef=reconcile?lineReference(otherGrade?.[2]||axis.ref):axis.ref;
   const structure=structurePair(grade,otherGrade,ref,otherRef);
   const sameGrade=grade&&otherGrade&&(grade[1]===otherGrade[1]||structure==='tunnel-tag-disagreement');
   const publicRef=grade?.[2]?.replace(/\s+/g,'').toUpperCase();
   const otherPublicRef=otherGrade?.[2]?.replace(/\s+/g,'').toUpperCase();
   const sameName=sameGrade&&grade[3]&&grade[3]===otherGrade[3];
   const samePublicLine=sameGrade&&(publicRef&&otherPublicRef?publicRef===otherPublicRef:sameName);
   const sameLine=reconcile&&(regional?samePublicLine:ref&&otherRef?ref===otherRef:sameName)&&
    (axis.kind||'rail')===(edge.kind||'rail');
   if((grade&&otherGrade&&!sameGrade)||(anchor&&!sameLine)||!compatibleService(edge,axis)||
      ((regional||axis.physical>=0)&&!sameLine)||!axis.wayId||axis.wayId>=edge.wayId||axis.crossover||
      axis.tunnel!==edge.tunnel||(ref&&otherRef&&ref!==otherRef)||
      (reconcile&&!sameLine&&edge.ref&&axis.ref&&edge.ref!==axis.ref))continue;
   const [u,v]=vector(axis.a,axis.b);
   if(Math.abs(x*u+y*v)<.992*Math.sqrt(den)*Math.hypot(u,v))continue;
   const startAxis=along(axis.a),endAxis=along(axis.b);
   const start=Math.max(0,Math.min(startAxis,endAxis)),end=Math.min(1,Math.max(startAxis,endAxis));
   if((end-start)*edge.length<.1)continue;
   const tf=(start-startAxis)/(endAxis-startAxis),tt=(end-startAxis)/(endAxis-startAxis);
   const offsetStart=metres(point(a,b,start),point(axis.a,axis.b,tf));
   const offsetEnd=metres(point(a,b,end),point(axis.a,axis.b,tt));
   const tolerance=structure==='tunnel-tag-disagreement'?8:
    structure==='same-tunnel'&&Math.min(edge.length,axis.length)>=35&&Math.abs(offsetStart-offsetEnd)<=5?36:
    sameLine&&sameGrade&&ref===otherRef&&ref?18:sameLine?12:6;
   if(Math.max(offsetStart,offsetEnd)>tolerance||Math.min(offsetStart,offsetEnd)<.7)continue;
   if(anchor&&[point(axis.a,axis.b,tf),point(axis.a,axis.b,tt)]
    .some(p=>projection(p,anchor.a,anchor.b).offset>18))continue;
   corridors.push({axis,start,end,tf,tt,sameLine,length:(end-start)*edge.length,
    offset:(offsetStart+offsetEnd)/2});
  }
  // A tagging boundary can split one axis into separate way IDs.
  // Join only successive fractions with the same mapped junction node.
  const groups=[];
  for(const span of corridors.sort((a,b)=>a.start-b.start)){
   const incoming=span.tf<span.tt?span.axis.u:span.axis.v;
   const options=groups.filter(group=>{
    const prior=group.at(-1);
    const outgoing=prior.tf<prior.tt?prior.axis.v:prior.axis.u;
    return outgoing===incoming&&Math.abs(span.start-prior.end)*edge.length<1;
   });
   if(options.length===1)options[0].push(span);
   else groups.push([span]);
  }
  const ranked=groups.map(spans=>({
   spans,offset:spans.reduce((sum,span)=>sum+span.offset*span.length,0)/
    spans.reduce((sum,span)=>sum+span.length,0),
   length:spans.reduce((sum,span)=>sum+span.length,0)
  })).filter(({spans,length})=>length>=Math.min(18,edge.length*.8)&&
    spans.some(({axis})=>[axis.u,axis.v].every(node=>graph.adjacency.get(node)?.length>=2)))
   .sort((p,q)=>p.offset-q.offset);
  const best=ranked[0];
  if(!best||ranked[1]&&ranked[1].offset-best.offset<1)
   return [{...original,track:null}];
  const result=[];
  let cursor=lo;
  for(const {axis,start,end,tf,tt,sameLine} of best.spans.sort((p,q)=>p.start-q.start)){
   const spanStart=Math.max(cursor,start),spanEnd=Math.min(hi,end);
   if(spanEnd-spanStart<1e-7)continue;
   if(spanStart>cursor)result.push({edge,from:cursor,to:spanStart,track:null});
   const t=at=>tf+(tt-tf)*(at-start)/(end-start);
   const selected=reconcile?canonical(graph,[axis,t(spanStart),t(spanEnd)]):
    {edge:axis,from:t(spanStart),to:t(spanEnd)};
   const track=[point(a,b,spanStart),point(a,b,spanEnd)];
   // Multi-track lines must reach the same final key even if one track is
   // only directly adjacent to another non-canonical track.
   if(sameLine&&selected.edge===axis&&selected.from!==selected.to){
    for(const next of nationalCorridorSpans(graph,[axis,selected.from,selected.to],true,anchor||edge)){
     const display=p=>point(track[0],track[1],Math.max(0,Math.min(1,projection(p,
      point(axis.a,axis.b,selected.from),point(axis.a,axis.b,selected.to)).t)));
     result.push({...next,track:next.track?next.track.map(display):
      [next.from,next.to].map(t=>point(track[0],track[1],(t-selected.from)/(selected.to-selected.from)))});
    }
   }else result.push({...selected,track});
   cursor=spanEnd;
  }
  if(cursor<hi)result.push({edge,from:cursor,to:hi,track:null});
  return from<to?result:result.toReversed().map(span=>({...span,from:span.to,to:span.from,
   track:span.track?.toReversed()||null}));
 }

 // The public network proposes competing track intervals. Prior
 // settlement can withhold a duplicate candidate without proving an alias.
 function parallelAlternatives(graph,edge,from,to) {
  if(edge.crossover||!edge.wayId)return [];
  const a=point(edge.a,edge.b,Math.min(from,to)),b=point(edge.a,edge.b,Math.max(from,to));
  const length=metres(a,b),scale=Math.cos(a[1]*Math.PI/180);
  if(length<.5)return [];
  const x=(b[0]-a[0])*scale,y=b[1]-a[1],den=x*x+y*y;
  const along=p=>(x*(p[0]-a[0])*scale+y*(p[1]-a[1]))/den;
  const grade=graph.grades?.get(edge.wayId);
  const alternatives=[];
  for(const {edge:axis} of nearby(graph,point(a,b,.5),length/2+30)){
   const otherGrade=graph.grades?.get(axis.wayId);
   const structure=structurePair(grade,otherGrade,lineReference(grade?.[2]||edge.ref),
    lineReference(otherGrade?.[2]||axis.ref));
   if(axis.id===edge.id||axis.wayId===edge.wayId||axis.crossover||
      axis.tunnel!==edge.tunnel||grade&&otherGrade&&grade[1]!==otherGrade[1]&&!structure||
      (axis.kind||'rail')!==(edge.kind||'rail'))continue;
   const u=(axis.b[0]-axis.a[0])*scale,v=axis.b[1]-axis.a[1];
   if(Math.abs(x*u+y*v)<.992*Math.sqrt(den)*Math.hypot(u,v))continue;
   const startAxis=along(axis.a),endAxis=along(axis.b);
   const start=Math.max(0,Math.min(startAxis,endAxis)),end=Math.min(1,Math.max(startAxis,endAxis));
   if((end-start)*length<Math.min(7,length*.7))continue;
   const cf=(start-startAxis)/(endAxis-startAxis),ct=(end-startAxis)/(endAxis-startAxis);
   const tolerance=structure==='layer-tag-disagreement'&&grade[1][0]!=='-'&&otherGrade[1][0]!=='-'?8:30;
   if(Math.max(metres(point(a,b,start),point(axis.a,axis.b,cf)),
               metres(point(a,b,end),point(axis.a,axis.b,ct)))>tolerance)continue;
   const target=canonical(graph,[axis,cf,ct]);
   if(target.edge.id!==edge.id)alternatives.push({...target,start,end});
  }
  return alternatives;
 }

 class Queue {
  items = [];
  push(item) {
   const list = this.items;
   let i = list.length;
   list.push(item);
   while (i > 0) {
    const parent = (i-1) >> 1;
    if (list[parent].priority <= item.priority) break;
    list[i] = list[parent];
    i = parent;
   }
   list[i] = item;
  }
  pop() {
   const list = this.items, first = list[0], last = list.pop();
   if (!list.length) return first;
   let i = 0;
   while (i*2+1 < list.length) {
    let child = i*2+1;
    if (child+1 < list.length && list[child+1].priority < list[child].priority) child++;
    if (list[child].priority >= last.priority) break;
    list[i] = list[child];
    i = child;
   }
   list[i] = last;
   return first;
  }
 }

 function trace(state) {
  const result = [];
  for (let current = state; current; current = current.previous)
   if (Math.abs(current.leg[1]-current.leg[2])*current.leg[0].length >= .05) result.push(current.leg);
  return result.reverse();
 }

 function equivalent(graph, first, other) {
  const corridor = path => {
   const pieces = [];
   for (const leg of path) {
    const {edge, from, to} = canonical(graph, leg);
    // Ignore only terminal slivers when comparing two graph paths.
    if (edge.length*Math.abs(from-to) < 4) continue;
    if (pieces.at(-1) !== edge.id) pieces.push(edge.id);
   }
   return pieces;
  };
  const a = corridor(first), b = corridor(other);
  // Candidate endpoints can land on either side of a shared node.
  const short = a.length <= b.length ? a : b;
  const long = a.length <= b.length ? b : a;
  return short.length > 0 && long.length-short.length <= 2 &&
   long.some((_, i) => short.every((id, j) => id === long[i+j]));
 }

 function align(graph, a, b, starts, ends, allowance) {
  const distance = metres(a, b);
  const maxLength = distance * 1.25 + 35;
  const margin = 10 + distance*.025;
  const queue = new Queue(), goals = new Map(), visits = new Map();
  let winner, alternatives = [], work = 0;
  const penalty = (edge, from, to) => {
   const offset = projection(point(edge.a, edge.b, (from + to)/2), a, b).offset;
   // A tunnel can bend away from the straight chord between its observations.
   if (offset > allowance * (edge.tunnel ? 1.8 : 1)) return Infinity;
   return edge.length*Math.abs(to-from) * (1 + offset/(allowance*3) + (edge.crossover ? .3 : 0));
  };
  const finish = (cost, end, leg, previous) => {
   const score = cost + end.offset*3;
   if (!Number.isFinite(score) || winner && score > winner.score+margin) return;
   const path = trace({leg, previous});
   if (!path.length) return;
   const candidate = {score, path, end};
   if (!winner || score < winner.score) {
    if (winner) alternatives.push(winner);
    winner = candidate;
    alternatives = alternatives.filter(other => other.score <= score+margin);
   } else alternatives.push(candidate);
  };
  for (const end of ends) {
   for (const [node, from] of [[end.edge.u, 0], [end.edge.v, 1]]) {
    if (!goals.has(node)) goals.set(node, []);
    goals.get(node).push([end, from]);
   }
  }
  for (const start of starts) {
   for (const end of ends) {
    if (start.edge === end.edge)
     finish(start.offset*3+penalty(start.edge, start.t, end.t), end,
      [start.edge, start.t, end.t], null);
   }
   for (const [node, to] of [[start.edge.u, 0], [start.edge.v, 1]]) {
    const cost = start.offset*3+penalty(start.edge, start.t, to);
    const remaining = metres(graph.nodes.get(node), b);
    queue.push({node, cost, priority: cost+remaining, leg: [start.edge, start.t, to]});
   }
  }
  while (queue.items.length) {
   const state = queue.pop();
   if (state.priority > maxLength + 150 || winner && state.priority > winner.score+margin) break;
   if (++work > 4500) return {reason: 'search-limit'};
   const prior = visits.get(state.node) || 0;
   if (prior >= 5) continue;
   visits.set(state.node, prior+1);
   for (const [end, from] of goals.get(state.node) || []) {
    if (end.edge === state.leg[0]) continue;
    finish(state.cost+penalty(end.edge, from, end.t), end, [end.edge, from, end.t], state);
   }
   for (const [edge, from, to, node] of graph.adjacency.get(state.node)) {
    if (edge === state.leg[0]) continue;
    if (edge.crossover && distance > 170 && !edge.tunnel) continue;
    // Positive costs and bounded node visits keep cycle exploration bounded.
    let ancestor = state;
    while (ancestor && ancestor.node !== node) ancestor = ancestor.previous;
    if (ancestor) continue;
    const cost = state.cost+penalty(edge, from, to);
    if (Number.isFinite(cost))
     queue.push({node, cost, priority: cost+metres(graph.nodes.get(node), b),
      leg: [edge, from, to], previous: state});
   }
  }
  if (!winner) return {reason: 'no-connected-track'};
  const length = winner.path.reduce((sum, [edge, from, to]) => sum+edge.length*Math.abs(from-to), 0);
  if (length > maxLength || length < distance*.6) return {reason: 'unsupported-detour'};
  return alternatives.some(other => !equivalent(graph,winner.path,other.path)) ?
   {reason: 'competing-track'} : winner;
 }

 // Fit sparse observations in order along a connected railway path. Offset
 // and skip costs let imprecise fixes inform the path without forcing a detour.
 function fitSparseRoute(graph, line, duration, endpointEvidence = false) {
  const origin = line[0], destination = line.at(-1);
  const direct = metres(origin,destination);
  if (direct < (endpointEvidence?450:1500) || duration <= 0 || !Number.isFinite(duration)) return null;
  const witnesses = [];
  let sourceLength = 0;
  for (let i=1; i<line.length; i++) {
   sourceLength += metres(line[i-1],line[i]);
   if (i<line.length-1 && metres(witnesses.at(-1)||origin,line[i])>=300 &&
       metres(destination,line[i])>=300) witnesses.push(line[i]);
  }
  if ((!witnesses.length || sourceLength<2500 || sourceLength/(line.length-1)<500) && !endpointEvidence) return null;
  // Intercity traces can contain dozens of observations and long gaps.
  // Keep the larger work budget restricted to those well-sampled journeys.
  // The competing-corridor search must still finish under the same budget.
  const intercity = direct >= 150000 && witnesses.length >= 16;
  const workLimit = intercity ? 240000 : 40000;
  const witnessGapLimit = intercity ? 45000 : 24000;
  function anchors(p) {
   const matches = nearby(graph,p,endpointEvidence?145:300);
   if(!endpointEvidence)return matches.slice(0,24);
   // Endpoint-only records need actual on-track stop evidence on both ends.
   return matches.filter(({edge})=>[edge.u,edge.v].some(node=>
    graph.stops.get(node)?.size && metres(p,graph.nodes.get(node))<=145)).slice(0,24);
  }
  const starts = anchors(origin), ends = anchors(destination);
  if (!starts.length || !ends.length) return null;
  const limit = Math.min(sourceLength*1.35+800,duration*95);
  const goals = new Map(), adjacency = new Map(), distances = new Map();
  const skipCost = 2400;
  for (const end of ends) {
   for (const [node, from] of [[end.edge.u,0],[end.edge.v,1]]) {
    if (!goals.has(node)) goals.set(node,[]);
    goals.get(node).push([end,from]);
   }
  }
  // Straight-line distances through the remaining fixes give a lower bound:
  // the offset charge can cover a jump to a fix and back to the track.
  const suffix = Array(witnesses.length);
  for (let i=witnesses.length-1; i>=0; i--) {
   suffix[i] = metres(witnesses[i],destination)+skipCost*(witnesses.length-1-i);
   for (let j=i+1;j<witnesses.length;j++)
    suffix[i] = Math.min(suffix[i],metres(witnesses[i],witnesses[j])+suffix[j]+skipCost*(j-i-1));
  }
  function remaining(node,next) {
   if (!distances.has(node)) {
    const location = graph.nodes.get(node);
    const direct = Math.max(0,metres(location,destination)-300);
    const bound = [direct];
    for (let i=witnesses.length-1;i>=0;i--)
     bound.unshift(Math.min(metres(location,witnesses[i])+suffix[i]-300,skipCost+bound[0]));
    distances.set(node,bound);
   }
   return distances.get(node)[next];
  }

  function incident(node) {
   if (!adjacency.has(node)) adjacency.set(node,graph.adjacency.get(node)||[]);
   return adjacency.get(node);
  }

  // Shared rail nodes can join the trailing ends of two tracks. A graph
  // walk can switch between them only by reversing at the points.
  function canContinue(incoming, outgoing, junction) {
   if (!incoming) return true;
   if (incoming===outgoing) return false;
   const before = incoming.u===junction?incoming.b:incoming.a;
   const after = outgoing.u===junction?outgoing.b:outgoing.a;
   const here = incoming.u===junction?incoming.a:incoming.b;
   const exit = outgoing.u===junction?outgoing.a:outgoing.b;
   const scale = Math.cos(here[1]*Math.PI/180);
   const dx = (here[0]-before[0])*scale, dy = here[1]-before[1];
   const ex = (after[0]-exit[0])*scale, ey = after[1]-exit[1];
   // Leave room for curvature and reference noise. A heading change
   // above 120 degrees is a reversal, regardless of the route score.
   return dx*ex+dy*ey>=-.5*Math.hypot(dx,dy)*Math.hypot(ex,ey);
  }

  function search(ceiling, deviates) {
   const queue = new Queue(), best = new Map();
   let winner, work = 0;
   const push = state => {
    // Arrivals on different branches permit different exits.
    const approach = state.last?.physical ?? '';
    const id = `${state.node}:${state.next}:${state.diverged}:${approach}`;
    if (state.length+remaining(state.node,witnesses.length)>limit || state.cost>=(best.get(id)??Infinity)) return;
    const priority = state.cost+remaining(state.node,state.next);
    if (priority>ceiling) return;
    best.set(id,state.cost);
    queue.push({...state,id,priority});
   };
   for (const start of starts) {
    for (const [node,to] of [[start.edge.u,0],[start.edge.v,1]]) {
     const length = start.edge.length*Math.abs(start.t-to);
     push({node,length,cost:length+4*start.offset,next:0,diverged:false,
      chain:{leg:[start.edge,start.t,to],previous:null},last:length>.2?start.edge:null});
    }
   }
   while (queue.items.length) {
    const state = queue.pop();
    if (state.priority>ceiling || winner && state.priority>winner.score) break;
    if (state.cost!==best.get(state.id)) continue;
    if (++work>workLimit) return {limited:true};
    for (const [end,from] of goals.get(state.node)||[]) {
     const length = end.edge.length*Math.abs(from-end.t);
     const score = state.cost+length+4*end.offset+skipCost*(witnesses.length-state.next);
     if (state.length+length>limit || score>ceiling || deviates && !state.diverged ||
         winner && winner.score<=score || length>.2 && !canContinue(state.last,end.edge,state.node)) continue;
     winner = {score,path:trace({leg:[end.edge,from,end.t],previous:state.chain})};
    }
    const next = state.next+1;
    if (state.next<witnesses.length) {
     const offset = metres(graph.nodes.get(state.node),witnesses[state.next]);
     if (offset<=950) push({...state,next,cost:state.cost+offset*3});
     push({...state,next,cost:state.cost+skipCost});
    }
    for (const leg of incident(state.node)) {
     const [edge,from,to,node] = leg;
     if (!canContinue(state.last,edge,state.node)) continue;
     const length = state.length+edge.length;
     push({node,length,cost:state.cost+edge.length*(edge.crossover?1.25:1),next:state.next,
      diverged:state.diverged || !!deviates?.(edge),chain:{leg:[edge,from,to],previous:state.chain},last:edge});
    }
   }
   return winner;
  }

  const winner = search(limit+skipCost*(witnesses.length+1));
  if (!winner?.path?.length) return null;
  const path = winner.path;
  const pathEdges = new Set(path.map(([edge])=>edge.trackKey));
  if (pathEdges.size!==path.length) return null;
  const segments = path.map(([edge,from,to])=>[point(edge.a,edge.b,from),point(edge.a,edge.b,to)]);
  const offsets = [0];
  for (const segment of segments) offsets.push(offsets.at(-1)+metres(...segment));
  let segmentIndex = 0, previousOffset = 0, supported = 0;
  for (const witness of witnesses) {
   let bestOffset = 800, bestSegment = -1, bestPosition;
   for (let i=segmentIndex; i<segments.length; i++) {
    const {offset,t} = projection(witness,...segments[i]);
    const position = offsets[i]+t*(offsets[i+1]-offsets[i]);
    if (position>=previousOffset && offset<bestOffset) {
     bestOffset = offset;
     bestSegment = i;
     bestPosition = position;
    }
   }
   if (bestSegment<0) continue;
   if (bestPosition-previousOffset>witnessGapLimit) return null;
   supported++;
   segmentIndex = bestSegment;
   previousOffset = bestPosition;
  }
  if (supported<Math.ceil(witnesses.length*.65) || offsets.at(-1)-previousOffset>witnessGapLimit) return null;

  // Search again for a credible route outside the winning corridor. Parallel
  // tracks in the same corridor are interchangeable for this confidence check.
  function corridorIndex(legs) {
   const grid = new Map();
   for (const [edge,from,to] of legs) {
    const segment = [point(edge.a,edge.b,from),point(edge.a,edge.b,to)];
    cells(...segment,id=>{
     if (!grid.has(id)) grid.set(id,[]);
     grid.get(id).push(segment);
    });
   }
   return (p,radius) => {
    const dy = radius/111320, dx = dy/Math.max(.1,Math.cos(p[1]*Math.PI/180));
    let found = false;
    cells([p[0]-dx,p[1]-dy],[p[0]+dx,p[1]+dy],id=>{
     if (!found) found = (grid.get(id)||[]).some(segment=>projection(p,...segment).offset<=radius);
    });
    return found;
   };
  }
  const corridors = [corridorIndex(path)], holds = new Set();
  const ceiling = endpointEvidence ? limit+1160 : winner.score+Math.max(360,sourceLength*.008);
  for (let challenge=0; challenge<3; challenge++) {
   const deviation = new Map();
   const competitor = search(ceiling,edge=>{
    if (pathEdges.has(edge.trackKey)) return false;
    if (!deviation.has(edge.trackKey)) {
     const midpoint = point(edge.a,edge.b,.5);
     deviation.set(edge.trackKey,!corridors.some(near=>near(midpoint,180)));
    }
    return deviation.get(edge.trackKey);
   });
   if (!competitor) return {path,holds};
   if (competitor.limited || endpointEvidence) return null;
   const near = corridorIndex(competitor.path);
   const tracks = new Set(competitor.path.map(([edge])=>edge.trackKey));
   for (const leg of path) {
    const [edge,from,to] = leg;
    if (!tracks.has(edge.trackKey) &&
        [from,(from+to)/2,to].some(t=>!near(point(edge.a,edge.b,t),55))) holds.add(leg);
   }
   corridors.push(near);
  }
  return null;
 }

 function evidence(journey) {
  const stationEvidence = Array.isArray(journey.station_evidence) ? journey.station_evidence :
   [journey.station_evidence];
  const stations = stationEvidence.filter(row => typeof row?.station_code === 'string').map(row => ({
   stationId: row.station_code, status: row.classification || 'unknown', reason: row.reason,
   event: ['boarded','alighted','independent-visit'].includes(row.event) ? row.event :
    /departure/.test(row.reason) ? 'boarding-candidate' :
    /alighting/.test(row.reason) ? 'alighting-or-transfer-candidate' : 'unknown'
  }));
  const start=Date.parse(journey.started_at), end=Date.parse(journey.ended_at);
  const duration=(end-start)/1000;
  const endpointSamples = new Map();
  if (stations.length && duration > 0 && duration <= 18*3600) {
   const samples=Array.isArray(journey.capture_route_samples)?journey.capture_route_samples:[];
   for (const sample of samples) {
    if (!Array.isArray(sample)) continue;
    const [lon,lat,accuracy,time,speed]=sample;
    if (accuracy > 0 && accuracy <= 40 && time >= start && time <= end &&
        (time-start < 90000 || end-time < 90000))
     endpointSamples.set(key(lon,lat), {time,speed});
   }
  }
  return {stations, duration, endpointSamples, sourceType:journey.source?.type,
   accurateSamples:journey.source?.type==='android_activity_capture'?
    (journey.capture_route_samples||[]).filter(sample=>Array.isArray(sample)&&sample[2]>0&&sample[2]<=12):[],
   transport:transport.classify(journey), pathReceipt: journey.railway_distance?.network_path_sha256 || null};
 }

 function walkingEndpoint(a,b,length,samples) {
  if (!samples?.size) return false;
  const start=samples.get(key(a[0],a[1])), end=samples.get(key(b[0],b[1]));
  const elapsed=(end?.time-start?.time)/1000;
  return elapsed>=3 && length/elapsed<=2 && start.speed>=0 && start.speed<=2 && end.speed>=0 && end.speed<=2;
 }

 function holdUnsupportedNetworks(graph,route,metadata,spans,tracks,counts,networkUncertainty) {
  if(metadata.transport?.subtype!=='rail'||!spans.length)return spans;
  const heavy=edge=>edgeProfiles(edge).includes('heavy_rail');
  const aligned=spans.reduce((sum,span,i)=>sum+(heavy(tracks[i])?
   span.edge.length*Math.abs(span.to-span.from):0),0);
  const travelled=span=>span.track||[point(span.edge.a,span.edge.b,span.from),point(span.edge.a,span.edge.b,span.to)];
  const native=metadata.sourceType==='android_activity_capture';
  const stop=metadata.stations.some(item=>/^[A-Z]{3}$/.test(item.stationId));
  const first=route.parts[0]?.[0],last=route.parts.at(-1)?.at(-1);
  const endpointFitsHeavy=p=>nearby(graph,p,45).some(({edge})=>heavy(edge));
  const conventional=native&&stop&&aligned>2000 || !native&&!counts.wholeRouteComponents&&
   counts.supportedSourceMetres<counts.sourceMetres*.25&&first&&last&&endpointFitsHeavy(first)&&endpointFitsHeavy(last);
  const held=new Set();
  if(conventional){
   for(const [i,edge] of tracks.entries())if(!heavy(edge))held.add(i);
  }
  // A short switch away from and back to one line needs its own witness.
  // Disjoint route relations and disconnected graph ends identify a branch
  // choice. Close geometry cannot fill in the missing physical connection.
  const branch=edge=>heavy(edge)?lineReference(edge.ref):null;
  if(native&&stop)for(let start=1;start<tracks.length-1;){
   const ref=branch(tracks[start]), before=tracks[start-1], previous=branch(before);
   if(!ref||!previous||previous===ref){start++;continue;}
   let end=start+1;
   while(end<tracks.length&&branch(tracks[end])===ref)end++;
   const after=tracks[end];
   const length=spans.slice(start,end).reduce((sum,span)=>sum+metres(...travelled(span)),0);
   const connects=(a,b)=>a.u===b.u||a.u===b.v||a.v===b.u||a.v===b.v;
   const shares=(a,b)=>a.relations?.some(relation=>b.relations?.includes(relation));
   if(after&&branch(after)===previous&&length>=20&&length<=600&&
      before.relations?.length&&tracks[start].relations?.length&&!shares(before,tracks[start])&&
      !connects(before,tracks[start])&&!connects(tracks[end-1],after)){
    const candidates=spans.slice(start,end).map(travelled);
    const precise=(metadata.accurateSamples||[]).filter(sample=>
     candidates.some(([a,b])=>projection(sample,a,b).offset<5)&&
     !nearby(graph,sample,Math.max(9,sample[2])).some(({edge})=>branch(edge)===previous));
    if(precise.length<2||metres(precise[0],precise.at(-1))<35)
     for(let i=start;i<end;i++)held.add(i);
   }
   start=end;
  }
  if(!held.size)return spans;
  return spans.filter((span,i)=>{
   if(!held.has(i))return true;
   const [a,b]=travelled(span);
   const length=metres(a,b);
   counts.ambiguousTrackMetres=(counts.ambiguousTrackMetres||0)+length;
   const reason='unsupported-network-or-branch';
   networkUncertainty.push({a,b,id:reason+':'+i,coverageState:'ambiguous',coverageReason:reason});
   counts.reasons[reason]=(counts.reasons[reason]||0)+1;
   counts.reasonMetres[reason]=(counts.reasonMetres[reason]||0)+length;
   return false;
  });
 }

 function reconstruct(graph, route, metadata, reconcileCorridors = false) {
  const spans = [], corrected = [], unresolved = [], ambiguous = [], stations = [...metadata.stations];
  const tracks=[],networkUncertainty=[];
  const passed = new Set();
  const counts = {sourceMetres: 0, supportedSourceMetres: 0, unresolvedMetres: 0,
   excludedMetres: 0, sourceSections: 0, supportedSections: 0, unresolvedSections: 0,
   excludedSections: 0, newGaps: 0, reasons: {}, reasonMetres: {}};
  const reject = (a, b, reason, excluded = false) => {
   const length=metres(a,b);
   counts[excluded ? 'excludedMetres' : 'unresolvedMetres'] += length;
   counts[excluded ? 'excludedSections' : 'unresolvedSections']++;
   counts.reasons[reason] = (counts.reasons[reason] || 0)+1;
   counts.reasonMetres[reason] = (counts.reasonMetres[reason] || 0)+length;
   if (!excluded) {
    const previous = unresolved.at(-1);
    if (previous?.at(-1) === a) previous.push(b);
    else unresolved.push([a, b]);
   }
  };
  const duration = metadata.duration;
  let displacement = 0;
  for (const line of route.parts) {
   displacement += metres(line[0], line.at(-1));
  }
  const untrustworthy = duration > 18*3600 || duration > 0 && displacement/duration > 120;
  for (const line of route.parts) {
   let previous, part, previousLeg, pendingGap = false;
   const radius = route.source === 'saved match' ? 24 : 50;
   let candidates = [];
   function addPath(path,inferred,holds) {
    let uncertain;
    for (const leg of path) {
     const [edge, from, to] = leg;
     const p = point(edge.a, edge.b, from), q = point(edge.a, edge.b, to);
     if (holds?.has(leg)) {
      if (!uncertain) {
       uncertain = [p];
       ambiguous.push(uncertain);
      }
      uncertain.push(q);
      counts.ambiguousTrackMetres = (counts.ambiguousTrackMetres||0)+metres(p,q);
      previousLeg = null;
      part = null;
      continue;
     }
     uncertain = null;
     if (!part || metres(part.at(-1), p) > .2) {
      if (part) counts.newGaps++;
      part = [p];
      corrected.push(part);
      previousLeg = null;
     }
     part.push(q);
     for(const span of nationalCorridorSpans(graph,leg,reconcileCorridors)){
      spans.push({...span, confidence: inferred || edge.tunnel ? 'inferred' : 'observed-alignment',
       trackId: edge.id, infrastructureType: edge.kind, serviceEvidence: edge.metadata});
      if(reconcileCorridors)tracks.push(edge);
     }
     const start = from===0?edge.u:from===1?edge.v:null;
     const end = to===0?edge.u:to===1?edge.v:null;
     if(start!==null && previousLeg?.end===start && previousLeg.edge!==edge)
      for(const code of graph.stops.get(start) || []) passed.add(code);
     previousLeg = {edge,end};
    }
   }
   const specific = metadata.transport?.subtype;
   const endpointEvidence = line.length===2 && specific && specific!=='rail' && specific!=='heavy_rail';
   const whole = graph && !graph.incomplete && !untrustworthy && metadata.sourceType==='timeline_import' &&
    route.source==='recorded' && (line.length>=3||endpointEvidence) && line.length<=80 ?
    fitSparseRoute(graph,line,duration,endpointEvidence) : null;
   if (whole) {
    for (let i=1;i<line.length;i++) {
     const length = metres(line[i-1],line[i]);
     if (length<.2) continue;
     counts.sourceMetres += length;
     counts.supportedSourceMetres += length;
     counts.sourceSections++;
     counts.supportedSections++;
    }
    counts.wholeRouteComponents = (counts.wholeRouteComponents||0)+1;
    addPath(whole.path,true,whole.holds);
    continue;
   }
   for (let i = 1; i < line.length; i++) {
    const a = line[i-1], b = line[i], length = metres(a, b);
    if (length < .2) continue;
    counts.sourceMetres += length;
    counts.sourceSections++;
    const ends = graph && !untrustworthy ? nearby(graph, b, radius).slice(0, 10) : [];
    const starts = previous ? [previous] :
     graph && !untrustworthy ? (candidates.length ? candidates : nearby(graph, a, radius).slice(0, 10)) : [];
    candidates = ends;
    let result;
    if (untrustworthy) result = {reason: 'implausible-journey-timing', excluded: true};
    else if (line.length < 3 && route.source !== 'saved match') result = {reason: 'insufficient-observations', excluded: true};
    else if (!graph) result = {reason: 'reference-unavailable'};
    else if (length > 6500) result = {reason: 'observation-gap-limit'};
    else if (!starts.length || !ends.length) result = {reason: 'no-nearby-track'};
    else if (walkingEndpoint(a,b,length,metadata.endpointSamples))
     result = {reason: 'slow-station-endpoint', excluded: true};
    else if (length < 12 && starts[0].offset + ends[0].offset > length*2)
     result = {reason: 'station-or-gps-drift'};
    else result = align(graph, a, b, starts, ends, Math.min(170, 25+length*.045));
    if (!result.path) {
     reject(a, b, result.reason, result.excluded);
     previous = null;
     if (part) pendingGap = true;
     part = null;
     previousLeg = null;
     continue;
    }
    if (pendingGap) {
     counts.newGaps++;
     pendingGap = false;
    }
    counts.supportedSourceMetres += length;
    counts.supportedSections++;
    previous = result.end;
    addPath(result.path,length>400);
   }
  }
  for (const stationId of passed) stations.push({stationId, name:graph.stopNames?.get(stationId),
   event: 'traversed', status: 'inferred'});
  const supported=reconcileCorridors&&graph?holdUnsupportedNetworks(graph,route,metadata,spans,tracks,counts,networkUncertainty):spans;
  return {parts: corrected, spans:supported, unresolved, ambiguous, counts, stations, referenceRevision: graph?.revision,
   ...(networkUncertainty.length?{networkUncertainty}:{}),
   ...(reconcileCorridors&&graph?{parallelAlternatives:(edge,from,to)=>parallelAlternatives(graph,edge,from,to)}:{}),
   pathReceipt: metadata.pathReceipt};
 }

 async function readGraphResponse(response) {
  if (!response.ok) throw Error('Rail reference unavailable');
  const buffer = new Uint8Array(await response.arrayBuffer());
  return buffer[0] === 31 && buffer[1] === 139 ?
    new Response(new Blob([buffer]).stream().pipeThrough(new DecompressionStream('gzip'))).json() :
    JSON.parse(new TextDecoder().decode(buffer));
 }

 function create(request = fetch, url = './reference-network/rail-v1/network.json.gz') {
  let pending;
  return () => {
   pending ??= (async () => {
    const decoded = await readGraphResponse(await request(url));
    if (decoded.revision !== revision) throw Error('Unexpected rail reference revision');
    return index(decoded);
   })().catch(() => {pending = null; return null;});
   return pending;
  };
 }

 // Both public snapshots use shared OSM nodes. Prefer the regional edge
 // where the same physical edge occurs in both catalogues.
 function combined(regional, tiles) {
  const sources = [regional,...tiles].filter(Boolean);
  if (!sources.length) return null;
  if (sources.length === 1) return sources[0];
  // The path search revisits the same merged grid cells and vertices.
  // Retain entries only for the lifetime of this journey's merged graph.
  const memo = read => {
   const values = new Map();
   return {get(id) {
    if (!values.has(id)) values.set(id,read(id));
    return values.get(id);
   }};
  };
  const find = field => memo(id => {
   for (const graph of sources) if (graph[field].has(id)) return graph[field].get(id);
  });
  const nodes = find('nodes');
  const compatible = edge => metres(edge.a,nodes.get(edge.u))<=3 && metres(edge.b,nodes.get(edge.v))<=3;
  const tracks = (lists, unwrap) => {
   const found = new Set(), output = [];
   for (const list of lists) for (const item of list||[]) {
    const edge = unwrap(item);
    if (found.has(edge.trackKey) || edge.physical<0 && regional?.trackKeys.has(edge.trackKey) ||
        !compatible(edge)) continue;
    found.add(edge.trackKey);
    output.push(item);
   }
   return output;
  };
  return {revision:sources.map(graph=>graph.revision).filter((value,i,all)=>all.indexOf(value)===i).join('+'),
   nodes,edges:find('edges'),trackKeys:find('trackKeys'),stopNames:find('stopNames'),
   grid:memo(id=>tracks(sources.map(graph=>graph.grid.get(id)),edge=>edge)),
   adjacency:memo(id=>tracks(sources.map(graph=>graph.adjacency.get(id)),item=>item[0])),
   stops:{get:id=>new Set(sources.flatMap(graph=>[...(graph.stops.get(id)||[])]))}};
 }

 function createNetwork(request = fetch, root = './reference-network/rail-uk-v1/') {
  const region = create(request);
  const cache = new Map();
  let manifest;
  async function tile(id) {
   let entry = cache.get(id);
   if (entry) cache.delete(id);
   else entry = (async () => {
    const data = await readGraphResponse(await request(root+id+'.json.gz'));
    if (data.revision !== nationalRevision) throw Error('Unexpected national rail reference revision');
    return index(data);
   })().catch(() => {cache.delete(id);return null;});
   cache.set(id,entry);
   if (cache.size>8) cache.delete(cache.keys().next().value);
   return entry;
  }
  return async (route, metadata) => {
   if (metadata.duration > 18*3600) return {graph:null,unavailable:false};
   manifest ??= (async () => {
    const data = await readGraphResponse(await request(root+'index.json'));
    if (data.revision !== nationalRevision || !Array.isArray(data.tiles))
     throw Error('Unexpected national rail index revision');
    return new Set(data.tiles);
   })().catch(() => {manifest=null;return null;});
   const [regional, available] = await Promise.all([region(),manifest]);
   const selected = new Set();
   let limited = false;
   for (const line of route.parts) for (const [lon,lat] of line) {
    if (lat<49 || lat>61 || lon< -9 || lon>2) continue;
    for (const x of new Set([Math.floor(lon-.002),Math.floor(lon+.002)]))
     for (const y of new Set([Math.floor(lat-.002),Math.floor(lat+.002)])) {
      const id = x+'_'+y;
      if (!available?.has(id) || selected.has(id)) continue;
      if (selected.size<8) selected.add(id);
      else limited = true;
     }
   }
   const national = await Promise.all([...selected].map(tile));
   const unavailable = !regional||!available||national.some(value=>!value);
   const graph = combined(regional,national.filter(Boolean));
   return {graph:graph && {...graph,incomplete:limited||unavailable}, limited, unavailable};
  };
 }

 const edgeProfiles = edge => edge.metadata?.profiles ||
  [edge.kind==null||edge.kind==='rail'?'heavy_rail':transport.subtype(edge.kind)];
 function forSubtype(graph, subtype) {
  if (!graph || subtype==='rail') return graph;
  const accepts = edge => {
   const profiles = edgeProfiles(edge);
   return profiles.includes(subtype) || subtype==='light_rail' && profiles.includes('tram') ||
    subtype==='tram' && profiles.includes('light_rail');
  };
  return {...graph,grid:{get:id=>(graph.grid.get(id)||[]).filter(accepts)},
   adjacency:{get:id=>(graph.adjacency.get(id)||[]).filter(leg=>accepts(leg[0]))}};
 }

 function createUrbanNetwork(request, root) {
  let manifest;
  const cache = new Map();
  function tile(id) {
   let entry = cache.get(id);
   if (entry) cache.delete(id);
   else entry = (async()=>{
    const data = await readGraphResponse(await request(root+id+'.json.gz'));
    if (data.revision!==urbanRevision) throw Error('Unexpected multimodal railway tile');
    return index(data);
   })().catch(()=>{cache.delete(id);return null;});
   cache.set(id,entry);
   if(cache.size>5)cache.delete(cache.keys().next().value);
   return entry;
  }
  return async (route, subtype) => {
   manifest ??= (async()=>{
    const data = await readGraphResponse(await request(root+'index.json'));
    if(data.revision!==urbanRevision || !data.tiles)throw Error('Unexpected multimodal railway index');
    return data.tiles;
   })().catch(()=>{manifest=null;return null;});
   const available = await manifest;
   const ids = new Set();
   let limited = false;
   for(const line of route.parts)for(const [lon,lat] of line){
    for(const x of new Set([Math.floor(lon-.015),Math.floor(lon+.015)]))
     for(const y of new Set([Math.floor(lat-.015),Math.floor(lat+.015)])){
      const id=x+'_'+y;
      const profiles=available?.[id]?.profiles;
      if(!profiles || ids.has(id))continue;
      if(subtype!=='rail' && !profiles.includes(subtype) &&
         !(subtype==='light_rail'&&profiles.includes('tram')||subtype==='tram'&&profiles.includes('light_rail')))continue;
      if(ids.size<5)ids.add(id);
      else limited=true;
     }
   }
   const tiles=await Promise.all([...ids].map(tile));
   const unavailable=!available||tiles.some(value=>!value);
   const graph=combined(null,tiles.filter(Boolean));
   return {graph:graph&&{...graph,incomplete:unavailable||limited},unavailable,limited};
  };
 }

 function describe(result, classification, inferSubtype) {
  if(!classification)return result;
  const networks=new Set(), serviceCandidates=new Map(), infrastructureTypes=new Set(), profiles=new Set();
  for(const span of result.spans){
   if(span.infrastructureType)infrastructureTypes.add(span.infrastructureType);
   for(const profile of span.serviceEvidence?.profiles||[])profiles.add(profile);
   for(const name of span.serviceEvidence?.networks||[])networks.add(name);
   for(const service of span.serviceEvidence?.services||[])serviceCandidates.set(service.id,service);
  }
  if(inferSubtype && profiles.size===1 && !profiles.has('heavy_rail')){
   classification={...classification,subtype:[...profiles][0],basis:'network-alignment'};
  }
  return {...result,transport:{...classification,networks:[...networks].sort(),
   serviceCandidates:[...serviceCandidates.values()],infrastructureTypes:[...infrastructureTypes].sort()}};
 }

 function createMatcher(request=fetch, urbanRoot='./reference-network/rail-modes-v1/') {
  const original=createNetwork(request), urban=createUrbanNetwork(request,urbanRoot);
  let gradeReference;
  async function grades() {
   gradeReference??=request('./reference-network/rail-grade-v1.json.gz',{signal:AbortSignal.timeout(5000)})
    .then(async response=>{
     if(!response.ok)return null;
     const data=await readGraphResponse(response);
     return data.version===1&&data.source==='OpenStreetMap contributors'?
      new Map(data.ways.map(row=>[row[0],row])):null;
    }).catch(()=>null);
   return gradeReference;
  }
  return async (route,evidence,{reconcileCorridors=false}={}) => {
   const classification=evidence.transport;
   const subtype=classification?.subtype||'rail';
   const base=await original(route,evidence);
   const isGeneric=subtype==='rail';
   const isConventional=isGeneric||subtype==='heavy_rail';
   const gradeMap=reconcileCorridors&&isConventional&&base.graph&&await grades();
   const network=gradeMap?{...base.graph,grades:gradeMap}:base.graph;
   const baseline=isConventional ? reconstruct(forSubtype(network,subtype),route,evidence,reconcileCorridors) : null;
   const source=baseline?.counts.sourceMetres||0;
   // Keep established, well-supported conventional rail results. A legacy
   // generic label may be recovered only from strong within-journey evidence.
   if(evidence.duration>18*3600 || subtype==='heavy_rail' ||
      isGeneric&&(baseline.counts.wholeRouteComponents||!source||
       baseline.counts.supportedSourceMetres>=source*.75)){
    return {...base,rail:describe(baseline||reconstruct(null,route,evidence),classification,false)};
   }
   const candidate=await urban(route,subtype);
   const graph=forSubtype(candidate.graph&&{...candidate.graph,canonicalReference:base.graph},subtype);
   const matched=reconstruct(graph,route,evidence);
   const credible=matched.counts.wholeRouteComponents && matched.parts.length===1 &&
    matched.counts.supportedSourceMetres>baseline?.counts.supportedSourceMetres*3;
   if(isGeneric&&!credible)return {...base,rail:describe(baseline,classification,false)};
   return {...candidate,rail:describe(matched,classification,isGeneric)};
  };
 }

 return {create, createNetwork, createMatcher, index, evidence, reconstruct, nationalCorridorSpans};
})();
if (typeof module !== 'undefined') module.exports = RailCoverage;
