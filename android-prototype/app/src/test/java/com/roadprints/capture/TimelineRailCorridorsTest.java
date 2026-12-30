package com.roadprints.capture;

import java.time.Instant;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class TimelineRailCorridorsTest {
    @Test public void overlappingAxesAndBranchesAreOrderIndependent() {
        var c=new RailCorridors(new int[]{0,2,4,5,6},new int[]{0,1,1,2,0,3},new int[]{100,200,300,400});
        c.credit(0);
        c.credit(2);
        c.credit(0);
        assertEquals(300,c.covered);
        assertFalse(c.full(1));
        c.credit(1);
        assertEquals(600,c.covered);
        c.credit(3);
        assertEquals(c.total,c.covered);
    }

    @Test public void packagedIndexHasOneDenominatorAndRejectsWrongReference() throws Exception {
        var assets=RuntimeEnvironment.getApplication().getAssets();
        var c=RailCorridors.read(assets.open("railway/corridors-v1.gzip"),RailCorridors.SOURCE);
        // National edge IDs are one-based. Opposite running lines on the Midland and HS1 controls.
        for(int[] pair:new int[][]{{246771,18320},{179166,132009}}) {
            c.credit(pair[0]-1);
            long first=c.covered;
            assertTrue(c.full(pair[1]-1));
            c.credit(pair[1]-1);
            assertEquals(first,c.covered);
        }
        for(int i=0;i<400969;i++) c.credit(i);
        c.settle();
        c.settle();
        assertEquals(14965555473L,c.total);
        assertEquals(529203180L,c.held);
        assertEquals(c.total,c.covered);
        try {
            RailCorridors.read(assets.open("railway/corridors-v1.gzip"),"wrong");
            fail();
        } catch(java.io.IOException expected) {}
    }

    @Test public void additionalParallelEvidenceCannotReduceEarnedMileage() throws Exception {
        var assets=RuntimeEnvironment.getApplication().getAssets();
        var c=RailCorridors.read(assets.open("railway/corridors-v1.gzip"),RailCorridors.SOURCE);
        // One short interval competes with parts of several already-seen edges.
        // Charging every pair separately used to remove 7,826 mm at the last step.
        for(int id:new int[]{377576,28168,358714,377575,378533}) {
            long before=c.covered;
            c.credit(id-1);
            c.settle();
            assertTrue(c.covered>=before);
        }
        var reversed=RailCorridors.read(assets.open("railway/corridors-v1.gzip"),RailCorridors.SOURCE);
        for(int id:new int[]{378533,377575,358714,28168,377576}) reversed.credit(id-1);
        reversed.settle();
        assertEquals(c.covered,reversed.covered);
    }

    @Test public void sameTunnelSharesOnlyItsOverlapAndDifferentLevelsRemainIndependent() throws Exception {
        var assets=RuntimeEnvironment.getApplication().getAssets();
        var c=RailCorridors.read(assets.open("railway/corridors-v1.gzip"),RailCorridors.SOURCE);
        c.credit(27364-1);
        c.credit(132210-1);
        c.settle();
        assertEquals(342926L,c.held);
        assertEquals(345304L,c.covered);
        // Public line reference alone cannot merge a platform on a different level.
        c.credit(148221-1);
        c.credit(154117-1);
        c.settle();
        assertEquals(342926L,c.held);
    }

    @Test public void partialRequiresRealJunctionAndOnlyOuterPlatformsAreVisitEvidence() throws Exception {
        var fix=RailwayProjection.fix(-1,52,0,0);
        double x=fix.x(),y=fix.y();
        var path=new RailGeometry(2);
        for(int i=0;i<2;i++) path.append(new RailwayMatcher.Edge(i,i,i+1,
                x+100*i,y,x+100*i+100,y,100,"",true),true);
        var projection=new JSONObject().put("track_e6",path.encode());
        for(boolean connected:new boolean[]{false,true}) {
            var graph=new NationalRailSections(2,()->false);
            graph.add(1,2,x,y,x+100,y);
            graph.add(connected?2:4,3,x+100,y,x+200,y);
            graph.index();
            var catalog=new RailStationCatalog();
            catalog.stations.add(new RailStationCatalog.Station("AAA","Start",52,-1));
            catalog.stations.add(new RailStationCatalog.Station("BBB","Middle",52,-1));
            var explorer=new RailExplorer(catalog,graph);
            explorer.attach("Start",x,y,x,y,false);
            explorer.attach("Middle",x,y,x+100,y,false);
            explorer.corridors=new RailCorridors(new int[]{0,1,2},new int[]{0,1},new int[]{100000,100000});
            explorer.sections("leg",Instant.EPOCH,projection);
            var candidate=new RailVisits.Candidate("from:leg","e","AAA","Start",true);
            explorer.decide("leg",Instant.EPOCH,candidate,false,true);
            assertEquals(0,explorer.automatic);
            explorer.decide("leg",Instant.EPOCH,candidate,false,false);
            assertEquals(connected?1:0,explorer.automatic);
            assertEquals(connected?200000:0,explorer.corridors.covered);
            assertEquals(connected?1:0,explorer.directory.get("BBB").passes.size());
            assertTrue(explorer.directory.get("BBB").visits.isEmpty());
        }
    }

    @Test public void boundaryCanReachPlatformOnlyAlongConnectedTrack() {
        var origin=RailwayProjection.fix(-1,52,0,0);
        double x=origin.x(),y=origin.y();
        var g=new NationalRailSections(3,()->false);
        g.add(1,2,x,y,x+100,y);
        g.add(2,3,x+100,y,x+150,y);
        g.add(4,5,x,y+2,x+150,y+2);
        g.index();
        var nodes=new java.util.HashMap<Integer,String>();
        nodes.put(g.platformNode(x+150,y+2),"ABC");
        assertNull(g.endpointStation(0,origin,nodes,250));
        nodes.put(g.platformNode(x+150,y),"DEF");
        assertEquals("DEF",g.endpointStation(0,origin,nodes,250));
        assertNull(g.endpointStation(0,origin,nodes,130));
        nodes.put(g.platformNode(x+100,y),"GHI");
        assertNull(g.endpointStation(0,origin,nodes,250));
    }

    @Test public void exactThousandMilesAndRetrospectiveRemoval() {
        for(long mm:new long[]{1609343999L,1609344000L,0L}) {
            var summary=new RailStationProgress.Summary(2609,0,0,0,0,0,"","","",mm,2000000000L,0,0);
            assertEquals(6,summary.awards().size());
            assertEquals(mm>=1609344000L,summary.awards().get(5).unlocked);
        }
    }
}
