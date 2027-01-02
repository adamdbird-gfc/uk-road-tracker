package com.roadprints.capture;

import android.content.Context;
import java.time.Instant;
import java.util.*;
import org.json.*;
import com.roadprints.capture.FootTraceValidator.Sample;

/** Work only on unconfirmed automatic captures. Activity events locate a
 * transition, motion and independent offline road geometry must corroborate it. */
final class CaptureReview {
    record Plan(int boundary,boolean walkFirst) {}
    interface Roads { boolean aligned(Sample a,Sample b) throws Exception; }

    // Resolve the existing rail index only after motion and road tests pass.
    // A train paralleling a road must not become a drive by proximity alone.
    static final class Offline implements Roads {
        final Context app;
        final RoadReference ref;
        NationalRailSections rail;
        int checked,hits;
        boolean lowMemory;
        Offline(Context app,RoadReference ref){this.app=app;this.ref=ref;}
        public boolean aligned(Sample a,Sample b)throws Exception{
            checked++;
            if(!CaptureReview.aligned(ref,a,b))return false;
            if(rail==null){
                Runtime heap=Runtime.getRuntime();
                if(heap.maxMemory()-heap.totalMemory()+heap.freeMemory()<48L*1024*1024){lowMemory=true;return false;}
                rail=NationalRailwayCatalogue.displayGraph(app);
            }
            if(rail.nearTrack(RailwayProjection.fix(b.lon,b.lat,b.accuracy,b.time)))return false;
            hits++;
            return true;
        }
    }

    static boolean aligned(RoadReference ref,Sample a,Sample b)throws Exception {
        var p=RoadReference.point(a.lon,a.lat);
        var q=RoadReference.point(b.lon,b.lat);
        var v=q.minus(p);
        if(v.length()<10)return false;
        for(var e:ref.nearby(b.lon,b.lat,b.lon,b.lat)){
            // A-roads and motorways are excluded from local mileage by design.
            boolean major=e.roadRef!=null&&e.roadRef.matches("[AM][0-9]+(\\(M\\))?");
            if((!e.eligible&&!major)||e.footOnly||e.direction==null||e.length<1||RoadContinuity.residual(q,e)>8)continue;
            double heading=v.dot(e.axis)/v.length()/e.length;
            if(Math.abs(heading)>.87&&heading*e.direction>=0)return true;
        }
        return false;
    }

    static List<Sample> samples(JSONArray raw)throws Exception{
        List<Sample> fixes=new ArrayList<>();
        long last=0;
        for(int i=0;i<raw.length();i++){
            JSONArray p=raw.getJSONArray(i);
            Sample s=new Sample(p.optDouble(0),p.optDouble(1),p.optDouble(2),p.optLong(3),p.optDouble(4,-1),i);
            if(!WalkingStillnessDetector.usable(s)||s.accuracy<=0||s.accuracy>50||s.time<=last||p.optLong(7,-1)>60000)continue;
            fixes.add(s);last=s.time;
        }
        return fixes;
    }

    private static int parked(List<Sample> fixes,long event){
        for(int i=fixes.size()-1;i>0;i--){
            Sample p=fixes.get(i);
            if(p.time>event||p.speed<0||p.speed>.7||p.accuracy>25)continue;
            if(p.time<event-90000)break;
            for(int k=i-1;k>=0;k--){
                Sample q=fixes.get(k);
                if(p.time-q.time>45000||q.speed>1.6)break;
                if(p.time-q.time>=7000&&q.speed>=0&&q.speed<=.7&&q.accuracy<=25&&FootTraceValidator.metres(q,p)<25)return i;
            }
        }
        return -1;
    }

    // An Android vehicle ENTER can arrive before the first usable GPS fix.
    // Carry it forward only for an already moving, unclassified recording.
    // A later transition (including STILL or an exit) cancels that evidence.
    private static long priorVehicle(JSONObject j,List<Sample> fixes,JSONArray history) throws Exception {
        if(!"unknown".equals(j.optString("mode"))) return 0;
        Sample first=fixes.get(0);
        if(first.accuracy>25 || !(first.speed>=9) || !CaptureMovementEvidence.hasVehicleMovement(fixes)) return 0;
        long latest=0;
        boolean active=false;
        for(int i=0;i<history.length();i++) {
            JSONObject e=history.getJSONObject(i);
            long time=Instant.parse(e.getString("at_utc")).toEpochMilli();
            if(time>first.time && time<=fixes.get(fixes.size()-1).time && e.optBoolean("entering")
                    && !"still".equals(e.optString("activity")))return 0;
            if(time>first.time || time<first.time-300_000 || time<latest) continue;
            latest=time;
            active=e.optBoolean("entering") && "in a vehicle".equals(e.optString("activity"));
        }
        return active?latest:0;
    }

    static Plan infer(JSONObject j,List<Sample> fixes,Roads roads)throws Exception{
        JSONArray history=j.optJSONArray("activity_recognition_history");
        if(history==null||fixes.size()<4||j.has("station_evidence"))return null;
        long start=fixes.get(0).time,end=fixes.get(fixes.size()-1).time,vehicle=0,walk=0;
        for(int i=0;i<history.length();i++){
            JSONObject event=history.getJSONObject(i);
            if(!event.optBoolean("entering"))continue;
            long time=Instant.parse(event.getString("at_utc")).toEpochMilli();
            if(time<start-120000||time>end+5000)continue;
            switch(event.optString("activity")){
                case "in a vehicle": if(vehicle==0)vehicle=time;walk=0;break;
                case "walking": if(vehicle!=0&&walk==0)walk=time;break;
                case "on a bicycle": case "cycling": case "train": case "bus": return null;
            }
        }
        boolean carried=vehicle==0;
        if(carried) {
            vehicle=priorVehicle(j,fixes,history);
            if(vehicle==0) return null;
        }
        // A stationary spell alone cannot establish an on-foot leg.
        if(j.has("context_evidence")&&j.getJSONObject("context_evidence").optString("reason").contains("rail"))return null;
        boolean foot="walking".equals(j.optString("mode"));
        int departure=parked(fixes,vehicle);
        boolean prefix=departure>0&&CaptureMovementEvidence.hasInitialFootLeg(fixes.subList(0,departure+1));
        if(foot&&!prefix)return null;
        int from=prefix?departure:0;
        int arrival=walk>vehicle?parked(fixes,walk):-1;
        boolean suffix=arrival>from&&end-walk>=45000&&CaptureMovementEvidence.hasInitialFootLeg(fixes.subList(arrival,fixes.size()));
        JSONObject decisions=j.optJSONObject("capture_decisions");
        String reason=decisions==null?"":decisions.optString("ended_reason");
        if(reason.equals("mode_change_confirmed")||reason.startsWith("context_mode_")){
            // A live handoff already owns the trailing activity samples.
            if("unknown".equals(j.optString("mode"))&&!prefix){
                suffix=false;
            }else return null;
        }
        if(prefix&&suffix)return null;
        int to=suffix?arrival:fixes.size()-1;
        int fast=0,hits=0,checked=0;
        double path=0,peak=0;
        List<Integer> moving=new ArrayList<>();
        for(int i=from+1;i<=to;i++){
            Sample b=fixes.get(i),a=fixes.get(i-1);
            if(b.time-a.time>60000||!CaptureQualityValidator.reliable(a,b,false)||b.accuracy>25||a.accuracy>25)continue;
            double length=FootTraceValidator.metres(a,b);
            if(length<12||b.speed<4||length*1000/(b.time-a.time)<3)continue;
            path+=length;
            if(b.speed>=9)fast++;
            peak=Math.max(peak,b.speed);
            moving.add(i);
        }
        if(carried && (path<1000 || fast<5 || end-start<60_000))return null;
        if(peak>58||path<200||fast<2||moving.size()<3)return null;
        // Sample across the whole drive. Dense GPS bursts must not dominate the vote.
        int count=Math.min(24,moving.size());
        for(int k=0;k<count;k++){
            int i=moving.get(k*(moving.size()-1)/(count-1));
            if(roads.aligned(fixes.get(i-1),fixes.get(i)))hits++;
            checked++;
        }
        if(carried && hits*10<checked*8)return null;
        if(hits<3||hits*10<checked*7)return null;
        if(prefix)return new Plan(departure,true);
        if(suffix)return new Plan(arrival,false);
        return "unknown".equals(j.optString("mode"))?new Plan(-1,false):null;
    }

    // Called on the existing capture I/O thread. A single-mode decision
    // changes classification only. Leave split legs to the archive transaction.
    static boolean classifyAtSave(JSONObject j,Roads roads) throws Exception {
        if(!eligible(j) || !"unknown".equals(j.optString("mode")) || JourneySizeGuard.requiresReview(j))return false;
        JSONObject decisions=j.optJSONObject("capture_decisions");
        JSONObject quality=j.optJSONObject("recording_quality");
        if(decisions==null || quality==null || !quality.optBoolean("resolved")
                || !"unknown".equals(decisions.optString("mode_at_save")))return false;
        String reason=decisions.optString("ended_reason");
        if(reason.startsWith("context_mode_") || reason.equals("mode_change_confirmed"))return false;
        JSONArray raw=j.getJSONArray("raw_capture_samples");
        if(FerryJourneyEvidence.inspect(raw).hasMarineEvidence())return false;
        List<Sample> fixes=samples(raw);
        long end=Instant.parse(j.getString("ended_at")).toEpochMilli();
        while(!fixes.isEmpty() && fixes.get(fixes.size()-1).time>end)fixes.remove(fixes.size()-1);
        if(fixes.isEmpty() || CaptureMovementEvidence.hasInitialFootLeg(fixes))return false;
        Plan plan=infer(j,fixes,roads);
        if(plan==null || plan.boundary()>=0)return false;
        j.put("mode","driving").put("transport_confirmation","inferred");
        decisions.put("mode_at_save","driving").put("mode_source","activity_motion_and_offline_roads")
                .put("confidence","inferred").put("classified_at_utc",Instant.now().toString());
        return true;
    }

    static boolean eligible(JSONObject j){
        JSONObject src=j.optJSONObject("source");
        return !j.has("parking_handoff")&&src!=null&&"android_activity_capture".equals(src.optString("type"))
                &&"automatic".equals(j.optString("capture_intent"))&&!j.has("journey_corrections")
                &&!j.has("ferry_recovery")&&!j.has("capture_review")&&!j.has("transport_changes")
                &&!"confirmed".equals(j.optString("transport_confirmation"))&&!j.has("processing_result")
                &&!"processing".equals(j.optString("processing_status"))
                &&("walking".equals(j.optString("mode"))||"driving".equals(j.optString("mode"))||"unknown".equals(j.optString("mode")))
                &&j.optJSONArray("raw_capture_samples")!=null;
    }

    private static JSONArray coordinates(JSONArray points)throws Exception{
        JSONArray out=new JSONArray();
        for(int i=0;i<points.length();i++){
            JSONArray p=points.getJSONArray(i);
            out.put(new JSONArray().put(p.getDouble(0)).put(p.getDouble(1)));
        }
        return out;
    }

    static JSONArray derive(JSONObject source,Roads roads)throws Exception{
        if(!eligible(source))return null;
        JSONArray raw=source.getJSONArray("raw_capture_samples");
        JSONObject decisions=source.optJSONObject("capture_decisions");
        String reason=decisions==null?"":decisions.optString("ended_reason");
        if(reason.equals("mode_change_confirmed")||reason.startsWith("context_mode_")){
            JSONArray bounded=source.optJSONArray("capture_route_samples");
            if(bounded==null||bounded.length()<2)return null;
            raw=bounded;
        }
        if(FerryJourneyEvidence.inspect(raw).hasMarineEvidence())return null;
        List<Sample> fixes=samples(raw);
        // Arrival dwell belongs in the raw evidence, outside the travelled route.
        if("arrival_gps_dwell".equals(reason) && source.has("ended_at")) {
            long end=Instant.parse(source.getString("ended_at")).toEpochMilli();
            while(!fixes.isEmpty() && fixes.get(fixes.size()-1).time>end)fixes.remove(fixes.size()-1);
        }
        Plan plan=infer(source,fixes,roads);
        if(plan==null)return null;
        String id=source.getString("journey_id");
        JSONArray records=new JSONArray();
        for(int part=0;part<(plan.boundary<0?1:2);part++){
            boolean foot=plan.boundary>=0&&plan.walkFirst==(part==0);
            int first=part==0?0:plan.boundary,last=part==0&&plan.boundary>=0?plan.boundary:fixes.size()-1;
            JSONObject child=new JSONObject(source.toString());
            JSONArray original=new JSONArray(),route=new JSONArray();
            int lo=part==0?0:fixes.get(first).index,hi=last==fixes.size()-1?raw.length()-1:fixes.get(last).index;
            if(plan.boundary<0)original=source.getJSONArray("raw_capture_samples");
            else for(int i=lo;i<=hi;i++)original.put(raw.getJSONArray(i));
            List<Sample> leg=fixes.subList(first,last+1);
            if(foot){
                var clean=WalkingCaptureEvidence.prepare(leg).route;
                if(!clean.resolved)return null;
                leg=clean.samples;
            }
            Sample previous=null;
            for(Sample x:leg){
                if(!CaptureQualityValidator.reliable(previous,x,foot))continue;
                route.put(raw.getJSONArray(x.index));previous=x;
            }
            JSONObject quality=CaptureQualityValidator.inspect(route,foot);
            if(route.length()<2||!quality.optBoolean("resolved"))return null;
            for(String key:new String[]{"last_match_attempt","error_summary","match_retry_state","capture_validation",
                    "walking_validation","walking_outcome","original_distance_meters","road_preparation","processing_completed_at"})child.remove(key);
            if(plan.boundary>=0){
                if(part==0)child.remove("arrival_dwell_samples");
                else {child.put("journey_id",id+"-leg-2");child.remove("title");}
                long boundary=fixes.get(plan.boundary).time;
                child.put(part==0?"ended_at":"started_at",Instant.ofEpochMilli(boundary).toString());
                JSONArray stops=child.optJSONArray("stops");
                JSONObject retained=null;
                if(stops!=null)for(int k=0;k<stops.length();k++){
                    JSONObject stop=stops.getJSONObject(k);
                    if((part==0?"departure":"arrival").equals(stop.optString("role")))
                        retained=stop.put("journey_id",child.getString("journey_id"));
                }
                PlaceBoundaryEvidence.attach(child,part==0?retained:null,part==1?retained:null);
            }
            String mode=foot?"walking":"driving";
            JSONObject stages=new JSONObject().put("import","complete").put("cycle_matching","not_required")
                    .put("road_matching",foot?"not_required":"pending").put("foot_matching",foot?"pending":"not_required");
            child.put("mode",mode).put("transport_confirmation","inferred").put("revision",source.optInt("revision")+1)
                    .put("capture_review",new JSONObject().put("source_id",id).put("version",1).put("part",part))
                    .put("raw_capture_samples",original).put("capture_route_samples",route)
                    .put("raw_capture_geometry",new JSONObject().put("type","LineString").put("coordinates",coordinates(original)))
                    .put("route_geometry",new JSONObject().put("type","LineString").put("coordinates",coordinates(route)))
                    .put("gps_point_count",original.length()).put("recording_quality",quality)
                    .put("distance_source","validated_gps").put("distance_meters",MatchingCoordinator.traceDistance(route))
                    .put("capture_quality",new JSONObject().put("status","usable").put("gps_points",route.length()))
                    .put("processing_status","pending").put("processing",stages).put("stage_statuses",new JSONObject(stages.toString()));
            records.put(child);
        }
        return records;
    }

    static boolean repairable(JSONObject j){
        JSONObject result=j.optJSONObject("processing_result"),src=j.optJSONObject("source");
        return src!=null&&"android_activity_capture".equals(src.optString("type"))
                &&"driving".equals(j.optString("mode"))&&"complete".equals(j.optString("processing_status"))
                &&result!=null&&!j.has("journey_corrections")&&(!j.has("continuity_version")
                    || j.has("activity_recognition_history") && !result.has("arrival_review"))
                &&result.has("geojson")&&result.has("road_geojson")&&j.has("capture_route_samples")
                &&!j.has("ferry_recovery");
    }

    // Prepare outside the archive lock. Re-read under the lock to prevent racing a user edit.
    static JSONArray review(Context app,JSONObject j, Offline offline)throws Exception{
        if(JourneySizeGuard.requiresReview(j))return null;
        String id=j.getString("journey_id");
        if(!id.matches("[A-Za-z0-9_-]+"))return null;
        String before=NcnJson.hash(j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        JSONArray records;
        if(repairable(j)){
            JSONObject result=j.getJSONObject("processing_result");
            boolean arrival=DrivingArrival.repair(j);
            int repaired=j.has("continuity_version") ? 0 : RoadContinuity.repair(offline.ref,result,j.getJSONArray("capture_route_samples"));
            if(repaired==0 && !arrival)return null;
            j.put("partial_route",result.optBoolean("capture_partial_match")).put("continuity_version",1).put("repaired_seams",j.optInt("repaired_seams")+repaired).put("revision",j.optInt("revision")+1);
            if("validated_road_sections".equals(j.optString("distance_source")))
                j.put("distance_meters",result.getDouble("matched_distance_m"));
            records=new JSONArray().put(j);
        }else{
            records=derive(j,offline);
            if(records==null)return null;
        }
        synchronized(JourneyStore.class){
            JSONObject current=JourneyStore.get(app,id);
            if(current==null||!before.equals(NcnJson.hash(current.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))))return null;
            if(records.length()>1&&JourneyStore.get(app,records.getJSONObject(1).getString("journey_id"))!=null)return null;
            FerryJourneyRecovery.commitCaptureReview(app,current,records);
        }
        return records;
    }
}
