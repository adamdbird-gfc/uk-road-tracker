"""Compile exact physical intervals outside the Android heap."""
import collections, math, struct, gzip, json, re
from pathlib import Path

def network(assets):
    # Read only tiles in the pinned detailed network. Use native node IDs,
    # exact coordinates and route designations, never a name search.
    tiles={tuple(map(int,p.name.split('.')[0].split('_')))
           for p in (assets/'reference-network/v1').glob('*_*.json.gz.bin')}
    with (assets.parent/'uk-road-reference-v1.bin').open('rb') as f:
        f.seek(40)
        table=f.read(struct.unpack('>I',f.read(4))[0]*16)
        for x,y,start,size in struct.iter_unpack('>iiii',table):
            if (x,y) not in tiles: continue
            f.seek(start)
            tile=gzip.decompress(f.read(size))
            pos=0
            while pos<len(tile):
                w,u,v,ax,ay,bx,by,d,flags,n=struct.unpack_from('>qqqiiiibBH',tile,pos)
                pos+=44
                ref=tile[pos:pos+n].decode().split(chr(31))[-1]
                pos+=n
                if re.fullmatch('A[1-9][0-9]*',ref) and u!=v:
                    yield int(ref[1:]),u,v,(ax/1e7,ay/1e7),(bx/1e7,by/1e7)

def metric(a,b):
    return complex((a[0]-b[0])*111195*math.cos(math.radians(b[1])),(a[1]-b[1])*111195)

def blend(a,b,t):
    return tuple(x+(y-x)*t for x,y in zip(a,b))

def lengths(points):
    s=[0.]
    for a,b in zip(points,points[1:]): s.append(s[-1]+abs(metric(a,b)))
    return s

def project(p,a,b):
    v=metric(b,a)
    t=max(0.,min(1.,(metric(p,a)/v).real))
    return abs(metric(p,a)-v*t),t

def cell(p):
    return math.floor(p[0]*1000),math.floor(p[1]*1000)

class Graph:
    def __init__(self):
        self.xy={}
        self.junctions={}
        self.links=collections.defaultdict(set)
        self.cells=collections.defaultdict(set)

    def add(self,u,v,a,b):
        if a==b or v in self.links[u]:return
        self.xy[u]=a
        self.xy[v]=b
        self.links[u].add(v)
        self.links[v].add(u)
        n=1+int(abs(metric(a,b))/30)
        for i in range(n+1):
            self.cells[cell(blend(a,b,i/n))].add(tuple(sorted((u,v))))

    def position(self,p):
        if tuple(p) in self.junctions:return self.junctions[tuple(p)]
        x,y=cell(p)
        choices={}
        for i in range(x-1,x+2):
            for j in range(y-1,y+2):
                for u,v in self.cells.get((i,j),()):
                    d,t=project(p,self.xy[u],self.xy[v])
                    if d>12:continue
                    key=(u,u,0.) if t==0 else (v,v,0.) if t==1 else (u,v,t)
                    choices[key]=d
        if not choices:return None
        best=min(choices,key=choices.get)
        # Different nearby carriageways must not compete for this endpoint.
        local=set(best[:2])
        for _ in range(8):
            more={v for u in local if len(self.links[u])==2 for v in self.links[u]
                  if abs(metric(self.xy[v],p))<=choices[best]+4}
            if more<=local:break
            local.update(more)
        for other,d in choices.items():
            if d<choices[best]+3 and not local.intersection(other[:2]):return None
        return best

    def route(self,points):
        start=self.position(points[0])
        end=self.position(points[-1])
        if not start or not end or start==end:return
        s=lengths(points)
        if s[-1]<1 or len(set(s))!=len(s):return
        # Only a unique, connected, non-branching chain with compatible
        # heading, stationing and shape in both directions can own the path.
        def chains():
            a,b,t=start
            c,d,h=end
            if a==c and b==d:
                yield [(a,b,t,h)]
                return
            for node in sorted(set((a,b))):
                pieces=[] if a==b else [(a,b,t,float(node==b))]
                prev=None if a==b else (a if node==b else b)
                for nxt in sorted(self.links[node]-{prev}):
                    path=pieces.copy()
                    u,v=node,nxt
                    seen=set()
                    while u not in seen:
                        seen.add(u)
                        if u in (c,d):
                            if c==d:yield path
                            elif v in (c,d):yield path+[(c,d,float(u==d),h)]
                            break
                        path.append((u,v,0.,1.))
                        if c!=d and v in (c,d):
                            yield path+[(c,d,float(v==d),h)]
                            break
                        if v==c==d:
                            yield path
                            break
                        if abs(metric(self.xy[v],points[0]))>s[-1]*1.35+12:break
                        more=self.links[v]-{u}
                        if len(more)!=1:break
                        u,v=v,next(iter(more))
        found=None
        for chain in chains():
            if not chain:continue
            xy=[blend(self.xy[u],self.xy[v],l) for u,v,l,h in chain]
            u,v,l,h=chain[-1]
            xy.append(blend(self.xy[u],self.xy[v],h))
            m=lengths(xy)
            if not .65*s[-1]<=m[-1]<=1.35*s[-1]:continue
            if (metric(xy[-1],xy[0])/metric(points[-1],points[0])).real<=0:continue
            knots=sorted(set([x/s[-1] for x in s]+[x/m[-1] for x in m]))
            out=[]
            i=j=0
            for l,h in zip(knots,knots[1:]):
                if h-l<1e-12:continue
                while i+2<len(s) and s[i+1]/s[-1]<=l+1e-12:i+=1
                while j+2<len(m) and m[j+1]/m[-1]<=l+1e-12:j+=1
                def part(k,dist,f):
                    if f==dist[k]/dist[-1]:return 0.
                    if f==dist[k+1]/dist[-1]:return 1.
                    return max(0.,min(1.,(f-dist[k]/dist[-1])/((dist[k+1]-dist[k])/dist[-1])))
                u,v,a,b=chain[j]
                pair=[]
                for f in (l,h):
                    t=part(i,s,f)
                    r=part(j,m,f)
                    z=a if r==0 else b if r==1 else a+(b-a)*r
                    p=blend(self.xy[u],self.xy[v],z)
                    if abs(metric(p,blend(points[i],points[i+1],t)))>12:break
                    pair.append((t,p,z if u<v else 1-z))
                if len(pair)!=2:break
                out.append((i+1,min(u,v),max(u,v),*pair))
            else:
                if found is not None and found!=out:return
                found=out
        return found

def compile_paths(root,assets,rows):
    graphs=collections.defaultdict(Graph)
    for n,u,v,a,b in rows:graphs[n].add(u,v,a,b)
    result={}
    ends=collections.defaultdict(set)
    for n,g in sorted(graphs.items()):
        src=root/'canonical-a-roads-v5'/('GB-A%d.json'%n)
        if not src.exists():continue
        for path in json.loads(src.read_bytes())['paths']:
            for point in path[:1]+path[-1:]:
                if cell(point) in g.cells:ends[tuple(point[:2])].add(n)
    for point,refs in ends.items():
        if len(refs)<2:continue
        sets=[]
        for n in refs:
            g=graphs[n]
            x,y=cell(point)
            sets.append({node for i in range(x-1,x+2) for j in range(y-1,y+2)
                         for edge in g.cells.get((i,j),()) for node in edge
                         if abs(metric(g.xy[node],point))<=12})
        common=set.intersection(*sets)
        # Do not independently move a junction onto two different roads.
        junction=None
        if len(common)==1:
            u=next(iter(common))
            junction=(u,u,0.)
        for n in refs:graphs[n].junctions[point]=junction
    for n,g in sorted(graphs.items()):
        src=root/'canonical-a-roads-v5'/('GB-A%d.json'%n)
        if not src.exists():continue
        paths=json.loads(src.read_bytes())['paths']
        for i,p in enumerate(paths):
            if len(p)<2 or p[0][:2]==p[-1][:2]:continue
            chain=g.route([q[:2] for q in p])
            if chain:result[n,i]=chain
    return graphs,result

def conflicting_paths(physical):
    conflict=set()
    for rows in physical.values():
        # Reject only participants in an overlap. A third path that
        # ends at the same node may own a disjoint part of this edge.
        active=[]
        for lo,hi,n,i in sorted(rows):
            active=[r for r in active if r[0]>lo+1e-9]
            if active:
                conflict.add((n,i))
                conflict.update((a,b) for _,a,b in active)
            active.append((hi,n,i))
    return conflict

def package(root,assets,data,records):
    graphs,paths=compile_paths(root,assets,network(assets))
    physical=collections.defaultdict(list)
    shapes=collections.defaultdict(list)
    # A single physical interval cannot belong to two catalogue paths.
    for (n,i),chain in paths.items():
        for j,u,v,(_,_,a),(_,_,b) in chain:
            physical[u,v].append((min(a,b),max(a,b),n,i))
    conflict=conflicting_paths(physical)
    owners=collections.defaultdict(list)
    for (n,i),chain in paths.items():
        if (n,i) in conflict:continue
        g=graphs[n]
        for j,u,v,(l,p,a),(h,q,b) in chain:
            if b<a:a,b,l,h=b,a,h,l
            if a>=b or l==h:raise ValueError('degenerate physical mapping')
            owners[u,v].append((u,v,*[round(k*1e7) for k in (*g.xy[u],*g.xy[v])],a,b,n,i,j,l,h))
            shapes[n].append((i,j,min(l,h),*p,*q,max(l,h)))
    # Replace only complete, unambiguous aliases. Partial ownership retains
    # the original r511 mapping. No new credit is inferred between intervals.
    def complete(rows):
        cursor=0.
        for row in sorted(rows,key=lambda x:x[6]):
            if abs(row[6]-cursor)>1e-10:return False
            cursor=row[7]
        return abs(cursor-1)<1e-10
    targets={k:rows for k,rows in owners.items() if complete(rows)}
    base=collections.defaultdict(list)
    for row in records:base[row[:2]].append(row)
    base.update(targets)
    walks=collections.defaultdict(list)
    for key,a,b,l,h,target,r,s,reason in data['aliases']:
        if reason not in ('mapped-sidewalk','same-road-bridge-deck','street-frontage-topology'):continue
        u,v=map(int,key.split(':'))
        if u>=v or r==s or h<=l or (u,v) in base:continue
        for row in targets.get(tuple(map(int,target.split(':'))),()):
            x,y,n,i,j,c,d=row[6:]
            lo,hi=max(min(r,s),x),min(max(r,s),y)
            if hi<=lo:continue
            if s<r:lo,hi=hi,lo
            def source(t):return l if t==r else h if t==s else l+(h-l)*(t-r)/(s-r)
            def dest(t):return c if t==x else d if t==y else c+(d-c)*(t-x)/(y-x)
            walks[u,v].append((u,v,*[round(k*1e7) for k in (*a[:2],*b[:2])],
                               source(lo),source(hi),n,i,j,dest(lo),dest(hi)))
    for k,rows in walks.items():
        if complete(rows):base[k]=rows
    records.clear()
    for rows in base.values():
        cursor=0.
        for row in sorted(rows,key=lambda x:x[6]):
            if abs(row[6]-cursor)<1e-12:row=(*row[:6],cursor,*row[7:])
            cursor=row[7]
            records.append(row)
    # Adjacent unclassified spans retain their own vertices. The endpoint
    # of an existing catalogue connection has one shared coordinate, even
    # where only one incident path has a full physical correspondence.
    shared={}
    for (n,i),chain in paths.items():
        if (n,i) in conflict:continue
        for point,junction in graphs[n].junctions.items():
            if junction:shared[point]=graphs[n].xy[junction[0]]
    for n in sorted(graphs):
        src=root/'canonical-a-roads-v5'/('GB-A%d.json'%n)
        if not src.exists():continue
        paths_for_road=json.loads(src.read_bytes())['paths']
        nodes=shared.copy()
        for i,p in enumerate(paths_for_road):
            if (n,i) not in paths or (n,i) in conflict:continue
            chain=paths[n,i]
            nodes[tuple(p[0][:2])]=chain[0][3][1]
            nodes[tuple(p[-1][:2])]=chain[-1][4][1]
        for i,p in enumerate(paths_for_road):
            if (n,i) in paths and (n,i) not in conflict:continue
            if len(p)<2:continue
            a,b=tuple(p[0][:2]),tuple(p[-1][:2])
            if a not in nodes and b not in nodes:continue
            for j in sorted({1,len(p)-1}):
                x=nodes.get(a,a) if j==1 else p[j-1][:2]
                y=nodes.get(b,b) if j==len(p)-1 else p[j][:2]
                shapes[n].append((i,j,0.,*x,*y,1.))
    directory=assets/'physical'
    directory.mkdir(exist_ok=True)
    for n,rows in shapes.items():
        with (directory/('A%d.bin'%n)).open('wb') as f:
            f.write(struct.pack('>i',len(rows)))
            for row in sorted(rows):f.write(struct.pack('>ii6d',*row))
    print('Physical paths',len(paths)-len(conflict),'road edges',len(targets),'sidewalks',len(base.keys() & walks.keys()))
    assert shapes
