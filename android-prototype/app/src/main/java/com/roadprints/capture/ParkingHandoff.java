package com.roadprints.capture;

import android.content.Context;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.time.Instant;
import org.json.*;
import com.roadprints.capture.FootTraceValidator.Sample;

/** A slow car park exit can look like walking until the first fast fix.
 * Require the actual return to a parked vehicle and an ordered retrace
 * of its approach. Never infer a car solely from speed or a nearby road. */
final class ParkingHandoff {
    private ParkingHandoff() {}

    static int boundary(List<Sample> approach,List<Sample> walk,List<Sample> drive,long event) {
        if(approach.size()<4 || walk.size()<6 || drive.size()<4 || event<=0)return -1;
        Sample parked=approach.get(approach.size()-1),fast=drive.get(0);
        Sample last=walk.get(walk.size()-1);
        if(!good(parked)||parked.speed>4 || !good(fast)||fast.speed<6 ||
                last.time!=fast.time || last.lat!=fast.lat || last.lon!=fast.lon ||
                fast.time<=event || fast.time-event>480000 || event-parked.time>86400000 ||
                parked.time>=walk.get(0).time || !CaptureMovementEvidence.hasInitialFootLeg(walk))return -1;
        // Confirm across the shared raw tail, including an acceleration away from the queue.
        int high=0; boolean sustained=false;
        for(Sample p:drive) {
            if(p.time-fast.time>60000)break;
            if(good(p)&&p.speed>=6)high++;
            if(high>=3 && p.time-fast.time>=20000 && FootTraceValidator.metres(fast,p)>=100){sustained=true;break;}
        }
        if(!sustained)return -1;
        int at=-1;
        for(int i=walk.size()-2;i>0;i--) {
            Sample p=walk.get(i);
            if(p.time<event-30000)break;
            if(p.time>event+15000 || !good(p)||p.speed>.7 || FootTraceValidator.metres(p,parked)>15)continue;
            for(int k=i-1;k>=0;k--) {
                Sample prior=walk.get(k);
                if(!good(prior)||prior.speed>1 || walk.get(k+1).time-prior.time>20000 ||
                        FootTraceValidator.metres(prior,parked)>18)break;
                if(p.time-prior.time>=30000){at=i;break;}
            }
            if(at>0)break;
        }
        if(at<1 || FootTraceValidator.metres(walk.get(0),parked)<75)return -1;
        Sample stop=walk.get(at);
        if(fast.time-stop.time<30000 || FootTraceValidator.metres(stop,fast)<100)return -1;
        for(int i=at+1;i<walk.size();i++) {
            Sample a=walk.get(i-1),b=walk.get(i);
            if(!good(b)||b.time-a.time>30000 || !CaptureQualityValidator.reliable(a,b,false))return -1;
        }
        // Independent witnesses along the incoming drive must occur in reverse order.
        int cursor=at+1,witnesses=0;
        Sample previous=parked;
        for(int i=approach.size()-2;i>=0 && cursor<walk.size();i--) {
            Sample p=approach.get(i);
            if(parked.time-p.time>180000)break;
            if(!good(p)||p.speed<3 || FootTraceValidator.metres(previous,p)<25)continue;
            int best=-1; double gap=14;
            for(int k=cursor;k<walk.size();k++) {
                double distance=FootTraceValidator.metres(p,walk.get(k));
                if(distance<gap){best=k;gap=distance;}
            }
            if(best<0)continue;
            previous=p;
            cursor=best+1;
            if(++witnesses>=3 && FootTraceValidator.metres(parked,p)>=100 &&
                    FootTraceValidator.metres(p,fast)<60)return at;
        }
        return -1;
    }

    private static boolean good(Sample p) {
        return WalkingStillnessDetector.usable(p) && p.accuracy>0 && p.accuracy<=25 &&
                Double.isFinite(p.speed) && p.speed>=0;
    }

    private static long time(JSONObject row,String key) {
        return Instant.parse(row.optString(key)).toEpochMilli();
    }

    private static boolean original(JSONObject j,String mode) {
        return j!=null && mode.equals(j.optString("mode")) && "automatic".equals(j.optString("capture_intent"))
                && j.optJSONObject("source")!=null && "android_activity_capture".equals(j.optJSONObject("source").optString("type"))
                && !j.has("station_evidence") && !j.has("journey_corrections") && !j.has("parking_handoff")
                && !j.has("ferry_recovery") && !j.has("capture_review") && !"processing".equals(j.optString("processing_status"))
                && j.optJSONArray("capture_route_samples")!=null && j.optJSONArray("raw_capture_samples")!=null
                && !JourneySizeGuard.requiresReview(j) && j.optJSONObject("recording_quality")!=null
                && j.optJSONObject("recording_quality").optBoolean("resolved");
    }

    static JSONArray prepare(JSONObject incoming,JSONObject walk,JSONObject drive,CaptureReview.Roads roads)throws Exception{
        if(walk==null || walk.optJSONObject("capture_decisions")==null || walk.optJSONArray("activity_recognition_history")==null || drive==null || drive.optJSONArray("activity_recognition_history")==null || !original(walk,"walking") || !original(drive,"driving") || walk.has("transport_changes")
                || "confirmed".equals(walk.optString("transport_confirmation"))
                || !walk.getString("ended_at").equals(drive.getString("started_at"))
                || !Arrays.asList("context_mode_unknown","mode_change_confirmed").contains(
                    walk.getJSONObject("capture_decisions").optString("ended_reason")))return null;
        // Preserve a traveller's explicit driving selection. Never move a manually edited walk.
        if(drive.has("transport_changes") && !"confirmed".equals(drive.optString("transport_confirmation")))return null;
        if(incoming==null || incoming.optJSONArray("stops")==null || incoming.optJSONArray("capture_route_samples")==null || !"driving".equals(incoming.optString("mode")) || incoming.has("journey_corrections")
                || incoming.has("station_evidence") || JourneySizeGuard.requiresReview(incoming))return null;
        boolean dwell=false;
        var stops=incoming.getJSONArray("stops");
        for(int i=0;i<stops.length();i++){
            var stop=stops.getJSONObject(i);
            if("arrival".equals(stop.optString("role")) && !"rejected".equals(stop.optString("classification"))
                    && stop.optLong("dwell_seconds")>=60 && "gps_dwell".equals(stop.optString("source")))dwell=true;
        }
        if(!dwell || hasStop(walk,"arrival") || hasStop(drive,"departure"))return null;
        long event=0;
        var history=walk.getJSONArray("activity_recognition_history");
        for(int i=0;i<history.length();i++){
            var e=history.getJSONObject(i);
            if(time(e,"at_utc")>time(walk,"ended_at"))continue;
            if(e.optBoolean("entering"))event="in a vehicle".equals(e.optString("activity"))?time(e,"at_utc"):0;
            else if("in a vehicle".equals(e.optString("activity")))event=0;
        }
        if(event==0)return null;
        var from=walk.getJSONArray("raw_capture_samples");
        var to=drive.getJSONArray("raw_capture_samples");
        if(FerryJourneyEvidence.inspect(from).hasMarineEvidence()||FerryJourneyEvidence.inspect(to).hasMarineEvidence())return null;
        var a=walk.getJSONArray("capture_route_samples");
        var b=drive.getJSONArray("capture_route_samples");
        var foot=CaptureReview.samples(a);
        var car=CaptureReview.samples(b);
        int at=boundary(CaptureReview.samples(incoming.getJSONArray("capture_route_samples")),foot,car,event);
        if(at<1)return null;
        Sample stop=foot.get(at);
        int rawAt=index(from,stop),shared=index(from,car.get(0));
        if(rawAt<1 || shared<=rawAt || from.length()-shared<3 || from.length()-shared>to.length())return null;
        for(int i=shared;i<from.length();i++)
            if(!from.getJSONArray(i).toString().equals(to.getJSONArray(i-shared).toString()))return null;
        if(rawAt+1>JourneySizeGuard.MAX_SINGLE_MATCH_POINTS || shared-rawAt+to.length()>JourneySizeGuard.MAX_SINGLE_MATCH_POINTS)return null;
        // Check the continuing journey against the road network, even for a confirmed car.
        var probe=new JSONObject().put("mode","unknown").put("activity_recognition_history",drive.getJSONArray("activity_recognition_history"));
        if(drive.has("context_evidence"))probe.put("context_evidence",drive.getJSONObject("context_evidence"));
        CaptureReview.Plan plan=CaptureReview.infer(probe,car,roads);
        if(plan==null || plan.boundary()>=0)return null;
        String when=Instant.ofEpochMilli(stop.time).toString();
        var left=updated(walk,slice(from,0,rawAt+1),slice(a,0,stop.index+1),true,when);
        var right=updated(drive,join(from,rawAt,shared,to),join(a,stop.index,foot.get(foot.size()-1).index,b),false,when);
        if(left==null||right==null)return null;
        return new JSONArray().put(left).put(right);
    }

    private static int index(JSONArray rows,Sample fix)throws Exception{
        for(int i=0;i<rows.length();i++){
            var p=rows.getJSONArray(i);
            if(p.optLong(3)==fix.time && p.optDouble(0)==fix.lon && p.optDouble(1)==fix.lat)return i;
        }
        return -1;
    }
    private static JSONArray slice(JSONArray rows,int first,int end)throws Exception{
        JSONArray result=new JSONArray();
        for(int i=first;i<end;i++)result.put(rows.getJSONArray(i));
        return result;
    }
    private static JSONArray join(JSONArray prefix,int start,int end,JSONArray rest)throws Exception{
        var result=slice(prefix,start,end);
        for(int i=0;i<rest.length();i++)result.put(rest.getJSONArray(i));
        return result;
    }
    private static JSONObject geometry(JSONArray samples)throws Exception{
        JSONArray coords=new JSONArray();
        for(int i=0;i<samples.length();i++){
            var p=samples.getJSONArray(i);
            coords.put(new JSONArray().put(p.getDouble(0)).put(p.getDouble(1)));
        }
        return new JSONObject().put("type","LineString").put("coordinates",coords);
    }

    private static JSONObject updated(JSONObject source,JSONArray raw,JSONArray route,boolean foot,String when)throws Exception{
        var quality=CaptureQualityValidator.inspect(route,foot);
        if(route.length()<2 || !quality.optBoolean("resolved"))return null;
        var j=new JSONObject(source.toString());
        for(String key:new String[]{"processing_result","last_match_attempt","error_summary","processing_completed_at",
                "match_retry_state","capture_validation","walking_validation","walking_outcome","matched_walking_distance_meters",
                "original_distance_meters","distance_source","road_preparation","continuity_version","repaired_seams","partial_route"})j.remove(key);
        var stages=new JSONObject().put("import","complete").put("cycle_matching","not_required")
                .put("foot_matching",foot?"pending":"not_required").put("road_matching",foot?"not_required":"pending");
        double distance=MatchingCoordinator.traceDistance(route);
        String key=foot?"ended_at":"started_at";
        j.put("parking_handoff",new JSONObject().put("previous_boundary",source.getString(key)).put("boundary",when))
                .put(key,when).put("revision",source.optInt("revision",1)+1)
                .put("raw_capture_samples",raw).put("raw_capture_geometry",geometry(raw))
                .put("capture_route_samples",route).put("route_geometry",geometry(route))
                .put("recording_quality",quality).put("gps_point_count",route.length())
                .put("ferry_evidence",FerryJourneyEvidence.inspect(route).json())
                .put("capture_quality",new JSONObject().put("status","usable").put("gps_points",route.length()).put("distance_meters",distance))
                .put("distance_meters",distance).put("distance_source","validated_gps")
                .put("processing",stages).put("stage_statuses",new JSONObject(stages.toString())).put("processing_status","pending");
        return j;
    }

    private static boolean hasStop(JSONObject row,String role)throws Exception{
        var stops=row.optJSONArray("stops");
        if(stops!=null)for(int i=0;i<stops.length();i++)if(role.equals(stops.getJSONObject(i).optString("role")))return true;
        return false;
    }

    private static boolean nativeMode(JSONObject row,String mode){
        var src=row.optJSONObject("source");
        return src!=null && "android_activity_capture".equals(src.optString("type")) && mode.equals(row.optString("mode"))
                && row.optString("journey_id").matches("[a-zA-Z0-9_-]+") && row.optInt("gps_point_count")<=JourneySizeGuard.MAX_SINGLE_MATCH_POINTS;
    }

    // Limit automatic checks to recent saves. Only the explicit archive review scans all summaries.
    static List<String> review(Context app,String target,CaptureReview.Roads roads,BooleanSupplier paused)throws Exception{
        List<String> changed=new ArrayList<>();
        var rows=target==null?JourneyStore.allSummaries(app):JourneyStore.firstSummaries(app,12);
        Map<String,List<JSONObject>> walks=new HashMap<>();
        NavigableMap<Long,List<JSONObject>> arrivals=new TreeMap<>();
        for(var row:rows){
            if(paused.getAsBoolean())return changed;
            if(nativeMode(row,"walking"))walks.computeIfAbsent(row.optString("ended_at"),k->new ArrayList<>()).add(row);
            if(nativeMode(row,"driving"))try{
                arrivals.computeIfAbsent(time(row,"ended_at"),k->new ArrayList<>()).add(row);
            }catch(java.time.format.DateTimeParseException ignored){}
        }
        for(var row:rows){
            if(paused.getAsBoolean())break;
            String id=row.optString("journey_id");
            if(!nativeMode(row,"driving") || (target!=null&&!target.equals(id)))continue;
            var candidates=walks.get(row.optString("started_at"));
            if(candidates==null || candidates.size()!=1)continue;
            var w=candidates.get(0);
            long start;
            try{start=time(w,"started_at");}catch(java.time.format.DateTimeParseException ignored){continue;}
            var prior=arrivals.floorEntry(start);
            if(prior==null || prior.getValue().size()!=1 || start-prior.getKey()>86400000)continue;
            long revision=JourneyStore.dataRevision(app);
            String walkId=w.getString("journey_id");
            var walk=JourneyStore.get(app,walkId);
            var drive=JourneyStore.get(app,id);
            var incoming=JourneyStore.get(app,prior.getValue().get(0).getString("journey_id"));
            JSONArray pair;
            try{pair=prepare(incoming,walk,drive,roads);}
            catch(org.json.JSONException | java.time.format.DateTimeParseException invalid){continue;}
            if(pair==null || paused.getAsBoolean())continue;
            synchronized(JourneyStore.class){
                FerryJourneyRecovery.resume(app);
                if(revision!=JourneyStore.dataRevision(app))continue;
                FerryJourneyRecovery.backupCapture(app,drive);
                FerryJourneyRecovery.commitCaptureReview(app,walk,pair);
            }
            changed.add(walkId);
        }
        return changed;
    }
}
