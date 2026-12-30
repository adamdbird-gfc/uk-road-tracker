package com.roadprints.capture;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Rail section projection. Join observations through shared OSM nodes, never coordinate proximity alone. */
final class NationalRailSections {
    // Each endpoint has a directed index. XOR 1 crosses the edge. next walks
    // around a junction. Centimetres keep the national graph within a mobile heap.
    private final int[] x,y,next;
    private long[] junctions, cells;
    private int count;
    private static final int SHIFT=21, MASK=(1<<SHIFT)-1;
    private final BooleanSupplier stop;

    NationalRailSections(int size, BooleanSupplier stop) {
        if (size<=0 || size>500000) throw new IllegalArgumentException();
        this.stop=stop;
        x=new int[2*size];
        y=new int[x.length];
        next=new int[x.length];
        junctions=new long[x.length];
    }

    private void check() {
        if (stop.getAsBoolean()) throw new CancellationException();
    }

    private void point(long node,double east,double north) {
        if (node<0 || node>Long.MAX_VALUE>>SHIFT) throw new IllegalArgumentException();
        x[count]=(int)Math.round(east*100);
        y[count]=(int)Math.round(north*100);
        junctions[count]=(node<<SHIFT)|count;
        count++;
    }

    void add(long a,long b,double ax,double ay,double bx,double by) {
        if ((count&2047)==0) check();
        point(a,ax,ay);
        point(b,bx,by);
    }

    private static int cell(double metres) { return (int)Math.floor(metres/256); }
    private static long key(int i,int j) { return (((long)i<<20)+j)<<SHIFT; }

    void index() {
        if (count!=x.length) throw new IllegalStateException();
        Arrays.sort(junctions);
        for (int i=0;i<count;) {
            int first=i;
            do {
                int p=(int)junctions[i]&MASK;
                i++;
                boolean more=i<count && junctions[i]>>SHIFT==junctions[first]>>SHIFT;
                next[p]=(int)junctions[more?i:first]&MASK;
                if (!more) break;
            } while (true);
        }
        junctions=null;
        int n=0;
        for (int pass=0;pass<2;pass++) {
            if (pass==1) cells=new long[n];
            n=0;
            for (int p=0;p<count;p+=2) {
                if ((p&2047)==0) check();
                int left=cell(Math.min(x[p],x[p+1])*.01-24);
                int right=cell(Math.max(x[p],x[p+1])*.01+24);
                int bottom=cell(Math.min(y[p],y[p+1])*.01-24);
                int top=cell(Math.max(y[p],y[p+1])*.01+24);
                for (int i=left;i<=right;i++) for (int j=bottom;j<=top;j++) {
                    if (n>=1500000) throw new IllegalStateException();
                    if (pass==1) cells[n]=key(i,j)|p;
                    n++;
                }
            }
        }
        Arrays.sort(cells);
    }

    private double length(int p) {
        return Math.hypot(x[p]-x[p^1],y[p]-y[p^1])*.01;
    }

    private RailwayMatcher.Edge edge(int p) {
        return new RailwayMatcher.Edge(p,0,0,x[p]*.01,y[p]*.01,x[p^1]*.01,y[p^1]*.01,length(p),"",true);
    }

    // Proximity is a veto for automatic road classification, never proof of train travel.
    boolean nearTrack(RailwayMatcher.Fix fix) {
        long k=key(cell(fix.x()),cell(fix.y()));
        int start=Arrays.binarySearch(cells,k);
        for(int i=start<0?~start:start;i<cells.length && cells[i]<=k+MASK;i++){
            if(edge((int)cells[i]&MASK).hit(fix).residual()<=24)return true;
        }
        return false;
    }

    private record Anchor(RailwayMatcher.Fix fix,List<RailwayMatcher.Hit> hits) {}
    private Anchor anchor(RailwayMatcher.Fix f) {
        long k=key(cell(f.x()),cell(f.y()));
        int start=Arrays.binarySearch(cells,k);
        var hits=new ArrayList<RailwayMatcher.Hit>();
        for (int i=start<0 ? ~start : start;i<cells.length && cells[i]<=k+MASK;i++) {
            var hit=edge((int)cells[i]&MASK).hit(f);
            if (hit.residual()<=24) hits.add(hit);
            if (hits.size()>48) return null;
        }
        return hits.isEmpty()?null:new Anchor(f,hits);
    }

    private record Step(int node,double cost,Step prev,int via) implements Comparable<Step> {
        public int compareTo(Step other) {
            int order=Double.compare(cost,other.cost);
            if (order==0) order=Integer.compare(node,other.node);
            return order!=0?order:Integer.compare(via,other.via);
        }
    }

    private int node(int p) {
        int id=p;
        for (int q=next[p];q!=p;q=next[q]) id=Math.min(id,q);
        return id;
    }

    // Seed both ends of each witnessed track, excluding the boundary edges
    // themselves from display. A switch or crossing is traversable only by node ID.
    private Map<Integer,Step> search(Anchor a,Anchor targetAnchor,double limit) {
        var queue=new PriorityQueue<Step>();
        for (var h:a.hits) {
            int p=(int)h.edge().id();
            // At a vertex, seeding the far ends as well can remove both
            // incident edges from the displayed interior on equal cost ties.
            if (h.fraction()<1) queue.add(new Step(node(p),h.residual()+h.fraction()*length(p),null,-1));
            if (h.fraction()>0) queue.add(new Step(node(p+1),h.residual()+(1-h.fraction())*length(p),null,-1));
        }
        var seen=new HashMap<Integer,Step>();
        while (!queue.isEmpty()) {
            check();
            Step s=queue.remove();
            if (s.cost>limit) break;
            // Straight-line distance is a lower bound on remaining rail travel.
            if (s.cost+Math.hypot(x[s.node]*.01-targetAnchor.fix.x(),
                    y[s.node]*.01-targetAnchor.fix.y())>limit+1) continue;
            if (seen.putIfAbsent(s.node,s)!=null) continue;
            if (seen.size()>24000) return null;
            int p=s.node;
            do {
                int target=node(p^1);
                if (!seen.containsKey(target)) queue.add(new Step(target,s.cost+length(p),s,p));
                p=next[p];
            } while (p!=s.node);
        }
        return seen;
    }

    private static double distance(Anchor a,Anchor b) {
        return Math.hypot(a.fix.x()-b.fix.x(),a.fix.y()-b.fix.y());
    }

    private boolean reversal(int a,int b) {
        return (double)(x[a^1]-x[a])*(x[b^1]-x[b])+(double)(y[a^1]-y[a])*(y[b^1]-y[b])<0;
    }

    private boolean forward(Step s) {
        for (;s.prev!=null && s.prev.prev!=null;s=s.prev)
            if (reversal(s.prev.via,s.via)) return false;
        return true;
    }

    private boolean through(Step s,Step t) {
        // A train cannot reverse through a switch to manufacture a diversion.
        if (s.prev!=null && t.prev!=null && reversal(s.via,t.via^1)) return false;
        if (!forward(s) || !forward(t)) return false;
        var visited=new HashSet<Integer>();
        for (Step p=s;p!=null;p=p.prev) visited.add(p.node);
        for (Step p=t.prev;p!=null;p=p.prev) if (!visited.add(p.node)) return false;
        return true;
    }

    private boolean nearSegment(int p,int v) {
        double dx=x[p^1]-x[p],dy=y[p^1]-y[p];
        double u=x[v]-x[p],w=y[v]-y[p];
        double t=Math.max(0,Math.min(1,(u*dx+w*dy)/(dx*dx+dy*dy)));
        return Math.hypot(u-t*dx,w-t*dy)<=5000;
    }

    private List<Integer> connect(Anchor a,Anchor b) {
        // Resolve ties consistently when the same observations are reversed.
        if (a.fix.x()>b.fix.x() || (a.fix.x()==b.fix.x() && a.fix.y()>b.fix.y())) {
            var reverse=connect(b,a);
            if (reverse==null) return null;
            Collections.reverse(reverse);
            reverse.replaceAll(p->p^1);
            return reverse;
        }
        double chord=distance(a,b);
        if (chord<50 || chord>40000) return null;
        double limit=chord*1.32+60;
        if (a.fix.time()>0 && b.fix.time()>0) {
            // Generous physical upper bound for high-speed trains including fix uncertainty.
            limit=Math.min(limit,Math.abs(a.fix.time()-b.fix.time())*.10+80);
            if (chord>limit) return null;
        }
        var from=search(a,b,limit);
        var to=search(b,a,limit);
        if (from==null || to==null) return null;
        Step best=null;
        double cost=limit;
        for (var s:from.values()) {
            check();
            var t=to.get(s.node);
            if (t!=null && t.prev==null && (s.cost+t.cost<cost ||
                    (best!=null && s.cost+t.cost==cost && s.node<best.node))) {
                best=s;
                cost=s.cost+t.cost;
            }
        }
        if (best==null || best.prev==null || !forward(best)) return null;
        var path=new ArrayList<Integer>();
        for (Step s=best;s.prev!=null;s=s.prev) path.add(s.via);
        Collections.reverse(path);
        // Reject a competing through route. A dead end reached from the
        // same neighbour in both searches is not an alternative.
        for (var s:from.values()) {
            check();
            var t=to.get(s.node);
            if (t==null || s.cost+t.cost>limit || (s.prev!=null && t.prev!=null && s.prev.node==t.prev.node)) continue;
            if (s.cost+t.cost>cost+Math.max(100,chord*.15)) continue;
            boolean close=false;
            for (int p:path) {
                if (nearSegment(p,s.node)) {
                    close=true;
                    break;
                }
            }
            // Boundary edges are excluded from display, but they still
            // belong to the corridor when challenging an alternative.
            if (!close) {
                for (var hit:a.hits) if (nearSegment((int)hit.edge().id(),s.node)) close=true;
                for (var hit:b.hits) if (nearSegment((int)hit.edge().id(),s.node)) close=true;
            }
            if (!close && s.cost>60 && t.cost>60 && through(s,t)) return null;
        }
        return path;
    }

    // Decimate closely spaced fixes in a stable direction. Reverse the
    // rendered geometry back afterwards, retaining barriers in both directions.
    private static boolean reversed(List<RailwayMatcher.Fix> points) {
        for (int i=0;i<points.size()/2;i++) {
            var a=points.get(i);
            var b=points.get(points.size()-1-i);
            if (a==b) continue;
            if (a==null || b==null) return a==null;
            if (a.x()!=b.x()) return a.x()>b.x();
            if (a.y()!=b.y()) return a.y()>b.y();
        }
        return false;
    }

    private boolean supported(List<Integer> path,RailwayMatcher.Fix fix,double radius) {
        for (int p:path) if (edge(p).hit(fix).residual()<=radius) return true;
        return false;
    }

    String project(List<RailwayMatcher.Fix> points) {
        return project(points,null);
    }

    String project(List<RailwayMatcher.Fix> points,NetworkFirstRailway regional) {
        if (points.size()<3 || points.size()>RailwayMatcher.MAX_FIXES) return "";
        boolean reverse=reversed(points);
        if (reverse) {
            points=new ArrayList<>(points);
            Collections.reverse(points);
        }
        var accepted=new LinkedHashMap<Integer,Integer>();
        Anchor a=null,b=null;
        List<Integer> previous=null;
        boolean previousShown=false;
        var missed=new ArrayList<RailwayMatcher.Fix>();
        List<Integer> tentative=null;
        for (var fix:points) {
            check();
            Anchor c=fix==null?null:anchor(fix);
            // Preserve explicit barriers. Unmatched samples must still agree
            // with the proposed corridor before we can cross them.
            if (fix!=null && c==null && missed.size()<16) {
                missed.add(fix);
                continue;
            }
            if (b!=null && c!=null && distance(b,c)<50) continue;
            var current=b==null || c==null?null:connect(b,c);
            if (!missed.isEmpty() && b!=null && c!=null) {
                for (var sample:missed) {
                    if (current==null || !supported(current,sample,NetworkFirstRailway.SEARCH)) {
                        b=null;
                        current=null;
                        previous=null;
                        break;
                    }
                }
            }
            missed.clear();
            boolean forward=a!=null && b!=null && c!=null &&
                    distance(a,c)>Math.max(distance(a,b),distance(b,c));
            boolean shown=false;
            if (forward && tentative!=null && current!=null) {
                for (int p:tentative) accepted.putIfAbsent(p>>1,p);
                for (int p:current) accepted.putIfAbsent(p>>1,p);
                shown=true;
            }
            tentative=null;
            // A switch can make a local snap unusable. Try a wider interval
            // with the middle fix as a witness, without redrawing either leg.
            if (forward && !shown && (previous==null || current==null)) {
                var span=connect(a,c);
                if (span!=null) {
                    int split=0;
                    double nearest=Double.MAX_VALUE;
                    for (int i=0;i<span.size();i++) {
                        double d=edge(span.get(i)).hit(b.fix).residual();
                        if (d<nearest) { split=i; nearest=d; }
                    }
                    var missing=previousShown?span.subList(split,span.size()):span;
                    if (nearest<=24) {
                        for (int p:missing) accepted.putIfAbsent(p>>1,p);
                        shown=true;
                    } else if (current==null && nearest<=NetworkFirstRailway.SEARCH) {
                        // A disconnected nearby snap is not a witness.
                        // Require a further connected observation.
                        tentative=missing;
                    }
                }
            }
            if (forward && previous!=null && current!=null) {
                if (!previousShown) for (int p:previous) accepted.putIfAbsent(p>>1,p);
                shown=true;
                // Fill a boundary only when the middle observation lies on
                // the actual edge connecting both searches.
                int end=node(previous.get(previous.size()-1)^1);
                int start=node(current.get(0));
                int bridge=-1;
                for (var hit:b.hits) {
                    int p=(int)hit.edge().id();
                    if (node(p)!=end) p^=1;
                    if (node(p)==end && node(p^1)==start && start!=end) {
                        if (bridge!=-1) { bridge=-1; break; }
                        bridge=p;
                    }
                }
                if (bridge!=-1) accepted.putIfAbsent(bridge>>1,bridge);
                for (int p:current) accepted.putIfAbsent(p>>1,p);
            }
            if (accepted.size()>RailGeometry.MAX_EDGES) return "";
            a=b;
            b=c;
            previous=current;
            previousShown=shown;
        }
        if (regional!=null) accepted.values().removeIf(p->regional.covers(
                new RailwayMatcher.Fix((x[p]+x[p^1])*.005,(y[p]+y[p^1])*.005,0,0)));
        var geometry=new RailGeometry(accepted.size());
        var ordered=new ArrayList<>(accepted.values());
        if (reverse) Collections.reverse(ordered);
        for (int p:ordered) geometry.append(edge(p),!reverse);
        return geometry.encode();
    }
    // Track coverage is tied to this graph, independent of travel direction.
    double trackMetres() {
        double total=0;
        for(int p=0;p<count;p+=2) total+=length(p);
        return total;
    }

    private boolean samePoint(int p,RailwayMatcher.Fix f) {
        // Allow only microdegree and centimetre encoding round-off.
        return Math.hypot(x[p]*.01-f.x(),y[p]*.01-f.y())<.10;
    }

    int identify(RailwayMatcher.Fix a,RailwayMatcher.Fix b) {
        long k=key(cell(a.x()),cell(a.y()));
        int start=Arrays.binarySearch(cells,k), found=-1;
        for(int i=start<0?~start:start;i<cells.length && cells[i]<=k+MASK;i++) {
            int p=(int)cells[i]&MASK;
            if(samePoint(p,a)&&samePoint(p+1,b) || samePoint(p,b)&&samePoint(p+1,a)) {
                if(found!=-1) return -1;
                found=p;
            }
        }
        return found;
    }

    // Reject co-located but disconnected nodes (e.g. stacked tracks).
    int platformNode(double east,double north) {
        long k=key(cell(east),cell(north));
        int start=Arrays.binarySearch(cells,k),found=-1;
        for(int i=start<0?~start:start;i<cells.length && cells[i]<=k+MASK;i++) {
            int p=(int)cells[i]&MASK;
            for(int j=p;j<=p+1;j++) if(Math.hypot(x[j]*.01-east,y[j]*.01-north)<.01) {
                int id=node(j);
                if(found!=-1 && found!=id) return -1;
                found=id;
            }
        }
        return found;
    }

    // Projection omits the boundary edge. Look for a uniquely named platform
    // along connected track in the station area, never across a nearby line.
    String endpointStation(int edge,RailwayMatcher.Fix end,Map<Integer,String> platforms,double limit) {
        int start=samePoint(edge,end)?edge:edge^1;
        if(!samePoint(start,end)) return null;
        var queue=new PriorityQueue<Step>();
        queue.add(new Step(node(start),0,null,-1));
        var seen=new HashSet<Integer>();
        String found=null;
        while(!queue.isEmpty()) {
            check();
            Step step=queue.remove();
            if(step.cost>limit) break;
            if(!seen.add(step.node)) continue;
            if(seen.size()>256) return null;
            int p=step.node;
            String code=platforms.get(p);
            if(code!=null) {
                if(code.isEmpty() || found!=null && !found.equals(code)) return null;
                if(step.cost==0) return code;
                found=code;
            }
            do {
                int nextNode=node(p^1);
                if(!seen.contains(nextNode) && step.cost+length(p)<=limit)
                    queue.add(new Step(nextNode,step.cost+length(p),null,p));
                p=next[p];
            } while(p!=step.node);
        }
        return found;
    }

    boolean connected(int p,int q,RailwayMatcher.Fix junction) {
        if(p<0 || q<0 || p==q) return false;
        int start=samePoint(p,junction)?p:p^1;
        int end=samePoint(q,junction)?q:q^1;
        if(!samePoint(start,junction) || !samePoint(end,junction)) return false;
        for(int i=next[start];i!=start;i=next[i]) if(i==end) return true;
        return false;
    }

    double credit(BitSet explored,int p) {
        if(p<0 || explored.get(p)) return 0;
        explored.set(p);
        return length(p);
    }

    RailGeometry.Layer travelled(BitSet physical) throws org.json.JSONException {
        var layer=new RailGeometry.Layer(60000);
        for(int p=physical.nextSetBit(0);p>=0;) {
            check();
            int count=0;
            int end=p;
            while(end>=0 && count<4096) {
                end=physical.nextSetBit(end+1);
                count++;
            }
            RailGeometry buffer=new RailGeometry(count);
            while(p!=end) {
                buffer.append(edge(p),true);
                p=physical.nextSetBit(p+1);
            }
            if(!layer.add(buffer.encode())) { layer.limited=true; break; }
        }
        return layer;
    }

    RailGeometry.Layer remaining(BitSet explored, MapCorridorGeometry.Bounds bounds) throws Exception {
        var layer=new RailGeometry.Layer(12000);
        double left=Double.MAX_VALUE,right=-left,bottom=left,top=-left;
        if(bounds.west()>bounds.east() || bounds.east()-bounds.west()>4) return layer;
        for(double lon:new double[]{bounds.west(),bounds.east()}) {
            for(double lat:new double[]{bounds.north(),bounds.south()}) {
                var f=RailwayProjection.fix(lon,lat,0,0);
                left=Math.min(left,f.x()); right=Math.max(right,f.x());
                bottom=Math.min(bottom,f.y()); top=Math.max(top,f.y());
            }
        }
        BitSet visible=new BitSet();
        for(int col=cell(left-250);col<=cell(right+250);col++) {
            check();
            long low=key(col,cell(bottom-250)),high=key(col,cell(top+250))+MASK;
            int start=Arrays.binarySearch(cells,low);
            for(int i=start<0?~start:start;i<cells.length && cells[i]<=high;i++) {
                int p=(int)cells[i]&MASK;
                if(!explored.get(p)) visible.set(p);
            }
        }
        int size=visible.cardinality();
        if(size>12000) { layer.limited=true; return layer; }
        RailGeometry buffer=new RailGeometry(size);
        for(int p=visible.nextSetBit(0);p>=0;p=visible.nextSetBit(p+1)) {
            check();
            buffer.append(edge(p),true);
        }
        layer.add(buffer.encode());
        return layer;
    }
}
