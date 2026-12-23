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
        var panel=activity.stationBrowser("Service stations",entries,()->{});
        android.view.ViewGroup filters=panel.findViewWithTag("station-filters");
        android.widget.ListView list=panel.findViewWithTag("station-list");
        android.widget.EditText search=panel.findViewWithTag("station-search");
        var rows=list.getAdapter();
        assertEquals(112,rows.getCount());
        assertTrue(rows.isEnabled(0));
        assertFalse(rows.isEnabled(111));
        var row=rows.getView(0,null,list);
        assertSame(row,rows.getView(111,row,list));
        assertTrue(row.getContentDescription().toString().contains("not visited"));
        filters.getChildAt(1).performClick();
        assertEquals(19,rows.getCount());
        filters.getChildAt(2).performClick();
        assertEquals(93,rows.getCount());
        search.setText("STATION 111");
        assertEquals(1,rows.getCount());
        filters.getChildAt(1).performClick();
        assertEquals(0,rows.getCount());
        search.setText("");
        filters.getChildAt(0).performClick();
        assertEquals(112,rows.getCount());
        panel.measure(android.view.View.MeasureSpec.makeMeasureSpec(336,1073741824),
                android.view.View.MeasureSpec.makeMeasureSpec(680,1073741824));
        panel.layout(0,0,336,680);
        assertTrue(list.getChildCount()>0);
        assertNotNull(panel.findViewWithTag("roadprints_dialog_close"));
    }

    @Test public void importedVisitsResolveBothLegsAndKeepUnlinkedEvidence()throws Exception{
        Context app=RuntimeEnvironment.getApplication();
        JSONArray sites=new JSONArray().put(new JSONObject().put("id","s").put("lat",52).put("lng",1));
        String start="2026-08-01T10:00:00Z",end="2026-08-01T10:15:00Z";
        var visits=ServiceStationLinks.visits("s",sites,new JSONArray().put(new JSONObject()
                .put("lat",52).put("lng",1).put("start","2026-08-01T11:00:00+01:00").put("end",end)));
        assertEquals(1,visits.size());
        var trips=new java.util.ArrayList<JSONObject>();
        var links=new java.util.ArrayList<ServiceStationLinks.Link>();
        ServiceStationLinks.append(links,app,"s",sites,visits,trips);
        assertEquals("",links.get(0).id());
        assertEquals(java.time.Instant.parse(start),links.get(0).when());
        for(String id:new String[]{"in","out","wrong","native","duplicate"}){
            boolean out=id.equals("out");
            JSONObject trip=new JSONObject().put("journey_id",id)
                    .put("source",new JSONObject().put("type",id.equals("native")?"android_activity_capture":"timeline_import"))
                    .put("started_at",out?end:"2026-08-01T09:00:00Z")
                    .put("ended_at",out?"2026-08-01T11:00:00Z":start)
                    .put("route_geometry",new JSONObject().put("coordinates",new JSONArray(
                            out||id.equals("wrong")?"[[1,52],[1,53]]":"[[1,53],[1,52]]")));
            try(var writer=new java.io.FileWriter(JourneyStore.archiveFile(app,id))){writer.write(trip.toString());}
            trips.add(trip);
        }
        links.clear();
        ServiceStationLinks.append(links,app,"s",sites,visits,trips.subList(0,4));
        assertEquals(2,links.size());
        assertEquals("in",links.get(0).id());
        assertEquals("out",links.get(1).id());
        links.clear();
        ServiceStationLinks.append(links,app,"s",sites,visits,trips);
        assertEquals(1,links.size());
        assertEquals("out",links.get(0).id());
    }

    @Test public void timelineCheckInOpensArchivedArrivalWithoutNativeId()throws Exception{
        Context app=RuntimeEnvironment.getApplication();
        JSONArray sites=ServiceStationStore.stations(app);
        JSONObject site=null;
        for(int i=0;i<sites.length();i++){
            JSONObject candidate=sites.getJSONObject(i);
            if(candidate==ServiceStationEvidence.nearest(sites,candidate.optDouble("lat"),candidate.optDouble("lng"),350)){
                site=candidate;break;
            }
        }
        assertNotNull(site);
        String id=site.getString("id");
        double lat=site.getDouble("lat"),lng=site.getDouble("lng");
        String start="2025-03-01T10:00:00Z",end="2025-03-01T10:10:00Z";
        TimelineVisitStore.merge(app,new JSONArray().put(new JSONObject().put("id","test")
                .put("lat",lat).put("lng",lng).put("start",start).put("end",end)));
        VenueVisitStore.replaceServiceTimeline(app,java.util.Collections.singleton(id));
        assertTrue(VenueVisitStore.serviceJourneys(app,id).isEmpty());
        assertEquals("",ServiceStationLinks.load(app,id).get(0).id());
        JSONObject trip=new JSONObject().put("journey_id","timeline-test")
                .put("source",new JSONObject().put("type","timeline_import"))
                .put("started_at","2025-03-01T09:00:00Z").put("ended_at",start)
                .put("mode","driving").put("capture_quality",new JSONObject().put("source_route_points",2))
                .put("route_geometry",new JSONObject().put("type","LineString").put("coordinates",
                        new JSONArray().put(new JSONArray().put(lng).put(lat+0.2)).put(new JSONArray().put(lng).put(lat))));
        try(var writer=new java.io.FileWriter(JourneyStore.archiveFile(app,"timeline-test"))){writer.write(trip.toString());}
        var links=ServiceStationLinks.load(app,id);
        assertEquals(1,links.size());
        assertEquals("timeline-test",links.get(0).id());
        assertTrue(VenueVisitStore.serviceJourneys(app,id).isEmpty());
    }
}
