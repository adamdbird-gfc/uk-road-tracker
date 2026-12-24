package com.roadprints.capture;

import static org.junit.Assert.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class TimelineRailExplorerTest {
    @Test public void realCatalogueDrawsOnlyTheSupportedBranch() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        String asset = "railway/network-first-r1.bin.gzip";
        var network = NetworkFirstRailway.open(app.getAssets().open(asset), () -> false);
        var fixes = NetworkFirstRailwayTest.publicGeometryFixture(app.getAssets().open(asset));
        long start = 1_790_000_000_000L, end = start+3600000L;
        try (var graph = RegionalRailwayCatalogue.open(app,app.getFilesDir(),()->false)) {
            var route = network.infer(fixes,start,end,graph,()->false);
            assertEquals("Sidcup",route.branch());
            var map = new RailGeometry.Layer(5000);
            assertTrue(map.add(route.geometry()));
            assertEquals(1,map.lines.size());
            assertTrue(map.lines.get(0).length()>900);
            assertTrue(map.add(route.geometry()));
            assertEquals(1,map.lines.size());
            var sparse = fixes.stream().filter(f -> f.time()<=start+720000 || f.time()>=end-360000).toList();
            assertEquals("",network.infer(sparse,start,end,graph,()->false).geometry());
        }
    }

    private RailwayMatcher.Edge edge(double a, double b) {
        var p = RailwayProjection.fix(a,51.44,8,0);
        var q = RailwayProjection.fix(b,51.44,8,0);
        return new RailwayMatcher.Edge(1,1,2,p.x(),p.y(),q.x(),q.y(),100,"",true);
    }

    @Test public void trackDirectionGapsRepeatsAndLimits() throws Exception {
        var geometry = new RailGeometry(3);
        geometry.append(edge(.36,.37),false);
        geometry.append(edge(.36,.37),true);
        geometry.append(edge(.31,.32),true);
        var layer = new RailGeometry.Layer(10);
        assertTrue(layer.add(geometry.encode()));
        assertEquals(2,layer.lines.size());
        assertEquals(.37,layer.lines.get(0).getJSONArray(0).getDouble(0),.000001);
        assertEquals(.36,layer.lines.get(0).getJSONArray(1).getDouble(0),.000001);
        assertFalse(layer.add("broken"));
        assertFalse(layer.add(new RailGeometry(1).encode()));
        var capped = new RailGeometry.Layer(1);
        capped.add(geometry.encode());
        assertTrue(capped.limited);
        assertEquals(1,capped.lines.size());
    }

    @Test public void onlyExplicitUseAtUnambiguousEndpointsCounts() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        var catalog = new RailStationCatalog();
        catalog.stations.add(new RailStationCatalog.Station("AAA","Start",51.44,.36));
        catalog.stations.add(new RailStationCatalog.Station("BBB","Call",51.44,.32));
        catalog.stations.add(new RailStationCatalog.Station("CCC","End",51.44,.28));
        var journey = new JSONObject().put("journey_id","fixture").put("mode","train")
                .put("started_at","2026-12-10T11:00:00Z").put("ended_at","2026-12-10T11:10:00Z")
                .put("route_geometry",new JSONObject().put("coordinates",
                        new JSONArray("[[0.36,51.44],[0.32,51.44],[0.28,51.44]]")));
        var candidates = RailVisits.candidates(journey,catalog);
        assertEquals(2,candidates.size());
        assertEquals("AAA",candidates.get(0).code());
        var arrival = candidates.get(1);
        assertEquals("CCC",arrival.code());
        assertFalse(arrival.boarding());
        var prefs = RailVisits.store(app);
        assertFalse(RailVisits.confirmed(prefs,arrival));
        prefs.edit().putString(arrival.key(),arrival.evidence()).apply();
        assertTrue(RailVisits.confirmed(prefs,arrival));
        journey.put("ended_at","2026-12-10T11:11:00Z");
        assertFalse(RailVisits.confirmed(prefs,RailVisits.candidates(journey,catalog).get(1)));
        RailVisits.forget(app,"fixture");
        assertFalse(RailVisits.confirmed(prefs,arrival));
        catalog.stations.add(new RailStationCatalog.Station("DDD","Nearby",51.44,.281));
        assertEquals(1,RailVisits.candidates(journey,catalog).size());
        journey.put("timeline_source_evidence",new JSONObject().put("original_activity_type","IN_TRAM"));
        assertTrue(RailVisits.candidates(journey,catalog).isEmpty());
        journey.put("mode","walking");
        assertTrue(RailVisits.candidates(journey,catalog).isEmpty());
    }
}
