package com.roadprints.capture;

import java.time.Instant;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ParkingHandoffTest {
    private static String stamp(int s){return Instant.ofEpochSecond(1000+s).toString();}
    private static JSONArray fix(int s,int m,double speed)throws Exception{
        return new JSONArray().put(.1).put(51.4+m/111195d).put(4).put((1000L+s)*1000).put(speed);
    }
    private static JSONObject row(String mode,int start,int end,JSONArray route)throws Exception{
        var event=new JSONObject().put("at_utc",stamp(155)).put("activity","in a vehicle").put("entering",true);
        return new JSONObject().put("source",new JSONObject().put("type","android_activity_capture"))
            .put("capture_intent","automatic").put("mode",mode).put("started_at",stamp(start)).put("ended_at",stamp(end))
            .put("capture_route_samples",route).put("raw_capture_samples",new JSONArray(route.toString()))
            .put("recording_quality",new JSONObject().put("resolved",true))
            .put("activity_recognition_history",new JSONArray().put(event));
    }
    private static JSONObject[] trip()throws Exception{
        var a=new JSONArray();var w=new JSONArray();var d=new JSONArray();
        for(int i=8;i>=0;i--)a.put(fix(-560-i*5,i*25,i==0?0:5));
        for(int t=0;t<=100;t+=10)w.put(fix(t,(t-100)*3/2,1.5));
        for(int t=110;t<=160;t+=10)w.put(fix(t,0,0));
        for(int t=170;t<=330;t+=10)w.put(fix(t,t-160,1));
        for(int t=340;t<=580;t+=10)d.put(fix(t,200+(t-340)*12,12));
        w.put(d.getJSONArray(0));
        var arrival=new JSONObject().put("role","arrival").put("source","gps_dwell").put("dwell_seconds",300);
        var incoming=row("driving",-600,-560,a).put("stops",new JSONArray().put(arrival));
        var walk=row("walking",0,340,w).put("processing_result",new JSONObject())
            .put("capture_decisions",new JSONObject().put("ended_reason","context_mode_unknown"));
        for(int i=1;i<4;i++)walk.getJSONArray("raw_capture_samples").put(d.getJSONArray(i));
        var drive=row("driving",340,580,d).put("title","Return").put("transport_confirmation","confirmed")
            .put("transport_changes",new JSONArray().put("driving"));
        return new JSONObject[]{incoming,walk,drive};
    }
    private static JSONArray repair(JSONObject[] j)throws Exception{
        return ParkingHandoff.prepare(j[0],j[1],j[2],(a,b)->true);
    }
    @Test public void queuedExitMovesOnceAndPreservesManualDrive()throws Exception{
        var j=trip();
        var pair=repair(j);
        assertNotNull(pair);
        var walk=pair.getJSONObject(0);var drive=pair.getJSONObject(1);
        assertEquals(stamp(160),walk.getString("ended_at"));
        assertEquals(stamp(160),drive.getString("started_at"));
        assertEquals("Return",drive.getString("title"));
        assertEquals("confirmed",drive.getString("transport_confirmation"));
        assertTrue(drive.has("transport_changes"));
        assertFalse(walk.has("processing_result"));
        assertTrue(j[1].has("processing_result"));
        assertEquals(17,walk.getJSONArray("raw_capture_samples").length());
        assertEquals(43,drive.getJSONArray("raw_capture_samples").length());
        assertEquals("pending",drive.getJSONObject("processing").getString("road_matching"));
        assertEquals("pending",walk.getJSONObject("processing").getString("foot_matching"));
        assertFalse(CaptureReview.eligible(walk));
        assertNull(ParkingHandoff.prepare(j[0],walk,drive,(a,b)->true));
    }
    @Test public void automaticDriveAlsoSupported()throws Exception{
        var j=trip();j[2].remove("transport_changes");j[2].put("transport_confirmation","inferred");
        assertNotNull(repair(j));
    }
    @Test public void requiresParkingRetraceAndRoads()throws Exception{
        var j=trip();
        assertNull(ParkingHandoff.prepare(j[0],j[1],j[2],(a,b)->false));
        j[0].put("stops",new JSONArray());assertNull(repair(j));
        j=trip();
        for(int i=0;i<8;i++)j[0].getJSONArray("capture_route_samples").getJSONArray(i).put(0,.11);
        assertNull(repair(j));
    }
    @Test public void protectsManualWalkConflictingActivityAndDifferentRawTail()throws Exception{
        var j=trip();j[1].put("transport_confirmation","confirmed");assertNull(repair(j));
        j=trip();j[1].getJSONArray("activity_recognition_history").put(new JSONObject()
            .put("at_utc",stamp(170)).put("entering",true).put("activity","walking"));assertNull(repair(j));
        j=trip();j[2].getJSONArray("raw_capture_samples").put(1,fix(350,250,10));assertNull(repair(j));
        j=trip();j[2].put("station_evidence",new JSONObject());assertNull(repair(j));
    }
}
