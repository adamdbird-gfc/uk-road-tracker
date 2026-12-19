package com.roadprints.capture;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk=28)
public class IntermediateVisitTest {
    private static final long T = 1700000000000L;
    static JSONObject drive() throws Exception {
        JSONArray history = new JSONArray(), fixes = new JSONArray();
        String[] activity = {"in a vehicle","walking","still","walking","in a vehicle"};
        int[] times = {0,20,50,60,90};
        for(int i=0;i<times.length;i++)history.put(new JSONObject()
                .put("at_utc",Instant.ofEpochMilli(T+times[i]*1000).toString())
                .put("activity",activity[i]).put("entering",true));
        double[] offsets = {-150,-80,0,12,28,45,45,32,14,0,0,55,150};
        double[] speed = {9,7,0,1.2,1.4,1.3,0,1.2,1.4,0,0,6,9};
        for(int i=0;i<offsets.length;i++)fixes.put(new JSONArray().put(0.0)
                .put(51+offsets[i]/111195).put(4).put(T+i*9000).put(speed[i]));
        return new JSONObject().put("source",new JSONObject().put("type","android_activity_capture"))
                .put("raw_capture_samples",fixes).put("capture_route_samples",fixes)
                .put("activity_recognition_history",history);
    }

    private static JSONArray sites() throws Exception {
        return new JSONArray().put(new JSONObject().put("id","site").put("lat",51).put("lng",0));
    }

    @Test public void oneVisitWithoutDwellAndNoDrivingBridge() throws Exception {
        JSONObject j=drive();
        String original=j.toString();
        assertTrue(ServiceStationEvidence.stops(j.getJSONArray("raw_capture_samples"),sites()).isEmpty());
        assertEquals(1,ServiceStationEvidence.visits(j,sites()).size());
        VenueCollection.Definition area=new VenueCollection.Definition("example","Example","area","areas",125,true,"",c->sites());
        JSONArray visits=VenueEvidence.nativeVisits(area,j,sites());
        assertEquals(1,visits.length());
        assertTrue(visits.getJSONObject(0).getBoolean("automatic"));
        assertEquals("vehicle_walk_return",visits.getJSONObject(0).getJSONObject("evidence").getString("source"));
        JSONArray points=new JSONArray(),samples=j.getJSONArray("capture_route_samples");
        for(int i=0;i<samples.length();i++)points.put(new JSONObject().put("lng",0)
                .put("lat",samples.getJSONArray(i).getDouble(1)).put("index",i));
        TimelineRoadPreparation.Prepared result=DrivingJourneyPreparation.prepare(j,points);
        assertEquals(2,result.sections.size());
        for(int k=0;k<2;k++){
            JSONArray section=result.sections.get(k);
            for(int i=0;i<section.length();i++){
                int index=section.getJSONObject(i).getInt("index");
                assertTrue(k==0 ? index<=2 : index>=10);
            }
        }
        assertEquals(original,j.toString());
    }

    @Test public void premisesRequireReviewAndIndependentStopsKeepTheirKey() throws Exception {
        VenueCollection.Definition premises=new VenueCollection.Definition("premises","Example","venue","venues",125,false,"",c->sites());
        JSONObject journey=drive();
        JSONArray outcomes=VenueEvidence.nativeVisits(premises,journey,sites());
        assertEquals(1,outcomes.length());
        assertFalse(outcomes.getJSONObject(0).getBoolean("automatic"));
        JSONArray fixes=journey.getJSONArray("raw_capture_samples");
        for(int i=0;i<fixes.length();i++)fixes.getJSONArray(i).put(3,T+i*27000L);
        JSONArray history=journey.getJSONArray("activity_recognition_history");
        int[] times={0,60,150,180,270};
        for(int i=0;i<times.length;i++)history.getJSONObject(i).put("at_utc",Instant.ofEpochMilli(T+times[i]*1000L).toString());
        assertEquals(1,IntermediateVisit.excursions(journey).size());
        assertEquals(1,VenueStopDetector.stops(fixes,sites()).size());
        assertEquals(1,VenueStopDetector.visits(journey,fixes,sites(),125).size());
        assertFalse(VenueStopDetector.visits(journey,fixes,sites(),125).get(0).intermediate);
    }

    @Test public void passingAndMotorwayQueueDoNotQualify() throws Exception {
        for(double speed:new double[]{20,0.2}){
            JSONObject j=drive();
            for(int i=3;i<=9;i++)j.getJSONArray("raw_capture_samples").getJSONArray(i).put(4,speed);
            assertTrue(ServiceStationEvidence.visits(j,sites()).isEmpty());
        }
        JSONObject j=drive();
        j.remove("activity_recognition_history");
        assertTrue(ServiceStationEvidence.visits(j,sites()).isEmpty());
    }

    @Test public void threeMinutesOfRollingTrafficIsNotParking() throws Exception {
        JSONObject journey=drive();
        JSONArray samples=new JSONArray();
        for(int i=0;i<13;i++)samples.put(new JSONArray().put(0).put(51+i*5.0/111195)
                .put(4).put(T+20000L*i).put(i==0||i==12 ? 7 : 0.25));
        journey.put("raw_capture_samples",samples);
        journey.remove("activity_recognition_history");
        assertEquals(1,ServiceStationEvidence.stops(samples,sites()).size());
        assertTrue(ServiceStationEvidence.visits(journey,sites()).isEmpty());
    }

    @Test public void requireUnambiguousPositionAndReturn() throws Exception {
        assertTrue(ServiceStationEvidence.visits(drive(),sites().put(sites().getJSONObject(0).put("id","other"))).isEmpty());
        JSONObject j=drive();
        j.getJSONArray("raw_capture_samples").getJSONArray(6).put(2,100);
        assertTrue(ServiceStationEvidence.visits(j,sites()).isEmpty());
        j=drive();
        j.getJSONArray("raw_capture_samples").getJSONArray(6).put(1,51.00001);
        assertTrue(ServiceStationEvidence.visits(j,sites()).isEmpty());
        JSONArray v=sites();
        v.getJSONObject(0).put("site_boundary",new JSONObject());
        assertTrue(ServiceStationEvidence.visits(drive(),v).isEmpty());
    }
}
