package com.roadprints.capture;

import static org.junit.Assert.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.junit.Test;

public class TimelineNationalRailTest {
    private static RailwayMatcher.Fix fix(int offset) {
        return new RailwayMatcher.Fix(500000+offset,5700000,0,0);
    }

    private static NationalRailSections graph(boolean gap,boolean alternative) {
        var g=new NationalRailSections(alternative?14:12,()->false);
        for (int i=0;i<12;i++) {
            g.add(gap && i==6?100:i,i+1,500000+100*i,5700000,500100+100*i,5700000);
        }
        if (alternative) {
            g.add(1,90,500100,5700000,500300,5700100);
            g.add(90,5,500300,5700100,500500,5700000);
        }
        g.index();
        return g;
    }

    @Test public void noStationOrSyntheticTimingNeededForDisplay() {
        var g=graph(false,false);
        var points=new ArrayList<>(List.of(fix(50),fix(550),fix(1150)));
        var bytes=Base64.getDecoder().decode(g.project(points));
        assertEquals(10*16,bytes.length);
        Collections.reverse(points);
        var reversed=Base64.getDecoder().decode(g.project(points));
        assertEquals(bytes.length,reversed.length);
        for (int i=0;i<bytes.length;i++)
            assertEquals(bytes[i],reversed[bytes.length-8-(i/8)*8+i%8]);
    }

    @Test public void nearbySamplesDoNotChangeCoverageOnReverseReplay() {
        var g=graph(false,false);
        var points=new ArrayList<>(List.of(fix(75),fix(115),fix(550),fix(1075),fix(1115)));
        byte[] forward=Base64.getDecoder().decode(g.project(points));
        Collections.reverse(points);
        byte[] back=Base64.getDecoder().decode(g.project(points));
        assertEquals(9*16,forward.length);
        assertEquals(forward.length,back.length);
        for (int i=0;i<forward.length;i++)
            assertEquals(forward[i],back[back.length-8-(i/8)*8+i%8]);
    }

    @Test public void noBridgeAcrossCoincidentDisconnectedNodesOrCompetingBranch() {
        var points=List.of(fix(50),fix(550),fix(1150));
        assertEquals("",graph(true,false).project(points));
        assertEquals("",graph(false,true).project(points));
    }

    @Test public void requireThreeOrderedWitnessesAndRespectBarriers() {
        var g=graph(false,false);
        assertEquals("",g.project(List.of(fix(50),fix(1150))));
        assertEquals("",g.project(List.of(fix(50),fix(550),fix(50))));
        assertEquals("",g.project(Arrays.asList(fix(50),fix(550),null,fix(1150))));
        assertEquals("",g.project(List.of(fix(50),fix(550),fix(1900))));
    }

    @Test(expected=CancellationException.class) public void cancellationStopsIndexLoad() {
        new NationalRailSections(1,()->true).add(1,2,500000,5700000,500100,5700000);
    }
}
