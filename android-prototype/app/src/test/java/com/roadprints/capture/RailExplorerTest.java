package com.roadprints.capture;

import java.time.Instant;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RailExplorerTest {
    private final RailwayMatcher.Fix origin=RailwayProjection.fix(-1,52,0,0);
    private final double x=origin.x(), y=origin.y();
    private final Instant start=Instant.parse("2026-01-01T10:00:00Z");

    private RailExplorer model(boolean connected) {
        var graph=new NationalRailSections(3,()->false);
        graph.add(1,2,x-100,y,x,y);
        graph.add(connected?2:6,3,x,y,x+100,y);
        graph.add(4,5,x-100,y+4,x,y+4);
        graph.index();
        var catalog=new RailStationCatalog();
        catalog.stations.add(new RailStationCatalog.Station("TST","Test",52,-1));
        catalog.stations.add(new RailStationCatalog.Station("NBR","Neighbour",52,-1));
        var result=new RailExplorer(catalog,graph);
        result.attach("Test",x,y,x,y,false);
        result.attach("Neighbour",x,y,x,y+4,true);
        return result;
    }

    private JSONObject receipt(int... points) throws Exception {
        var geometry=new RailGeometry(points.length-1);
        for(int i=1;i<points.length;i++) geometry.append(new RailwayMatcher.Edge(i,i,i+1,
                x+points[i-1],y,x+points[i],y,100,"",true),true);
        return new JSONObject().put("confidence","inferred").put("reason","network_route_inferred")
                .put("matcher",RailwayMatcher.VERSION).put("catalogue_sha256",RegionalRailwayCatalogue.SHA256)
                .put("network_catalogue_sha256",NetworkFirstRailway.SHA256)
                .put("network_path_sha256",NetworkFirstRailway.SHA256).put("inferred_m",200)
                .put("track_e6",geometry.encode());
    }

    @Test public void repeatedAndReverseTravelRetainHistoryWithOnePhysicalCredit() throws Exception {
        var data=model(true);
        data.track("a",start,receipt(-100,0,100));
        data.track("b",start.plusSeconds(900),receipt(100,0,-100));
        data.finish();
        assertEquals(200,data.metres,.001);
        assertEquals(300,data.total,.001);
        var e=data.directory.get("TST");
        assertEquals(RailExplorer.Status.PASSED,e.status());
        assertEquals(2,e.passes.size());
        assertEquals("b",e.passes.get(0).journey());
        assertEquals(RailExplorer.Status.NEW,data.directory.get("NBR").status());
        var window=new MapCorridorGeometry.Bounds(-1.002,51.998,-.998,52.002);
        assertEquals(1,data.graph.remaining(data.explored,window).lines.size());
    }

    @Test public void noPassForDisconnectedTracksEndpointsReversalsOrConflicts() throws Exception {
        var data=model(false);
        data.track("a",start,receipt(-100,0,100));
        assertEquals(RailExplorer.Status.NEW,data.directory.get("TST").status());
        data=model(true);
        data.track("a",start,receipt(-100,0));
        data.track("b",start,receipt(0,100));
        data.track("c",start,receipt(-100,0,-100));
        data.track("d",start,receipt(-100,0,100).put("inferred_endpoints","Test → Other"));
        data.attach("Neighbour",x,y,x,y,false);
        data.track("e",start,receipt(-100,0,100));
        assertEquals(RailExplorer.Status.NEW,data.directory.get("TST").status());
        assertEquals(RailExplorer.Status.NEW,data.directory.get("NBR").status());
    }

    @Test public void malformedAndPartialTracksGiveNoCredit() throws Exception {
        var data=model(true);
        data.track("a",start,receipt(-100,0,100).put("confidence","partial"));
        data.track("b",start,receipt(-100,0,100).put("track_e6","broken"));
        assertEquals(0,data.metres,0);
        assertEquals(RailExplorer.Status.NEW,data.directory.get("TST").status());
    }

    @Test public void suggestionRequiresConfirmationAndSupersedesSameTripPass() throws Exception {
        var data=model(true);
        var e=data.directory.get("TST");
        var candidate=new RailVisits.Candidate("from:a","sample","TST","Test",true);
        data.endpoint("a",start,candidate,false);
        assertEquals(RailExplorer.Status.NEW,e.status());
        data.track("b",start,receipt(-100,0,100));
        data.endpoint("b",start,candidate,true);
        assertEquals(RailExplorer.Status.VISITED,e.status());
        assertTrue(e.passes.isEmpty());
        assertEquals(1,e.visits.size());
    }

    @Test public void labelsWithLandmarksAndInternationalSuffixStillRequireLocalTrackEvidence() throws Exception {
        for(String label:new String[]{"Test - Local landmark","London Test International"}) {
            var catalog=new RailStationCatalog();
            catalog.stations.add(new RailStationCatalog.Station("TST",label,52,-1));
            var data=new RailExplorer(catalog,model(true).graph);
            data.attach("Test",x+500,y,x,y,false);
            data.track("a",start,receipt(-100,0,100));
            assertEquals(RailExplorer.Status.NEW,data.directory.get("TST").status());
            data.attach("Test",x,y,x,y,false);
            data.track("b",start,receipt(-100,0,100));
            assertEquals(RailExplorer.Status.PASSED,data.directory.get("TST").status());
        }
    }
}
