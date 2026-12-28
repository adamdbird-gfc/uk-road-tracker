package com.roadprints.capture;

import android.content.Context;
import java.util.*;
import org.json.*;
import com.roadprints.capture.LocalRoadNetwork.Edge;
import com.roadprints.capture.LocalRoadNetwork.Point;

/** Repair only observed batch seams. No straight-line infill or nearest-road credit. */
final class RoadContinuity {
    static RoadReference open(Context app) throws Exception {
        var asset=app.getAssets().openFd(RoadReference.ASSET);
        var stream=asset.createInputStream();
        try { return new RoadReference(stream.getChannel(),asset.getStartOffset(),asset.getDeclaredLength()); }
        catch(Exception error){ stream.close(); throw error; }
    }

    static Point point(JSONArray p){return RoadReference.point(p.optDouble(0),p.optDouble(1));}
    static double along(Point p,Edge e){return Math.min(e.length,Math.max(0,p.minus(e.a).dot(e.axis)/e.length));}
    static double residual(Point p,Edge e){
        double x=along(p,e);
        return Math.hypot(p.x()-e.a.x()-x*e.axis.x()/e.length,p.y()-e.a.y()-x*e.axis.y()/e.length);
    }
    private static JSONArray coords(JSONObject f)throws Exception{return f.getJSONObject("geometry").getJSONArray("coordinates");}
    private static JSONObject props(JSONObject f)throws Exception{return f.getJSONObject("properties");}
    private static JSONArray last(JSONArray a)throws Exception{return a.getJSONArray(a.length()-1);}
    private static double gap(JSONArray a,JSONArray b){return point(a).minus(point(b)).length();}
    private static JSONArray tuple(Point p)throws Exception{
        return new JSONArray().put(LocalRoadNetwork.ukLongitude(p)).put(LocalRoadNetwork.ukLatitude(p));
    }

    // Walk the unique directed continuation of the same named carriageway. Reject forks.
    static JSONArray chain(Set<Edge> edges,String name,JSONArray start,JSONArray end)throws Exception{
        Point a=point(start),b=point(end);
        List<Edge> road=new ArrayList<>();
        for(Edge e:edges)if(e.eligible&&!e.footOnly&&e.direction!=null&&name.equals(e.label))road.add(e);
        JSONArray found=null;
        for(Edge first:road)if(residual(a,first)<1.5)for(int initial:new int[]{1,-1}){ int sign=initial;
            Edge edge=first;
            Set<Edge> used=new HashSet<>();
            JSONArray path=new JSONArray().put(start);
            while(edge!=null && used.size()<60 && used.add(edge)){
                if(edge.direction!=0&&edge.direction!=sign)break;
                double pos=edge==first?along(a,edge):sign==1?0:edge.length;
                if(residual(b,edge)<1.5 && (along(b,edge)-pos)*sign>=0){
                    path.put(end);
                    if(MatchingCoordinator.traceDistance(path)<=a.minus(b).length()*1.18+3){
                        if(found!=null&&!path.toString().equals(found.toString()))return null;
                        found=path;
                    }
                    break;
                }
                Point exit=sign==1?edge.b:edge.a;
                if(exit.minus(a).length()>a.minus(b).length()+5)break;
                if(exit.minus(point(last(path))).length()>.05)path.put(tuple(exit));
                long node=sign==1?edge.to:edge.from;
                edge=null;
                for(Edge next:road)if(!used.contains(next)&&(next.from==node||next.to==node)){
                    if(edge!=null)return null;
                    edge=next;sign=next.from==node?1:-1;
                }
            }
        }
        return found;
    }

    // Require accurate, ordered fixes bracketing the repair. Poor fixes may not
    // select a side road. A long seam must have interior evidence too.
    static boolean supported(JSONArray samples,JSONArray path,boolean trim)throws Exception{
        JSONArray a=path.getJSONArray(0),b=last(path);
        double length=MatchingCoordinator.traceDistance(path);
        for(int i=0;i<samples.length();i++){
            JSONArray x=samples.getJSONArray(i);
            if(x.optDouble(2)>12||x.optDouble(2)<=0||gap(x,a)>8||x.optDouble(4)<4)continue;
            boolean inside=false,noisy=false;
            for(int k=i+1;k<samples.length();k++){
                JSONArray y=samples.getJSONArray(k);
                long dt=y.optLong(3)-x.optLong(3);
                if(dt>30000||dt<0)break;
                if(y.optDouble(2)>50){noisy=true;continue;}
                if(y.optDouble(2)>12||y.optDouble(2)<=0)continue;
                if(gap(y,b)<9 && dt>0 && y.optDouble(4)>4){
                    double expected=(x.optDouble(4)+y.optDouble(4))*dt/2000;
                    return (!trim||noisy)&&(length<=160||inside)&&Math.abs(length-expected)<15+.25*length;
                }
                if(gap(x,y)>length*.2&&gap(y,b)>length*.2){
                    if(gap(y,a)+gap(y,b)>length+8)break;
                    double best=Double.POSITIVE_INFINITY;
                    for(int n=1;n<path.length();n++){
                        Point u=point(path.getJSONArray(n-1)),v=point(path.getJSONArray(n));
                        if(u.minus(v).length()>.01)best=Math.min(best,residual(point(y),new Edge(0,0,1,"",u,v,0,true)));
                    }
                    if(best>10)break;
                    inside=true;
                }
            }
        }
        return false;
    }

    static int repair(RoadReference ref,JSONObject result,JSONArray samples)throws Exception{
        if(samples==null||!result.optBoolean("matched_distance_is_deduplicated"))return 0;
        JSONArray lines=result.getJSONObject("geojson").getJSONArray("features");
        JSONArray steps=result.getJSONObject("road_geojson").getJSONArray("features");
        int count=0,queries=0;
        for(int i=1;i<lines.length()&&queries<12;i++){
            JSONObject left=lines.getJSONObject(i-1),right=lines.getJSONObject(i);
            int chunk=props(right).optInt("chunk_index",-1);
            if(chunk<1||props(left).optInt("chunk_index",-1)!=chunk-1||props(right).has("repaired_seam_m"))continue;
            JSONArray a=last(coords(left)),line=coords(right),start=line.getJSONArray(0);
            if(!(gap(a,start)>5&&gap(a,start)<400))continue;
            for(int k=1;k<steps.length();k++){
                JSONObject prior=steps.getJSONObject(k-1);
                if(props(prior).optInt("chunk_index",-1)!=chunk-1||gap(last(coords(prior)),a)>1
                        ||props(steps.getJSONObject(k)).optInt("chunk_index",-1)!=chunk
                        ||gap(coords(steps.getJSONObject(k)).getJSONArray(0),start)>1)continue;
                String name=props(prior).optString("name"),id=props(prior).optString("road_ref");
                if(name.isEmpty()||!(id.isEmpty()||id.matches("B[0-9]+")))break;
                int n=k;
                double removed=0;
                while(n<steps.length()&&n-k<4){
                    JSONObject step=props(steps.getJSONObject(n));
                    if(step.optInt("chunk_index")!=chunk||!step.optString("name").isEmpty()||!step.optString("road_ref").isEmpty())break;
                    removed+=step.optDouble("distance_m",0);n++;
                }
                if(n>=steps.length()||removed>90)break;
                JSONObject target=steps.getJSONObject(n),meta=props(target);
                if(!name.equals(meta.optString("name"))||!id.equals(meta.optString("road_ref"))
                        ||meta.optInt("chunk_index")!=chunk)break;
                JSONArray end=coords(target).getJSONArray(0);
                int cut=0;
                while(cut<line.length()&&gap(line.getJSONArray(cut),end)>.3)cut++;
                if(cut==line.length()||gap(a,end)>400||gap(a,end)<5)break;
                queries++;
                JSONArray path=chain(ref.nearby(a.getDouble(0),a.getDouble(1),end.getDouble(0),end.getDouble(1)),name,a,end);
                if(path==null)break;
                JSONArray window=new JSONArray(path.toString());
                if(n>k&&cut+1<line.length())window.put(line.get(cut+1));
                if(!supported(samples,window,n>k))break;
                double metres=MatchingCoordinator.traceDistance(path),delta=metres-removed;
                JSONArray joined=new JSONArray();
                for(int z=0;z<path.length()-1;z++)joined.put(path.get(z));
                for(int z=cut;z<line.length();z++)joined.put(line.get(z));
                JSONObject bridge=new JSONObject().put("type","Feature")
                        .put("properties",new JSONObject(meta.toString()).put("distance_m",metres).put("recovered",true))
                        .put("geometry",new JSONObject().put("type","LineString").put("coordinates",path));
                JSONArray updated=new JSONArray();
                for(int z=0;z<k;z++)updated.put(steps.get(z));
                updated.put(bridge);
                for(int z=n;z<steps.length();z++)updated.put(steps.get(z));
                steps=updated;
                result.getJSONObject("road_geojson").put("features",steps);
                right.getJSONObject("geometry").put("coordinates",joined);
                props(right).put("repaired_seam_m",metres).put("distance_m",props(right).optDouble("distance_m",0)+delta);
                for(String key:new String[]{"matched_distance_m","other_road_distance_m"})
                    result.put(key,result.optDouble(key,0)+delta);
                count++;
                break;
            }
        }
        return count;
    }
}
