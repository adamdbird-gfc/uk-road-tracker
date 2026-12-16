package com.roadprints.capture;

import android.content.Context;
import android.content.Intent;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Only run on the disposable offline AOSP emulator. Not included in the app. */
public class OwnerUpgradeTest {
    final android.app.Instrumentation runner=InstrumentationRegistry.getInstrumentation();
    final Context ctx=runner.getTargetContext();
    int version()throws Exception{
        org.junit.Assume.assumeTrue("yes".equals(InstrumentationRegistry.getArguments().getString("disposable")));
        assertTrue(android.os.Build.HARDWARE.matches("ranchu|goldfish"));
        return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),0).versionCode;
    }
    static Object field(Object subject,String name)throws Exception{
        java.lang.reflect.Field f=subject.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(subject);
    }
    MapActivity open()throws Exception{
        MapActivity screen=(MapActivity)runner.startActivitySync(new Intent(ctx,MapActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        for(int i=0;i<360;i++){
            runner.waitForIdleSync();
            if((boolean)field(screen,"mapReady"))return screen;
            if((boolean)field(screen,"mapLoadFailed"))fail("screen load failed");
            Thread.sleep(250);
        }
        throw new AssertionError("Map not ready");
    }
    @Test public void baseline()throws Exception{
        assertEquals(327,version());
        assertTrue(JourneyStore.archiveFiles(ctx).isEmpty());
        JSONObject fixture=new JSONObject("{\"journey_id\":\"fixture\",\"started_at\":\"2026-11-02T12:00:00Z\",\"ended_at\":\"2026-11-02T12:05:00Z\",\"mode\":\"walking\",\"processing_status\":\"complete\",\"source\":{\"type\":\"android_activity_capture\"},\"revision\":1,\"route_geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"processing_result\":{\"status\":\"ok\",\"geojson\":{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"properties\":{}}]}}}");
        JourneyStore.save(ctx,fixture);
        ctx.getSharedPreferences("roadprints_map_journey_filters",0).edit().putInt("mode",0)
                .putString("status","all").putString("sentinel","owner-322").commit();
        assertFalse(((MapActivity.MapRoutes)field(open(),"displayedRoutes")).localRoadSegments.isEmpty());
    }
    // Public OSM ways 1334827267 and 700497658/654/23108673. Disposable records only.
    @Test public void picture() throws Exception {
        int build=version();
        // Additional public OSM pairs 1451971437 / 103815804 and 732964444 / Fleet Street.
        String[] lines={
            "[[0.3669007,51.441643],[0.3669697,51.4416267],[0.3670569,51.4416075],[0.3672239,51.4415746],[0.3672844,51.4415651],[0.3674079,51.4415474],[0.3675726,51.4415265],[0.3677221,51.4415098],[0.3680307,51.441483],[0.3683712,51.4414537]]",
            "[[0.3667215,51.4416607],[0.3667515,51.4416471],[0.3668425,51.4416142],[0.3669703,51.4415819],[0.3670718,51.4415602],[0.3673374,51.4415145],[0.3674628,51.4414953],[0.3675978,51.441479],[0.3683644,51.4414097],[0.3684628,51.4413993],[0.3685225,51.4413929],[0.3685313,51.441392],[0.3687963,51.4413698]]",
            "[[0.3712216,51.4322183],[0.3709306,51.4323361],[0.3703683,51.4325764],[0.3699472,51.4327579],[0.3698409,51.432803],[0.3697599,51.4328373],[0.3697348,51.4328514],[0.3696428,51.4329054],[0.3695793,51.4329461],[0.3695603,51.4329606],[0.3695505,51.4329701]]",
            "[[0.371018,51.4322547],[0.3702516,51.4325819],[0.3698066,51.4327719],[0.3696464,51.4328505],[0.3696051,51.4328741],[0.3695387,51.4329118],[0.3694304,51.4329829]]",
            "[[-0.1095767,51.5140336],[-0.1094137,51.5140659],[-0.1092696,51.5140819],[-0.1092072,51.5140863],[-0.1084755,51.5141377],[-0.1083405,51.5141411],[-0.1079976,51.5141497]]",
            "[[-0.1074169,51.5142137],[-0.1074535,51.5142145],[-0.1075008,51.5142145],[-0.1076904,51.5142167],[-0.1077565,51.5142163],[-0.1078242,51.5142153],[-0.1079549,51.5142159],[-0.1080586,51.5142166],[-0.1081972,51.5142112],[-0.1083296,51.5142068],[-0.1084314,51.5142039],[-0.1084779,51.514202],[-0.1085364,51.5141984],[-0.1086806,51.5141928],[-0.1087319,51.5141896],[-0.1088386,51.5141803],[-0.1089133,51.514174],[-0.1090273,51.5141639],[-0.1091025,51.5141589],[-0.1091754,51.5141529],[-0.109222,51.5141488],[-0.1093043,51.5141422],[-0.1094354,51.5141251]]",
            // Public GB reference paths 214 and 1346 and their adjacent paths.
            "[[0.2886884,51.4503996],[0.2884902,51.4503616],[0.2881144,51.4502894],[0.2877386,51.4502172],[0.2875309,51.4501857]]",
            "[[-0.5517336,51.4955336],[-0.5513665,51.4953583],[-0.5510409,51.4951986],[-0.5507154,51.4950389],[-0.5500826,51.4947551]]"};
        for(int i=0;i<lines.length;i++){
            JSONObject j=JourneyStore.get(ctx,"fixture");
            j.remove("journey_corrections");
            j.put("journey_id","example"+i).put("mode",i<6&&i%2==0?"walking":"driving");
            if(i<6&&i%2==0)j.put("journey_corrections",new JSONObject().put("removed_road_ids",new JSONArray().put("name:other street")));
            j.getJSONObject("route_geometry").put("coordinates",new JSONArray(lines[i]));
            j.getJSONObject("processing_result").getJSONObject("geojson").getJSONArray("features")
                .getJSONObject(0).getJSONObject("geometry").put("coordinates",new JSONArray(lines[i]));
            if(i>=6){
                JSONObject result=j.getJSONObject("processing_result");
                JSONObject route=result.getJSONObject("geojson");
                route.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
                        .put("road_region","GB").put("road_ref",i==6?"A226":"A4").put("distance_m",i==6?84:137);
                result.put("a_road_geojson",new JSONObject(route.toString()));
            }
            JourneyStore.save(ctx,j);
        }
        MapActivity activity=open();
        RoutePreviewView map=(RoutePreviewView)field(activity,"mapView");
        MapActivity.MapRoutes drawn=(MapActivity.MapRoutes)field(activity,"displayedRoutes");
        android.util.Log.i("ParityFrame","version="+build+" lines="+drawn.localRoadSegments.size()+" mm="+drawn.localRoadMillimetres+
            " lab="+field(drawn,"labSources")+" pending="+field(drawn,"labPending")+
            " heapMiB="+((Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())>>20));
        double[][] views={{.36768,51.44152},{.37028,51.43262},{-.10876,51.51415},{.2881144,51.45042},{-.5510409,51.49532}};
        for(int index=0;index<views.length;index++){
        double[] view=views[index];
        runner.runOnMainSync(()->map.restoreCameraState(view[0],view[1],18));
        runner.waitForIdleSync();
        Thread.sleep(900);
        android.graphics.Bitmap image=runner.getUiAutomation().takeScreenshot();
        try(java.io.OutputStream out=new java.io.FileOutputStream(new java.io.File(ctx.getCacheDir(),"control"+index+".png"))){
            assertTrue(android.graphics.Bitmap.createScaledBitmap(image,540,image.getHeight()*540/image.getWidth(),true)
                .compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
        }
        image.recycle();
        }
        MapActivity.MapRoutes warm=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertEquals(drawn.localRoadMillimetres,warm.localRoadMillimetres);
        assertEquals(drawn.localRoadSegments.size(),warm.localRoadSegments.size());
        for(int i=0;i<lines.length;i++)JourneyStore.delete(ctx,"example"+i);
    }
    @Test public void candidate()throws Exception{
        assertEquals(329,version());
        MapActivity screen=open();
        MapActivity.MapRoutes routes=(MapActivity.MapRoutes)field(screen,"displayedRoutes");
        assertEquals("integrated sources",1,field(routes,"labSources"));
        assertEquals(0,field(routes,"labPending"));
        assertTrue(routes.localRoadSections.stream().anyMatch(s->s.id.equals("32959605:32959606")));
        // Emulate the pending result of a budget-limited first load, then use
        // real activity callbacks and the production map worker to resume it.
        runner.runOnMainSync(()->{
            runner.callActivityOnPause(screen);
            routes.labPending=1;
            runner.callActivityOnResume(screen);
        });
        for(int i=0;i<300 && field(screen,"displayedRoutes")==routes;i++)Thread.sleep(100);
        runner.waitForIdleSync();
        MapActivity.MapRoutes refreshed=(MapActivity.MapRoutes)field(screen,"displayedRoutes");
        assertNotSame(routes,refreshed);
        assertEquals(0,refreshed.labPending);
        assertEquals(routes.localRoadMillimetres,refreshed.localRoadMillimetres);
        runner.runOnMainSync(()->{
            runner.callActivityOnPause(screen);
            runner.callActivityOnResume(screen);
        });
        runner.waitForIdleSync();
        assertSame(refreshed,field(screen,"displayedRoutes"));
        JSONObject original=JourneyStore.get(ctx,"fixture");
        JourneyStore.save(ctx,new JSONObject(original.toString()).put("journey_id","repeat"));
        original.put("journey_corrections",new JSONObject().put("removed_matched_segments",new JSONArray("[0]")));
        JourneyStore.save(ctx,original);
        MapActivity.MapRoutes edited=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertEquals(2,field(edited,"labSources"));
        assertEquals(routes.localRoadMillimetres,edited.localRoadMillimetres);
        assertTrue(edited.localRoadSections.stream().anyMatch(s->s.id.equals("32959605:32959606")
                && s.history.size()==1 && s.history.containsKey("repeat")));
        JourneyStore.delete(ctx,"repeat");
        MapActivity.MapRoutes single=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertFalse(single.localRoadSections.stream().anyMatch(s->s.id.equals("32959605:32959606")));
        assertTrue(single.localRoadSections.stream().anyMatch(s->s.id.equals("32959606:6295552947")));
        assertTrue(single.localRoadMillimetres<routes.localRoadMillimetres);
        ctx.getSharedPreferences("roadprints_map_journey_filters",0).edit().putString("sentinel323","new").commit();
        ctx.startForegroundService(new Intent(ctx,CaptureService.class).setAction(CaptureService.ACTION_START)
                .putExtra(CaptureService.EXTRA_MODE,"walking"));
        Thread.sleep(37000);
        ctx.startService(new Intent(ctx,CaptureService.class).setAction(CaptureService.ACTION_STOP));
        for(int i=0;i<120&&JourneyStore.archiveFiles(ctx).size()<2;i++)Thread.sleep(250);
        archive();
    }
    void archive()throws Exception{
        assertEquals(2,JourneyStore.archiveFiles(ctx).size());
        for(java.io.File file:JourneyStore.archiveFiles(ctx)){
            JSONObject data=new JSONObject(new String(java.nio.file.Files.readAllBytes(file.toPath()),"UTF-8"));
            if("fixture".equals(data.getString("journey_id"))){
                assertEquals("[0]",data.getJSONObject("journey_corrections").getJSONArray("removed_matched_segments").toString());
            }else assertTrue("captured fixes",data.getJSONArray("capture_route_samples").length()>=2);
        }
        assertEquals("owner-322",ctx.getSharedPreferences("roadprints_map_journey_filters",0).getString("sentinel",""));
        assertEquals("new",ctx.getSharedPreferences("roadprints_map_journey_filters",0).getString("sentinel323",""));
    }
    @Test public void recovery()throws Exception{
        assertEquals(330,version());
        archive();
        MapActivity.MapRoutes routes=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertFalse(routes.localRoadSegments.isEmpty());
        assertTrue((int)field(routes,"labSources")>=1);
        archive();
    }
}
