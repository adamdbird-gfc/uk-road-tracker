package com.roadprints.capture;

import android.content.Context;
import android.content.Intent;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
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
        for(int i=0;i<900;i++){
            runner.waitForIdleSync();
            if((boolean)field(screen,"mapReady"))return screen;
            if((boolean)field(screen,"mapLoadFailed"))fail("screen load failed");
            Thread.sleep(250);
        }
        throw new AssertionError("Map not ready");
    }
    @Test public void baseline()throws Exception{
        assertEquals(353,version());
        assertTrue(JourneyStore.archiveFiles(ctx).isEmpty());
        JSONObject fixture=new JSONObject("{\"journey_id\":\"fixture\",\"started_at\":\"2026-11-02T12:00:00Z\",\"ended_at\":\"2026-11-02T12:05:00Z\",\"mode\":\"walking\",\"processing_status\":\"complete\",\"source\":{\"type\":\"android_activity_capture\"},\"revision\":1,\"route_geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"processing_result\":{\"status\":\"ok\",\"geojson\":{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"properties\":{}}]}}}");
        JourneyStore.save(ctx,fixture);
        ctx.getSharedPreferences("roadprints_map_journey_filters",0).edit().putInt("mode",0)
                .putString("status","all").putString("sentinel","owner-322").commit();
        var baseline=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertFalse(baseline.localRoadSegments.isEmpty());
        var parity=baseline.localRoadMillimetres+"/"+baseline.localRoadSegments.size();
        java.nio.file.Files.write(new java.io.File(ctx.getFilesDir(),"parity335").toPath(),parity.getBytes());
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
            "[[-0.5517336,51.4955336],[-0.5513665,51.4953583],[-0.5510409,51.4951986],[-0.5507154,51.4950389],[-0.5500826,51.4947551]]",
            // Public OSM ways 517287921, 329032127, 732964440, 1456278171, 570004139, 416965843, 200596450, 104848782, 23816792, 4974002, 104848783
            "[[0.3683269,51.4406529],[0.368143,51.4406877],[0.3678695,51.4407235],[0.3677533,51.4407444],[0.3675952,51.4407842],[0.3672891,51.4408699],[0.3671233,51.4409143],[0.3669433,51.4409469],[0.366726,51.4409686],[0.3665935,51.4409734],[0.3664434,51.440974],[0.3659806,51.4409896],[0.3657594,51.4410037],[0.3655183,51.4410226],[0.3651081,51.44106],[0.3650315,51.4410677],[0.3649548,51.4410753],[0.3648311,51.4410878]]",
            "[[0.3655787,51.4337285],[0.3657508,51.4338257],[0.365858,51.433886],[0.3659471,51.4339476],[0.3660297,51.4340195],[0.3660888,51.4340855],[0.366133,51.43414],[0.3662032,51.4342461],[0.366289,51.4344005],[0.3663996,51.4345891],[0.3665136,51.4348162],[0.3665998,51.4349891],[0.3666665,51.4351316],[0.3667047,51.4352329],[0.3667452,51.4353501],[0.366772,51.4354349],[0.3667815,51.4354761],[0.3667985,51.4355631],[0.3668006,51.4355757],[0.3668014,51.435585],[0.3668024,51.4355938],[0.3668064,51.4356154],[0.3668204,51.4356759],[0.3668211,51.4356802],[0.3668216,51.4356861],[0.3668219,51.4356952],[0.366823,51.4357024],[0.3668308,51.4357424],[0.3668667,51.4358995],[0.3668988,51.4360654],[0.3669037,51.4361095],[0.3669095,51.4361647],[0.3669109,51.4362157],[0.3669043,51.4362537],[0.3668947,51.4362945],[0.3668799,51.4363393],[0.3668576,51.4363985],[0.3668185,51.4365021],[0.3667953,51.4365691],[0.3667777,51.4366248],[0.3667649,51.4366893],[0.3667603,51.4367191],[0.366751,51.4367848],[0.3667403,51.4368685],[0.3667355,51.436942],[0.3667335,51.4370122],[0.3667365,51.4370787],[0.3667428,51.4371328],[0.3667491,51.4371813],[0.3667568,51.4372178],[0.3667665,51.4372535],[0.3667828,51.4373068],[0.3668058,51.4373692],[0.3668285,51.4374186],[0.3668592,51.4374782],[0.3669041,51.4375657],[0.3669648,51.4376767],[0.3671374,51.4379837],[0.3672804,51.4382309],[0.3673615,51.4383596],[0.3674036,51.4384234],[0.3674619,51.4385097],[0.3674949,51.4385538],[0.3676137,51.4387197],[0.367672,51.4387957],[0.3677465,51.4389004],[0.3677813,51.4389596],[0.3677999,51.4390062],[0.3678069,51.4390509],[0.3678235,51.4391085],[0.3678702,51.4394079]]",
            "[[-0.112994,51.5133472],[-0.1131678,51.5132777],[-0.1132352,51.5132359],[-0.1132718,51.5132053],[-0.1133561,51.5131246]]",
            "[[-0.1126158,51.5135095],[-0.1127574,51.5134257],[-0.112994,51.5133472]]",
            "[[-0.1041544,51.5121077],[-0.1041582,51.5121579],[-0.1041643,51.5122372],[-0.1041745,51.5123516],[-0.1041873,51.5125404]]",
            "[[-0.1041873,51.5125404],[-0.1041896,51.512714],[-0.1041693,51.5130556]]",
            "[[-0.1246758,51.5090425],[-0.1241382,51.5093166],[-0.124087,51.5093419],[-0.1239508,51.5094059],[-0.1233705,51.5096933],[-0.1230959,51.5098144],[-0.1229866,51.5098632],[-0.1226653,51.510013],[-0.1221404,51.5102319],[-0.1219193,51.5103189],[-0.1217815,51.5103773],[-0.1215798,51.5104584],[-0.1215012,51.5104881],[-0.1211895,51.5106078],[-0.1210919,51.5106453],[-0.1205906,51.5108331],[-0.1201147,51.5110098]]",
            "[[0.3679366,51.4396378],[0.3679298,51.4396619],[0.3679176,51.4397169],[0.3679409,51.4398373],[0.3679867,51.4399687],[0.3680249,51.4400805],[0.3680768,51.4401716],[0.3681138,51.4402149],[0.3682147,51.4403238]]",
            "[[0.3689411,51.439581],[0.368864,51.4395486],[0.3687755,51.439527],[0.3681802,51.439564],[0.3681342,51.4395686]]",
            "[[0.3690205,51.4399904],[0.3689642,51.4397029],[0.3689547,51.439646],[0.3689411,51.439581]]",
            "[[0.3689411,51.439581],[0.3689473,51.4392924],[0.3689528,51.4390788],[0.3689546,51.439036],[0.3689541,51.4389583],[0.3689564,51.4388849],[0.3689787,51.4385448],[0.3689856,51.4383919],[0.3689948,51.4382008],[0.3690052,51.4380869],[0.369032,51.437886],[0.3690569,51.4377153],[0.3690656,51.4376472],[0.3690741,51.4375162],[0.3690751,51.4374854],[0.3690721,51.4373593],[0.3690653,51.4372122],[0.3690614,51.4371365],[0.3690431,51.4368041]]",
            // Unordered public OSM subpaths, using only exact reference nodes.
            "[[0.3651362,51.4416868],[0.3651509,51.4417175]]",
            "[[0.3651509,51.4417175],[0.3651331,51.4417639],[0.3651345,51.4417778],[0.3651485,51.4418036]]",
            "[[0.3651923,51.4417934],[0.3652349,51.4418114],[0.3652489,51.4418169]]",
            "[[0.3651021,51.4418123],[0.3651085,51.4418211],[0.3651115,51.4418257],[0.3651166,51.4418351],[0.3651467,51.4418997],[0.3651477,51.4419017],[0.3651494,51.4419038],[0.3651511,51.4419059],[0.3651765,51.4419304]]",
            "[[0.3652894,51.4417027],[0.3652923,51.4417032],[0.365307,51.4417051],[0.3653263,51.4417066],[0.3655077,51.4417165],[0.3655127,51.4417166],[0.3655169,51.4417161],[0.3655219,51.4417154],[0.3656163,51.4417027],[0.3656271,51.4417017],[0.3656371,51.4417015],[0.3656494,51.4417017],[0.3656652,51.4417027],[0.3657046,51.4417039],[0.3657134,51.4417037],[0.3657239,51.4417031],[0.3658054,51.4416926],[0.3658566,51.4416945],[0.3659405,51.4416954],[0.3659738,51.4416836],[0.3659776,51.4416829],[0.365984,51.4416826],[0.3662302,51.4416795],[0.3662992,51.4416862],[0.3663061,51.4416865],[0.3663131,51.4416874],[0.3663193,51.4416887],[0.3663556,51.4417039],[0.3664127,51.4417028]]",
            "[[0.3652051,51.4416282],[0.3652466,51.4416284],[0.365292,51.4416304],[0.3653991,51.4416342],[0.3654622,51.4416371],[0.365663,51.4416476],[0.3656911,51.4416506],[0.3657051,51.4416524],[0.3657363,51.4416572],[0.3657419,51.4416588],[0.365747,51.4416607],[0.3657516,51.4416629],[0.3658054,51.4416926]]",
            "[[0.3650174,51.4413968],[0.3650688,51.4413854],[0.3651285,51.4414965],[0.3651865,51.4415978],[0.3652051,51.4416282]]",
            "[[0.3651765,51.4419304],[0.365212,51.4419639],[0.3652174,51.4419697],[0.3652218,51.4419758],[0.3652271,51.4419849]]",
            "[[0.3652771,51.4421145],[0.3652884,51.4421435],[0.3652966,51.4421654],[0.3653012,51.4421828],[0.3653041,51.4421934],[0.3653076,51.4422036]]",
            "[[0.3653389,51.4422846],[0.3653398,51.4422888],[0.3653402,51.4422923],[0.3653398,51.4422962]]",
            "[[0.3653194,51.4423318],[0.3653172,51.4423348],[0.3653145,51.4423376]]",
            "[[0.3648335,51.4409949],[0.3648381,51.4410002],[0.3648442,51.441006],[0.36485,51.4410103],[0.3648584,51.4410157],[0.3648681,51.4410203]]",
            "[[0.3648785,51.4410244],[0.3648889,51.4410274],[0.3649049,51.4410306]]",
            "[[0.36699,51.4404511],[0.3674129,51.4404196],[0.3677033,51.4403988],[0.3678087,51.4403912],[0.368054,51.4403737],[0.3681753,51.4403667],[0.3681784,51.4403667],[0.3681816,51.4403672],[0.3681849,51.4403681],[0.3681877,51.4403694],[0.3681968,51.4403768],[0.3682604,51.4404385],[0.3683295,51.4405063],[0.368333,51.4405103],[0.3683356,51.4405141],[0.3683365,51.4405172],[0.3683365,51.4405206],[0.368335,51.4405251],[0.3683299,51.4405525]]",
            "[[0.3695261,51.4330654],[0.3695432,51.4331353],[0.3695481,51.433155],[0.3695555,51.4332009],[0.3695585,51.433219]]",
            "[[0.3699472,51.4327579],[0.3698409,51.432803],[0.3697599,51.4328373],[0.3697348,51.4328514],[0.3696428,51.4329054],[0.3695793,51.4329461],[0.3695603,51.4329606],[0.3695505,51.4329701],[0.3695395,51.4329835],[0.3695328,51.4329949],[0.3695279,51.4330075],[0.3695236,51.433025],[0.3695224,51.4330353],[0.3695236,51.4330483],[0.3695261,51.4330654]]",
            "[[0.365053,51.4414775],[0.3650359,51.4414362],[0.3650257,51.4414121],[0.3650174,51.4413968]]",
            "[[0.3680287,51.4395556],[0.3679744,51.4395322],[0.3679371,51.4394899],[0.367916,51.4394647]]",
            "[[0.3690792,51.4400177],[0.3690628,51.4400135],[0.3690501,51.4400093],[0.3690414,51.4400052],[0.3690205,51.4399904]]",
            "[[0.3684986,51.4406512],[0.368563,51.4406525],[0.3686483,51.4406741]]",
            "[[0.3681342,51.4395686],[0.3680326,51.4395887],[0.367977,51.4396086],[0.3679366,51.4396378]]",
            "[[0.3683661,51.4396315],[0.36862,51.4396118],[0.3686742,51.4395807],[0.3687399,51.4395749],[0.3687798,51.4395753],[0.368817,51.4395851],[0.3688504,51.4395991],[0.3688707,51.4396196],[0.3688821,51.4396476],[0.3689751,51.4400935]]",
            "[[0.3655734,51.4430376],[0.3655523,51.4430259],[0.3655402,51.443015],[0.3655994,51.4429914]]",
            "[[0.3656581,51.4427631],[0.3656392,51.4427148],[0.3656422,51.4427005],[0.3656374,51.4426825],[0.3655658,51.4425355],[0.3655737,51.442533]]",
            "[[0.3682147,51.4403238],[0.368356,51.4404506],[0.3683785,51.44047]]",
            // Public road subpaths including disjoint supported fractions.
            "[[0.3656515,51.4425811],[0.3656769,51.4426365]]",
            "[[0.3657248,51.4427513],[0.36570537308683004,51.44270474029996]]",
            "[[0.36570105952897003,51.442694402169636],[0.36569366138355003,51.4426766713326]]",
            "[[0.36569179835616,51.44267220628992],[0.3656769,51.4426365]]"};
        for(int i=0;i<lines.length;i++){
            JSONObject j=JourneyStore.get(ctx,"fixture");
            j.remove("journey_corrections");
            j.put("journey_id","example"+i).put("mode",(i>=8 || i<6&&i%2==0)?"walking":"driving");
            if(i<6&&i%2==0)j.put("journey_corrections",new JSONObject().put("removed_road_ids",new JSONArray().put("name:other street")));
            j.getJSONObject("route_geometry").put("coordinates",new JSONArray(lines[i]));
            j.getJSONObject("processing_result").getJSONObject("geojson").getJSONArray("features")
                .getJSONObject(0).getJSONObject("geometry").put("coordinates",new JSONArray(lines[i]));
            if(i>=6 && i<8){
                JSONObject result=j.getJSONObject("processing_result");
                JSONObject route=result.getJSONObject("geojson");
                route.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
                        .put("road_region","GB").put("road_ref",i==6?"A226":"A4").put("distance_m",i==6?84:137);
                result.put("a_road_geojson",new JSONObject(route.toString()));
            }
            JourneyStore.save(ctx,j);
        }
        MapActivity.clearProcessMapCache();
        java.util.concurrent.atomic.AtomicBoolean sampling=new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicLong peak=new java.util.concurrent.atomic.AtomicLong();
        Thread probe=new Thread(()->{
            Runtime heap=Runtime.getRuntime();
            while(sampling.get()){
                peak.accumulateAndGet(heap.totalMemory()-heap.freeMemory(),Math::max);
                android.os.SystemClock.sleep(25);
            }
        });
        probe.setDaemon(true);
        probe.start();
        long start=android.os.SystemClock.elapsedRealtime();
        MapActivity activity;
        try{activity=open();}finally{sampling.set(false);probe.join();}
        android.util.Log.i("ParityFrame","version="+build+" peakJavaBytes="+peak.get()+" limit="+Runtime.getRuntime().maxMemory());
        RoutePreviewView map=(RoutePreviewView)field(activity,"mapView");
        MapActivity.MapRoutes drawn=(MapActivity.MapRoutes)field(activity,"displayedRoutes");
        android.util.Log.i("ParityFrame","version="+build+" firstMs="+(android.os.SystemClock.elapsedRealtime()-start)+" lines="+drawn.localRoadSegments.size()+" mm="+drawn.localRoadMillimetres+
            " lab="+field(drawn,"labSources")+" pending="+field(drawn,"labPending")+
            " heapMiB="+((Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())>>20));
        android.view.ViewGroup frame=(android.view.ViewGroup)field(activity,"mapFrame");
        double[][] views={{.36784,51.44067},{.37028,51.43262},{-.10876,51.51415},{.2881144,51.45042},{-.5510409,51.49532},
            {-.113,51.51336},{-.10416,51.51254},{.36688,51.43634},{.36847,51.43985},{-.12214,51.51023},{.36819,51.44031},{.365065,51.44148},{.36576,51.44284},{.36622,51.44098},{.36954,51.43296},{.3684,51.43956}};
        android.util.LruCache<String,android.graphics.Bitmap> tiles=
            (android.util.LruCache<String,android.graphics.Bitmap>)field(map,"tileBitmaps");
        android.graphics.Bitmap blank=android.graphics.Bitmap.createBitmap(1,1,android.graphics.Bitmap.Config.ARGB_8888);
        for(int index=0;index<views.length;index++){
        double[] view=views[index];
        final int z=index>=10?18:17;
        runner.runOnMainSync(()->{
            for(int child=0;child<frame.getChildCount();child++){
                android.view.View panel=frame.getChildAt(child);
                if(panel!=map)panel.setVisibility(android.view.View.INVISIBLE);
            }
            map.setOverviewLoading(false);
            int x=(int)((view[0]+180)/360*(1<<z));
            double lat=Math.toRadians(view[1]);
            int y=(int)((1-Math.log(Math.tan(lat)+1/Math.cos(lat))/Math.PI)/2*(1<<z));
            tiles.put(z+"/"+x+"/"+y,blank);
            map.restoreCameraState(view[0],view[1],z);
        });
        runner.waitForIdleSync();
        Thread.sleep(900);
        android.graphics.Bitmap image=runner.getUiAutomation().takeScreenshot();
        try(java.io.OutputStream out=new java.io.FileOutputStream(new java.io.File(ctx.getCacheDir(),"control"+index+".png"))){
            assertTrue(android.graphics.Bitmap.createScaledBitmap(image,540,image.getHeight()*540/image.getWidth(),true)
                .compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
        }
        image.recycle();
        }
        MapActivity.clearProcessMapCache();
        start=android.os.SystemClock.elapsedRealtime();
        MapActivity.MapRoutes warm=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        android.util.Log.i("ParityFrame","version="+build+" preparedMs="+(android.os.SystemClock.elapsedRealtime()-start));
        assertEquals(drawn.localRoadMillimetres,warm.localRoadMillimetres);
        assertEquals(drawn.localRoadSegments.size(),warm.localRoadSegments.size());
        if(build>=331){
            assertEquals(0,warm.footMajorPending);
            assertEquals(0,warm.labPending);
            assertEquals(drawn.coveredARoadSections.toString(),warm.coveredARoadSections.toString());
            assertEquals(drawn.incompleteARoadSections.toString(),warm.incompleteARoadSections.toString());
            assertFalse(warm.localRoadSections.stream().anyMatch(s->s.id.startsWith("road:os:GB:A226:247:")));
        }
        for(int i=0;i<lines.length;i++)JourneyStore.delete(ctx,"example"+i);
    }
    void checkCompact()throws Exception{
        Context app = ctx;
        JSONObject reference;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                app.getAssets().open("GB-A1.json"), java.nio.charset.StandardCharsets.UTF_8))) {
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
        calc.releaseWorkingSet();
        calc.compactFoot=true;
        JSONObject streamed=calc.acceptedFootContribution(full);
        assertEquals(compact.toString(),streamed.toString());
        android.util.Log.i("ParityFrame","grid and compact A1 projection identical");
    }
    @Test public void candidate()throws Exception{
        assertEquals(354,version());
        checkCompact();
        MapActivity screen=open();
        MapActivity.MapRoutes routes=(MapActivity.MapRoutes)field(screen,"displayedRoutes");
        assertEquals("integrated sources",1,field(routes,"labSources"));
        assertEquals(new String(java.nio.file.Files.readAllBytes(new java.io.File(ctx.getFilesDir(),"parity335").toPath())),
                routes.localRoadMillimetres+"/"+routes.localRoadSegments.size());
        assertEquals(0,field(routes,"labPending"));
        assertTrue(routes.localRoadSections.stream().anyMatch(s->s.id.equals("32959605:32959606")));
        // Emulate the pending result of a budget-limited first load, then use
        // real activity callbacks and the production map worker to resume it.
        runner.runOnMainSync(()->{
            runner.callActivityOnPause(screen);
            routes.footMajorPending=405;
            runner.callActivityOnResume(screen);
        });
        for(int i=0;i<300 && field(screen,"displayedRoutes")==routes;i++)Thread.sleep(100);
        runner.waitForIdleSync();
        MapActivity.MapRoutes refreshed=(MapActivity.MapRoutes)field(screen,"displayedRoutes");
        assertNotSame(routes,refreshed);
        assertEquals(0,refreshed.labPending);
        assertEquals(0,refreshed.footMajorPending);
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
        assertEquals(338,version());
        archive();
        MapActivity.MapRoutes routes=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertFalse(routes.localRoadSegments.isEmpty());
        assertTrue((int)field(routes,"labSources")>=1);
        archive();
    }
    // Representative volume, deliberately independent of any owner's archive.
    private void largeMap(java.io.File dir, PerformanceDiagnostics.ArchiveHeapSample heap)throws Exception{
        MapActivity.MapRoutes m=new MapActivity.MapRoutes();
        JSONArray a=new JSONArray("[0.37,51.43]"), b=new JSONArray("[0.371,51.43]");
        for(int i=0;i<46408;i++){
            var history=new java.util.LinkedHashMap<String,int[]>();
            history.put("synthetic-"+(i%1836),new int[]{1000,9000});
            history.put("repeat-"+(i%1836),new int[]{4000,13000});
            var s=new LocalRoadCoverage.Section("osm:"+i,"partial",70000,
                    new JSONArray(a.toString()),new JSONArray(b.toString()),history);
            if(i<45940)m.addLocalRoad(s);else m.localRoadSegments.addAll(s.lines);
            if(i%1024==0)heap.sample();
        }
        m.hasFootLinks=true;
        m.matchedJourneys=1546;
        JSONArray segment=new JSONArray().put(a).put(b).put(a);
        for(int i=0;i<72027;i++)m.extraRemaining.add(segment);
        for(int i=0;i<5409;i++)m.extraCovered.add(segment);
        assertEquals(0,m.extraRemaining.held+m.extraCovered.held);
        m.sections.add(segment);
        m.footResidualIndices.add(0);
        m.corridorContributorIds.add(java.util.Set.of("walker"));
        m.retainedPoints=3;
        var continuation=OverseasContinuation.decode("abroad",android.util.Base64.encodeToString(
                java.nio.ByteBuffer.allocate(32).putDouble(2).putDouble(48).putDouble(2.001).putDouble(48).array(),
                android.util.Base64.NO_WRAP),1);
        assertNotNull(continuation);
        m.continuations.add(continuation);m.continuationEdges=1;
        for(int i=0;i<5000;i++){
            JSONArray line=new JSONArray();
            for(int j=0;j<30;j++)line.put(new JSONArray().put(.37+j*.00001).put(51.43));
            m.incompleteARoadSections.add(line);
            m.incompleteARoadPoints+=line.length();
            m.incompleteRoadSegments.add(new MapActivity.RoadCoverageSegment("A"+i,line,5,12,1));
        }
        heap.sample();
        assertEquals(702565L,m.snapshotPoints());
        assertFalse(m.canRetainInteractiveMap(Long.MAX_VALUE));
        m.footMajorPending=1;
        assertFalse(PreparedMapCache.write(dir,335,m));
        m.footMajorPending=0;
        assertTrue(PreparedMapCache.write(dir,335,m));
    }
    @Test public void volume()throws Exception{
        assertEquals(354,version());
        java.io.File dir=new java.io.File(ctx.getCacheDir(),"volume335");
        dir.mkdirs();
        var heap=new PerformanceDiagnostics.ArchiveHeapSample();
        largeMap(dir,heap);
        android.util.Log.i("ParityFrame","large assembly "+heap.description());
        assertNull(PreparedMapCache.read(dir,336));
    }
    @Test public void restoreVolume()throws Exception{
        assertEquals(354,version());
        restoreLargeMap(new java.io.File(ctx.getCacheDir(),"volume335"));
    }
    @Test public void corruptVolume()throws Exception{
        assertEquals(354,version());
        var dir=new java.io.File(ctx.getCacheDir(),"volume335");
        try(var f=new java.io.RandomAccessFile(new java.io.File(dir,"prepared-map-335.bin"),"rw")){
            f.seek(301);
            int value=f.read();f.seek(301);f.write(value^1);
        }
        assertNull(PreparedMapCache.read(dir,335));
        for(var file:dir.listFiles())file.delete();
        dir.delete();
    }
    private void restoreLargeMap(java.io.File dir)throws Exception{
        var heap=new PerformanceDiagnostics.ArchiveHeapSample();
        long start=android.os.SystemClock.elapsedRealtime();
        var m=PreparedMapCache.read(dir,335);
        assertNotNull(m);
        heap.sample();
        assertEquals(702565L,m.snapshotPoints());
        assertEquals(46408,m.localRoadSegments.size());
        assertEquals(45940,m.localRoadSections.size());
        assertEquals(45940L*12000,m.localRoadMillimetres);
        assertEquals(144054,m.extraRemaining.edges());
        assertEquals(10818,m.extraCovered.edges());
        assertEquals(1,m.continuationEdges);
        assertEquals(0,m.footMajorPending);
        assertTrue(m.hasFootLinks);
        assertTrue(m.footResidualIndices.contains(0));
        assertTrue(m.corridorContributorIds.get(0).contains("walker"));
        assertEquals("A4999",m.incompleteRoadSegments.get(4999).label);
        assertEquals(.37+29*.00001,m.incompleteRoadSegments.get(4999).points[58],0);
        assertArrayEquals(new int[]{1000,9000},m.localRoadSections.get(1837).history.get("synthetic-1"));
        android.util.Log.i("ParityFrame","restored points="+m.snapshotPoints()+" ms="+
                (android.os.SystemClock.elapsedRealtime()-start)+" "+heap.description());
    }
    @Test public void archiveVolume()throws Exception{
        assertEquals(354,version());
        assertEquals(1,JourneyStore.archiveFiles(ctx).size());
        JSONObject j=JourneyStore.get(ctx,"fixture");
        String kind;
        try(var roads=LocalRoadCoverage.open(ctx)){kind=RoadReference.ALGORITHM+"-"+roads.referenceVersion();}
        // Simulate a pre-upgrade archive in the isolated emulator. Identical
        // geometry makes duplicate mileage detectable across 1,544 records.
        try(var db=new CompactJourneyCache(ctx,kind)){
            for(int i=1;i<1836;i++){
                String id="repeat335-"+i;
                j.put("journey_id",id).put("mode",i<=690?"driving":"walking")
                        .put("processing_status",i<=1543?"complete":"pending");
                var file=new java.io.File(ctx.getFilesDir(),"journey_"+id+".json");
                java.nio.file.Files.write(file.toPath(),j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                if(i<=6)db.get(file,ignored->new JSONObject().put("heldReason","interval_limit"));
            }
        }
        assertEquals(1836,JourneyStore.archiveFiles(ctx).size());
        long distance=-1;
        int settled=0,previous=855;
        for(int pass=0;pass<5 && settled<2;pass++){
            MapActivity.clearProcessMapCache();
            long start=android.os.SystemClock.elapsedRealtime();
            var routes=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
            android.util.Log.i("ParityFrame","archive=1836 pass="+pass+" shown="+routes.matchedJourneys+
                    " ms="+(android.os.SystemClock.elapsedRealtime()-start)+" mm="+routes.localRoadMillimetres+
                    " footPending="+routes.footMajorPending+" labPending="+routes.labPending);
            assertEquals(1544,routes.matchedJourneys);
            assertEquals(0,routes.footMajorPending);
            if(routes.labPending==0)settled++;
            else{
                assertEquals(0,settled);
                assertTrue("must resume completed work",routes.labPending<previous);
                previous=routes.labPending;
            }
            assertFalse(routes.localCoverageResourceDegraded);
            assertTrue(routes.localRoadMillimetres>0);
            if(pass==0)distance=routes.localRoadMillimetres;
            else assertEquals(distance,routes.localRoadMillimetres);
        }
        assertEquals("two fully settled maps",2,settled);
        try(var db=new CompactJourneyCache(ctx,kind)){
            for(int i=1;i<=6;i++){
                var f=new java.io.File(ctx.getFilesDir(),"journey_repeat335-"+i+".json");
                assertTrue(db.page(f,JourneyStore.fileToken(f),"index").getBoolean("legacyHold"));
            }
        }
        for(int i=1;i<1836;i++)assertTrue(new java.io.File(ctx.getFilesDir(),"journey_repeat335-"+i+".json").delete());
    }

    @Test public void returnCredit() throws Exception {
        assertEquals(354,version());
        long t=java.time.Instant.parse("2026-11-14T08:00:00Z").toEpochMilli();
        JSONArray events=new JSONArray(), samples=new JSONArray();
        int[] when={0,20,50,70,100};
        String[] modes={"in a vehicle","walking","still","walking","in a vehicle"};
        for(int i=0;i<modes.length;i++)events.put(new JSONObject().put("entering",true)
                .put("activity",modes[i]).put("at_utc",java.time.Instant.ofEpochMilli(t+1000L*when[i]).toString()));
        double[] speeds={5,0,1,1,1,0,0,1,1,0,5};
        int[] metres={-40,0,10,20,30,30,30,20,10,0,-40};
        for(int i=0;i<speeds.length;i++)samples.put(new JSONArray().put(-0.20212+metres[i]/68500.0)
                .put(52.014324).put(4).put(t+i*10000L).put(speeds[i]));
        JSONObject j=new JSONObject().put("journey_id","synthetic-return").put("mode","driving")
                .put("source",new JSONObject().put("type","android_activity_capture"))
                .put("raw_capture_samples",samples).put("activity_recognition_history",events);
        JSONArray sites=ServiceStationStore.stations(ctx);
        String other=null;
        for(int i=0;i<sites.length();i++)if(sites.getJSONObject(i).optString("name").equals("Peterborough Services"))
            other=sites.getJSONObject(i).getString("id");
        assertNotNull(other);
        assertEquals(1,ServiceStationEvidence.visits(j,sites).size());
        ctx.getSharedPreferences("roadprints_collections_v1",0).edit().putBoolean("service_stations_unlocked",true)
                .putBoolean("automatic_visits_v4_backfill",true).commit();
        ServiceStationStore.completed(ctx);
        // Seed a pre-upgrade file directly. save() would award the visit itself.
        String id="msa:extramsa baldock:52.0143:-0.2021";
        java.nio.file.Files.write(new java.io.File(ctx.getFilesDir(),"journey_synthetic-return.json").toPath(),
                j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(ServiceStationStore.completed(ctx).contains(id));
        android.content.SharedPreferences archive=ctx.getSharedPreferences("roadprints_journeys_v1",0);
        long before=JourneyStore.dataRevision(ctx);
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        ServiceStationStore.ensureHistoricalVisits(ctx,done::countDown);
        for(int i=0;i<100 && (i==0 || done.getCount()>0);i++){
            archive.edit().putLong("journey_archive_revision",before+i+1).apply();
            Thread.sleep(1);
        }
        assertTrue(JourneyStore.dataRevision(ctx)>before);
        assertTrue(done.await(60,java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(ServiceStationStore.historicalBackfillComplete(ctx));
        assertTrue(ServiceStationStore.completed(ctx).contains(id));
        VenueVisitStore.recordJourney(ctx,"services",j);
        VenueVisitStore.recordJourney(ctx,"services",j);
        assertTrue(ServiceStationStore.completed(ctx).contains(id));
        java.util.Set<String> proof=new java.util.HashSet<>(ServiceStationStore.completed(ctx));
        proof.add(other);
        VenueVisitStore.replaceServiceJourney(ctx,"other-synthetic",java.util.Collections.singleton(other));
        assertTrue(ServiceStationStore.completed(ctx).contains(other));
        var screen=runner.startActivitySync(new Intent(ctx,AchievementsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        java.util.concurrent.atomic.AtomicBoolean seen=new java.util.concurrent.atomic.AtomicBoolean();
        var monitor=runner.addMonitor(JourneyListActivity.class.getName(),null,false);
        for(int attempt=0;attempt<180 && !seen.get();attempt++){
            runner.runOnMainSync(()->{
                var title=findLabel(screen.getWindow().getDecorView(),"All Services on A1(M)");
                if(title==null)return;
                var card=(android.view.View)title.getParent().getParent().getParent();
                if(findLabel(card,"2 / 14 ")==null)return;
                var toggle=findLabel(card,"View contributions");
                if(toggle!=null)toggle.performClick();
                var directory=findLabel(card,"View stations (14)");
                if(directory==null)return;
                directory.performClick();
                android.app.Dialog dialog;
                try{dialog=(android.app.Dialog)field(screen,"stationDialog");}catch(Exception error){throw new AssertionError(error);}
                var root=dialog.getWindow().getDecorView();
                android.view.ViewGroup filters=root.findViewWithTag("station-filters");
                android.widget.ListView list=root.findViewWithTag("station-list");
                assertEquals(14,list.getCount());
                filters.getChildAt(1).performClick();
                assertEquals(2,list.getCount());
                for(int index=0;index<2;index++){
                    var station=(VenueAchievements.Station)list.getItemAtPosition(index);
                    if(station.id().equals(id)){
                        seen.set(list.performItemClick(list.getAdapter().getView(index,null,list),index,index));
                    }
                }
            });
            if(!seen.get())Thread.sleep(500);
        }
        assertTrue("Both service ticks on rendered A1(M) card",seen.get());
        var activity=runner.waitForMonitorWithTimeout(monitor,30000);
        runner.removeMonitor(monitor);
        assertNotNull("Station opens Journeys",activity);
        for(int i=0;i<120 && field(activity,"detailsDialog")==null;i++){
            runner.waitForIdleSync();
            Thread.sleep(250);
        }
        assertNotNull("Linked journey card displayed",field(activity,"detailsDialog"));
        assertEquals(200.0/14,ServiceStationAchievements.calculate(sites,proof,true).values.get("service-road-a1m"),0.001);
    }

    @Test public void roadArc() throws Exception {
        assertEquals(354,version());
        JSONArray arc=new JSONArray("[[0.3254219,51.443788],[0.3252955,51.4437318],[0.3252397,51.4436561],[0.3252262,51.443638],[0.3252301,51.4435747],[0.325256,51.4435254],[0.3252842,51.4434997],[0.3253124,51.4434739],[0.32538,51.4434496],[0.3254477,51.4434253],[0.3255306,51.4434254],[0.3256136,51.4434257]]");
        for (JSONArray line:new JSONArray[]{arc,new JSONArray().put(arc.get(0)).put(arc.get(11))}){
            JSONObject feature=new JSONObject().put("type","Feature")
                    .put("properties",new JSONObject().put("road_ref","A226").put("road_region","GB").put("distance_m",63))
                    .put("geometry",new JSONObject().put("type","LineString").put("coordinates",line));
            JSONObject journey=new JSONObject().put("journey_id","arc").put("mode","driving").put("processing_status","complete")
                    .put("processing_result",new JSONObject().put("a_road_geojson",new JSONObject()
                    .put("type","FeatureCollection").put("features",new JSONArray().put(feature))));
            ARoadProgressCalculator c=new ARoadProgressCalculator(ctx,true);
            JSONArray rows=c.contribution(journey);
            assertTrue(c.accepts(rows));
            c.addContribution("arc",rows);
            var road=c.finish().roads.get(0);
            assertEquals(line==arc,road.covered.contains(733));
            assertFalse(road.coveredMapSections.isEmpty());
        }
    }

    static android.widget.TextView findLabel(android.view.View view,String start){
        if(view instanceof android.widget.TextView text && text.getText().toString().startsWith(start))return text;
        if(view instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var result=findLabel(group.getChildAt(i),start);
            if(result!=null)return result;
        }
        return null;
    }

    @Test public void walkingLimit() throws Exception {
        assertEquals(354,version());
        String id="synthetic-walk-limit";
        JSONArray trace=new JSONArray(), coords=new JSONArray();
        long start=java.time.Instant.parse("2026-11-15T10:00:00Z").toEpochMilli();
        for(int i=0;i<85;i++) {
            double x=.36+(i%2==0?0:.000063), y=51.43+Math.min(i,80)*.00007+Math.max(0,i-80)*.0008;
            coords.put(new JSONArray().put(x).put(y));
            trace.put(new JSONArray().put(x).put(y).put(4).put(start+i*10000L).put(i<81?1.0:9.0).put("gps").put(0).put(1));
        }
        JSONObject j=new JSONObject().put("journey_id",id).put("mode","walking").put("distance_meters",1100)
                .put("source",new JSONObject().put("type","android_activity_capture"))
                .put("route_geometry",new JSONObject().put("type","LineString").put("coordinates",coords))
                .put("raw_capture_samples",trace).put("capture_route_samples",trace)
                .put("processing_status","processing").put("last_match_attempt",new JSONObject().put("attempt_id","trial"));
        JourneyStore.save(ctx,j);
        java.util.List<Integer> calls=new java.util.ArrayList<>();
        MatchingCoordinator coordinator=new MatchingCoordinator(ctx,(endpoint,payload)->{
            calls.add(payload.getJSONArray("points").length());
            throw new MatchFailure(503,"Walking search work limit reached.");
        });
        try{
            java.lang.reflect.Method method=MatchingCoordinator.class.getDeclaredMethod("matchJourney",JSONObject.class);
            method.setAccessible(true);
            try{method.invoke(coordinator,JourneyStore.get(ctx,id));fail("expected limit");}
            catch(java.lang.reflect.InvocationTargetException ex){
                if(!(ex.getCause() instanceof MatchFailure))throw ex;
            }
            assertEquals(calls.toString(),2,calls.size());
            assertTrue(calls.get(1)<calls.get(0));
            JSONObject saved=JourneyStore.get(ctx,id);
            assertEquals(85,saved.getJSONArray("raw_capture_samples").length());
            assertEquals(85,saved.getJSONObject("route_geometry").getJSONArray("coordinates").length());
            assertEquals(81,saved.getJSONArray("recorded_walk_coordinates").length());
            assertTrue(saved.getDouble("distance_meters")<850);
            assertFalse(saved.has("processing_result"));
            assertFalse(WalkingFallback.exhausted(new MatchFailure(503,"Walking search work limit reached.",60)));
            assertFalse(WalkingFallback.exhausted(new MatchFailure(503,"Rate limit")));
        }finally{coordinator.shutdownForTest();}
    }

    private static final long START = 1_790_000_000_000L;
    private record Segment(double x, double y, double dx, double dy, double metres, boolean tunnel) {}
    private void railView(String name) throws Exception {
        runner.waitForIdleSync();
        Thread.sleep(650);
        var shot=runner.getUiAutomation().takeScreenshot();
        assertNotNull(shot);
        try(var out=new java.io.FileOutputStream(new java.io.File(ctx.getCacheDir(),"rail-"+name+".png"))) {
            assertTrue(shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
        } finally { shot.recycle(); }
    }
    @Test public void railExplorer() throws Exception {
        assertEquals(354,version());
        var app = ctx;
        assertFalse(MapLayerPreferences.visible(app,MapLayerPreferences.Layer.RAIL));
        String asset = "railway/network-first-r1.bin.gzip";
        var network = NetworkFirstRailway.open(app.getAssets().open(asset),()->false);
        var fixes = publicGeometryFixture(app.getAssets().open(asset));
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

    static List<RailwayMatcher.Fix> publicGeometryFixture(InputStream source) throws IOException {
        try (var input = new DataInputStream(new GZIPInputStream(source))) {
            assertEquals(0x52504e31, input.readInt());
            int count = input.readUnsignedShort();
            int routes = input.readUnsignedShort();
            input.readFully(new byte[24 * input.readUnsignedByte()]);
            var edges = new ArrayList<Segment>();
            for (int i = 0; i < count; i++) {
                input.readInt();
                boolean tunnel = (input.readUnsignedByte() & 2) != 0;
                edges.add(new Segment(700000 + input.readInt()/100.0, 5700000 + input.readInt()/100.0,
                        input.readInt()/100.0, input.readInt()/100.0, input.readInt()/1000.0, tunnel));
            }
            for (int i = 0; i < routes; i++) {
                int branch = input.readUnsignedByte();
                boolean qualified = input.readBoolean();
                input.readUnsignedShort();
                int n = input.readUnsignedShort();
                var geometry = new ArrayList<Segment>();
                for (int j = 0; j < n; j++) geometry.add(edges.get(input.readUnsignedShort()));
                if (branch == 0 && qualified) return sampled(geometry);
            }
        }
        throw new AssertionError("Qualified corridor fixture missing");
    }

    private static List<RailwayMatcher.Fix> sampled(List<Segment> geometry) {
        var fixes = new ArrayList<RailwayMatcher.Fix>();
        double length = geometry.stream().mapToDouble(Segment::metres).sum();
        double offset = 0;
        int edge = 0;
        for (int i = 0; i <= 360; i++) {
            double distance = length * i / 360;
            while (edge + 1 < geometry.size() && offset + geometry.get(edge).metres < distance) {
                offset += geometry.get(edge++).metres;
            }
            Segment segment = geometry.get(edge);
            if (segment.tunnel || (i > 70 && i < 81)) continue;
            double part = (distance - offset) / segment.metres;
            fixes.add(new RailwayMatcher.Fix(segment.x + part*segment.dx,
                    segment.y + part*segment.dy, 8, START + i*10_000L));
        }
        return fixes;
    }

    @Test public void historicalTrainMap() throws Exception {
        assertEquals(354,version());
        var app=ctx;
        var fixes=publicGeometryFixture(app.getAssets().open("railway/network-first-r1.bin.gzip"));
        JSONArray coords=new JSONArray();
        for (int i=0; i<fixes.size(); i+=5) {
            var fix=fixes.get(i);
            var point=new RailGeometry(1);
            point.append(new RailwayMatcher.Edge(1,1,2,fix.x(),fix.y(),fix.x()+1,fix.y(),1,"",true),true);
            var data=java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(point.encode()));
            coords.put(new JSONArray().put(data.getInt()/1e6).put(data.getInt()/1e6));
        }
        var journey=new JSONObject().put("journey_id","history").put("mode","train")
                .put("places",new JSONArray()).put("stops",new JSONArray()).put("capture_quality",new JSONObject())
                .put("source",new JSONObject().put("type","timeline_import"))
                .put("started_at","2026-11-02T09:00:00Z").put("ended_at","2026-11-02T10:00:00Z")
                .put("route_geometry",new JSONObject().put("type","LineString").put("coordinates",coords));
        var file=JourneyStore.archiveFile(app,"history");
        var original=journey.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(file.toPath(),original);

        assertNull(RailwayTrialWorker.currentRoute(app,"history"));
        MapLayerPreferences.set(app,MapLayerPreferences.Layer.RAIL,true);
        var collection=(CollectionsActivity)runner.startActivitySync(new Intent(ctx,CollectionsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        runner.waitForIdleSync();
        var root=collection.getWindow().getDecorView();
        var card=root.findViewWithTag("rail_collection_card");
        assertNotNull(card);
        assertNull(findLabel(root,"Explore stations"));
        assertNotNull(findLabel(card,"Show on map"));
        assertNotNull(findLabel(card,"View progress"));
        assertNotNull(findLabel(card,"Installed"));
        var monitor=runner.addMonitor(ProgressActivity.class.getName(),null,false);
        runner.runOnMainSync(()->findLabel(card,"View progress").performClick());
        var progress=(ProgressActivity)monitor.waitForActivityWithTimeout(60000);
        runner.removeMonitor(monitor);
        assertNotNull(progress);
        runner.waitForIdleSync();
        android.view.View panel=progress.getWindow().getDecorView().findViewWithTag("progress:rail");
        assertNotNull(panel);
        assertNotNull(((java.util.Map<?,?>)field(progress,"progressJumpChips")).get("rail"));
        for(int i=0;i<900 && field(progress,"railSummary")==null;i++) Thread.sleep(100);
        var summary=(RailStationProgress.Summary)field(progress,"railSummary");
        assertNotNull(summary);
        assertTrue(summary.routes(),summary.routes().contains("1 partial"));
        assertEquals(2609,summary.total());
        runner.runOnMainSync(()->findLabel(progress.getWindow().getDecorView().findViewWithTag("progress:rail"),"View stations").performClick());
        var dialog=(android.app.Dialog)field(progress,"stations");
        assertNotNull(dialog);
        for(int i=0;i<900 && field(dialog,"list")==null;i++) Thread.sleep(100);
        runner.waitForIdleSync();
        assertEquals(2609,((android.widget.ListView)field(dialog,"list")).getCount());
        var directory=dialog.getWindow().getDecorView();
        assertNull(findLabel(directory,"Thousand Miler"));
        assertNull(findLabel(directory,"Progress"));
        railView("stations");
        var list=(android.widget.ListView)field(dialog,"list");
        runner.runOnMainSync(()->list.performItemClick(list.getChildAt(0),0,0));
        railView("sheet");
        var sheet=(android.app.Dialog)field(dialog,"stationDialog");
        assertNotNull(sheet.getWindow().getDecorView().findViewWithTag("roadprints_dialog_close"));
        runner.runOnMainSync(sheet::dismiss);
        runner.runOnMainSync(()->findLabel(directory,"Map").performClick());
        runner.waitForIdleSync();
        assertTrue(((android.view.View)field(dialog,"map")).isShown());
        railView("map");
        runner.runOnMainSync(dialog::dismiss);
        var awards=(AchievementsActivity)runner.startActivitySync(new Intent(ctx,AchievementsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        var awardRoot=awards.getWindow().getDecorView();
        for(int i=0;i<900 && findLabel(awardRoot,"Century Express")==null;i++) Thread.sleep(100);
        assertNotNull(awardRoot.findViewWithTag("achievement-jump:Rail Explorer"));
        for(String name:new String[]{"All Aboard","Station Collector","Century Express","Capital Connections",
                "End of the Line","Thousand Miler"}) assertNotNull(name,findLabel(awardRoot,name));
        assertEquals(14965555473L,summary.networkMm());
        assertTrue("Historical section credit",summary.coveredMm()>0);
        assertEquals(32,summary.awards().size());
        runner.runOnMainSync(()->awardRoot.findViewWithTag("achievement-jump:Rail Explorer").performClick());
        railView("awards");
        assertNull(findLabel(awardRoot,"ON HOLD"));
        for(String name:new String[]{"The Great Railway Architects","Isambard, We Thank You!",
                "Masters of Engineering","Across the Dales"})
            assertNotNull(name,findLabel(awardRoot,name));
        var screen=(MapActivity)runner.startActivitySync(new Intent(ctx,MapActivity.class)
                .putExtra("show_rail",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        for(int i=0;i<600;i++) {
            runner.waitForIdleSync();
            var map=(RoutePreviewView)field(screen,"mapView");
            if ((boolean)field(screen,"mapReady") && map!=null && map.hasRailSections()) break;
            if ((boolean)field(screen,"mapLoadFailed")) fail("Map failed");
            Thread.sleep(150);
        }
        var map=(RoutePreviewView)field(screen,"mapView");
        String status=((android.widget.TextView)field(screen,"mapSubtitle")).getText().toString();
        assertTrue(status,status.contains("1 partial"));
        assertTrue(status,map.hasRailSections());
        assertEquals("train",JourneyFilters.FILTER_VALUES[((JourneyFilters)field(screen,"displayedFilters")).mode]);
        int[] purple={0};
        runner.runOnMainSync(()->{
            int width=map.getWidth(),height=map.getHeight();
            var image=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888);
            map.draw(new android.graphics.Canvas(image));
            int[] pixels=new int[width];
            for(int y=0;y<height;y++){
                image.getPixels(pixels,0,width,0,y,width,1);
                for(int pixel:pixels)if(pixel==MapLayerPreferences.Layer.RAIL.color)purple[0]++;
            }
            image.recycle();
        });
        assertTrue("Visible rail pixels "+purple[0],purple[0]>0);
        assertArrayEquals(original,java.nio.file.Files.readAllBytes(file.toPath()));
        assertNull(RailwayTrialWorker.currentRoute(app,"history"));
    }

    @Test public void nationalDisplay() throws Exception {
        assertEquals(354,version());
        // Synthetic observations sampled from packaged public track geometry (© OpenStreetMap contributors).
        var points=new JSONArray("[[-4.325878,55.882721],[-4.324565,55.882661],[-4.322776,55.882391],[-4.318957,55.881661],[-4.317316,55.881313],[-4.315575,55.880601],[-4.314621,55.879884],[-4.314142,55.87922],[-4.313873,55.878285],[-4.313986,55.876994],[-4.313951,55.875648],[-4.312273,55.873627]]");
        var journey=new JSONObject().put("mode","train")
                .put("source",new JSONObject().put("type","timeline_import"))
                .put("route_geometry",new JSONObject().put("type","LineString").put("coordinates",points));
        var display=new TimelineRailSections(ctx);
        var path=display.project(journey);
        // Verify the physical span and alignment, independent of edge subdivision.
        var data=java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(path));
        double metres=0;
        while (data.hasRemaining()) {
            double lon=data.getInt()/1e6,lat=data.getInt()/1e6;
            double lon2=data.getInt()/1e6,lat2=data.getInt()/1e6;
            assertTrue(lon>=-4.327 && lon<=-4.311 && lat>55.872 && lat<55.884);
            assertTrue(lon2>=-4.327 && lon2<=-4.311 && lat2>55.872 && lat2<55.884);
            var a=RailwayProjection.fix(lon,lat,0,0);
            var b=RailwayProjection.fix(lon2,lat2,0,0);
            metres+=Math.hypot(a.x()-b.x(),a.y()-b.y());
        }
        var report=new android.os.Bundle();
        report.putString("stream","National graph display metres="+metres+" edges="+data.position()/16);
        runner.sendStatus(0,report);
        assertTrue("Expected 1.3 km or more along the 1.52 km fixture, got "+metres+" m",metres>=1300 && metres<=1530);
        assertTrue(new RailGeometry.Layer(500).add(path));
        assertEquals(path,display.project(journey));
        assertFalse(journey.has("railway_distance"));
    }

    // Exercise the actual graph packed in the signed app, using public station data only.
    @Test public void adjacentStationReplay() throws Exception {
        assertEquals(354,version());
        RailStationCatalog cat;
        try(var in=ctx.getAssets().open("rail-stations/stations.csv")) {
            cat=RailStationCatalog.read(new InputStreamReader(in,"UTF-8"));
        }
        var graph=NationalRailwayCatalogue.displayGraph(ctx);
        var data=new RailExplorer(cat,graph);
        var at=java.time.Instant.parse("2026-01-01T10:00:00Z");
        try(var db=NationalRailwayCatalogue.open(ctx,()->false)) {
            db.linkPlatforms(data);
            String[][] pairs={{"KGX","STP"},{"STP","KGX"},{"WAT","WAE"},{"WAE","WAT"},{"NFL","EBD"},{"EBD","NFL"}};
            for(String[] pair:pairs) for(boolean out:new boolean[]{true,false}) {
                var home=data.directory.get(pair[0]).station;
                var other=data.directory.get(pair[1]).station;
                var centre=RailwayProjection.fix(home.longitude,home.latitude,0,0);
                String id="synthetic-"+pair[0]+out;
                var mid=new JSONArray().put((home.longitude+other.longitude)/2).put((home.latitude+other.latitude)/2);
                var away=new JSONArray().put(-1.093).put(53.958);
                var points=new JSONArray().put(out?mid:away).put(out?away:mid);
                var row=new JSONObject().put("mode","train").put("journey_id",id)
                        .put("route_geometry",new JSONObject().put("coordinates",points))
                        .put("started_at",at.toString()).put("ended_at",at.plusSeconds(7000).toString());
                var choices=RailVisits.options(row,cat);
                choices.removeIf(c->c.boarding()!=out);
                assertTrue(id,choices.size()>=2);
                var wanted=choices.stream().filter(c->home.code.equals(c.code())).findFirst().get();
                boolean found=false;
                search: for(var s:db.stations(centre,110)) {
                    for(var first:db.adjacent(s.node())) {
                        var a=first.edge();
                        long next=a.a()==s.node()?a.b():a.a();
                        for(var second:db.adjacent(next)) {
                            var b=second.edge();
                            if(a.id()==b.id()) continue;
                            var geom=new RailGeometry(2);
                            if(out) {
                                geom.append(a,a.a()==s.node());
                                geom.append(b,b.a()==next);
                            } else {
                                geom.append(b,b.b()==next);
                                geom.append(a,a.b()==s.node());
                            }
                            data.sections(id,at,new JSONObject().put("track_e6",geom.encode()));
                            if(!data.supported(id,wanted)) continue;
                            int before=data.automatic;
                            RailCollection.resolve(new RailCollection(1),data,RailVisits.store(ctx),id,at,choices);
                            assertEquals(id,before+1,data.automatic);
                            assertTrue(id,data.directory.get(home.code).visits.stream().anyMatch(e->id.equals(e.journey())));
                            assertFalse(id,data.directory.get(other.code).visits.stream().anyMatch(e->id.equals(e.journey())));
                            found=true;
                            break search;
                        }
                    }
                }
                assertTrue("Connected station evidence "+id,found);
            }
        }
        assertTrue(RailChallenges.stations(data.directory).stream().anyMatch(a->a.key().equals("icon-KGX") && a.done()==1));
    }
}
