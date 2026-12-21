package com.roadprints.capture;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class ARoadProgressCalculatorTest {
    @Test public void classifiedUnionRespectsBothPartialEndpoints()throws Exception{
        ARoadProgressCalculator c=new ARoadProgressCalculator(RuntimeEnvironment.getApplication());
        assertTrue(c.hasClassified(226));
        for(double[] r:new double[][]{{.5,.75},{.25,.6},{.25,.6}})
            c.addClassified(226,247,2,r[0],r[1],java.util.Collections.singleton("walk"));
        ARoadProgressCalculator.Road road=c.finish().roads.get(0);
        assertEquals(0,road.uniqueKm(),0);
        assertEquals(1,road.coveredMapSections.size());
        JSONArray line=road.coveredMapSections.get(0);
        // Independently interpolate the packed physical survey subedges.
        // Source-only builds with no pack retain the catalogue geometry.
        double[][] expected={{.3683192-.0001969*.25,51.4406154+.0000506*.25},
                             {.3683192-.0001969*.75,51.4406154+.0000506*.75}};
        try(java.io.DataInputStream in=new java.io.DataInputStream(
                RuntimeEnvironment.getApplication().getAssets().open("lab511/physical/A226.bin"))){
            int count=in.readInt();
            for(int i=0;i<count;i++){
                int path=in.readInt(),edge=in.readInt();
                double from=in.readDouble(),x=in.readDouble(),y=in.readDouble(),
                        u=in.readDouble(),v=in.readDouble(),to=in.readDouble();
                if(path!=247 || edge!=2)continue;
                for(int j=0;j<2;j++){
                    double at=.25+.5*j;
                    if(at<from || at>to)continue;
                    double f=(at-from)/(to-from);
                    expected[j]=new double[]{(1-f)*x+f*u,(1-f)*y+f*v};
                }
            }
        }catch(java.io.FileNotFoundException absent){ /* catalogue-only fixture */ }
        for(int j=0;j<2;j++)for(int axis=0;axis<2;axis++)
            assertEquals(expected[j][axis],line.getJSONArray(j==0?0:line.length()-1).getDouble(axis),1e-9);
        assertEquals(1,road.journeyIds.size());
    }
    @Test public void retainedRetryIsBoundedAndRevisionScoped(){
        MapActivity.WalkingRetry retry=new MapActivity.WalkingRetry();
        assertFalse(retry.resume(1,0,0));
        assertTrue(retry.resume(1,1,1));
        assertFalse(retry.resume(1,1,2));
        assertTrue(retry.resume(1,1,60001));
        assertFalse(retry.resume(1,1,200000));
        assertTrue(retry.resume(2,1,200001));
        assertFalse(retry.resume(2,0,200002));
    }
    @Test public void sharedNodeUnionPreservesPartialContributors()throws Exception{
        JSONArray a=new JSONArray("[0,51]"),b=new JSONArray("[0.001,51]");
        LocalRoadCoverage.Section axis=new LocalRoadCoverage.Section("11:12","",1000,a,b,
                java.util.Collections.singletonMap("walk",new int[]{0,600}));
        LocalRoadCoverage.Section reverse=new LocalRoadCoverage.Section("osm:8:11:12","",1000,b,a,
                java.util.Collections.singletonMap("drive",new int[]{200,600}));
        LocalRoadCoverage.Section union=R511Map.combine(axis,reverse);
        assertEquals(800,union.uniqueMillimetres);
        assertArrayEquals(new int[]{400,800},union.history.get("drive"));
        assertEquals(600,axis.uniqueMillimetres);
        assertEquals(400,reverse.uniqueMillimetres);
        assertNull(R511Map.combine(axis,new LocalRoadCoverage.Section("osm:8:11:12","",1000,
                new JSONArray("[0.001,51.0001]"),a,reverse.history)));
        assertNull(R511Map.combine(axis,new LocalRoadCoverage.Section("osm:8:11:13","",1000,b,a,reverse.history)));
    }
    @Test public void tiedEndpointsRequireTraversalInOneFeature()throws Exception{
        ARoadProgressCalculator calculator=new ARoadProgressCalculator(RuntimeEnvironment.getApplication());
        String a="[0.2884902,51.4503616]",b="[0.2877386,51.4502172]",mid="[0.2881144,51.4502894]";
        int i=0;
        for(String line:new String[]{a+","+b,b+","+mid+","+a,a+","+mid,mid+","+b,a+",[0.2881144,51.4505],"+b}){
            JSONObject feature=new JSONObject().put("type","Feature")
                    .put("properties",new JSONObject().put("road_ref","A226").put("road_region","GB").put("distance_m",55))
                    .put("geometry",new JSONObject().put("type","LineString").put("coordinates",new JSONArray("["+line+"]")));
            JSONObject journey=new JSONObject().put("journey_id","cross"+i).put("mode","driving").put("processing_status","complete")
                    .put("processing_result",new JSONObject().put("a_road_geojson",new JSONObject()
                    .put("type","FeatureCollection").put("features",new JSONArray().put(feature))));
            JSONArray rows=calculator.contribution(journey);
            assertTrue(calculator.accepts(rows));
            JSONObject row=rows.getJSONObject(0);
            assertEquals(i<2,row.getJSONArray("spans").toString().contains("519"));
            if(i==0){
                calculator.addContribution("first",rows);
                calculator.addContribution("again",rows);
                ARoadProgressCalculator.Road merged=calculator.finish().roads.get(0);
                assertEquals(4,merged.covered.size());
                double delta=merged.uniqueKm()-2*merged.totalKm/merged.referenceSections;
                assertTrue(delta>0.054 && delta<0.055);
                ARoadProgressCalculator foot=new ARoadProgressCalculator(RuntimeEnvironment.getApplication());
                foot.addContribution("walk",new JSONArray().put(new JSONObject(row.toString())
                        .put("indices",new JSONArray("[519]")).put("spans",new JSONArray())));
                foot.addContribution("drive",rows);
                assertEquals(3,foot.finish().roads.get(0).covered.size());
                calculator=new ARoadProgressCalculator(RuntimeEnvironment.getApplication());
                row.put("reference",row.getString("reference").replace("/spans2",""));
                assertFalse(calculator.accepts(rows));
            }
            i++;
        }
    }

    @Test public void compactAnchorSetMatchesCanonicalSetUnionIterationAndRemoval() {
        java.util.Set<Integer> compact = new ARoadProgressCalculator.CompactAnchorSet();
        java.util.Set<Integer> original = new java.util.HashSet<>();
        java.util.Random rng = new java.util.Random(310);
        for (int i = 0; i < 30_000; i++) {
            int index = rng.nextInt(120_000);
            assertEquals(original.add(index), compact.add(index));
        }
        assertEquals(original.size(), compact.size());
        assertEquals(original, compact);
        assertEquals(compact, original);
        assertTrue(compact.contains(0) == original.contains(0));
        assertFalse(compact.contains(-1));
        assertFalse(compact.contains("not an anchor"));
        assertEquals(original.remove(103), compact.remove(103));

        java.util.Set<Integer> second = new java.util.HashSet<>();
        for (int i = 0; i < 5000; i++) second.add(rng.nextInt(120_000));
        compact.addAll(second);
        original.addAll(second);
        assertEquals(original, compact);
        java.util.Iterator<Integer> it = compact.iterator();
        int removed = it.next();
        it.remove();
        assertTrue(original.remove(removed));
        assertEquals(original, compact);
        assertEquals(original.size(), compact.size());
        compact.clear();
        assertTrue(compact.isEmpty());
        assertEquals(0, compact.size());
    }

    @Test public void compactAnchorSetDoesNotDuplicateRepeatedCoveredReferenceIntervals()
            throws Exception {
        ARoadProgressCalculator.Road road = new ARoadProgressCalculator.Road(
                "GB:A226", "A226", "GB");
        road.referenceAvailable = true;
        road.referenceSections = 100;
        road.totalKm = 10;
        road.covered.add(3);
        road.covered.add(3);
        road.covered.addAll(java.util.List.of(4, 5, 4, 6));
        assertEquals(4, road.covered.size());
        assertEquals(4.0, road.percent(), 0.00001);
        assertEquals(0.4, road.uniqueKm(), 0.00001);
    }

    @Test public void bundledCanonicalARoadProducesAggregateCoverageAndMapSections() throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        JSONObject reference;
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                app.getAssets().open("GB-A1.json"),StandardCharsets.UTF_8))){
            StringBuilder text=new StringBuilder();String line;while((line=reader.readLine())!=null)text.append(line);
            reference=new JSONObject(text.toString());
        }
        JSONArray path=reference.getJSONArray("paths").getJSONArray(0);
        JSONArray route=new JSONArray();
        for(int i=0;i<path.length();i++){
            JSONArray p=path.getJSONArray(i);
            route.put(new JSONArray().put(p.getDouble(0)).put(p.getDouble(1)));
        }
        JSONObject feature=new JSONObject().put("type","Feature")
                .put("properties",new JSONObject().put("road_ref","A1")
                        .put("road_region","GB").put("distance_m",1000))
                .put("geometry",new JSONObject().put("type","LineString").put("coordinates",route));
        JSONObject journey=new JSONObject().put("journey_id","a1-1").put("mode","driving")
                .put("processing_status","complete")
                .put("processing_result",new JSONObject().put("a_road_geojson",
                        new JSONObject().put("type","FeatureCollection")
                                .put("features",new JSONArray().put(feature))));
        ARoadProgressCalculator calculator=new ARoadProgressCalculator(app);
        calculator.addJourney(journey);
        ARoadProgressCalculator.Summary summary=calculator.finish();
        assertEquals(1,summary.roads.size());
        ARoadProgressCalculator.Road road=summary.roads.get(0);
        assertTrue(road.referenceAvailable);
        assertTrue(road.percent()>0);
        assertTrue(road.percent()<=100);
        assertFalse(road.coveredMapSections.isEmpty());
        assertFalse(road.incompleteMapSections.isEmpty());
        assertEquals(1000,road.matchedMetres,0.001);
    }

    @Test public void mixedModeAcceptedARoadEvidenceAddsToOneCanonicalRoad() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        JSONObject reference;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                app.getAssets().open("GB-A1.json"), StandardCharsets.UTF_8))) {
            StringBuilder buffer = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) buffer.append(line);
            reference = new JSONObject(buffer.toString());
        }
        JSONArray coordinates = reference.getJSONArray("paths").getJSONArray(0);
        JSONObject feature = new JSONObject().put("type", "Feature")
                .put("properties", new JSONObject().put("road_ref", "A1")
                        .put("road_region", "GB").put("distance_m", 1000))
                .put("geometry", new JSONObject().put("type", "LineString")
                        .put("coordinates", coordinates));
        ARoadProgressCalculator calculator = new ARoadProgressCalculator(app, false);
        java.util.Map<String, JSONArray> byMode = new java.util.LinkedHashMap<>();
        for (String mode : java.util.List.of("driving", "walking", "running", "cycling")) {
            JSONObject journey = new JSONObject().put("journey_id", mode + "-a1")
                    .put("mode", mode).put("processing_status", "complete")
                    .put("processing_result", new JSONObject().put("a_road_geojson",
                            new JSONObject().put("type", "FeatureCollection")
                                    .put("features", new JSONArray().put(feature))));
            JSONArray contribution = calculator.contribution(journey);
            assertEquals("Expected accepted " + mode + " A-road evidence", 1, contribution.length());
            assertTrue(calculator.accepts(contribution));
            byMode.put(mode, contribution);
            calculator.addContribution(mode + "-a1", contribution);
        }
        ARoadProgressCalculator.Summary result = calculator.finish();
        assertEquals(1, result.roads.size());
        ARoadProgressCalculator.Road road = result.roads.get(0);
        assertEquals(4, road.journeyIds.size());
        assertTrue(road.percent() > 0);
        ARoadProgressCalculator drivingOnly = new ARoadProgressCalculator(app, false);
        drivingOnly.addContribution("driving-a1", byMode.get("driving"));
        assertEquals(drivingOnly.finish().roads.get(0).percent(), road.percent(), 0.000001);
    }

    @Test public void acceptedFootCanonicalSectionUnionsIntoExistingARoadNotParallelCarriageway()
            throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        JSONObject reference;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                app.getAssets().open("GB-A1.json"), StandardCharsets.UTF_8))) {
            StringBuilder content = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) content.append(line);
            reference = new JSONObject(content.toString());
        }
        JSONArray path = reference.getJSONArray("paths").getJSONArray(0);
        LocalRoadNetwork.Edge correct = null;
        ARoadProgressCalculator calc = new ARoadProgressCalculator(app, false);
        for (int i = 1; i < path.length(); i++) {
            JSONArray a = path.getJSONArray(i - 1), b = path.getJSONArray(i);
            double ax = a.getDouble(0), ay = a.getDouble(1);
            double bx = b.getDouble(0), by = b.getDouble(1);
            int mm = RoadReference.groundMillimetres(ax, ay, bx, by);
            if (mm < 5_000 || mm > 1_000_000) continue;
            LocalRoadNetwork.Edge candidate = new LocalRoadNetwork.Edge(4_321, 10, 11, "A1",
                    RoadReference.point(ax, ay), RoadReference.point(bx, by),
                    0, false, mm, -1);
            if (calc.addAcceptedFootSections("walking-first", java.util.Map.of(candidate,
                    java.util.List.of(new LocalRoadNetwork.Interval(0, mm)))) > 0) {
                correct = candidate;
                break;
            }
        }
        assertNotNull("Expected exact road geometry to hit an A1 reference anchor", correct);
        var full = java.util.Map.of(correct, java.util.List.of(
                new LocalRoadNetwork.Interval(0, correct.mm)));
        JSONObject compact = calc.acceptedFootContribution(full);
        assertTrue(compact.getInt("sections") > 0);
        ARoadProgressCalculator cached = new ARoadProgressCalculator(app, false);
        assertTrue(cached.accepts(compact.getJSONArray("rows")));
        cached.addContribution("walking-first", compact.getJSONArray("rows"));
        cached.addContribution("walking-repeat", compact.getJSONArray("rows"));
        assertTrue(calc.addAcceptedFootSections("walking-repeat", full) > 0);
        ARoadProgressCalculator.Summary summary = calc.finish();
        ARoadProgressCalculator.Road road = summary.roads.stream()
                .filter(r -> r.ref.equals("A1")).findFirst().orElseThrow();
        assertEquals(2, road.journeyIds.size());
        ARoadProgressCalculator.Road cachedRoad = cached.finish().roads.get(0);
        assertEquals(road.covered, cachedRoad.covered);
        assertEquals(road.journeyIds, cachedRoad.journeyIds);
        assertTrue(road.percent() > 0);

        // Ten metres alongside the reference is a distinct physical road.
        LocalRoadNetwork.Edge parallel = new LocalRoadNetwork.Edge(4_322, 20, 21, "A1",
                new LocalRoadNetwork.Point(correct.a.x(), correct.a.y() + 11),
                new LocalRoadNetwork.Point(correct.b.x(), correct.b.y() + 11),
                0, false, correct.mm, -1);
        ARoadProgressCalculator parallelOnly = new ARoadProgressCalculator(app, false);
        assertEquals(0, parallelOnly.addAcceptedFootSections("wrong-carriageway",
                java.util.Map.of(parallel, java.util.List.of(
                        new LocalRoadNetwork.Interval(0, parallel.mm)))));
        assertTrue(parallelOnly.finish().roads.isEmpty());
    }

    @Test public void statisticsCoverageMatchesMapWithoutRetainingGeometryOrLookupData() throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        JSONObject reference;
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                app.getAssets().open("GB-A1.json"),StandardCharsets.UTF_8))){
            StringBuilder text=new StringBuilder();String line;while((line=reader.readLine())!=null)text.append(line);
            reference=new JSONObject(text.toString());
        }
        JSONArray path=reference.getJSONArray("paths").getJSONArray(0);
        JSONArray route=new JSONArray();
        for(int i=0;i<path.length();i++){
            JSONArray p=path.getJSONArray(i);
            route.put(new JSONArray().put(p.getDouble(0)).put(p.getDouble(1)));
        }
        JSONObject feature=new JSONObject().put("type","Feature")
                .put("properties",new JSONObject().put("road_ref","A1")
                        .put("road_region","GB").put("distance_m",1000))
                .put("geometry",new JSONObject().put("type","LineString").put("coordinates",route));
        JSONObject journey=new JSONObject().put("journey_id","a1-1").put("mode","driving")
                .put("processing_status","complete")
                .put("processing_result",new JSONObject().put("a_road_geojson",
                        new JSONObject().put("type","FeatureCollection")
                                .put("features",new JSONArray().put(feature))));

        ARoadProgressCalculator map=new ARoadProgressCalculator(app);
        ARoadProgressCalculator stats=new ARoadProgressCalculator(app,false);
        map.addJourney(journey);stats.addJourney(journey);
        JSONObject repeated=new JSONObject(journey.toString()).put("journey_id","a1-repeat");
        map.addJourney(repeated);stats.addJourney(repeated);
        ARoadProgressCalculator.Summary mapped=map.finish(), counted=stats.finish();
        ARoadProgressCalculator.Road detail=counted.roads.get(0), visible=mapped.roads.get(0);
        assertEquals(visible.percent(),detail.percent(),0.000001);
        assertEquals(mapped.totalKm(),counted.totalKm(),0.000001);
        assertEquals(2000,detail.matchedMetres,0.001);
        assertEquals(2,detail.journeyIds.size());
        assertTrue(detail.referenceSections>0);
        assertTrue(detail.anchors.isEmpty());assertTrue(detail.grid.size()==0);
        assertTrue(visible.anchors.isEmpty());assertTrue(visible.grid.size()==0);
        assertTrue(detail.coveredMapSections.isEmpty());assertTrue(detail.incompleteMapSections.isEmpty());
        assertFalse(visible.coveredMapSections.isEmpty());
        JSONArray contribution = new ARoadProgressCalculator(app, false).contribution(journey);
        ARoadProgressCalculator cached = new ARoadProgressCalculator(app, false);
        assertTrue(cached.accepts(contribution));
        assertEquals(0, cached.referenceReads());
        JSONObject row = contribution.getJSONObject(0);
        String signature = row.getString("reference");
        row.put("reference", "changed");
        assertFalse(cached.accepts(contribution));
        row.put("reference", signature);
        cached.addContribution("a1-1", contribution);
        cached.addContribution("a1-repeat", contribution);
        ARoadProgressCalculator.Road restored = cached.finish().roads.get(0);
        assertEquals(detail.percent(), restored.percent(), 0.000001);
        assertEquals(0, cached.referenceReads());
        assertTrue(cached.populateMapSections(restored));
        assertEquals(1, cached.referenceReads());
        assertEquals(visible.coveredMapSections.toString(), restored.coveredMapSections.toString());
        assertEquals(visible.incompleteMapSections.toString(), restored.incompleteMapSections.toString());
        assertEquals(0, cached.peakRetainedAnchors());
        assertSame(counted,stats.finish());assertSame(mapped,map.finish());
    }

    @Test public void forkedRoundaboutNeedsItsOwnArcInOneFeature() throws Exception {
        // Public A226 path 305. Both endpoints are also on other components.
        JSONArray arc=new JSONArray("[[0.3254219,51.443788],[0.3252955,51.4437318],[0.3252397,51.4436561],[0.3252262,51.443638],[0.3252301,51.4435747],[0.325256,51.4435254],[0.3252842,51.4434997],[0.3253124,51.4434739],[0.32538,51.4434496],[0.3254477,51.4434253],[0.3255306,51.4434254],[0.3256136,51.4434257]]");
        JSONArray reverse=new JSONArray(),first=new JSONArray(),second=new JSONArray();
        for(int i=0;i<arc.length();i++){
            reverse.put(arc.get(arc.length()-1-i));
            if(i<=6)first.put(arc.get(i));
            if(i>=6)second.put(arc.get(i));
        }
        ARoadProgressCalculator c=new ARoadProgressCalculator(RuntimeEnvironment.getApplication(),false);
        int i=0;
        String expected=null;
        for(JSONArray line:new JSONArray[]{arc,reverse,first,second,new JSONArray().put(arc.get(0)).put(arc.get(11))}){
            JSONObject feature=new JSONObject().put("type","Feature")
                    .put("properties",new JSONObject().put("road_ref","A226").put("road_region","GB").put("distance_m",63))
                    .put("geometry",new JSONObject().put("type","LineString").put("coordinates",line));
            JSONObject journey=new JSONObject().put("journey_id","arc"+i).put("mode","driving").put("processing_status","complete")
                    .put("processing_result",new JSONObject().put("a_road_geojson",new JSONObject()
                    .put("type","FeatureCollection").put("features",new JSONArray().put(feature))));
            JSONArray rows=c.contribution(journey);
            assertTrue(c.accepts(rows));
            JSONArray spans=rows.getJSONObject(0).getJSONArray("spans");
            if(i==0){assertEquals(1,spans.length());expected=spans.toString();}
            assertEquals(i<2?expected:"[]",spans.toString());
            i++;
        }
    }

    @Test public void cachedServiceCardTracksPersistedProofAndRemoval() throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        JSONArray sites=ServiceStationStore.stations(app);
        String station=null,other=null;
        for(int i=0;i<sites.length();i++){
            String id=sites.getJSONObject(i).getString("id");
            if(id.contains("baldock"))station=id;
            if(id.contains("peterborough"))other=id;
        }
        assertNotNull(station);assertNotNull(other);
        String collection=CollectionAccessStore.SERVICES;
        app.getSharedPreferences("roadprints_collections_v1",0).edit().putBoolean("service_stations_unlocked",true).commit();
        ServiceStationStore.completed(app);
        JSONObject proofs=new JSONObject().put("one",new JSONObject().put("venue_id",other).put("source","native_stop"));
        android.content.SharedPreferences p=app.getSharedPreferences(VenueVisitStore.PREFS,0);
        p.edit().putString(collection+":records",proofs.toString()).commit();
        AchievementStore.Definition target=null;
        for(AchievementStore.Definition d:AchievementStore.definitions())
            if("All Services on A1(M)".equals(d.title))target=d;
        assertNotNull(target);
        AchievementStore.Progress stale=AchievementsActivity.serviceRow(
                new AchievementStore.Progress(target,0,0,100,false,"",null),ServiceStationStore.achievementSnapshot(app));
        assertTrue(stale.display,stale.display.startsWith("1 / 14 "));
        JSONObject proof=new JSONObject().put("venue_id",station).put("source","native_stop");
        proofs.put("two",proof).put("duplicate",proof);
        p.edit().putString(collection+":records",proofs.toString()).commit();
        AchievementStore.Progress updated=AchievementsActivity.serviceRow(stale,ServiceStationStore.achievementSnapshot(app));
        assertTrue(updated.display,updated.display.startsWith("2 / 14 "));
        assertTrue(updated.contributions.stream().anyMatch(row->row.startsWith("✓ ") && row.contains("Baldock")));
        assertFalse(updated.unlocked);
        proof.put("dismissed",true);
        p.edit().putString(collection+":records",proofs.toString()).commit();
        assertEquals(stale.contributions,AchievementsActivity.serviceRow(updated,ServiceStationStore.achievementSnapshot(app)).contributions);
    }

    @Test public void roundedBendAcrossMatchedWaysRequiresExactChunkContinuity()throws Exception{
        JSONArray arc=new JSONArray("[[0.3254219,51.443788],[0.3252955,51.4437318],[0.3252397,51.4436561],[0.3252262,51.443638],[0.3252301,51.4435747],[0.325256,51.4435254],[0.3252842,51.4434997],[0.3253124,51.4434739],[0.32538,51.4434496],[0.3254477,51.4434253],[0.3255306,51.4434254],[0.3256136,51.4434257]]");
        ARoadProgressCalculator c=new ARoadProgressCalculator(RuntimeEnvironment.getApplication(),false);
        for(String variant:new String[]{"connected","break","new chunk","corrected","different road"}){
            JSONArray features=new JSONArray();
            for(int i=1;i<arc.length();i++){
                if(i==6 && variant.equals("break"))continue;
                JSONArray pair=new JSONArray();
                for(int j=i-1;j<=i;j++){
                    JSONArray point=arc.getJSONArray(j);
                    pair.put(new JSONArray().put(Math.round(point.getDouble(0)*1e6)/1e6)
                            .put(Math.round(point.getDouble(1)*1e6)/1e6));
                }
                features.put(new JSONObject().put("type","Feature")
                        .put("properties",new JSONObject().put("road_region","GB").put("distance_m",5)
                        .put("chunk_index",i>5 && variant.equals("new chunk")?1:0)
                        .put("road_ref",i==6 && variant.equals("different road")?"A227":"A226"))
                        .put("geometry",new JSONObject().put("type","LineString").put("coordinates",pair)));
            }
            JSONObject j=new JSONObject().put("journey_id","split").put("mode","driving").put("processing_status","complete")
                    .put("processing_result",new JSONObject().put("a_road_geojson",new JSONObject()
                    .put("type","FeatureCollection").put("features",features)));
            if(variant.equals("corrected"))j.put("journey_corrections",new JSONObject());
            JSONArray rows=c.contribution(j);
            assertTrue(c.accepts(rows));
            JSONObject row=rows.getJSONObject(0);
            assertEquals(variant,variant.equals("connected"),row.getJSONArray("spans").toString().equals("[733]"));
            if(variant.equals("connected"))assertEquals(55,row.getDouble("metres"),0);
        }
    }
}
