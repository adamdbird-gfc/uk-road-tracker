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

    @Test public void collectionHonoursFiltersAndRejectsChangedOrDeletedEvidence() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        assertFalse(MapLayerPreferences.visible(app,MapLayerPreferences.Layer.RAIL));
        String asset = "railway/network-first-r1.bin.gzip";
        var network = NetworkFirstRailway.open(app.getAssets().open(asset),()->false);
        var fixes = NetworkFirstRailwayTest.publicGeometryFixture(app.getAssets().open(asset));
        JSONArray samples = new JSONArray();
        for (var fix : fixes) {
            var point = new RailGeometry(1);
            point.append(new RailwayMatcher.Edge(1,1,2,fix.x(),fix.y(),fix.x()+1,fix.y(),1,"",true),true);
            var data = java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(point.encode()));
            samples.put(new JSONArray().put(data.getInt()/1e6).put(data.getInt()/1e6)
                    .put(8).put(fix.time()).put(0).put("gps"));
        }
        long start = 1_790_000_000_000L;
        var journey = new JSONObject().put("mode","train").put("distance_meters",40000)
                .put("started_at",java.time.Instant.ofEpochMilli(start).toString())
                .put("ended_at",java.time.Instant.ofEpochMilli(start+3600000).toString())
                .put("raw_capture_samples",samples);
        var dir = new java.io.File(app.getFilesDir(),"railway-comparisons");
        dir.mkdirs();
        try (var graph = RegionalRailwayCatalogue.open(app,app.getFilesDir(),()->false)) {
            for (String id : new String[]{"first","repeat"}) {
                var file = JourneyStore.archiveFile(app,id);
                java.nio.file.Files.write(file.toPath(),journey.put("journey_id",id).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var receipt = RailwayTrialWorker.assess(file,dir,id,
                        ()->new RailwayMatcher(graph,()->false),()->false,(points,a,b)->network);
                assertTrue(RailwayMileage.qualifies(receipt));
                assertNotNull(RailwayTrialWorker.currentRoute(app,id));
            }
            var result = RailCollection.load(app);
            assertEquals(2,result.mapped);
            assertEquals(1,result.map.lines.size());
            assertEquals(0,result.events);
            assertEquals(78456,result.travelled,300);
            assertEquals(0,RailCollection.load(app,new JourneyFilters(1,"all",JourneyDateFilter.all())).mapped);
            var first = JourneyStore.archiveFile(app,"first");
            java.nio.file.Files.write(first.toPath(),journey.put("mode","walking").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertNull(RailwayTrialWorker.currentRoute(app,"first"));
            java.nio.file.Files.delete(JourneyStore.archiveFile(app,"repeat").toPath());
            assertEquals(0,RailCollection.load(app).mapped);
        }
    }

    @Test public void nationalBranchRegression() throws Exception {
        var suite = new NationalRailwayTest();
        suite.connectedRouteCrossesTunnelAndWorksInBothDirections();
        suite.gapAcrossBranchKeepsMileageAmbiguous();
        suite.parallelRoadCannotSupplyRailWitnesses();
        suite.aMidJourneyCaptureBoundaryDoesNotInventAStationDeparture();
        suite.branchAtLastWitnessIsAmbiguousAcrossGridOrigins();
    }

    @Test public void previousInferenceOnlyRollsBackForSameJourneyAndCatalogue() throws Exception {
        String sha = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        var previous = new JSONObject().put("journey_id","old").put("distance_meters",6400)
                .put("previous_distance_meters",5900).put("network_inference_version","national-search-r2")
                .put("network_catalogue_sha256",sha);
        var journey = new JSONObject().put("journey_id","old").put("mode","train")
                .put("distance_meters",6400).put("railway_distance",previous);
        var row = new JSONObject().put("confidence","ambiguous").put("journey_id","other")
                .put("network_catalogue",NationalRailwayCatalogue.VERSION)
                .put("network_source_sha256",NationalRailwayCatalogue.SOURCE_SHA256)
                .put("network_catalogue_sha256",sha)
                .put("network_inference_version",NationalRailway.INFERENCE_VERSION);
        assertFalse(RailwayMileage.withdrawAmbiguous(journey,row));
        row.put("journey_id","old");
        assertFalse(RailwayMileage.withdrawAmbiguous(journey.put("distance_meters",6200),row));
        assertTrue(RailwayMileage.withdrawAmbiguous(journey.put("distance_meters",6400),row));
        assertEquals(5900,journey.getDouble("distance_meters"),0);
        assertFalse(RailwayMileage.withdrawAmbiguous(journey,row));
    }

    @Test public void upgradedArchiveShowsTimelineSectionsWithoutReceiptsOrStationCredit() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        var fixes=NetworkFirstRailwayTest.publicGeometryFixture(app.getAssets().open("railway/network-first-r1.bin.gzip"));
        JSONArray coords=new JSONArray();
        for (int i=0; i<fixes.size(); i+=5) {
            var fix=fixes.get(i);
            var point=new RailGeometry(1);
            point.append(new RailwayMatcher.Edge(1,1,2,fix.x(),fix.y(),fix.x()+1,fix.y(),1,"",true),true);
            var data=java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(point.encode()));
            coords.put(new JSONArray().put(data.getInt()/1e6).put(data.getInt()/1e6));
        }
        var journey=new JSONObject().put("journey_id","history").put("mode","train")
                .put("source",new JSONObject().put("type","timeline_import"))
                .put("started_at","2026-11-02T09:00:00Z").put("ended_at","2026-11-02T10:00:00Z")
                .put("route_geometry",new JSONObject().put("type","LineString").put("coordinates",coords));
        var file=JourneyStore.archiveFile(app,"history");
        var original=journey.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(file.toPath(),original);
        var filter=new JourneyFilters(4,"all",JourneyDateFilter.all());
        for (int i=0;i<2;i++) {
            var result=RailCollection.load(app,filter);
            assertEquals(1,result.trains);
            assertEquals(1,result.partial);
            assertFalse(result.map.lines.isEmpty());
            assertEquals(0,result.mapped);
            assertEquals(0,result.travelled,0);
            assertEquals(0,result.events);
        }
        assertEquals(0,RailCollection.load(app,new JourneyFilters(1,"all",JourneyDateFilter.all())).trains);
        assertArrayEquals(original,java.nio.file.Files.readAllBytes(file.toPath()));
        var projection=new TimelineRailSections(app);
        assertEquals("",projection.project(journey.put("timeline_source_evidence",
                new JSONObject().put("original_activity_type","IN_TRAM"))));
        journey.remove("timeline_source_evidence");
        journey.getJSONObject("route_geometry").put("coordinates",
                new JSONArray().put(coords.get(0)).put(coords.get(coords.length()-1)));
        java.nio.file.Files.write(file.toPath(),journey.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(RailCollection.load(app,filter).map.lines.isEmpty());
        journey.getJSONObject("source").put("type","android_activity_capture");
        java.nio.file.Files.write(file.toPath(),journey.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(1,RailCollection.load(app,filter).pending);
    }

    @Test public void nationalDisplayReadsTrackAcrossSqlitePageWithoutStations() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        var file=java.io.File.createTempFile("sections",".db",app.getCacheDir());
        try (var db=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file,
                (android.database.sqlite.SQLiteDatabase.CursorFactory)null)) {
            db.setVersion(1);
            db.execSQL("CREATE TABLE edge(id INTEGER PRIMARY KEY,a INTEGER,b INTEGER,ax REAL,ay REAL,bx REAL,by REAL)");
            db.beginTransaction();
            try {
                for (int i=0;i<4100;i++) {
                    double x=500000+(i-4088)*100;
                    db.execSQL("INSERT INTO edge VALUES(?,?,?,?,?,?,?)",new Object[]{
                            i+1,10000000000L+i,10000000001L+i,x,5700000,x+100,5700000});
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        try (var catalogue=new NationalRailwayCatalogue(file,"fixture")) {
            var graph=catalogue.readSections(()->false);
            var points=java.util.List.of(new RailwayMatcher.Fix(500050,5700000,0,0),
                    new RailwayMatcher.Fix(500550,5700000,0,0),new RailwayMatcher.Fix(501150,5700000,0,0));
            var map=new RailGeometry.Layer(20);
            assertTrue(map.add(graph.project(points)));
            assertEquals(1,map.lines.size());
            assertEquals(11,map.lines.get(0).length());
        }
    }

    @Test public void recordedFallbackRetainsInvalidFixBarrierAndRequiresEndpointFailure() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        var file=JourneyStore.archiveFile(app,"boundary");
        var samples=new JSONArray();
        for (int i=0;i<5;i++) samples.put(new JSONArray().put(-3.0+i*.01).put(51.0)
                .put(8).put(60000L*i).put(0).put("gps").put(0).put(i==2?61000:0));
        // A poor-precision reading does not replace a good fix or create a barrier.
        samples.put(new JSONArray().put(-3.0).put(51.0).put(90).put(30000L).put(0).put("gps"));
        var journey=new JSONObject().put("journey_id","boundary").put("mode","train")
                .put("started_at","1970-01-01T00:00:00Z").put("ended_at","1970-01-01T00:04:00Z")
                .put("raw_capture_samples",samples);
        var original=journey.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(file.toPath(),original);
        var fixes=RailwayTrialWorker.displayFixes(file);
        assertEquals(5,fixes.size());
        assertNull(fixes.get(2));
        assertNotNull(fixes.get(3));
        assertFalse(TimelineRailSections.missingEndpoint(null));
        assertFalse(TimelineRailSections.missingEndpoint(new JSONObject().put("reason","multiple_rail_routes")));
        assertTrue(TimelineRailSections.missingEndpoint(new JSONObject().put("reason","missing_station_attachment")));
        assertArrayEquals(original,java.nio.file.Files.readAllBytes(file.toPath()));
    }
}
