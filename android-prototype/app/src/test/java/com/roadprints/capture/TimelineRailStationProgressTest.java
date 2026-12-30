package com.roadprints.capture;

import static org.junit.Assert.*;
import java.time.Instant;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class TimelineRailStationProgressTest {
    private RailExplorer.Entry station(String code) {
        return new RailExplorer.Entry(new RailStationCatalog.Station(code,code,52,0));
    }

    @Test public void suggestionsAndPassesNeverUnlockVisitsAndReverseTravelCannotEarnMileage() {
        var a=station("AAA");
        var b=station("BBB");
        var event=new RailExplorer.Event("out",Instant.EPOCH,"Passed");
        a.passes.add(event);
        b.suggestions.add(event);
        var entries=Arrays.asList(a,b);
        var summary=RailStationProgress.summarise(entries,"");
        assertEquals(0,summary.visited());
        assertEquals(1,summary.passed());
        assertEquals(1,summary.remaining());
        assertEquals(1,summary.checks());
        for(var row:summary.awards()) assertFalse(row.unlocked);
        a.visits.add(event);
        a.visits.add(new RailExplorer.Event("return",Instant.EPOCH.plusSeconds(1),"Boarded"));
        a.terminus=true;
        summary=RailStationProgress.summarise(entries,"");
        assertEquals(1,summary.visited());
        assertEquals(0,summary.passed());
        assertTrue(summary.awards().get(0).unlocked);
        assertTrue(summary.awards().get(4).unlocked);
        assertFalse(RailStationProgress.heldMileage().unlocked);
        for(var row:summary.awards()) assertNotEquals("rail-miles",row.definition.id);
        a.visits.clear();
        assertFalse(RailStationProgress.summarise(entries,"").awards().get(0).unlocked);
    }

    @Test public void collectionInstallationSurvivesLayerVisibilityAndRemovalHidesBothSections() {
        var app=RuntimeEnvironment.getApplication();
        var prefs=app.getSharedPreferences("rail-explorer",0);
        prefs.edit().putBoolean("enabled",true).commit();
        MapLayerPreferences.set(app,MapLayerPreferences.Layer.RAIL,false);
        assertTrue(RailStationProgress.installed(app));
        prefs.edit().putBoolean("enabled",false).commit();
        MapLayerPreferences.set(app,MapLayerPreferences.Layer.RAIL,true);
        assertFalse(RailStationProgress.installed(app));
    }

    @Test public void thresholdsUseDistinctConfirmedStations() {
        var entries=new ArrayList<RailExplorer.Entry>();
        for(var code:RailExplorer.CAPITAL) entries.add(station(code));
        while(entries.size()<100) entries.add(station("local"+entries.size()));
        int count=0;
        for(var e:entries) {
            e.visits.add(new RailExplorer.Event("trip",Instant.EPOCH,"Alighted"));
            count++;
            var rows=RailStationProgress.summarise(entries,"").awards();
            assertEquals(count>=25,rows.get(1).unlocked);
            assertEquals(count>=100,rows.get(2).unlocked);
            assertEquals(count>=RailExplorer.CAPITAL.size(),rows.get(3).unlocked);
        }
    }

    private android.widget.TextView find(android.view.View view,String title) {
        if(view instanceof android.widget.TextView label && title.contentEquals(label.getText())) return label;
        if(view instanceof android.view.ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            var found=find(group.getChildAt(i),title);
            if(found!=null) return found;
        }
        return null;
    }

    @Test public void installedCollectionUsesNativeActionsAndProgressLink() {
        var app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("rail-explorer",0).edit().putBoolean("enabled",true).commit();
        app.getSharedPreferences("roadprints_ncn_national_v2",0).edit().putBoolean("enabled",true).commit();
        CollectionAccessStore.installForTesting(app,CollectionAccessStore.SPOONS);
        var controller=org.robolectric.Robolectric.buildActivity(CollectionsActivity.class).create();
        try {
            var screen=controller.get();
            var root=screen.getWindow().getDecorView();
            assertNull(find(root,"Explore stations"));
            assertNull(find(root,"View stations"));
            assertNotNull(find(root.findViewWithTag("ncn_collection_card"),"View progress"));
            android.view.View card=root.findViewWithTag("rail_collection_card");
            assertNotNull(find(card,"Installed · beta access"));
            assertNotNull(find(card,"Show on map"));
            assertNotNull(find(card,"Remove collection"));
            find(card,"View progress").performClick();
            var intent=org.robolectric.Shadows.shadowOf(screen).getNextStartedActivity();
            assertEquals(ProgressActivity.class.getName(),intent.getComponent().getClassName());
            assertEquals("rail",intent.getStringExtra("progress_section"));
        } finally { controller.destroy(); }
    }

    @Test public void nativeProgressAndAchievementJumpTargetsUseStationEvidence() throws Exception {
        var app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("rail-explorer",0).edit().putBoolean("enabled",true).commit();
        var progress=org.robolectric.Robolectric.buildActivity(ProgressActivity.class).create();
        try {
            var root=progress.get().getWindow().getDecorView();
            assertNotNull(root.findViewWithTag("progress-jump:rail"));
            assertNotNull(find(root.findViewWithTag("progress:rail"),"View stations"));
            assertNull(find(root,"All Aboard"));
        } finally { progress.destroy(); }

        var controller=org.robolectric.Robolectric.buildActivity(AchievementsActivity.class).create();
        try {
            var screen=controller.get();
            var root=screen.getWindow().getDecorView();
            var summary=AchievementsActivity.class.getDeclaredField("railSummary");
            summary.setAccessible(true);
            summary.set(screen,new RailStationProgress.Summary(2609,25,20,0,0,0,"","",""));
            var render=AchievementsActivity.class.getDeclaredMethod("render",AchievementStore.Snapshot.class);
            render.setAccessible(true);
            var snapshot=new AchievementStore.Snapshot(new ArrayList<>(),new ArrayList<>(),0);
            render.invoke(screen,snapshot);
            assertNotNull(root.findViewWithTag("achievement-jump:Rail Explorer"));
            for(String name:new String[]{"All Aboard","Station Collector","Century Express",
                    "Capital Connections","End of the Line","Thousand Miler","ON HOLD"})
                assertNotNull(name,find(root,name));
            assertNull(find(root,"View stations"));
            app.getSharedPreferences("rail-explorer",0).edit().putBoolean("enabled",false).commit();
            render.invoke(screen,snapshot);
            assertNull(root.findViewWithTag("achievement-jump:Rail Explorer"));
            assertNull(find(root,"Thousand Miler"));
        } finally { controller.destroy(); }
    }
}
