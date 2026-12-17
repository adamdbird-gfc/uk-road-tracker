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
        assertEquals(329,version());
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
            // Additional public pavement ways 732964444, 1456278175, 1433257045, 987369020, 1347180779, 1339109443, 1451971435, 1451971437
            "[[-0.111524,51.5137012],[-0.1114942,51.513704],[-0.1111671,51.5137473],[-0.110965,51.5137741],[-0.1108848,51.5137876],[-0.1104408,51.5138625],[-0.1100764,51.5139287],[-0.1096158,51.5140258],[-0.1095767,51.5140336],[-0.1094137,51.5140659],[-0.1092696,51.5140819],[-0.1092072,51.5140863],[-0.1084755,51.5141377],[-0.1083405,51.5141411],[-0.1079976,51.5141497]]",
            "[[-0.111647,51.5138152],[-0.1112069,51.5138747],[-0.1111433,51.5138948],[-0.1111164,51.5139033]]",
            "[[-0.1130691,51.5132513],[-0.113144,51.5132189],[-0.1132201,51.5131645],[-0.113277,51.5131199]]",
            "[[0.3685077,51.4406868],[0.3684986,51.4406512],[0.3684874,51.4406177],[0.3684955,51.4406019],[0.368464,51.4405981],[0.3683996,51.4405762],[0.3683299,51.4405525],[0.3683095,51.4405651],[0.3682343,51.440593],[0.3681368,51.4406266],[0.3680331,51.4406507],[0.3677338,51.4407072],[0.367652,51.4407222],[0.3675584,51.4407438],[0.3674446,51.4407729],[0.367347,51.4408046],[0.3671987,51.4408432],[0.3670757,51.4408699],[0.3669425,51.4408933],[0.3668033,51.4409104],[0.3666956,51.4409193],[0.3665726,51.4409218],[0.3664272,51.440925],[0.3662423,51.4409319],[0.3660735,51.4409383],[0.3658672,51.4409535],[0.3657127,51.4409655],[0.3656182,51.4409731],[0.3655867,51.4409731],[0.3655593,51.4409611],[0.3655491,51.440944],[0.3655455,51.440937],[0.3655382,51.4409198],[0.3655404,51.4409071],[0.3655594,51.4408927],[0.3655776,51.4408875]]",
            "[[0.3646356,51.4406261],[0.3646439,51.4406249],[0.3646612,51.4406225],[0.3646801,51.4406208],[0.3649716,51.4405978],[0.365293,51.4405743],[0.3655034,51.4405588],[0.3657771,51.4405388],[0.3659947,51.440523],[0.3662928,51.4405027],[0.3665062,51.4404866],[0.36699,51.4404511],[0.3674129,51.4404196],[0.3677033,51.4403988],[0.3678087,51.4403912],[0.368054,51.4403737],[0.3681753,51.4403667],[0.3681784,51.4403667],[0.3681816,51.4403672],[0.3681849,51.4403681],[0.3681877,51.4403694],[0.3681968,51.4403768],[0.3682604,51.4404385],[0.3683295,51.4405063],[0.368333,51.4405103],[0.3683356,51.4405141],[0.3683365,51.4405172],[0.3683365,51.4405206],[0.368335,51.4405251],[0.3683299,51.4405525]]",
            "[[0.3697759,51.4400449],[0.3697953,51.4402289],[0.3698099,51.4403253],[0.3698254,51.4404342],[0.3698327,51.4404854],[0.369848,51.4406079],[0.3698492,51.4406105],[0.3698511,51.4406127],[0.3698542,51.4406149],[0.369987,51.4406883],[0.3699901,51.4406905],[0.3699923,51.4406939],[0.3699941,51.4406972],[0.3700025,51.4407689],[0.3700066,51.4407881],[0.3700272,51.4408665]]",
            "[[0.3674173,51.4321188],[0.3674042,51.4321198],[0.3673987,51.4321206],[0.3673932,51.4321221],[0.3673797,51.4321271],[0.3673724,51.4321286],[0.3673632,51.4321301],[0.3673412,51.4321336],[0.3673351,51.4321351],[0.3673302,51.4321378],[0.3673253,51.4321423],[0.3673131,51.4321602],[0.3673094,51.4321694],[0.3673094,51.4321766],[0.3673131,51.4322033],[0.3673156,51.4322067],[0.3673204,51.4322098],[0.367348,51.4322155],[0.3673693,51.4322178],[0.3673938,51.4322174],[0.3676585,51.4322029],[0.368309,51.4321688],[0.368644,51.4321493],[0.3689938,51.4321328],[0.3690011,51.4321328],[0.3690073,51.432134],[0.3690103,51.4321374],[0.369058,51.4322491],[0.3691778,51.4325464],[0.3693213,51.4328963]]",
            "[[0.3695261,51.4330654],[0.3695432,51.4331353],[0.3695481,51.433155],[0.3695555,51.4332009],[0.3695585,51.433219],[0.3695829,51.4333724],[0.3696159,51.4335584],[0.3696239,51.4336176],[0.3696299,51.4336713],[0.3696317,51.4336759],[0.3696348,51.4336793],[0.3696409,51.4336823],[0.3696483,51.4336842],[0.3696562,51.4336861],[0.3696617,51.4336869],[0.3696703,51.4336861],[0.3696898,51.4336827],[0.3702496,51.4335332],[0.3705639,51.433454],[0.3706954,51.433423],[0.3707467,51.4334128],[0.3707864,51.4334067],[0.3708665,51.4333968],[0.3709552,51.4333876],[0.3710444,51.4333838],[0.3713003,51.4333781],[0.3715504,51.4333712],[0.3715571,51.4333701],[0.3715632,51.4333678],[0.3715681,51.4333647],[0.3716714,51.4332489],[0.3717449,51.4331657],[0.3717803,51.4331203],[0.371792,51.4331021],[0.3718017,51.4330777],[0.3718072,51.4330517],[0.3718097,51.4330193],[0.3718091,51.4329915],[0.371806,51.432966],[0.3717938,51.4329111],[0.3717791,51.4328654],[0.3717296,51.4326762],[0.3717235,51.4326453],[0.3717229,51.4326206],[0.3717241,51.4325664],[0.3717265,51.4325204],[0.3717278,51.4325128],[0.3717296,51.4325063],[0.3717339,51.4324948],[0.3717409,51.4324789],[0.3717577,51.4324411],[0.3717608,51.4324361],[0.371792,51.4323988],[0.3718182,51.4323729],[0.3718519,51.4323428],[0.3719232,51.4322894],[0.3719764,51.4322456],[0.3720039,51.4322205],[0.3720247,51.4321938],[0.3720406,51.4321671],[0.3720504,51.4321465],[0.3720571,51.4321263],[0.3720644,51.4320883],[0.3720705,51.4320457],[0.3720699,51.4320239],[0.3720675,51.4320117],[0.3720644,51.4320045],[0.3720571,51.4319965],[0.3720381,51.4319805],[0.3720253,51.4319721],[0.3720045,51.4319626],[0.371988,51.431958],[0.3719715,51.4319549],[0.3719501,51.4319546],[0.3719116,51.4319553],[0.3719061,51.4319557],[0.3718993,51.4319568],[0.3718792,51.4319641],[0.3715019,51.4321082],[0.3712216,51.4322183],[0.3709306,51.4323361],[0.3703683,51.4325764],[0.3699472,51.4327579],[0.3698409,51.432803],[0.3697599,51.4328373],[0.3697348,51.4328514],[0.3696428,51.4329054],[0.3695793,51.4329461],[0.3695603,51.4329606],[0.3695505,51.4329701],[0.3695395,51.4329835],[0.3695328,51.4329949],[0.3695279,51.4330075],[0.3695236,51.433025],[0.3695224,51.4330353],[0.3695236,51.4330483],[0.3695261,51.4330654]]"};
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
        long start=android.os.SystemClock.elapsedRealtime();
        MapActivity activity=open();
        RoutePreviewView map=(RoutePreviewView)field(activity,"mapView");
        MapActivity.MapRoutes drawn=(MapActivity.MapRoutes)field(activity,"displayedRoutes");
        android.util.Log.i("ParityFrame","version="+build+" firstMs="+(android.os.SystemClock.elapsedRealtime()-start)+" lines="+drawn.localRoadSegments.size()+" mm="+drawn.localRoadMillimetres+
            " lab="+field(drawn,"labSources")+" pending="+field(drawn,"labPending")+
            " heapMiB="+((Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())>>20));
        android.view.ViewGroup frame=(android.view.ViewGroup)field(activity,"mapFrame");
        android.util.LruCache<String,android.graphics.Bitmap> tiles=(android.util.LruCache<String,android.graphics.Bitmap>)field(map,"tileBitmaps");
        android.graphics.Bitmap neutral=android.graphics.Bitmap.createBitmap(1,1,android.graphics.Bitmap.Config.ARGB_8888);
        double[][] views={{.36784,51.44067},{.36955,51.43295},{-.11055,51.51397},{.2881144,51.45042},{-.5510409,51.49532},
            {-.113,51.51336},{-.10416,51.51254},{.36688,51.43634},{.36847,51.43985},{-.12214,51.51023},{.36945,51.44028}};
        for(int index=0;index<views.length;index++){
        double[] view=views[index];
        runner.runOnMainSync(()->{
            for(int child=0;child<frame.getChildCount();child++){
                android.view.View panel=frame.getChildAt(child);
                if(panel!=map)panel.setVisibility(android.view.View.INVISIBLE);
            }
            map.setOverviewLoading(false);
            // Keep the offline tile warning out of the centre. One transparent
            // tile in the test-only memory cache. No route pixels changed.
            int n=1<<17;
            int x=(int)((view[0]+180)/360*n);
            int y=(int)((1-Math.log(Math.tan(Math.PI/4+Math.toRadians(view[1])/2))/Math.PI)/2*n);
            tiles.put("17/"+x+"/"+y,neutral);
            map.restoreCameraState(view[0],view[1],17);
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
        if(build==331){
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
        assertEquals(331,version());
        checkCompact();
        MapActivity screen=open();
        MapActivity.MapRoutes routes=(MapActivity.MapRoutes)field(screen,"displayedRoutes");
        assertEquals("integrated sources",1,field(routes,"labSources"));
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
        assertEquals(332,version());
        archive();
        MapActivity.MapRoutes routes=(MapActivity.MapRoutes)field(open(),"displayedRoutes");
        assertFalse(routes.localRoadSegments.isEmpty());
        assertTrue((int)field(routes,"labSources")>=1);
        archive();
    }
}
