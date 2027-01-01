package com.roadprints.capture;

import java.io.*;
import java.time.Instant;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static com.roadprints.capture.RailExplorer.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class TimelineRailChallengesTest {
    private static Map<String,Entry> directory() throws Exception {
        var map=new HashMap<String,Entry>();
        try(var in=RuntimeEnvironment.getApplication().getAssets().open("rail-stations/stations.csv")) {
            for(var station:RailStationCatalog.read(new InputStreamReader(in,"UTF-8")).stations)
                map.put(station.code,new Entry(station));
        }
        return map;
    }
    private static RailChallenges.Award award(Map<String,Entry> entries,String id) {
        for(var a:RailChallenges.stations(entries)) if(id.equals(a.key())) return a;
        throw new AssertionError(id);
    }
    @Test public void historyRequiresEndpointsTogetherAndRevokesAfterEdit() throws Exception {
        var entries=directory();
        assertEquals(17,RailChallenges.stations(entries).size());
        Event start=new Event("one",Instant.EPOCH,"Boarded");
        Event end=new Event("one",Instant.EPOCH.plusSeconds(50),"Alighted · automatic");
        var bristol=entries.get("BRI");
        bristol.passes.add(end);
        bristol.suggestions.add(end);
        entries.get("PAD").visits.add(start);
        assertFalse(award(entries,"icon-BRI").card().unlocked);
        assertFalse(award(entries,"journey-0").card().unlocked);
        bristol.visits.add(new Event("two",end.when(),"Alighted"));
        assertFalse(award(entries,"journey-0").card().unlocked);
        bristol.visits.add(end);
        assertTrue(award(entries,"icon-BRI").card().unlocked);
        assertEquals(end.when(),award(entries,"journey-0").proof().when());
        bristol.visits.clear();
        assertFalse(award(entries,"journey-0").card().unlocked);
    }
    @Test public void scottishDirectionAndCityGroupsAreIndependent() throws Exception {
        var entries=directory();
        for(var pair:new String[][]{{"KGX","EDB"},{"EDB","KGX"},{"EDB","WMS"},{"LIV","MFL"},{"MAN","LIV"}}) {
            var start=entries.get(pair[0]);
            var end=entries.get(pair[1]);
            start.visits.add(new Event("t",Instant.EPOCH,"Boarded"));
            end.visits.add(new Event("t",Instant.EPOCH.plusSeconds(1),"Alighted"));
            assertEquals(pair[0].equals("KGX"),award(entries,"journey-2").card().unlocked);
            assertEquals(pair[1].equals("WMS"),award(entries,"journey-3").card().unlocked);
            assertEquals(pair[0].equals("MAN"),award(entries,"journey-1").card().unlocked);
            start.visits.clear();
            end.visits.clear();
        }
    }
    @Test public void bridgeNeedsOneCrossingButScenicAcceptsYearsAndEquivalentTrack() {
        var index=new RailCorridors(new int[]{0,1,2,3,4},new int[]{0,1,2,1},new int[]{100,100,1});
        int[][] paths=new int[9][];
        Arrays.fill(paths,new int[]{0,1,2});
        var checks=new RailChallenges(index,paths);
        checks.begin("later",Instant.EPOCH.plusSeconds(40000000));
        checks.section(0,false);
        checks.section(1,true);
        checks.section(2,false);
        assertFalse(checks.routes().get(0).card().unlocked);
        for(int edge:new int[]{0,3,3}) { index.credit(edge); checks.credited(edge); }
        assertEquals(99,checks.routes().get(5).done());
        assertFalse(checks.routes().get(5).card().unlocked);
        checks.begin("earlier",Instant.EPOCH);
        index.credit(2);
        checks.credited(2);
        assertTrue(checks.routes().get(5).card().unlocked);
        assertEquals("later",checks.routes().get(5).proof().journey());
        checks.section(2,false);
        checks.section(1,true);
        checks.section(0,true);
        assertTrue(checks.routes().get(0).card().unlocked);
        assertTrue(checks.routes().get(4).card().unlocked);
    }
    @Test public void pinnedCatalogueSeparatesTheFourSpans() throws Exception {
        var assets=RuntimeEnvironment.getApplication().getAssets();
        var index=RailCorridors.read(assets.open("railway/corridors-v1.gzip"),RailCorridors.SOURCE);
        try(var in=assets.open("railway/collection-v1.txt")) {
            var checks=RailChallenges.read(in,index);
            checks.begin("test",Instant.EPOCH);
            for(int id=8469;id>=8466;id--) checks.section(id-1,id<8469);
            var awards=checks.routes();
            assertEquals(9,awards.size());
            assertTrue(awards.get(0).card().unlocked);
            for(int i=1;i<9;i++) assertFalse(awards.get(i).card().unlocked);
            assertEquals(1,awards.get(4).done());
        }
    }
    @Test public void sharedServiceSectionCreditsOnlyEligibleDatesAndOncePerNetwork() {
        int tenMiles=16093440;
        var index=new RailCorridors(new int[]{0,1,2,3},new int[]{0,0,1},new int[]{tenMiles,tenMiles});
        var day=Instant.EPOCH;
        var history=new RailServiceHistory(index,RailCorridors.SOURCE,"fixture",Set.of("A","B"),List.of(
                new RailServiceHistory.Period("A",day,day.plusSeconds(20),new int[]{0,1,2}),
                new RailServiceHistory.Period("B",day.plusSeconds(10),day.plusSeconds(20),new int[]{1})));
        history.credit(0,new Event("expired",day.plusSeconds(20),"Journey"));
        history.credit(0,new Event("early",day,"Journey"));
        assertFalse(history.award(history.shares()).card().unlocked);
        assertEquals(0,history.shares().get(1).explored());
        history.credit(0,new Event("shared",day.plusSeconds(10),"Journey"));
        var shares=history.shares();
        assertEquals(tenMiles,shares.get(0).explored());
        assertEquals(tenMiles*2,shares.get(0).eligible());
        assertEquals(tenMiles,shares.get(1).explored());
        assertTrue(history.award(shares).card().unlocked);
        assertEquals("shared",history.award(shares).proof().journey());
        assertEquals(0,index.covered);
    }

    @Test public void reviewActionsAreBrandedAndReversible() throws Exception {
        var controller=Robolectric.buildActivity(android.app.Activity.class).setup();
        var activity=controller.get();
        var prefs=RailVisits.store(activity);
        var candidate=new RailVisits.Candidate("from:review-test","proof","BRI","Bristol",true);
        prefs.edit().remove(candidate.key()).commit();
        activity.getSharedPreferences("rail-explorer",0).edit().putBoolean("enabled",false).commit();
        var dialog=new RailExplorerDialog(activity,true);
        try {
            var revision=RailExplorerDialog.class.getDeclaredField("revision");
            revision.setAccessible(true);
            revision.setLong(dialog,JourneyStore.dataRevision(activity));
            var actions=RailExplorerDialog.class.getDeclaredMethod("actions",android.widget.LinearLayout.class,RailVisits.Candidate.class,boolean.class,String.class);
            actions.setAccessible(true);
            var body=new android.widget.LinearLayout(activity);
            actions.invoke(dialog,body,candidate,false,null);
            var options=(android.widget.LinearLayout)body.getChildAt(0);
            var saved=(android.widget.LinearLayout)body.getChildAt(1);
            options.getChildAt(0).performClick();
            assertTrue(RailVisits.confirmed(prefs,candidate));
            saved.getChildAt(1).performClick();
            assertFalse(prefs.contains(candidate.key()));
            options.getChildAt(1).performClick();
            assertTrue(RailVisits.denied(prefs,candidate));
            prefs.edit().putString(candidate.key(),"other").commit();
            saved.getChildAt(1).performClick();
            assertEquals("other",prefs.getString(candidate.key(),null));
        } finally {
            prefs.edit().remove(candidate.key()).commit();
            activity.getSharedPreferences("rail-explorer",0).edit().remove("enabled").commit();
            dialog.dismiss();
            controller.pause().stop().destroy();
        }
    }
}
