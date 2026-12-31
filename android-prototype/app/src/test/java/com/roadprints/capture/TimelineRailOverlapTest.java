package com.roadprints.capture;

import java.io.InputStreamReader;
import java.time.Instant;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class TimelineRailOverlapTest {
    private final Instant time=Instant.parse("2026-01-01T10:00:00Z");
    private RailStationCatalog catalog() throws Exception {
        try(var in=RuntimeEnvironment.getApplication().getAssets().open("rail-stations/stations.csv")) {
            return RailStationCatalog.read(new InputStreamReader(in,"UTF-8"));
        }
    }
    private List<RailVisits.Candidate> options(RailStationCatalog catalog,double lon,double lat,boolean boarding) throws Exception {
        var here=new JSONArray().put(lon).put(lat);
        var away=new JSONArray().put(-1.093).put(53.958);
        var points=new JSONArray().put(boarding?here:away).put(boarding?away:here);
        var journey=new JSONObject().put("journey_id","overlap").put("mode","train")
                .put("started_at",time.toString()).put("ended_at",time.plusSeconds(7000).toString())
                .put("route_geometry",new JSONObject().put("coordinates",points));
        var choices=RailVisits.options(journey,catalog);
        choices.removeIf(c->c.boarding()!=boarding);
        return choices;
    }

    @Test public void realStationPairsSurviveInBothDirections() throws Exception {
        var cat=catalog();
        Map<String,String> names=new HashMap<>();
        for(var s:cat.stations) assertNull(names.put(s.code,s.name));
        assertEquals(2609,names.size());
        assertEquals("Northfleet",names.get("NFL"));
        assertEquals("Swanscombe",names.get("SWM"));
        for(boolean outbound:new boolean[]{true,false}) {
            check(options(cat,-.123022,51.532395,outbound),"KGX","STP");
            check(options(cat,-.11047,51.503675,outbound),"WAT","WAE");
            check(options(cat,.322484,51.445,outbound),"NFL","EBD");
        }
    }

    private void check(List<RailVisits.Candidate> choices,String a,String b) {
        var codes=new HashSet<String>();
        for(var choice:choices) codes.add(choice.code());
        assertEquals(new HashSet<>(Arrays.asList(a,b)),codes);
    }

    @Test public void trackOrExplicitChoiceCanAwardOnlyOneStation() throws Exception {
        var cat=catalog();
        var prefs=RailVisits.store(RuntimeEnvironment.getApplication());
        var fix=RailwayProjection.fix(-.123022,51.532395,0,0);
        double x=fix.x(),y=fix.y();
        var graph=new NationalRailSections(3,()->false);
        graph.add(1,2,x,y,x,y+100);
        graph.add(2,3,x,y+100,x,y+200);
        graph.add(4,5,x-200,y,x-200,y+100);
        graph.index();
        for(boolean boarding:new boolean[]{true,false}) {
            var choices=options(cat,-.123022,51.532395,boarding);
            var kgx=choices.stream().filter(c->"KGX".equals(c.code())).findFirst().get();
            var stp=choices.stream().filter(c->"STP".equals(c.code())).findFirst().get();
            prefs.edit().remove(kgx.key()).apply();
            var review=new RailExplorer(cat,graph);
            RailCollection.resolve(new RailCollection(1),review,prefs,"overlap",time,choices);
            assertEquals(2,review.pendingDecisions.size());
            assertEquals(0,review.automatic);
            var geom=new RailGeometry(2);
            for(int i=0;i<2;i++) {
                int n=boarding?i:1-i;
                geom.append(new RailwayMatcher.Edge(n+1,n+1,n+2,x,y+n*100,x,y+(n+1)*100,100,"",true),boarding);
            }
            var projection=new JSONObject().put("track_e6",geom.encode());
            var data=new RailExplorer(cat,graph);
            data.attach("London King's Cross",x,y,x,y,true);
            data.attach("London St Pancras",x-200,y,x-200,y,true);
            data.sections("overlap",time,projection);
            RailCollection.resolve(new RailCollection(1),data,prefs,"overlap",time,choices);
            assertEquals(1,data.automatic);
            assertEquals(1,data.directory.get("KGX").visits.size());
            assertTrue(data.directory.get("STP").visits.isEmpty());
            assertTrue(data.pendingDecisions.isEmpty());
            assertTrue(RailChallenges.stations(data.directory).stream().anyMatch(a->a.key().equals("icon-KGX") && a.done()==1));
            String denied=RailVisits.decision(null,kgx,false);
            prefs.edit().putString(kgx.key(),denied).apply();
            var rejected=new RailExplorer(cat,graph);
            rejected.attach("London King's Cross",x,y,x,y,true);
            rejected.sections("overlap",time,projection);
            RailCollection.resolve(new RailCollection(1),rejected,prefs,"overlap",time,choices);
            assertEquals(0,rejected.automatic);
            assertEquals(1,rejected.pendingDecisions.size());
            prefs.edit().putString(kgx.key(),RailVisits.decision(denied,stp,false)).apply();
            assertTrue(RailVisits.denied(prefs,kgx));
            assertTrue(RailVisits.denied(prefs,stp));
            prefs.edit().remove(kgx.key()).apply();
        }
    }
}
