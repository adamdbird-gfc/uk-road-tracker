package com.roadprints.capture;

import android.content.Context;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class ServiceStationDirectoryTest {
    @Test public void directoryIsCompleteAndFiltersById()throws Exception{
        Context app=RuntimeEnvironment.getApplication();
        JSONArray stations=ServiceStationStore.stations(app);
        assertTrue(stations.length()>50);
        String last=stations.getJSONObject(stations.length()-1).getString("id");
        var result=ServiceStationAchievements.calculate(stations,java.util.Collections.singleton(last),true);
        assertEquals(stations.length(),result.directory.size());
        int visited=0,remaining=0;
        for(var item:result.directory){
            assertTrue(AchievementsActivity.matchesStationFilter(item,"All"));
            if(AchievementsActivity.matchesStationFilter(item,"Visited")){visited++;assertEquals(last,item.id());}
            if(AchievementsActivity.matchesStationFilter(item,"Remaining"))remaining++;
        }
        assertEquals(1,visited);
        assertEquals(stations.length()-1,remaining);
        assertTrue(result.stationRows.values().stream().anyMatch(list->list.size()==stations.length()));
    }

    @Test public void proofLinksExcludePendingDismissedAndUnrelatedVisits()throws Exception{
        Context app=RuntimeEnvironment.getApplication();
        JSONObject records=new JSONObject();
        for(int i=0;i<7;i++)records.put("row"+i,new JSONObject()
                .put("venue_id",i==5?"elsewhere":"station")
                .put("journey_id",i==6?"":i==1?"j0":"j"+i)
                .put("pending",i==2).put("dismissed",i==3));
        app.getSharedPreferences(VenueVisitStore.PREFS,0).edit()
                .putBoolean("services:migrated",true).putString("services:records",records.toString()).commit();
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("j0","j4")),
                VenueVisitStore.serviceJourneys(app,"station").keySet());
        assertTrue(VenueVisitStore.serviceJourneys(app,"missing").isEmpty());
    }

    @Test public void expandedDirectoryRendersBeyondFiftyAndFiltersRows()throws Exception{
        var activity=org.robolectric.Robolectric.buildActivity(AchievementsActivity.class).get();
        java.util.List<VenueAchievements.Station> entries=new java.util.ArrayList<>();
        for(int i=0;i<112;i++)entries.add(new VenueAchievements.Station("s"+i,"Station "+i,i<19));
        android.view.ViewGroup panel=(android.view.ViewGroup)activity.stationDirectory(entries);
        panel.getChildAt(0).performClick();
        android.view.ViewGroup body=(android.view.ViewGroup)panel.getChildAt(1);
        android.view.ViewGroup filters=(android.view.ViewGroup)((android.view.ViewGroup)body.getChildAt(0)).getChildAt(0);
        android.view.ViewGroup rows=(android.view.ViewGroup)body.getChildAt(1);
        assertEquals(112,rows.getChildCount());
        assertTrue(rows.getChildAt(0).hasOnClickListeners());
        assertFalse(rows.getChildAt(111).hasOnClickListeners());
        filters.getChildAt(1).performClick();
        assertEquals(19,rows.getChildCount());
        filters.getChildAt(2).performClick();
        assertEquals(93,rows.getChildCount());
        filters.getChildAt(0).performClick();
        assertEquals(112,rows.getChildCount());
    }
}
