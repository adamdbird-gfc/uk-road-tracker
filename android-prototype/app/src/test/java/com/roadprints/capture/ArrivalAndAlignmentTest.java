package com.roadprints.capture;

import java.time.Instant;
import java.util.Set;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import com.roadprints.capture.LocalRoadNetwork.Edge;
import com.roadprints.capture.LocalRoadNetwork.Point;

public class ArrivalAndAlignmentTest {
    private static final Point origin=new Point(0,0), end=new Point(80,0);
    private static Edge edge(long way,long from,long to,double a,double b) {
        return new Edge(way,from,to,"Test",new Point(a,0),new Point(b,0),0,true);
    }

    @Test public void shortConnectedContinuationWorksInBothDirections() {
        for (double length : new double[]{.55,.98}) {
            var graph=Set.of(edge(1,1,2,0,80-length),edge(1,2,3,80-length,85));
            for (Point start : new Point[]{origin,end}) {
                var leg=CanonicalRoadAttribution.attributeAcceptedLeg(start,start==origin?end:origin.minus(end),80,graph);
                assertNull(leg.unresolvedReason());
                assertEquals(2,leg.alignments().size());
            }
        }
    }
    @Test public void differentWayAndForkStayAmbiguous() {
        var base=edge(1,1,2,0,79);
        var next=edge(1,2,3,79,85);
        for (var graph : java.util.List.of(Set.of(base,edge(2,2,3,79,85)),
                Set.of(base,next,edge(2,2,4,79,89)), Set.of(base,next,edge(3,8,9,0,80)))) {
            var leg=CanonicalRoadAttribution.attributeAcceptedLeg(origin,end,80,graph);
            assertEquals("competing_alignment",leg.unresolvedReason());
        }
    }
    @Test public void onlyAmbiguousLegacyRowsNeedReprojection() throws Exception {
        JSONObject reasons=new JSONObject().put("no_connected_alignment",1);
        JSONObject row=new JSONObject().put("spans",new JSONArray()).put("unresolvedLegs",reasons);
        assertFalse(LocalRoadCoverage.needsAlignmentReview(row));
        reasons.put("competing_alignment",1);
        assertTrue(LocalRoadCoverage.needsAlignmentReview(row));
        assertFalse(LocalRoadCoverage.needsAlignmentReview(row.put("alignmentRevision",2)));
    }

    private static JSONArray fix(int north,int sec,double speed)throws Exception {
        return new JSONArray().put(0).put(50+north/111195.0).put(6).put(1000000+sec*1000).put(speed).put("gps");
    }
    private static JSONObject drive()throws Exception {
        JSONArray fixes=new JSONArray().put(fix(0,0,10)).put(fix(100,10,10)).put(fix(60,20,4))
                .put(fix(46,25,.3)).put(fix(45,36,.1)).put(fix(56,46,1.1))
                .put(fix(67,56,1.1)).put(fix(77,66,1));
        JSONArray path=new JSONArray();
        for(int i=0;i<fixes.length();i++)path.put(fixes.getJSONArray(i));
        return new JSONObject().put("mode","driving").put("capture_route_samples",fixes)
                .put("route_geometry",new JSONObject().put("coordinates",path))
                .put("source",new JSONObject().put("type","android_activity_capture"))
                .put("activity_recognition_history",new JSONArray().put(new JSONObject().put("entering",true)
                .put("activity","walking").put("at_utc",Instant.ofEpochMilli(1040000).toString())));
    }
    private static JSONArray points(JSONObject j)throws Exception {
        JSONArray points=new JSONArray(), fixes=j.getJSONArray("capture_route_samples");
        for(int i=0;i<fixes.length();i++)points.put(new JSONObject().put("lng",0).put("lat",fixes.getJSONArray(i).getDouble(1)));
        return points;
    }
    @Test public void preparationRetainsReversalAndEndsAtParkedPause()throws Exception {
        JSONObject j=drive(); String before=j.toString();
        var input=points(j);
        var prepared=DrivingJourneyPreparation.prepare(j,input);
        assertEquals(4,prepared.details.getInt("parked_index"));
        JSONArray request=prepared.sections.get(0);
        assertEquals(input.getJSONObject(1),request.getJSONObject(1));
        assertEquals(input.getJSONObject(4),request.getJSONObject(request.length()-1));
        assertEquals(before,j.toString());
    }
    @Test public void trafficPauseResumedDrivingAndUserEditsAreProtected()throws Exception {
        JSONObject j=drive();
        j.remove("activity_recognition_history");
        assertEquals(-1,DrivingArrival.parkedIndex(j));
        j=drive();j.getJSONArray("capture_route_samples").put(fix(200,75,14));
        assertEquals(-1,DrivingArrival.parkedIndex(j));
        assertEquals(-1,DrivingArrival.parkedIndex(drive().put("journey_corrections",new JSONObject())));
    }
    private static JSONObject feature(int index,double distance,int... north)throws Exception{
        JSONArray path=new JSONArray();
        for(int n:north)path.put(new JSONArray().put(0).put(50+n/111195.0));
        return new JSONObject().put("geometry",new JSONObject().put("type","LineString").put("coordinates",path))
                .put("properties",new JSONObject().put("chunk_index",index).put("confidence",0).put("distance_m",distance));
    }
    private static JSONObject layer(JSONObject... features)throws Exception {
        JSONArray array=new JSONArray();
        for(JSONObject f:features)array.put(f);
        return new JSONObject().put("features",array);
    }
    @Test public void localDetourCanFailEvenWhenWholeDistancePasses()throws Exception {
        var input=points(drive());
        JSONObject r=new JSONObject().put("geojson",layer(feature(0,155,0,100,45),feature(1,110,45,-40,-100)))
                .put("matched_distance_m",265);
        assertTrue(DrivingJourneyPreparation.distanceIntegrity(r,input).getBoolean("accepted"));
        assertFalse(DrivingArrival.unsupported(feature(0,155,0,100,45),input));
        assertThrows(CaptureEvidenceFailure.class,()->DrivingArrival.validate(r,input));
    }
    @Test public void independentSupportedChunksSurviveWithoutAConnector() throws Exception {
        JSONObject r=new JSONObject().put("geojson",layer(feature(0,55,0,55),feature(1,155,55,-40,-100),feature(2,20,80,100)))
                .put("road_geojson",layer(feature(0,55,0,55),feature(1,155,55,-40,-100),feature(2,20,80,100)))
                .put("motorway_geojson",layer()).put("a_road_geojson",layer())
                .put("matched_distance_is_deduplicated",true).put("matched_distance_m",230).put("other_road_distance_m",230);
        DrivingArrival.validate(r,points(drive()));
        assertTrue(r.getBoolean("capture_partial_match"));
        assertEquals(75,r.getDouble("matched_distance_m"),.001);
        assertEquals(2,AcceptedRoadRoute.matchedLines(r).size());
        assertEquals(2,r.getJSONObject("road_geojson").getJSONArray("features").length());
    }
    @Test public void archiveCutUsesSharedVertexOnceAndProtectsEdits()throws Exception {
        JSONObject r=new JSONObject().put("geojson",layer(feature(0,165,0,100,45,55),feature(1,120,55,-40,-100)))
                .put("road_geojson",layer(feature(0,155,0,100,45),feature(0,10,45,55),feature(1,120,55,-40,-100)))
                .put("motorway_geojson",layer()).put("a_road_geojson",layer())
                .put("matched_distance_is_deduplicated",true).put("matched_distance_m",285).put("other_road_distance_m",285);
        JSONObject j=drive().put("processing_result",r).put("distance_source","validated_road_sections");
        assertNull(JourneyMapEditorActivity.editorSourceCoordinates(j));
        j.put("journey_corrections",new JSONObject());
        assertFalse(DrivingArrival.repair(j));j.remove("journey_corrections");
        String fixes=j.getJSONArray("capture_route_samples").toString();
        assertTrue(DrivingArrival.repair(j));
        assertEquals(155,j.getDouble("distance_meters"),.001);
        assertEquals(1,r.getJSONObject("road_geojson").getJSONArray("features").length());
        assertEquals(3,AcceptedRoadRoute.matchedLines(r).get(0).length());
        assertEquals(fixes,j.getJSONArray("capture_route_samples").toString());
        assertFalse(DrivingArrival.repair(j));
    }
}
