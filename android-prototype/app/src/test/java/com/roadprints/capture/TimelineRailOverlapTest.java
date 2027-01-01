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
            otherIcons(data);
            assertTrue(unlocked(data,"architects"));
            String denied=RailVisits.decision(null,kgx,false);
            // Exercise the actual station sheet rather than writing the denial in the fixture.
            var owner=org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
            var sheet=new RailExplorerDialog(owner,false);
            set(sheet,"data",data);
            set(sheet,"revision",JourneyStore.dataRevision(owner));
            var detail=RailExplorerDialog.class.getDeclaredMethod("detail",RailExplorer.Entry.class);
            detail.setAccessible(true);
            detail.invoke(sheet,data.directory.get("KGX"));
            var dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            var root=dialog.getWindow().getDecorView();
            click(root,"Exclude");
            assertEquals(denied,prefs.getString(kgx.key(),null));
            click(root,"Undo");
            assertFalse(prefs.contains(kgx.key()));
            click(root,"Exclude");
            set(sheet,"closed",true);
            dialog.dismiss();
            var rejected=new RailExplorer(cat,graph);
            rejected.attach("London King's Cross",x,y,x,y,true);
            rejected.sections("overlap",time,projection);
            RailCollection.resolve(new RailCollection(1),rejected,prefs,"overlap",time,choices);
            assertEquals(0,rejected.automatic);
            assertEquals(1,rejected.pendingDecisions.size());
            assertFalse(unlocked(rejected,"KGX"));
            assertFalse(unlocked(rejected,"STP"));
            otherIcons(rejected);
            assertFalse(unlocked(rejected,"architects"));
            rejected.endpoint("independent",time.plusSeconds(1),kgx,true);
            assertTrue(unlocked(rejected,"KGX"));
            assertTrue(unlocked(rejected,"architects"));
            prefs.edit().putString(kgx.key(),RailVisits.decision(denied,stp,false)).apply();
            assertTrue(RailVisits.denied(prefs,kgx));
            assertTrue(RailVisits.denied(prefs,stp));
            prefs.edit().remove(kgx.key()).apply();
        }
    }

    private void otherIcons(RailExplorer data) {
        for(String code:RailChallenges.ICONS) if(!code.equals("KGX"))
            data.directory.get(code).visits.add(new RailExplorer.Event("other-"+code,time,"Boarded"));
    }

    private static boolean unlocked(RailExplorer data,String code) {
        var summary=RailStationProgress.summarise(data.directory.values(),"").withCoverage(data);
        String key=code.equals("architects")?code:"icon-"+code;
        return summary.challenges().stream().filter(a->key.equals(a.key())).findFirst().get().card().unlocked;
    }
    private static void set(Object target,String name,Object value) throws Exception {
        var field=target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target,value);
    }
    private static android.view.View find(android.view.View view,String label) {
        if(view instanceof android.widget.TextView t && label.contentEquals(t.getText())) return view;
        if(view instanceof android.view.ViewGroup g) for(int i=0;i<g.getChildCount();i++) {
            var found=find(g.getChildAt(i),label);
            if(found!=null) return found;
        }
        return null;
    }
    private static void click(android.view.View root,String label) {
        var action=find(root,label);
        assertNotNull(label,action);
        assertTrue(action.performClick());
    }

    @Test public void journeyCanReplaceAutomaticCreditAndRetainExclusions() throws Exception {
        var cat=catalog();
        var owner=org.robolectric.Robolectric.buildActivity(JourneyListActivity.class).get();
        var prefs=RailVisits.store(owner);
        set(owner,"placeStationCatalog",cat);
        var method=JourneyListActivity.class.getDeclaredMethod("stationActions",android.widget.LinearLayout.class,JSONObject.class);
        method.setAccessible(true);
        for(boolean boarding:new boolean[]{true,false}) {
            var here=new JSONArray().put(-.123022).put(51.532395);
            var away=new JSONArray().put(-1.093).put(53.958);
            var journey=new JSONObject().put("journey_id","overlap").put("mode","train")
                    .put("started_at",time.toString()).put("ended_at",time.plusSeconds(7000).toString())
                    .put("route_geometry",new JSONObject().put("coordinates",
                            new JSONArray().put(boarding?here:away).put(boarding?away:here)));
            var choices=options(cat,-.123022,51.532395,boarding);
            var kgx=choices.stream().filter(c->c.code().equals("KGX")).findFirst().get();
            var stp=choices.stream().filter(c->c.code().equals("STP")).findFirst().get();
            prefs.edit().remove(kgx.key()).apply();
            var fields=new android.widget.LinearLayout(owner);
            method.invoke(owner,fields,journey);
            String role=boarding?"boarding":"alighting";
            click(fields,"Exclude "+role+" at "+kgx.name()+" (KGX)");
            assertTrue(RailVisits.denied(prefs,kgx));
            click(fields,"Confirm "+role+" at "+stp.name()+" (STP)");
            var dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
            click(dialog.getWindow().getDecorView(),"Confirm");
            assertTrue(RailVisits.confirmed(prefs,stp));
            assertTrue(RailVisits.denied(prefs,kgx));
            var graph=new NationalRailSections(1,()->false);
            graph.add(1,2,10,10,20,20);
            graph.index();
            var corrected=new RailExplorer(cat,graph);
            RailCollection.resolve(new RailCollection(1),corrected,prefs,"overlap",time,choices);
            assertFalse(unlocked(corrected,"KGX"));
            assertTrue(unlocked(corrected,"STP"));
            assertTrue(corrected.pendingDecisions.isEmpty());
            click(fields,(boarding?"Boarded at ":"Alighted at ")+stp.name()+" (STP) · Exclude");
            assertTrue(RailVisits.denied(prefs,stp));
            assertTrue(RailVisits.denied(prefs,kgx));
            prefs.edit().remove(kgx.key()).apply();
        }
    }
}
