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
}
