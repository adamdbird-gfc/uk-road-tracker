package com.roadprints.capture;

import static com.roadprints.capture.LocalRoadNetwork.*;
import android.util.JsonReader;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CancellationException;

/**
 * Reference-backed part of the pedestrian residual decision. Nearby unresolved
 * strokes remain suppressed. Only an already accepted physical link omitted
 * by both ledgers can be shown, using its reference vertices, never raw fixes.
 */
final class FootReferenceResidual implements AutoCloseable {
    private static final int MAX_EDGES = 2000, MAX_CONTRIBUTIONS = 4096;
    private final Map<Edge, Map<String,int[]>> history = new LinkedHashMap<>();
    private final CompactJourneyCache cache;
    int held, count, reads, heapHolds, largeFiles, changed, capacity, errors, skipped;
    // A through link must meet the local layer on a reference node.
    // Reject impossible inputs before opening any saved evidence.
    static boolean hasAnchor(LocalRoadCoverage.Prepared coverage) {
        if (coverage.spans().isEmpty()) return false;
        Set<Long> junctions = new HashSet<>();
        for (var entry : coverage.majorSpans().entrySet()) {
            Edge edge=entry.getKey();
            if (complete(edge,entry.getValue())) {
                junctions.add(edge.from);
                junctions.add(edge.to);
            }
        }
        if (junctions.isEmpty()) return false;
        for (var entry : coverage.spans().entrySet()) {
            Edge edge=entry.getKey();
            if (junctions.contains(edge.from) || junctions.contains(edge.to)) return true;
        }
        return false;
    }
    long uniqueMm;

    FootReferenceResidual(android.content.Context context, String version) {
        cache = new CompactJourneyCache(context, "foot-plan-v3-" + version);
    }
    public void close() { cache.close(); }

    private static boolean available() {
        Runtime rt = Runtime.getRuntime();
        return rt.maxMemory()-rt.totalMemory()+rt.freeMemory() >= 40L*1024*1024;
    }

    private record Pending(File source,String token,String id) {}
    private final ArrayDeque<Pending> pending=new ArrayDeque<>();
    int deferred,resumed,unproven,workHolds;

    // Queue only file identities, never a journey, edge map or decoded GPS.
    // No null/deferred decision is committed to the deterministic plan cache.
    void finishDeferred(LocalRoadCoverage local) {
        while(!pending.isEmpty()) {
            if(Thread.currentThread().isInterrupted()) throw new CancellationException();
            Pending next=pending.removeFirst();
            if(!available()) { heapHolds++; held++; continue; }
            try {
                LocalRoadCoverage.Prepared c=local.cachedFoot(next.source,next.token);
                if(c==null) { held++; changed++; continue; }
                int before=held;
                prepare(next.source,next.token,next.id,c,false);
                if(before==held) resumed++;
            } catch(CancellationException cancelled) { throw cancelled; }
            catch(Exception ex) { held++; errors++; }
        }
    }

    private static final class LowMemory extends RuntimeException {}
    void prepare(File file,String token,String id,LocalRoadCoverage.Prepared coverage,boolean canQueue) {
        try {
            if (!hasAnchor(coverage)) { skipped++; return; }
            if (!token.equals(JourneyStore.fileToken(file))) { changed++; held++; return; }
            JSONObject row = cache.get(file, source -> {
                if (source.length()>4L*1024*1024) { largeFiles++; return null; }
                if (!available()) throw new LowMemory();
                reads++;
                return new JSONObject().put("ids", new JSONArray(select(read(source), coverage)));
            });
            if (row == null) { held++; return; }
            if (!token.equals(JourneyStore.fileToken(file))) { changed++; held++; return; }
            JSONArray ids = row.getJSONArray("ids");
            if (ids.length()==0) { unproven++; return; }
            Set<String> wanted = new HashSet<>();
            for (int i=0;i<ids.length();i++) wanted.add(ids.getString(i));
            List<Edge> accepted = new ArrayList<>();
            int fresh = 0;
            for (var item : coverage.majorSpans().entrySet()) {
                Edge edge = item.getKey();
                if (wanted.contains(edge.id()) && complete(edge,item.getValue())) {
                    accepted.add(edge);
                    if (!history.containsKey(edge)) fresh++;
                }
            }
            if (accepted.size()!=wanted.size() || history.size()+fresh>MAX_EDGES
                    || count+accepted.size()>MAX_CONTRIBUTIONS) { capacity++; held++; return; }
            for (Edge e : accepted) {
                history.computeIfAbsent(e, k->new LinkedHashMap<>()).put(id,new int[]{0,e.mm});
                count++;
            }
        } catch (LowMemory low) {
            if(canQueue && pending.size()<256) {
                pending.addLast(new Pending(file,token,id));
                deferred++;
            } else { held++; heapHolds++; }
        } catch(Budget budget) { held++; workHolds++; }
        catch (CancellationException cancelled) { throw cancelled; }
        catch (Exception unavailable) { errors++; held++; }
    }

    void drain(java.util.function.Consumer<LocalRoadCoverage.Section> display) throws Exception {
        for (var item : history.entrySet()) {
            Edge e=item.getKey();
            LocalRoadCoverage.Section s=new LocalRoadCoverage.Section(e.id(),e.label,e.mm,
                    new JSONArray().put(ukLongitude(e.a)).put(ukLatitude(e.a)),
                    new JSONArray().put(ukLongitude(e.b)).put(ukLatitude(e.b)),item.getValue());
            display.accept(s);
            uniqueMm += s.uniqueMillimetres;
        }
        history.clear();
    }

    private static JSONObject read(File source) throws Exception {
        JSONObject j=new JSONObject();
        try (JsonReader in=new JsonReader(new InputStreamReader(new FileInputStream(source),StandardCharsets.UTF_8))) {
            in.beginObject();
            while(in.hasNext()) {
                String k=in.nextName();
                if (k.equals("processing_result")) {
                    JSONObject result=new JSONObject();
                    in.beginObject();
                    while(in.hasNext()) {
                        String key=in.nextName();
                        if (key.equals("matched_path_evidence") || key.equals("geojson") || key.equals("status"))
                            result.put(key,JourneyStore.readEvidenceValue(in));
                        else in.skipValue();
                    }
                    in.endObject();
                    j.put(k,result);
                } else if (k.equals("capture_route_samples") || k.equals("journey_corrections")
                        || k.equals("processing_status") || k.equals("mode"))
                    j.put(k,JourneyStore.readEvidenceValue(in));
                else in.skipValue();
            }
            in.endObject();
        }
        return j;
    }

    static boolean permitted(JSONObject ref) {
        JSONObject t=ref.optJSONObject("tags");
        if (t==null || !ref.optString("source_key").startsWith("osm_")) return false;
        String kind=ref.optString("reference_kind");
        if (!kind.equals(t.optString("highway")) ||
                !("unclassified".equals(kind) && "yes".equals(t.optString("foot"))) && !Set.of("path","footway","pedestrian","steps","cycleway","service","track","bridleway").contains(kind))
            return false;
        for (String key : List.of("access","foot"))
            if (t.has(key) && !Set.of("yes","designated","permissive","official").contains(t.optString(key)))
                return false;
        return !t.has("service") && !t.has("railway") && !t.has("public_transport")
                && !t.has("access:conditional") && !t.has("foot:conditional")
                && !t.has("ref") && !t.has("indoor") && !t.has("construction")
                && !t.has("oneway:foot") && !"sidewalk".equals(t.optString("footway"));
    }

    private static boolean complete(Edge e,List<Interval> spans) {
        return !e.eligible && e.roadRef.isEmpty() && e.mm>0 && spans!=null && spans.size()==1
                && spans.get(0).start()==0 && spans.get(0).end()==e.mm;
    }

    private static Point point(JSONArray p) throws Exception {
        double x=p.getDouble(0),y=p.getDouble(1);
        if (!(x>=-9 && x<=3 && y>=49 && y<=62)) throw new IllegalArgumentException();
        return ukPoint(x,y);
    }

    private static boolean anchor(Map<Edge,List<Interval>> local, long way, long node) {
        for (var item:local.entrySet()) {
            Edge e=item.getKey();
            if (e.way!=way) continue;
            for (Interval span:item.getValue())
                if ((e.from==node && span.start()==0) || (e.to==node && span.end()==e.mm)) return true;
        }
        return false;
    }

    // Require the same way, the same directed endpoints and a complete accepted
    // interval. Match rounding tolerance is not an exploration distance gate.
    private static Candidate leg(List<Edge> edges,Point a,Point b) {
        Point step=b.minus(a);
        Candidate hit=null;
        for (Edge e:edges) {
            Candidate c=LocalRoadNetwork.project(e,a,step,step.length(),.08);
            if (c==null || !c.hasPositiveInterval() || c.start()>.00001 || c.end()<.99999) continue;
            if (hit!=null) return null;
            hit=c;
        }
        return hit;
    }

    static Set<String> select(JSONObject journey, LocalRoadCoverage.Prepared coverage) throws Exception {
        Set<String> result=new LinkedHashSet<>();
        JSONObject r=journey.optJSONObject("processing_result");
        if (r==null || !"ok".equals(r.optString("status")) ||
                !"complete".equals(journey.optString("processing_status")) ||
                !JourneyFilters.isFootMode(journey.optString("mode")) ||
                (journey.has("journey_corrections") && !journey.isNull("journey_corrections")
                && (journey.optJSONObject("journey_corrections")==null ||
                journey.optJSONObject("journey_corrections").length()!=0))) return result;
        JSONObject ev=r.optJSONObject("matched_path_evidence");
        JSONArray gps=journey.optJSONArray("capture_route_samples");
        if (gps==null || gps.length()<2 || ev==null || !"available".equals(ev.optString("status"))
                || ev.optInt("schema_version")!=1 || ev.optInt("geometry_feature_index",-1)!=0) return result;
        List<JSONArray> lines=AcceptedRoadRoute.matchedLines(r);
        if(lines.size()!=1 || r.getJSONObject("geojson").getJSONArray("features").length()!=1) return result;
        JSONArray line=lines.get(0),refs=ev.getJSONArray("references"),spans=ev.getJSONArray("spans");
        Map<Long,List<Edge>> byWay=new HashMap<>();
        // The accepted intervals own eligibility. A partial interval can
        // witness a turn, never authorise the rest of its edge.
        for(var item:coverage.majorSpans().entrySet()) {
            Edge e=item.getKey();
            if(!e.eligible && e.roadRef.isEmpty() && e.mm>0 && !item.getValue().isEmpty())
                byWay.computeIfAbsent(e.way,k->new ArrayList<>()).add(e);
        }
        if (byWay.isEmpty()) return result;
        int n=line.length()-1;
        if(n<=0) return result;
        if(n>16384) throw new Budget();
        long[] ways=new long[n];
        Candidate[] legs=new Candidate[n];
        boolean[] full=new boolean[n];
        int pos=0,work=0;
        for(int i=0;i<spans.length();i++) {
            JSONArray span=spans.getJSONArray(i);
            int end=span.getInt(1);
            if(span.getInt(0)!=pos || end<=pos || end>n) return result;
            JSONObject ref=refs.getJSONObject(span.getInt(2));
            long way=Long.parseLong(ref.getString("source_feature_id"));
            List<Edge> edges=byWay.get(way);
            boolean allowed=edges!=null && permitted(ref);
            for(;pos<end;pos++) {
                ways[pos]=way;
                if(!allowed) continue;
                if((work+=edges.size())>500000) throw new Budget();
                Candidate c=leg(edges,point(line.getJSONArray(pos)),point(line.getJSONArray(pos+1)));
                if(c==null) continue;
                Interval used=c.span().interval();
                List<Interval> accepted=coverage.majorSpans().get(c.edge());
                for(Interval item:accepted) {
                    if(item.start()<=used.start() && item.end()>=used.end()) {
                        legs[pos]=c;
                        full[pos]=complete(c.edge(),accepted);
                        break;
                    }
                }
            }
        }
        if(pos!=n) return result;
        Motion motion=new Motion(gps);
        Map<Long,List<Edge>> localWays=new HashMap<>();
        for(Edge e:coverage.spans().keySet())
            localWays.computeIfAbsent(e.way,k->new ArrayList<>()).add(e);
        // Split at a direction change, unsupported leg or disconnected node.
        // Never join over that boundary, even when both sides pass.
        for(int lo=0;lo<n;) {
            if(!full[lo]) {lo++;continue;}
            int hi=lo+1;
            while(hi<n && full[hi] && continuous(legs[hi-1],legs[hi])) hi++;
            Candidate first=legs[lo],last=legs[hi-1];
            if(lo>0 && hi<n && atNode(first,first.entry()) && atNode(last,last.exit())) {
                boolean in=anchor(coverage.spans(),ways[lo-1],first.edge().endpoint(first.entry()));
                boolean out=anchor(coverage.spans(),ways[hi],last.edge().endpoint(last.exit()));
                if(in || out) {
                    // A partial continuation must be physically adjacent, accepted,
                    // and observed beyond the junction. It is never drawn here.
                    int left=lo,right=hi;
                    if(!in) {
                        while(left>0 && !full[left-1] && legs[left-1]!=null &&
                                continuous(legs[left-1],legs[left])) left--;
                    } else left=context(localWays,coverage.spans(),line,ways,lo,-1);
                    if(!out) {
                        while(right<n && !full[right] && legs[right]!=null &&
                                continuous(legs[right-1],legs[right])) right++;
                    } else right=context(localWays,coverage.spans(),line,ways,hi,1);
                    if((in && out && motion.supports(line,lo,hi)) ||
                            (left<lo && right>hi &&
                            motion.through(line,left,lo,hi,right,!in,!out))) {
                        for(int k=lo;k<hi;k++) result.add(legs[k].edge().id());
                    }
                }
            }
            lo=hi;
        }
        return result;
    }

    private static boolean atNode(Candidate c,double t) {
        return Math.min(t,1-t)*c.edge().length<=.01;
    }

    private static boolean continuous(Candidate a,Candidate b) {
        if(!a.edge().equals(b.edge())) return a.joins(b) && atNode(a,a.exit()) && atNode(b,b.entry());
        return (a.exit()-a.entry())*(b.exit()-b.entry())>0
                && Math.abs(a.exit()-b.entry())*a.edge().length<=.01;
    }

    // Include contiguous local approach geometry across arbitrary OSM way
    // boundaries. Context never becomes a claim or an extra line.
    private static int context(Map<Long,List<Edge>> localWays,Map<Edge,List<Interval>> local,JSONArray line,long[] ways,
                               int start,int direction) throws Exception {
        int i=start;
        Candidate prior=null;
        while(i+direction>=0 && i+direction<=ways.length && Math.abs(i-start)<128) {
            int k=Math.min(i,i+direction);
            Point a=point(line.getJSONArray(i)),b=point(line.getJSONArray(i+direction));
            Candidate hit=null;
            for(Edge e:localWays.getOrDefault(ways[k],List.of())) {
                Candidate c=project(e,a,b.minus(a),b.minus(a).length(),.08);
                if(c==null || !c.hasPositiveInterval() || c.start()>.00001 || c.end()<.99999) continue;
                Interval used=c.span().interval();
                for(Interval v:local.get(e)) if(v.start()<=used.start() && v.end()>=used.end()) {
                    if(hit!=null) return i;
                    hit=c;
                }
            }
            if(hit==null || (prior!=null && !continuous(prior,hit))) break;
            prior=hit;
            i+=direction;
        }
        return i;
    }
    static final class Budget extends RuntimeException {}

    // Same maximum accuracy, inter-fix gap, step and direction as canonical
    // fix validation. There is no minimum route length, dwell or step size.
    static final class Motion {
        final JSONArray gps;
        int work;
        Motion(JSONArray gps) {this.gps=gps;}
        private int routeWork;

        // Confirm a connected through-route by projecting timed observations
        // onto the saved line. Include the adjacent matched ways so a bend
        // between two fixes does not require a fix exactly at the junction.
        boolean through(JSONArray line,int left,int lo,int hi,int right) throws Exception {
            return through(line,left,lo,hi,right,false,false);
        }
        boolean through(JSONArray line,int left,int lo,int hi,int right,boolean partialIn,boolean partialOut) throws Exception {
            int n=right-left+1;
            if(n>4096 || n* (long)gps.length()>500000-routeWork) throw new Budget();
            routeWork+=n*gps.length();
            double x0=line.getJSONArray(lo).getDouble(0), y0=line.getJSONArray(lo).getDouble(1);
            double scale=111195*Math.cos(Math.toRadians(y0));
            double[] x=new double[n],y=new double[n],s=new double[n];
            for(int i=0;i<n;i++) {
                JSONArray p=line.getJSONArray(left+i);
                x[i]=(p.getDouble(0)-x0)*scale;
                y[i]=(p.getDouble(1)-y0)*111195;
                if(i>0) s[i]=s[i-1]+Math.hypot(x[i]-x[i-1],y[i]-y[i-1]);
            }
            double entry=s[lo-left], exit=s[hi-left];
            if(!(exit>entry)) return false;
            boolean active=false;
            int inside=0,samples=0; double totalError=0; boolean departed=false;
            long time=0;
            double last=0,px=0,py=0,accuracy=0,error2=0;
            for(int j=0;j<gps.length();j++) {
                JSONArray fix=gps.getJSONArray(j);
                long now=fix.getLong(3);
                double a=fix.getDouble(2);
                if(active && (now<=time || now-time>12000)) active=false;
                if(!(a>0 && a<=12)) continue;
                double fx=(fix.getDouble(0)-x0)*scale, fy=(fix.getDouble(1)-y0)*111195;
                double best=Double.POSITIVE_INFINITY,position=0;
                for(int i=1;i<n;i++) {
                    double dx=x[i]-x[i-1],dy=y[i]-y[i-1],len2=dx*dx+dy*dy;
                    if(len2==0) continue;
                    double rx=fx-x[i-1],ry=fy-y[i-1];
                    double t=Math.max(0,Math.min(1,(rx*dx+ry*dy)/len2));
                    double ex=rx-t*dx,ey=ry-t*dy,d=ex*ex+ey*ey;
                    if(d<best) {best=d;position=s[i-1]+t*(s[i]-s[i-1]);}
                }
                if(!(best<=144)) {active=false;continue;}
                if(position<=entry && best<=25 && (!partialIn || entry-position>=a)) {
                    active=true; inside=0; error2=0; departed=false;
                    samples=1; totalError=best;
                } else if(active) {
                    double step=Math.hypot(fx-px,fy-py);
                    double advance=position-last;
                    if(!(step>0) || step>130 || advance < -Math.max(accuracy,a)
                            || advance-step>accuracy+a+5 || (departed && position<exit)
                            || (inside>0 && position<=entry)) {active=false;continue;}
                    samples++; totalError+=best;
                    if(position>=exit) {
                        // Both anchors and the traversal must be supported. A
                        // noisy intermediate fix cannot reset an entire approach.
                        if(inside>0 && error2<=25*inside && best<=25 && totalError<=25*samples
                                && (!partialOut || position-exit>=a)) return true;
                        if(inside==0 || advance<0) active=false;
                        departed=true;
                    } else if(position>entry) {
                        inside++;
                        error2+=best;
                    }
                }
                last=position;px=fx;py=fy;time=now;accuracy=a;
            }
            return false;
        }
        boolean supports(JSONArray line,int lo,int hi) throws Exception {
            int cursor=0;
            boolean started=false;
            for(int i=lo;i<hi;i++) {
                JSONArray a=line.getJSONArray(i),b=line.getJSONArray(i+1);
                double sx=111195*Math.cos(Math.toRadians(a.getDouble(1)));
                double hx=(b.getDouble(0)-a.getDouble(0))*sx, hy=(b.getDouble(1)-a.getDouble(1))*111195;
                double h=Math.hypot(hx,hy);
                // Sample endpoints and the interior at most two alignment radii apart.
                int n=Math.max(1,(int)Math.ceil(h/10));
                for(int q=0;q<=n;q++) {
                    double x=a.getDouble(0)+(b.getDouble(0)-a.getDouble(0))*q/n;
                    double y=a.getDouble(1)+(b.getDouble(1)-a.getDouble(1))*q/n;
                    boolean found=false;
                    for(int j=cursor;j+1<gps.length();j++) {
                        if(++work>500000) throw new Budget();
                        JSONArray u=gps.getJSONArray(j),v=gps.getJSONArray(j+1);
                        long elapsed=v.getLong(3)-u.getLong(3);
                        double accuracy=Math.max(u.getDouble(2),v.getDouble(2));
                        double dx=(v.getDouble(0)-u.getDouble(0))*sx,dy=(v.getDouble(1)-u.getDouble(1))*111195;
                        double step=Math.hypot(dx,dy);
                        if(started && j>cursor && u.getLong(3)-gps.getJSONArray(cursor+1).getLong(3)>12000) return false;
                        if(elapsed<=0 || elapsed>12000 || step>130) {
                            if(started) return false;
                            continue;
                        }
                        if(accuracy>12 || u.getDouble(2)<=0 || v.getDouble(2)<=0) continue;
                        if(dx*hx+dy*hy<=.8*step*h) continue;
                        double rx=(x-u.getDouble(0))*sx,ry=(y-u.getDouble(1))*111195;
                        if(!started && rx*hx+ry*hy<0) continue;
                        if(i==hi-1 && q==n && (rx-dx)*hx+(ry-dy)*hy>0) continue;
                        double t=Math.max(0,Math.min(1,(rx*dx+ry*dy)/(step*step)));
                        if(Math.hypot(rx-t*dx,ry-t*dy)<=Math.min(12,accuracy+5)) {
                            cursor=j; started=true; found=true; break;
                        }
                    }
                    if(!found) return false;
                }
            }
            return started;
        }
    }
}
