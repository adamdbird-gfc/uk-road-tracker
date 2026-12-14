package com.roadprints.capture;

import static com.roadprints.capture.LocalRoadNetwork.*;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.json.*;
import java.util.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class FootReferenceResidualTest {
    private JSONArray pt(double x) throws Exception { return new JSONArray().put(x).put(51.0); }
    private JSONObject ref(int id,String kind) throws Exception {
        return new JSONObject().put("source_feature_id",""+id).put("source_key","osm_fixture")
                .put("reference_kind",kind).put("tags",new JSONObject().put("highway",kind));
    }
    private LocalRoadCoverage.Prepared coverage;
    private JSONObject link;
    private JSONObject journey(double end,String kind,double offset) throws Exception {
        Edge before=new Edge(1,1,2,"",ukPoint(-.001,51),ukPoint(0,51),0,true);
        Edge mid=new Edge(2,2,3,"",before.b,ukPoint(end,51),0,false);
        Edge after=new Edge(3,3,4,"",mid.b,ukPoint(end+.001,51),0,true);
        coverage=new LocalRoadCoverage.Prepared(Map.of(before,List.of(new Interval(0,before.mm)),
                after,List.of(new Interval(0,after.mm))),Map.of(mid,List.of(new Interval(0,mid.mm))),new JSONArray());
        JSONArray points=new JSONArray().put(pt(-.001)).put(pt(0)).put(pt(end)).put(pt(end+.001));
        link=ref(2,kind);
        JSONObject ev=new JSONObject().put("status","available").put("schema_version",1)
                .put("geometry_feature_index",0).put("references",new JSONArray().put(ref(1,"footway"))
                        .put(link).put(ref(3,"footway"))).put("spans",new JSONArray("[[0,1,0],[1,2,1],[2,3,2]]"));
        JSONObject feature=new JSONObject().put("geometry",new JSONObject().put("type","LineString").put("coordinates",points));
        JSONArray samples=new JSONArray();
        int n=(int)Math.ceil(end/.0001);
        for(int i=0;i<=n;i++) samples.put(new JSONArray().put(end*i/n).put(51+offset).put(4).put(1000L+i*2000L));
        return new JSONObject().put("mode","running").put("processing_status","complete")
                .put("capture_route_samples",samples).put("processing_result",new JSONObject().put("status","ok")
                .put("geojson",new JSONObject().put("features",new JSONArray().put(feature))).put("matched_path_evidence",ev));
    }
    private Set<String> project(JSONObject j) throws Exception {return FootReferenceResidual.select(j,coverage);}
    @Test public void shortConnectedTraversalAndOtherPathClasses() throws Exception {
        for(String kind:List.of("service","track","path","footway"))
            assertEquals(Set.of("osm:2:2:3"),project(journey(.00002,kind,0)));
    }
    @Test public void wrongParallelLongRouteHeld() throws Exception {
        assertTrue(project(journey(.01,"service",.0003)).isEmpty());
        assertEquals(1,project(journey(.01,"service",0)).size());
    }
    @Test public void noAccessOrDrivewaysOrSidewalks() throws Exception {
        for(String[] pair:new String[][]{{"access","private"},{"foot","no"},{"service","driveway"},{"footway","sidewalk"},{"ref","A20"}}) {
            JSONObject j=journey(.001,"service",0);
            link.getJSONObject("tags").put(pair[0],pair[1]);
            assertTrue(project(j).isEmpty());
        }
    }
    @Test public void correctionsAndGapsNeverRestored() throws Exception {
        JSONObject j=journey(.001,"track",0);
        j.put("journey_corrections",new JSONObject().put("removed_matched_segments",new JSONArray("[1]")));
        assertTrue(project(j).isEmpty());
        j.remove("journey_corrections");
        j.getJSONArray("capture_route_samples").getJSONArray(5).put(3,90000);
        assertTrue(project(j).isEmpty());
    }
    @Test public void disconnectedOrPartiallyExcludedLinkHeld() throws Exception {
        JSONObject j=journey(.001,"service",0);
        Edge e=coverage.majorSpans().keySet().iterator().next();
        coverage=new LocalRoadCoverage.Prepared(coverage.spans(),Map.of(e,List.of(new Interval(1,e.mm))),new JSONArray());
        assertTrue(project(j).isEmpty());
        j=journey(.001,"service",0);
        coverage=new LocalRoadCoverage.Prepared(Map.of(),coverage.majorSpans(),new JSONArray());
        assertTrue(project(j).isEmpty());
    }
    @Test public void repeatedSectionUnionRetainsBothContributors() throws Exception {
        LocalRoadCoverage.Section s=new LocalRoadCoverage.Section("osm:2:2:3","",1000,pt(0),pt(.001),
                Map.of("first",new int[]{0,1000},"second",new int[]{0,1000}));
        assertEquals(1000,s.uniqueMillimetres);
        assertEquals(1,s.lines.size());
        assertEquals(2,s.history.size());
    }

    private JSONArray fix(double lon,double lat,long ms) throws Exception {
        return new JSONArray().put(lon).put(lat).put(4).put(ms);
    }
    private boolean through(JSONArray gps) throws Exception {
        JSONArray line=new JSONArray().put(pt(-.0005)).put(pt(0)).put(pt(.0005)).put(pt(.001));
        return new FootReferenceResidual.Motion(gps).through(line,0,1,2,3);
    }
    @Test public void crossingBendDoesNotNeedFixAtTheVertex() throws Exception {
        JSONArray line=new JSONArray().put(new JSONArray().put(0).put(50.9998))
                .put(pt(0)).put(pt(.0004)).put(pt(.0007));
        JSONArray gps=new JSONArray().put(fix(0,50.9999,1000)).put(fix(.00015,51,6000))
                .put(fix(.00045,51,11000));
        FootReferenceResidual.Motion m=new FootReferenceResidual.Motion(gps);
        assertFalse(m.supports(line,1,2));
        assertTrue(m.through(line,0,1,2,3));
    }
    @Test public void onlyContinuousOrderedEvidenceCanSupportThroughRoute() throws Exception {
        JSONArray gps=new JSONArray().put(fix(-.0001,51,1000)).put(fix(.0002,51,5000))
                .put(fix(.0006,51,9000));
        assertTrue(through(gps));
        assertFalse(through(new JSONArray().put(gps.get(0)).put(gps.get(2))));
        assertFalse(through(new JSONArray().put(gps.get(2)).put(gps.get(1)).put(gps.get(0))));
        gps.put(2,fix(.0006,51,45000));
        assertFalse(through(gps));
    }
    @Test public void sameEndpointsDoNotProveParallelPathOrExcursion() throws Exception {
        for(double offset:new double[]{.000075,.0004}) {
            JSONArray gps=new JSONArray().put(fix(-.0001,51,1000))
                    .put(fix(.00025,51+offset,4000)).put(fix(.0006,51,9000));
            assertFalse(through(gps));
        }
    }
    @Test public void skipUnconnectedInputsBeforeReadingFiles() throws Exception {
        journey(.00002,"service",0);
        assertTrue(FootReferenceResidual.hasAnchor(coverage));
        Edge e=new Edge(9,100,101,"",ukPoint(0,51),ukPoint(.00002,51),0,false);
        assertFalse(FootReferenceResidual.hasAnchor(new LocalRoadCoverage.Prepared(coverage.spans(),
                Map.of(e,List.of(new Interval(0,e.mm))),new JSONArray())));
    }

    @Test public void unclassifiedNeedsExplicitPermissionAndEvidence() throws Exception {
        JSONObject j=journey(.00004,"unclassified",0);
        assertTrue(project(j).isEmpty());
        link.getJSONObject("tags").put("foot","yes");
        assertEquals(Set.of("osm:2:2:3"),project(j));
        link.getJSONObject("tags").put("access","private");
        assertTrue(project(j).isEmpty());
    }

    @Test public void partialContinuationOnlyWitnessesSupportedPrefix() throws Exception {
        JSONObject j=journey(.0003,"service",0);
        JSONObject r=j.getJSONObject("processing_result");
        JSONArray line=new JSONArray().put(pt(-.001)).put(pt(0)).put(pt(.0003))
                .put(pt(.00045)).put(pt(.0003));
        r.getJSONObject("geojson").getJSONArray("features").getJSONObject(0)
                .getJSONObject("geometry").put("coordinates",line);
        JSONObject ev=r.getJSONObject("matched_path_evidence");
        ev.getJSONArray("references").put(2,ref(3,"track"));
        ev.put("spans",new JSONArray("[[0,1,0],[1,2,1],[2,4,2]]"));
        Edge mid=coverage.majorSpans().keySet().iterator().next();
        Edge after=new Edge(3,3,4,"",mid.b,ukPoint(.0006,51),0,false);
        Edge before=new Edge(1,1,2,"",ukPoint(-.001,51),mid.a,0,true);
        coverage=new LocalRoadCoverage.Prepared(Map.of(before,List.of(new Interval(0,before.mm))),
                Map.of(mid,List.of(new Interval(0,mid.mm)),after,List.of(new Interval(0,(after.mm+1)/2))),new JSONArray());
        JSONArray fixes=new JSONArray().put(fix(-.0001,51,1000)).put(fix(.00015,51,5000));
        j.put("capture_route_samples",fixes);
        assertTrue(project(j).isEmpty());
        fixes.put(fix(.00042,51,9000));
        assertEquals(Set.of(mid.id()),project(j));
        fixes.put(2,fix(.00042,51,30000));
        assertTrue(project(j).isEmpty());
    }

    @Test public void deterministicPlansHaveNoHeapInput() throws Exception {
        JSONObject j=journey(.0004,"footway",0);
        Set<String> expected=project(j);
        assertEquals(1,expected.size());
        assertEquals(expected,project(new JSONObject(j.toString())));
        assertEquals(expected,project(j));
    }
}
