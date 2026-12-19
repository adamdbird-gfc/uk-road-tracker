package com.roadprints.capture;

import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class RoadShapeTest {
    private static double error(JSONArray p,JSONArray line){
        double nearest=Double.MAX_VALUE;
        for(int i=1;i<line.length();i++){
            JSONArray a=line.optJSONArray(i-1),b=line.optJSONArray(i);
            double x=(a.optDouble(0)-p.optDouble(0))*68350,y=(a.optDouble(1)-p.optDouble(1))*111195;
            double dx=(b.optDouble(0)-a.optDouble(0))*68350,dy=(b.optDouble(1)-a.optDouble(1))*111195;
            double t=Math.max(0,Math.min(1,-(x*dx+y*dy)/Math.max(1e-12,dx*dx+dy*dy)));
            nearest=Math.min(nearest,Math.hypot(x+t*dx,y+t*dy));
        }
        return nearest;
    }

    @Test public void bedfordRoundaboutUsesCatalogueBendsOnBothLayers() throws Exception {
        ARoadProgressCalculator calc=new ARoadProgressCalculator(RuntimeEnvironment.getApplication(),false);
        ARoadProgressCalculator.Road road=new ARoadProgressCalculator.Road("GB:A600","A600","GB");
        JSONArray source;
        try(java.io.InputStream in=RuntimeEnvironment.getApplication().getAssets().open("GB-A600.json")){
            source=new org.json.JSONObject(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getJSONArray("paths");
        }
        for(boolean green:new boolean[]{false,true}){
            if(green)for(int i=0;i<10000;i++)road.covered.add(i);
            int count=road.covered.size();
            assertTrue(calc.populateMapSections(road));
            assertEquals(count,road.covered.size());
            MapActivity.MapRoutes output=new MapActivity.MapRoutes();
            MapActivity.appendARoadSections(output,green?road.coveredMapSections:road.incompleteMapSections,green);
            double worst=0,old=0;
            int bends=0;
            for(int i=0;i<source.length();i++){
                JSONArray path=source.getJSONArray(i);
                JSONArray a=path.getJSONArray(0),b=path.getJSONArray(path.length()-1);
                if(Math.abs(a.getDouble(0)+.4495)>.0005||Math.abs(a.getDouble(1)-52.11975)>.00032
                    ||Math.abs(b.getDouble(0)+.4495)>.0005||Math.abs(b.getDouble(1)-52.11975)>.00032)continue;
                JSONArray chord=new JSONArray().put(a).put(b);
                bends++;
                for(int j=0;j<path.length();j++){
                    JSONArray point=path.getJSONArray(j);
                    double best=Double.MAX_VALUE;
                    for(JSONArray line:green?output.coveredARoadSections:output.incompleteARoadSections)
                        best=Math.min(best,error(point,line));
                    worst=Math.max(worst,best);
                    old=Math.max(old,error(point,chord));
                }
            }
            System.out.println("Bedford green="+green+" paths="+bends+" chord="+old+" display="+worst);
            assertTrue(bends>=4);
            assertTrue(old>5);
            assertTrue(worst<0.9);
        }
    }

    @Test public void preserveCornersAndDoNotJoinSeparateRoads()throws Exception{
        JSONArray curve=new JSONArray("[[0,52],[0.0001,52.00005],[0.0002,52]]");
        assertEquals(3,RoadShape.detailed(curve).length());
        assertEquals(2,RoadShape.detailed(new JSONArray("[[0,52],[0.0001,52],[0.0002,52]]")).length());
        MapActivity.MapRoutes out=new MapActivity.MapRoutes();
        out.coveredARoadPoints=119998;
        MapActivity.appendARoadSections(out,java.util.Collections.singletonList(curve),true);
        assertEquals(2,out.extraCovered.edges());
        assertEquals(0,out.extraCovered.held);
        assertTrue(out.coveredARoadSections.isEmpty());
    }
}
