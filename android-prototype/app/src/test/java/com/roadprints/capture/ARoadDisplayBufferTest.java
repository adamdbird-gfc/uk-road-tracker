package com.roadprints.capture;

import android.graphics.Canvas;
import android.graphics.Paint;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class ARoadDisplayBufferTest {
    private JSONArray line(double a, double b) throws Exception {
        return new JSONArray().put(new JSONArray().put(a).put(51.0))
                .put(new JSONArray().put(b).put(51.0));
    }
    private double y() { return .5 - MapRenderGeometry.y(51) / (2*Math.PI*6378137); }
    private double x(double lon) { return (lon+180)/360; }

    @Test public void fullJsonListsKeepIndependentCoveredAndRemainingSections() throws Exception {
        MapActivity.MapRoutes out = new MapActivity.MapRoutes();
        JSONArray first = line(.1,.11);
        out.coveredARoadSections.addAll(Collections.nCopies(5000, first));
        out.incompleteARoadSections.addAll(Collections.nCopies(5000, first));
        MapActivity.appendARoadSections(out, Arrays.asList(line(1,1.01),line(1.02,1.03)),true);
        MapActivity.appendARoadSections(out, Collections.singletonList(line(1.01,1.02)),false);
        assertEquals(5000,out.coveredARoadSections.size());
        assertEquals(5000,out.incompleteARoadSections.size());
        assertEquals(2,out.extraCovered.edges());
        assertEquals(1,out.extraRemaining.edges());
        assertNotNull(out.extraCovered.nearest(x(1.005),y(),1e-8));
        assertNull(out.extraCovered.nearest(x(1.015),y(),1e-8));
        assertNotNull(out.extraRemaining.nearest(x(1.015),y(),1e-8));
        assertFalse(out.canCacheSnapshot());
    }

    @Test public void lastSinglePointCannotDiscardASection() throws Exception {
        MapActivity.MapRoutes out = new MapActivity.MapRoutes();
        out.coveredARoadPoints = 119999;
        MapActivity.appendARoadSections(out, Collections.singletonList(line(1,1.01)), true);
        assertEquals(1,out.extraCovered.edges());
        assertEquals(0,out.extraRemaining.edges());
    }

    @Test public void drawCullsDistantBlockAndPreservesEndpointPairs() throws Exception {
        ARoadDisplayBuffer buffer = new ARoadDisplayBuffer(512);
        for(int i=0;i<256;i++)buffer.add(line(-4,-3.9));
        buffer.add(line(1,1.01));
        buffer.add(line(1.02,1.03));
        List<Float> drawn = new ArrayList<>();
        Canvas recorder = new Canvas() {
            @Override public void drawLines(float[] points,int offset,int count,Paint paint) {
                for(int i=0;i<count;i++)drawn.add(points[offset+i]);
            }
        };
        buffer.draw(recorder,new Paint(),10-x(1)*360000,50-y()*360000,360000,60,100,new float[4]);
        assertEquals(8,drawn.size());
        assertEquals(10,drawn.get(0),.01);
        assertEquals(20,drawn.get(2),.01);
        assertEquals(30,drawn.get(4),.01);
        assertEquals(40,drawn.get(6),.01);
    }

    @Test public void holdsDoNotPartiallyAppendOrJoin() throws Exception {
        ARoadDisplayBuffer buffer = new ARoadDisplayBuffer(2);
        buffer.add(line(.1,.2).put(new JSONArray().put(.3).put(51))
                .put(new JSONArray().put(.4).put(51)));
        buffer.add(new JSONArray().put(new JSONArray()).put(new JSONArray()));
        assertEquals(0,buffer.edges());
        assertEquals(2,buffer.held);
        buffer.add(line(.1,.2));
        assertEquals(1,buffer.edges());
    }

    @Test public void canonicalReferenceAfterSaturationPreservesProgress() throws Exception {
        ARoadProgressCalculator calculator = new ARoadProgressCalculator(RuntimeEnvironment.getApplication(),false);
        ARoadProgressCalculator.Road road = new ARoadProgressCalculator.Road("GB:A256","A256","GB");
        road.referenceAvailable = true;
        road.referenceSections = 740;
        for(int i=0;i<740;i+=2) road.covered.add(i);
        double before = road.percent();
        assertTrue(calculator.populateMapSections(road));
        assertTrue(road.coveredMapSections.size()>10);
        MapActivity.MapRoutes out = new MapActivity.MapRoutes();
        out.coveredARoadSections.addAll(Collections.nCopies(5000,line(0,.1)));
        MapActivity.appendARoadSections(out,road.coveredMapSections,true);
        assertEquals(road.coveredMapSections.size(),out.extraCovered.sections);
        assertEquals(0,out.extraCovered.held);
        assertEquals(before,road.percent(),0);
        assertEquals(370,road.covered.size());
    }

    @Test public void reportedVolumeFitsWithRoomForAllHoldsAtTwoEdgesEach() throws Exception {
        ARoadDisplayBuffer b = new ARoadDisplayBuffer(ARoadDisplayBuffer.REMAINING_LIMIT);
        JSONArray pair = line(.1,.101).put(new JSONArray().put(.102).put(51));
        JSONArray single = line(.1,.101);
        // Synthetic sizing control. 49080 lines with 98304 edges, then 22554 more pairs.
        for (int i=0;i<49080;i++) b.add(i<144 ? line(.1,.101)
                .put(new JSONArray().put(.102).put(51)).put(new JSONArray().put(.103).put(51)) : pair);
        assertEquals(98304,b.edges());
        for (int i=0;i<22554;i++) b.add(pair);
        assertEquals(71634,b.sections);
        assertEquals(0,b.held);
        assertEquals(143412,b.edges());
        for(int i=0;i<50000;i++) b.add(single);
        assertTrue(b.held>0);
        assertEquals(121634,b.held+b.sections);
        assertTrue(b.coordinateBytes()<=1572864);
    }

    @Test public void penResetsAcrossBlocksAndWideJumpsAndNegativeDeltas() throws Exception {
        ARoadDisplayBuffer b = new ARoadDisplayBuffer(1024);
        JSONArray run = new JSONArray();
        for (int i=0;i<=2100;i++) run.put(new JSONArray().put(1-i*.0001).put(51+i*.0001));
        b.add(run);
        b.add(line(-3, -2.5));
        assertEquals(2101,b.edges());
        assertNull(b.nearest(x(0),y(),.00001));
        assertNotNull(b.nearest(x(-2.75),y(),1e-8));
        int[] count = {0};
        Canvas c = new Canvas(){
            @Override public void drawLines(float[] points,int offset,int n,Paint p) {
                for(int i=offset;i<offset+n;i+=4){
                    int edge=count[0]++;
                    if(edge<2100) {
                        assertEquals(1000-edge*.1,points[i],.001);
                        assertEquals(1000-(edge+1)*.1,points[i+2],.001);
                        assertTrue(points[i+3]<points[i+1]);
                    }
                }
            }
        };
        b.draw(c,new Paint(),-180000,500-y()*360000,360000,2000,1000,new float[64]);
        assertEquals(2100,count[0]);
    }

    @Test public void malformedTailRollsBackAcrossBlocks() throws Exception {
        ARoadDisplayBuffer b = new ARoadDisplayBuffer(512);
        b.add(line(1,1.001));
        JSONArray run = new JSONArray();
        for(int i=0;i<1300;i++) run.put(new JSONArray().put(-2+i*.0001).put(51));
        b.add(run.put(new JSONArray()));
        assertEquals(1,b.held);
        assertEquals(1,b.edges());
        assertEquals(4096,b.coordinateBytes());
        assertNull(b.nearest(x(-2),y(),1e-8));
        b.add(line(1.01,1.011));
        assertNotNull(b.nearest(x(1.0105),y(),1e-8));
        assertNull(b.nearest(x(1.005),y(),1e-8));
    }
}
