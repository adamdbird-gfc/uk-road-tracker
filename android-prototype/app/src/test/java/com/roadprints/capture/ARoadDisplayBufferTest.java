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
        ARoadDisplayBuffer buffer = new ARoadDisplayBuffer(300);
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
        ARoadDisplayBuffer buffer = new ARoadDisplayBuffer(1);
        buffer.add(line(.1,.2).put(new JSONArray().put(.3).put(51)));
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
}
