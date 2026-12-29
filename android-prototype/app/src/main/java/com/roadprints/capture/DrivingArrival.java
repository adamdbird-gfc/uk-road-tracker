package com.roadprints.capture;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bound road matching at a corroborated parked pause. Keep the recorded
 * trace intact, including activity samples already owned by the next walk. */
final class DrivingArrival {
    private static boolean reliable(JSONArray p) {
        return p.optDouble(2)>0 && p.optDouble(2)<=25 && p.optDouble(4,-1)>=0
                && !"network".equals(p.optString(5)) && p.optLong(7,0)<=60000;
    }

    private static double metres(JSONArray a, JSONArray b) {
        return 111195 * Math.hypot((a.optDouble(0)-b.optDouble(0))*Math.cos(Math.toRadians(a.optDouble(1))),
                a.optDouble(1)-b.optDouble(1));
    }

    static int parkedIndex(JSONObject journey) throws Exception {
        JSONArray fixes=journey.optJSONArray("capture_route_samples");
        JSONArray events=journey.optJSONArray("activity_recognition_history");
        if (!"driving".equals(journey.optString("mode")) || fixes==null || fixes.length()<5
                || journey.has("journey_corrections") || events==null) return -1;
        long end=fixes.getJSONArray(fixes.length()-1).optLong(3), walk=0;
        for (int i=0;i<events.length();i++) {
            JSONObject event=events.optJSONObject(i);
            if (event==null || !event.optBoolean("entering")) continue;
            long at;
            try { at=Instant.parse(event.optString("at_utc")).toEpochMilli(); }
            catch (java.time.DateTimeException invalid) { continue; }
            if (at>end || at<end-180000) continue;
            String activity=event.optString("activity");
            if ("walking".equals(activity)) walk=at;
            if ("in a vehicle".equals(activity) || "on a bicycle".equals(activity)) walk=0;
        }
        if (walk==0 || end-walk<20000) return -1;
        int start=-1, stop=-1, walking=0;
        long lastMoving=0, firstWalking=0;
        JSONArray lastWalk=null;
        for (int i=0;i<fixes.length();i++) {
            JSONArray p=fixes.getJSONArray(i);
            long time=p.optLong(3);
            if (time<walk-120000) continue;
            if (p.optDouble(2)>0 && p.optDouble(2)<=50 && p.optDouble(4)>3) {
                if (time>=walk) return -1;
                lastMoving=time;
                start=stop=-1;
            }
            if (!reliable(p)) continue;
            double speed=p.optDouble(4);
            if (time<=walk && time>=walk-90000 && speed<=.7 && lastMoving>0) {
                if (start<0 || metres(fixes.getJSONArray(start),p)>20) {
                    start=i;
                    stop=-1;
                } else if (time-fixes.getJSONArray(start).optLong(3)>=7000) stop=i;
            } else if (time>=walk && speed>=.5 && speed<=2.5) {
                if (walking==0) firstWalking=time;
                walking++;
                lastWalk=p;
            }
        }
        if (stop<1 || walking<3 || lastWalk.optLong(3)-firstWalking<15000 || walk-fixes.getJSONArray(stop).optLong(3)>45000
                || metres(fixes.getJSONArray(stop),lastWalk)<20) return -1;
        return stop;
    }

    private static JSONArray line(JSONObject feature) throws Exception {
        return feature.getJSONObject("geometry").getJSONArray("coordinates");
    }

    // A zero-confidence excursion can fit a long drive's overall distance budget.
    // Check its geometry against the submitted polyline, even on short requests.
    static boolean unsupported(JSONObject feature, JSONArray points) throws Exception {
        JSONObject meta=feature.optJSONObject("properties");
        if (meta==null || !(meta.optDouble("confidence",1)<.01) || points.length()<2
                || !"LineString".equals(feature.getJSONObject("geometry").optString("type"))) return false;
        JSONArray coords=line(feature);
        double outside=0;
        boolean previousOutside=false;
        for (int i=0;i<coords.length();i++) {
            JSONArray vertex=coords.getJSONArray(i);
            double scale=Math.cos(Math.toRadians(vertex.getDouble(1)));
            double best=Double.POSITIVE_INFINITY;
            for (int k=1;k<points.length();k++) {
                JSONObject a=points.getJSONObject(k-1), b=points.getJSONObject(k);
                double x=(a.getDouble("lng")-vertex.getDouble(0))*scale, y=a.getDouble("lat")-vertex.getDouble(1);
                double dx=(b.getDouble("lng")-a.getDouble("lng"))*scale, dy=b.getDouble("lat")-a.getDouble("lat");
                double t=Math.min(1,Math.max(0,-(x*dx+y*dy)/Math.max(1e-20,dx*dx+dy*dy)));
                best=Math.min(best,111195*Math.hypot(x+t*dx,y+t*dy));
                if (best<=35) break;
            }
            if (best<=35) outside=0;
            else if (previousOutside) outside+=metres(coords.getJSONArray(i-1),vertex);
            previousOutside=best>35;
            if (outside>50) return true;
        }
        return false;
    }

    // Keep independent supported chunks when the matcher supplies complete
    // layer accounting. Never join the surviving fragments across a rejection.
    private static boolean omitChunk(JSONObject result, JSONArray features, int index) throws Exception {
        if (!result.optBoolean("matched_distance_is_deduplicated") || features.length()<2) return false;
        JSONObject meta=features.getJSONObject(index).getJSONObject("properties");
        int chunk=meta.optInt("chunk_index",-1);
        double distance=meta.optDouble("distance_m",-1);
        if (chunk<0 || !(distance>0) || !(result.optDouble("matched_distance_m")>distance)
                || !(result.optDouble("other_road_distance_m")>=distance)) return false;
        for (int i=0;i<features.length();i++) {
            if (i!=index && features.getJSONObject(i).getJSONObject("properties").optInt("chunk_index",chunk)==chunk)
                return false;
        }
        for (String layer:new String[]{"motorway_geojson","a_road_geojson"}) {
            JSONObject data=result.optJSONObject(layer);
            if (data==null) return false;
            JSONArray major=data.getJSONArray("features");
            for (int i=0;i<major.length();i++)
                if (major.getJSONObject(i).getJSONObject("properties").optInt("chunk_index",chunk)==chunk)
                    return false;
        }
        JSONObject roads=result.optJSONObject("road_geojson");
        if (roads==null) return false;
        JSONArray steps=roads.getJSONArray("features"), kept=new JSONArray();
        double excluded=0;
        for (int i=0;i<steps.length();i++) {
            JSONObject step=steps.getJSONObject(i);
            JSONObject props=step.getJSONObject("properties");
            int group=props.optInt("chunk_index",-1);
            if (group<0) return false;
            if (group!=chunk) kept.put(step);
            else excluded+=props.optDouble("distance_m");
        }
        if (!(excluded>0) || Math.abs(excluded-distance)>2) return false;
        roads.put("features",kept);
        features.remove(index);
        for (String key:new String[]{"matched_distance_m","other_road_distance_m"})
            result.put(key,result.getDouble(key)-distance);
        result.put("capture_partial_match",true).put("partial_match_reason","unsupported_detour")
                .put("excluded_detour_m",result.optDouble("excluded_detour_m",0)+distance);
        return true;
    }

    static void validate(JSONObject result, JSONArray points) throws Exception {
        JSONObject geo=result.optJSONObject("geojson");
        JSONArray features=geo==null?null:geo.optJSONArray("features");
        if (features==null) return;
        for (int i=features.length()-1;i>=0;i--)
            if (unsupported(features.getJSONObject(i),points) && !omitChunk(result,features,i))
                throw new CaptureEvidenceFailure("A low-confidence driving detour leaves the recorded route. Original recording preserved.");
    }

    // Local archive recovery is deliberately narrower than a fresh match.
    // Cut only at an existing common road-step and route vertex. Never redraw.
    static boolean repair(JSONObject journey) throws Exception {
        JSONObject result=journey.optJSONObject("processing_result");
        if (result==null || result.has("arrival_review") || !result.optBoolean("matched_distance_is_deduplicated")
                || !"validated_road_sections".equals(journey.optString("distance_source"))) return false;
        int stop=parkedIndex(journey);
        if (stop<0) return false;
        JSONArray samples=journey.getJSONArray("capture_route_samples");
        JSONArray lines=result.getJSONObject("geojson").getJSONArray("features");
        JSONArray steps=result.getJSONObject("road_geojson").getJSONArray("features");
        if (lines.length()<2 || steps.length()<2) return false;
        JSONObject last=lines.getJSONObject(lines.length()-1);
        JSONObject prior=lines.getJSONObject(lines.length()-2);
        JSONObject meta=prior.getJSONObject("properties");
        int chunk=meta.optInt("chunk_index",-1);
        if (chunk<0 || last.getJSONObject("properties").optInt("chunk_index",-1)!=chunk+1
                || !(meta.optDouble("confidence",1)<.01)) return false;
        JSONArray points=new JSONArray();
        for(int i=0;i<=stop;i++){
            JSONArray p=samples.getJSONArray(i);
            points.put(new JSONObject().put("lng",p.getDouble(0)).put("lat",p.getDouble(1)));
        }
        if (!unsupported(last,points)) return false;
        for (String layer:new String[]{"motorway_geojson","a_road_geojson"}) {
            JSONObject data=result.optJSONObject(layer);
            if (data==null) return false;
            JSONArray major=data.getJSONArray("features");
            for(int i=0;i<major.length();i++)
                if(major.getJSONObject(i).getJSONObject("properties").optInt("chunk_index",Integer.MAX_VALUE)>=chunk)
                    return false;
        }
        JSONArray path=line(prior), parked=samples.getJSONArray(stop);
        int vertex=-1;
        double best=Double.POSITIVE_INFINITY;
        for (int i=1;i<path.length();i++) {
            double distance=metres(parked,path.getJSONArray(i));
            if (distance<best) {best=distance;vertex=i;}
        }
        if (vertex<1 || best>Math.min(25,parked.optDouble(2)+5)) return false;
        int keep=-1;
        double trimmed=0, discarded=0;
        for (int i=steps.length()-1;i>=0;i--) {
            JSONObject step=steps.getJSONObject(i);
            JSONObject attrs=step.getJSONObject("properties");
            int group=attrs.optInt("chunk_index",-1);
            if (group!=chunk && group!=chunk+1) return false;
            JSONArray coords=line(step);
            double distance=attrs.optDouble("distance_m",-1);
            if (distance<0) return false;
            if (group==chunk && distance>0 && metres(coords.getJSONArray(coords.length()-1),path.getJSONArray(vertex))<.25) {
                keep=i+1;
                break;
            }
            if (group==chunk) trimmed+=distance;
            else discarded+=distance;
        }
        double tail=last.getJSONObject("properties").optDouble("distance_m",-1);
        double removed=tail+trimmed;
        if (keep<1 || tail<=0 || Math.abs(tail-discarded)>2 || !(meta.optDouble("distance_m")>trimmed)
                || !(result.optDouble("matched_distance_m")>removed)
                || !(result.optDouble("other_road_distance_m")>=removed)) return false;
        while (steps.length()>keep) steps.remove(steps.length()-1);
        while (path.length()>vertex+1) path.remove(path.length()-1);
        lines.remove(lines.length()-1);
        meta.put("distance_m",meta.getDouble("distance_m")-trimmed);
        for (String key:new String[]{"matched_distance_m","other_road_distance_m"})
            result.put(key,result.getDouble(key)-removed);
        result.put("arrival_review",new JSONObject().put("parked_index",stop).put("excluded_m",removed))
                .put("capture_partial_match",true).put("partial_match_reason","unsupported_arrival_excluded");
        journey.put("distance_meters",result.getDouble("matched_distance_m")).put("partial_route",true);
        return true;
    }
}
