package com.roadprints.capture;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class R511Test {
    static String geometry(R511Ledger ledger) throws Exception {
        StringBuilder result=new StringBuilder();
        java.util.List<LocalRoadCoverage.Line> lines=new java.util.ArrayList<>();
        ledger.sections(null,true,section->{
            lines.addAll(section.lines);
            for(LocalRoadCoverage.Line line:section.lines)
                result.append(section.id).append('/').append(line.interval().start()).append('/').append(line.interval().end()).append(';');
        });
        draw(lines,null);
        return result.toString();
    }
    static void draw(java.util.List<LocalRoadCoverage.Line> lines,R511Ledger.Detail type){
        LocalRoadLayer layer=new LocalRoadLayer(lines);
        assertEquals(lines.isEmpty(),layer.isEmpty());
        if(!lines.isEmpty()){
            android.graphics.Bitmap pixels=android.graphics.Bitmap.createBitmap(128,128,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Paint ink=new android.graphics.Paint();
            ink.setStrokeWidth(3);
            if(type!=null){
                ink.setPathEffect(new android.graphics.DashPathEffect(new float[]{type==R511Ledger.Detail.ACCESS?3:4,3},0));
                ink.setColor(switch(type){case ACCESS -> 0xff64748b; case PROVISIONAL -> 0xff995905; case AMBIGUOUS -> 0xff824add;});
            }
            LocalRoadCoverage.Line first=lines.get(0);
            double lon=first.longitude(false),lat=first.latitude(false);
            double x=(lon+180)/360,y=.5-MapRenderGeometry.y(lat)/(2*Math.PI*6378137);
            double scale=33554432;
            layer.draw(new android.graphics.Canvas(pixels),ink,64-x*scale,64-y*scale,scale,128,128,new float[128]);
            assertNotNull(layer.nearest(x,y,1e-8));
            boolean drawn=false;
            for(int i=60;i<=68;i++)for(int j=60;j<=68;j++)drawn|=pixels.getPixel(i,j)!=0;
            pixels.recycle();
            assertTrue(drawn);
        }
    }
    private static long used(){
        Runtime rt=Runtime.getRuntime();
        return rt.totalMemory()-rt.freeMemory();
    }
    @Test public void conflictingCacheRowsDoNotAbortMap() throws Exception {
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try(R511Ledger db=new R511Ledger(java.io.File.createTempFile("mixed",".sqlite",ctx.getCacheDir()))){
            JSONObject axis=new JSONObject().put("key","sample")
                .put("a",new JSONArray("[0.2,51.4]")).put("b",new JSONArray("[0.201,51.4]"));
            JSONObject span=new JSONObject().put("axis",axis).put("from",0).put("to",0.75);
            JSONObject data=new JSONObject().put("claims",new JSONArray().put(span));
            db.replace("lab",data);
            axis.getJSONArray("b").put(0,0.2009999999999978);
            db.replace("native",data);
            axis.getJSONArray("b").put(0,0.202);
            db.replace("different",data);
            axis.getJSONArray("b").put(0,0.2);
            db.replace("invalid",data);
            java.util.List<LocalRoadCoverage.Section> rows=new java.util.ArrayList<>();
            db.sections(java.util.Set.of("lab","native"),true,rows::add);
            assertEquals(1,rows.size());
            assertEquals(2,rows.get(0).history.size());
            assertEquals(1,rows.get(0).lines.size());
            assertEquals(0,db.degenerate);
            rows.clear();
            db.sections(null,true,rows::add);
            assertEquals(2,rows.size());
            assertEquals(1,db.variants);
            assertEquals(1,db.degenerate);
            assertNotEquals(rows.get(0).id,rows.get(1).id);
            db.replace("native",new JSONObject().put("claims",new JSONArray()));
            assertTrue(geometry(db).contains("sample/0/"));
        }
    }
    @Test public void archiveScaleDisplay()throws Exception{
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(ctx.getPackageName().endsWith(".milepostacceptance"));
        final int count=46967;
        long peak=used();
        try(R511Ledger ledger=new R511Ledger(java.io.File.createTempFile("scale",".sqlite",ctx.getCacheDir()));
            R511Surface engine=new R511Surface(ctx)){
            // Same number of local lines as the 322 owner diagnostic, two sources per interval.
            for(int i=0;i<count;i+=60){
                JSONArray batch=new JSONArray();
                for(int j=i;j<Math.min(count,i+60);j++){
                    double x=.37+(j%200)*.00001,y=51.43+(j/200)*.00001;
                    JSONObject axis=new JSONObject().put("key","test:"+j)
                        .put("a",new JSONArray().put(x).put(y))
                        .put("b",new JSONArray().put(x+.00001).put(y));
                    batch.put(new JSONObject().put("axis",axis).put("from",0).put("to",1));
                }
                JSONObject row=new JSONObject().put("claims",batch);
                ledger.replace("foot"+i,row);
                ledger.replace("repeat"+i,row);
                peak=Math.max(peak,used());
            }
            MapActivity.MapRoutes routes=new MapActivity.MapRoutes();
            ledger.sections(null,true,s->{
                assertEquals(2,s.history.size());
                routes.addLocalRoad(s);
            });
            assertEquals(count,routes.localRoadSegments.size());
            JSONObject journey=new JSONObject("{\"journey_id\":\"fixture\",\"started_at\":\"2026-11-02T12:00:00Z\",\"ended_at\":\"2026-11-02T12:05:00Z\",\"mode\":\"walking\",\"processing_status\":\"complete\",\"source\":{\"type\":\"android_activity_capture\"},\"revision\":1,\"route_geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"processing_result\":{\"status\":\"complete\",\"geojson\":{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"properties\":{}}]}}}");
            assertTrue(engine.prepare(journey,new JSONObject()).getBoolean("indexed"));
            JSONObject edits=new JSONObject().put("removed_road_ids",new JSONArray().put("name:other street"));
            journey.put("journey_corrections",edits);
            JSONArray physical=new JSONArray().put("12348729235:12348729238")
                .put(new JSONArray("[0.3669007,51.441643]")).put(new JSONArray("[0.3669697,51.4416267]"))
                .put(.25).put(.75).put("fixture").put(false).put("").put("footway");
            JSONObject input=new JSONObject().put("protectedSpans",new JSONArray().put(physical));
            JSONObject partial=engine.prepare(journey,input);
            assertTrue(partial.getBoolean("edited"));
            assertEquals(1,partial.getInt("projected"));
            JSONObject interval=partial.getJSONArray("claims").getJSONObject(0);
            assertEquals("32952084:9126475176",interval.getJSONObject("axis").getString("key"));
            assertEquals(.7240319+(.1888229-.7240319)*.25,interval.getDouble("from"),1e-7);
            assertEquals(.7240319+(.1888229-.7240319)*.75,interval.getDouble("to"),1e-7);
            edits.put("removed_road_ids",new JSONArray().put("name:clive road"));
            assertEquals(0,engine.prepare(journey,input).getInt("projected"));
            edits.put("removed_matched_segments",new JSONArray("[0]"));
            assertEquals(1,engine.prepare(journey,input).getInt("projected"));
            edits.put("removed_matched_segments",new JSONArray("[0,9000]"));
            assertEquals(0,engine.prepare(journey,input).getInt("projected"));
            edits.remove("removed_matched_segments");
            edits.put("removed_road_ids",new JSONArray().put("name:other street"));
            physical.put(0,"111:222");
            assertEquals(0,engine.prepare(journey,input).getInt("projected"));
            physical.put(0,"12348729235:12348729238");
            physical.put(1,new JSONArray("[0.3669008,51.441643]"));
            assertEquals(0,engine.prepare(journey,input).getInt("projected"));
            journey.remove("journey_corrections");
            peak=Math.max(peak,used());
            draw(routes.localRoadSegments,null);
            peak=Math.max(peak,used());
            long limit=Math.min(Runtime.getRuntime().maxMemory(),256L<<20);
            android.util.Log.i("SurfaceGate","lines="+routes.localRoadSegments.size()+" sampled_java_mib="+(peak>>20)+" limit_mib="+(limit>>20));
            assertTrue("less than 32 MiB reserve in local layer",peak+33554432<limit);
        }
    }
    @Test public void savedEditsAndSharedCoverage()throws Exception{
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(ctx.getPackageName().endsWith(".milepostacceptance"));
        JSONObject original=new JSONObject("{\"journey_id\":\"fixture\",\"started_at\":\"2026-11-02T12:00:00Z\",\"ended_at\":\"2026-11-02T12:05:00Z\",\"mode\":\"walking\",\"processing_status\":\"complete\",\"source\":{\"type\":\"android_activity_capture\"},\"revision\":1,\"route_geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"processing_result\":{\"status\":\"complete\",\"geojson\":{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"properties\":{}}]}}}");
        try(R511Surface engine=new R511Surface(ctx);
            R511Ledger ledger=new R511Ledger(java.io.File.createTempFile("test511",".sqlite",ctx.getCacheDir()))){
            for(String id:new String[]{"fixture","shared"}){
                JourneyStore.save(ctx,original.put("journey_id",id));
                ledger.replace(id,engine.prepare(R511Contributions.readOnly(JourneyStore.archiveFile(ctx,id)),new JSONObject()));
            }
            String before=geometry(ledger);
            assertTrue(before.contains("32959605:32959606/0/"));
            long version=JourneyStore.mapRevision(ctx);
            JSONObject changed=JourneyStore.get(ctx,"fixture");
            changed.put("journey_corrections",new JSONObject().put("removed_matched_segments",new JSONArray("[0]")));
            JourneyStore.save(ctx,changed);
            assertTrue(JourneyStore.mapRevision(ctx)!=version);
            ledger.replace("fixture",engine.prepare(JourneyStore.get(ctx,"fixture"),new JSONObject()));
            assertEquals(before,geometry(ledger));
            ledger.sections(java.util.Collections.singleton("fixture"),true,
                    section->assertNotEquals("32959605:32959606",section.id));
            ledger.sections(null,true,section->{
                if(section.id.equals("32959605:32959606"))assertEquals(java.util.Collections.singleton("shared"),section.history.keySet());
            });
            JourneyStore.delete(ctx,"shared");
            ledger.replace("shared",new JSONObject().put("claims",new JSONArray()));
            String after=geometry(ledger);
            assertFalse(after.contains("32959605:32959606"));
            assertTrue(after.contains("32959606:6295552947"));
            changed.getJSONObject("journey_corrections").put("removed_matched_segments",new JSONArray("[0,1,2]"));
            JourneyStore.save(ctx,changed);
            ledger.replace("fixture",engine.prepare(JourneyStore.get(ctx,"fixture"),new JSONObject()));
            assertEquals("",geometry(ledger));
            // Only an already accepted visual interval. It can be tapped but cannot increase mileage.
            JSONObject visual=new JSONObject("{\"claims\":[{\"axis\":{\"key\":\"path-test\",\"a\":[0.2,51.4],\"b\":[0.201,51.4]},\"from\":0.25,\"to\":0.75,\"displayOnly\":true}]}");
            JSONArray link=new JSONArray("[[0.2,51.4],[0.201,51.4]]");
            visual.put("accessLinks",new JSONArray().put(link));
            JSONArray evidence=new JSONArray();
            for(String kind:new String[]{"ambiguous","provisional"})evidence.put(new JSONObject()
                    .put("coverageState",kind).put("a",link.get(0)).put("b",link.get(1)));
            visual.put("evidence",evidence);
            ledger.replace("protected",visual);
            for(R511Ledger.Detail type:R511Ledger.Detail.values()){
                java.util.List<LocalRoadCoverage.Line> detail=new java.util.ArrayList<>();
                ledger.details(null,type,section->detail.addAll(section.lines));
                assertEquals(1,detail.size());
                draw(detail,type);
            }
            assertFalse(geometry(ledger).contains("detail:"));
            assertTrue(geometry(ledger).contains("path-test"));
            ledger.sections(null,false,section->fail("display interval entered credit"));
            try{
                visual.getJSONArray("claims").getJSONObject(0).put("to",1.5);
                ledger.replace("protected",visual);
                fail("invalid interval committed");
            }catch(JSONException expected){assertTrue(geometry(ledger).contains("path-test"));}
            assertEquals(3,JourneyStore.get(ctx,"fixture").getJSONObject("journey_corrections")
                    .getJSONArray("removed_matched_segments").length());
        }
    }
}
