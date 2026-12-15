package com.roadprints.capture;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class R511Test {
    static String geometry(R511Ledger ledger) {
        StringBuilder result=new StringBuilder();
        ledger.stream((key,x,y,u,v,l,h)->result.append(key).append('/').append(l).append('/').append(h).append(';'));
        return result.toString();
    }
    @Test public void savedEditsAndSharedCoverage()throws Exception{
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(ctx.getPackageName().endsWith(".milepostacceptance"));
        JSONObject original=new JSONObject("{\"journey_id\":\"fixture\",\"started_at\":\"2026-11-02T12:00:00Z\",\"ended_at\":\"2026-11-02T12:05:00Z\",\"mode\":\"walking\",\"processing_status\":\"complete\",\"source\":{\"type\":\"android_activity_capture\"},\"revision\":1,\"route_geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"processing_result\":{\"status\":\"complete\",\"geojson\":{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[0.3704614,51.4308652],[0.3701396,51.4316605],[0.3701358,51.4316709],[0.370036,51.43191]]},\"properties\":{}}]}}}");
        try(R511Surface engine=new R511Surface(ctx);
            R511Ledger ledger=new R511Ledger(new java.io.File(ctx.getCacheDir(),"test511.sqlite"))){
            for(String id:new String[]{"fixture","shared"}){
                JourneyStore.save(ctx,original.put("journey_id",id));
                ledger.replace(id,engine.prepare(JourneyStore.get(ctx,id),new JSONObject()));
            }
            String before=geometry(ledger);
            assertTrue(before.contains("32959605:32959606/0.0/1.0"));
            long version=JourneyStore.mapRevision(ctx);
            JSONObject changed=JourneyStore.get(ctx,"fixture");
            changed.put("journey_corrections",new JSONObject().put("removed_matched_segments",new JSONArray("[0]")));
            JourneyStore.save(ctx,changed);
            assertTrue(JourneyStore.mapRevision(ctx)!=version);
            ledger.replace("fixture",engine.prepare(JourneyStore.get(ctx,"fixture"),new JSONObject()));
            assertEquals(before,geometry(ledger));
            JourneyStore.delete(ctx,"shared");
            ledger.replace("shared",new JSONObject().put("claims",new JSONArray()));
            String after=geometry(ledger);
            assertFalse(after.contains("32959605:32959606"));
            assertTrue(after.contains("32959606:6295552947"));
            changed.getJSONObject("journey_corrections").put("removed_matched_segments",new JSONArray("[0,1,2]"));
            JourneyStore.save(ctx,changed);
            ledger.replace("fixture",engine.prepare(JourneyStore.get(ctx,"fixture"),new JSONObject()));
            assertEquals("",geometry(ledger));
        }
    }
}
