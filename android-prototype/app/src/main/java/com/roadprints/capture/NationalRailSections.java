package com.roadprints.capture;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Display only. Join observations through shared OSM nodes, never coordinate proximity alone. */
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
        public int compareTo(Step other) { return Double.compare(cost,other.cost); }
    }

    private int node(int p) {
        int id=p;
        for (int q=next[p];q!=p;q=next[q]) id=Math.min(id,q);
        return id;
    }

    // Seed both ends of each witnessed track, excluding the boundary edges
    // themselves from display. A switch or crossing is traversable only by node ID.
    private Map<Integer,Step> search(Anchor a,double limit) {
        var queue=new PriorityQueue<Step>();
        for (var h:a.hits) {
            int p=(int)h.edge().id();
            queue.add(new Step(node(p),h.residual()+h.fraction()*length(p),null,-1));
            queue.add(new Step(node(p+1),h.residual()+(1-h.fraction())*length(p),null,-1));
        }
        var seen=new HashMap<Integer,Step>();
        while (!queue.isEmpty()) {
            check();
            Step s=queue.remove();
            if (s.cost>limit) break;
            if (seen.putIfAbsent(s.node,s)!=null) continue;
            if (seen.size()>4096) return null;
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
        if (chord<50 || chord>10000) return null;
        double limit=chord*1.32+60;
        var from=search(a,limit);
        var to=search(b,limit);
        if (from==null || to==null) return null;
        Step best=null;
        double cost=limit;
        for (var s:from.values()) {
            var t=to.get(s.node);
            if (t!=null && t.prev==null && s.cost+t.cost<cost) {
                best=s;
                cost=s.cost+t.cost;
            }
        }
        if (best==null || best.prev==null) return null;
        var path=new ArrayList<Integer>();
        for (Step s=best;s.prev!=null;s=s.prev) path.add(s.via);
        Collections.reverse(path);
        // Reject a competing through route. A dead end reached from the
        // same neighbour in both searches is not an alternative.
        for (var s:from.values()) {
            var t=to.get(s.node);
            if (t==null || s.cost+t.cost>limit || (s.prev!=null && t.prev!=null && s.prev.node==t.prev.node)) continue;
            if (s.cost+t.cost>cost+Math.max(100,chord*.15)) continue;
            boolean close=false;
            for (int p:path) {
                if (Math.hypot(x[p]-x[s.node],y[p]-y[s.node])<=5000 ||
                        Math.hypot(x[p^1]-x[s.node],y[p^1]-y[s.node])<=5000) {
                    close=true;
                    break;
                }
            }
            if (!close && s.cost>60 && t.cost>60) return null;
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

    String project(List<RailwayMatcher.Fix> points) {
        if (points.size()<3 || points.size()>RailwayMatcher.MAX_FIXES) return "";
        boolean reverse=reversed(points);
        if (reverse) {
            points=new ArrayList<>(points);
            Collections.reverse(points);
        }
        var accepted=new LinkedHashMap<Integer,Integer>();
        Anchor a=null,b=null;
        List<Integer> previous=null;
        for (var fix:points) {
            check();
            Anchor c=fix==null?null:anchor(fix);
            if (b!=null && c!=null && distance(b,c)<50) continue;
            var current=b==null || c==null?null:connect(b,c);
            if (previous!=null && current!=null && distance(a,c)>Math.max(distance(a,b),distance(b,c))) {
                for (int p:previous) accepted.putIfAbsent(p>>1,p);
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
                if (accepted.size()>RailGeometry.MAX_EDGES) return "";
            }
            a=b;
            b=c;
            previous=current;
        }
        var geometry=new RailGeometry(accepted.size());
        var ordered=new ArrayList<>(accepted.values());
        if (reverse) Collections.reverse(ordered);
        for (int p:ordered) geometry.append(edge(p),!reverse);
        return geometry.encode();
    }
}
