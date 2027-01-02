package com.roadprints.capture;

import org.junit.Test;
import org.json.*;
import java.time.Instant;
import java.util.*;
import static org.junit.Assert.*;
import com.roadprints.capture.LocalRoadNetwork.Edge;
import com.roadprints.capture.LocalRoadNetwork.Point;

public class CaptureReliabilityTest {
    @Test public void delayedObserverStopsOnDismissalOrExecutorShutdown(){
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            assertTrue(JourneyListActivity.matchObserverActive(false,false,pool,true));
            assertFalse(JourneyListActivity.matchObserverActive(false,false,pool,false));
            assertFalse(JourneyListActivity.matchObserverActive(true,false,pool,true));
            assertFalse(JourneyListActivity.matchObserverActive(false,true,pool,true));
        } finally { pool.shutdownNow(); }
        assertFalse(JourneyListActivity.matchObserverActive(false,false,pool,true));
    }
    @Test public void arrivalWalkRequiresNewEvidenceAndNoLiveHandoff()throws Exception{
        JSONObject j=sampleJourney().put("mode","driving");
        JSONArray raw=j.getJSONArray("raw_capture_samples");
        for(int i=0;i<15;i++)raw.put(fix(i*120,i*10,12));
        raw.put(fix(1680,145,0)).put(fix(1680,155,0));
        for(int i=1;i<=8;i++)raw.put(fix(1680+15*i,155+i*10,1.5));
        assertNull(CaptureReview.derive(j,(a,b)->true));
        j.getJSONArray("activity_recognition_history").put(new JSONObject().put("entering",true)
                .put("activity","walking").put("at_utc",Instant.ofEpochMilli(1160000).toString()));
        JSONArray legs=CaptureReview.derive(j,(a,b)->true);
        assertEquals("driving",legs.getJSONObject(0).getString("mode"));
        assertEquals("walking",legs.getJSONObject(1).getString("mode"));
        j.put("capture_route_samples",raw).put("capture_decisions",new JSONObject().put("ended_reason","mode_change_confirmed"));
        assertNull(CaptureReview.derive(j,(a,b)->true));
    }
    private static JSONObject sampleJourney()throws Exception{
        return new JSONObject().put("mode","unknown").put("journey_id","synthetic")
                .put("capture_intent","automatic").put("source",new JSONObject().put("type","android_activity_capture"))
                .put("activity_recognition_history",new JSONArray().put(new JSONObject().put("entering",true)
                        .put("activity","in a vehicle").put("at_utc",Instant.ofEpochMilli(1060000).toString())))
                .put("raw_capture_samples",new JSONArray());
    }
    private static JSONArray fix(double m,int sec,double speed)throws Exception{
        return new JSONArray().put(.1).put(51.4+m/111195).put(4).put(1000000L+sec*1000L).put(speed);
    }
    @Test public void queuedDepartureBackdatesToParkedPointAndProtectsOriginal()throws Exception{
        JSONObject j=sampleJourney().put("mode","walking");
        JSONArray raw=j.getJSONArray("raw_capture_samples");
        for(int i=0;i<5;i++)raw.put(fix(15*i,i*10,1.5));
        raw.put(fix(60,45,0)).put(fix(60,55,0));
        for(int i=1;i<=42;i++)raw.put(fix(60+i*5,55+i*10,.5));
        for(int i=1;i<=6;i++)raw.put(fix(270+i*100,475+i*10,10));
        String original=j.toString();
        JSONArray children=CaptureReview.derive(j,(a,b)->true);
        assertEquals(2,children.length());
        assertEquals("walking",children.getJSONObject(0).getString("mode"));
        assertEquals("driving",children.getJSONObject(1).getString("mode"));
        assertEquals(Instant.ofEpochMilli(1055000).toString(),children.getJSONObject(1).getString("started_at"));
        assertEquals(children.getJSONObject(0).getString("ended_at"),children.getJSONObject(1).getString("started_at"));
        assertEquals(original,j.toString());
        assertFalse(CaptureReview.eligible(children.getJSONObject(0)));
    }
    @Test public void autoDriveNeedsIndependentSupportAndCannotOverrideChoices()throws Exception{
        JSONObject j=sampleJourney();
        for(int i=0;i<15;i++)j.getJSONArray("raw_capture_samples").put(fix(i*120,i*10,12));
        assertNull(CaptureReview.derive(j,(a,b)->false));
        assertEquals("driving",CaptureReview.derive(j,(a,b)->true).getJSONObject(0).getString("mode"));
        for(String mode:new String[]{"train","bus","cycling","running"})assertFalse(CaptureReview.eligible(j.put("mode",mode)));
        j.put("mode","unknown").put("station_evidence",new JSONObject());
        assertNull(CaptureReview.derive(j,(a,b)->true));
        j.remove("station_evidence");
        assertFalse(CaptureReview.eligible(j.put("transport_confirmation","confirmed")));
    }
    private static JSONObject motorway(int leadSeconds)throws Exception{
        var j=sampleJourney().put("transport_confirmation","required")
                .put("recording_quality",new JSONObject().put("resolved",true))
                .put("ended_at",Instant.ofEpochMilli(1240000).toString())
                .put("capture_decisions",new JSONObject().put("mode_at_save","unknown").put("ended_reason","arrival_gps_dwell"));
        j.getJSONArray("activity_recognition_history").getJSONObject(0)
                .put("at_utc",Instant.ofEpochMilli(1000000L-leadSeconds*1000L).toString());
        for(int i=0;i<=24;i++)j.getJSONArray("raw_capture_samples").put(fix(i*120,i*10,12));
        return j;
    }

    @Test public void inferBeforeSaveWithoutChangingGpsOrIncludingArrivalDwell()throws Exception{
        for(int lead:new int[]{-2,194}) {
            var j=motorway(lead);
            var raw=j.getJSONArray("raw_capture_samples");
            raw.put(fix(2880,260,0)).put(fix(2880,310,0));
            String before=raw.toString();
            int[] checks={0};
            assertTrue(CaptureReview.classifyAtSave(j,(a,b)->++checks[0]<=22));
            assertEquals(24,checks[0]);
            assertEquals("driving",j.getString("mode"));
            assertEquals("inferred",j.getString("transport_confirmation"));
            assertEquals("driving",j.getJSONObject("capture_decisions").getString("mode_at_save"));
            assertEquals(before,j.getJSONArray("raw_capture_samples").toString());
            var retry=motorway(lead).put("raw_capture_samples",raw);
            var corrected=CaptureReview.derive(retry,(a,b)->true).getJSONObject(0);
            assertEquals(25,corrected.getJSONArray("capture_route_samples").length());
            assertEquals(27,corrected.getJSONArray("raw_capture_samples").length());
        }
    }

    @Test public void staleOrContradictedVehicleEventsStayUnclassified()throws Exception{
        assertFalse(CaptureReview.classifyAtSave(motorway(301),(a,b)->true));
        for(String activity:new String[]{"walking","still","cycling","train","bus","running","in a vehicle"}) {
            var j=motorway(194);
            j.getJSONArray("activity_recognition_history").put(new JSONObject().put("activity",activity)
                    .put("entering",!"in a vehicle".equals(activity)).put("at_utc",Instant.ofEpochMilli(920000).toString()));
            assertFalse(activity,CaptureReview.classifyAtSave(j,(a,b)->true));
        }
        var slow=motorway(194);
        slow.getJSONArray("raw_capture_samples").getJSONArray(0).put(4,0);
        assertFalse(CaptureReview.classifyAtSave(slow,(a,b)->true));
        assertFalse(CaptureReview.classifyAtSave(motorway(194),(a,b)->false));
        int[] n={0};
        assertFalse(CaptureReview.classifyAtSave(motorway(194),(a,b)->++n[0]<=19));
    }

    @Test public void saveReviewProtectsManualChoicesAndCompetingEvidence()throws Exception{
        for(String key:new String[]{"station_evidence","transport_changes","journey_corrections","ferry_recovery"}) {
            var j=motorway(194).put(key,new JSONObject());
            assertFalse(CaptureReview.classifyAtSave(j,(a,b)->true));
        }
        assertFalse(CaptureReview.classifyAtSave(motorway(194).put("transport_confirmation","confirmed"),(a,b)->true));
        assertFalse(CaptureReview.classifyAtSave(motorway(194).put("capture_intent","manual"),(a,b)->true));
        assertFalse(CaptureReview.classifyAtSave(motorway(-2).put("context_evidence",
                new JSONObject().put("reason","rail_departure")),(a,b)->true));
    }

    @Test public void spikesAndRealBreaksStayDistinct()throws Exception{
        JSONArray points=new JSONArray();
        for(int i=0;i<8;i++)points.put(fix(i==3?174:i*2,i*2,1));
        var clean=WalkingCaptureEvidence.prepare(CaptureReview.samples(points)).route;
        assertTrue(clean.resolved);assertTrue(clean.distance<20);
        JSONObject bad=CaptureQualityValidator.inspect(points,true).getJSONArray("issues").getJSONObject(0);
        assertTrue(bad.getDouble("displacement_m")>150);assertEquals(2000,bad.getInt("duration_ms"));
        JSONArray trace=new JSONArray(),coords=new JSONArray();
        for(int i=0;i<8;i++){
            JSONArray f=fix(i*10+(i<4?0:450),i*10+(i<4?0:300),1);
            trace.put(f);coords.put(new JSONArray().put(f.get(0)).put(f.get(1)));
        }
        JSONObject j=sampleJourney().put("mode","walking").put("raw_capture_samples",trace)
                .put("route_geometry",new JSONObject().put("coordinates",coords));
        var prepared=WalkingJourneyPreparation.prepare(null,j);
        assertEquals(List.of(4),prepared.breaks);
        assertEquals(List.of(new WalkingSections.Range(0,3),new WalkingSections.Range(4,7)),WalkingSections.windows(8,prepared.breaks));
    }
    private static JSONObject reply(JSONArray part)throws Exception{
        return new JSONObject().put("input_points",part.length()).put("matched_tracepoints",part.length())
                .put("matched_distance_is_deduplicated",true).put("matched_distance_m",(part.length()-1)*5);
    }
    @Test public void workLimitPausesAndResumesWithoutRepeatingEarlierSections()throws Exception{
        for(int n:new int[]{53,327}){
            JSONArray points=new JSONArray();
            for(int i=0;i<n;i++)points.put(new JSONObject().put("lng",.1).put("lat",51+i*.000045));
            int[] requests={0};
            JSONObject attempt=new JSONObject();
            WalkingSections.Request send=part->{
                assertTrue(part.length()<=71);
                if(++requests[0]==1)throw new MatchFailure(503,"Walking search work limit reached",60);
                return reply(part);
            };
            try{WalkingSections.match(points,List.of(),attempt,send,()->{});fail();}
            catch(MatchFailure error){assertEquals(60,error.retryAfterSeconds);}
            assertEquals(1,requests[0]);
            JSONObject out=WalkingSections.match(points,List.of(),new JSONObject(attempt.toString()),send,()->{});
            assertEquals(WalkingSections.windows(n,List.of()).size(),requests[0]);
            assertTrue(WalkingMatchOutcome.verifiedPartial(out,n));
            assertEquals(1,out.getJSONArray("failed_sections").length());
            JSONObject full=WalkingSections.match(points,List.of(),new JSONObject(),CaptureReliabilityTest::reply,()->{});
            assertEquals((n-1)*5,full.getInt("matched_distance_m"));
            assertEquals(n,full.getInt("matched_tracepoints"));
        }
    }
    @Test public void repairNeedsConnectedUnambiguousDirectedRoad()throws Exception{
        JSONArray start=fix(0,0,10),end=fix(100,10,10);
        Point a=RoadContinuity.point(start),b=RoadContinuity.point(end),mid=RoadContinuity.point(fix(50,5,10));
        Edge first=new Edge(1,1,2,"Road",a,mid,1,true);
        Edge second=new Edge(2,2,3,"Road",mid,b,1,true);
        assertNotNull(RoadContinuity.chain(Set.of(first,second),"Road",start,end));
        assertNull(RoadContinuity.chain(Set.of(first,second),"Road",end,start));
        assertNull(RoadContinuity.chain(Set.of(first,new Edge(2,4,3,"Road",mid,b,1,true)),"Road",start,end));
        assertNull(RoadContinuity.chain(Set.of(first,second,new Edge(3,2,4,"Road",mid,b,1,true)),"Road",start,end));
        assertFalse(RoadContinuity.supported(new JSONArray().put(start).put(fix(100,300,10)),new JSONArray().put(start).put(end),false));
    }
}
