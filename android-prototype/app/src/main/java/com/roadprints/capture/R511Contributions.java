package com.roadprints.capture;

import static com.roadprints.capture.LocalRoadNetwork.*;
import android.content.Context;
import java.io.*;
import java.util.*;
import org.json.*;

/** Single input adapter for the walking layer. No edits to the journey archive.
 * Native accepted interval rows are inputs only, never a second drawn surface. */
final class R511Contributions {
    // JourneyStore.get() can persist a best-effort schema upgrade. A display
    // rebuild must never invoke it, even for old imports without shared fields.
    static JSONObject readOnly(File source) throws Exception {
        if(source.length()>4L*1024*1024)throw new IOException("deferred input");
        JSONObject data=new JSONObject();
        try(android.util.JsonReader reader=new android.util.JsonReader(new InputStreamReader(
                new FileInputStream(source),java.nio.charset.StandardCharsets.UTF_8))){
            reader.beginObject();
            while(reader.hasNext()){
                String k=reader.nextName();
                switch(k){
                    case "capture_quality","capture_route_samples","journey_corrections","journey_id",
                         "mode","processing_result","processing_status","revision","route_geometry",
                         "source","started_at","ended_at","stops","timeline_source_evidence" ->
                            data.put(k,JourneyStore.readEvidenceValue(reader));
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
        }
        return data;
    }

    static boolean hasRoadEdits(File file)throws Exception{
        try(android.util.JsonReader in=new android.util.JsonReader(new InputStreamReader(
                new FileInputStream(file),java.nio.charset.StandardCharsets.UTF_8))){
            in.beginObject();
            while(in.hasNext()){
                if(!"journey_corrections".equals(in.nextName())){in.skipValue();continue;}
                Object edits=JourneyStore.readEvidenceValue(in);
                return edits instanceof JSONObject obj && !JourneyCorrectionUtils.savedRoadIds(obj).isEmpty();
            }
            return false;
        }
    }
    static int refresh(File source,String id,String token, LocalRoadCoverage.Prepared existing,
                        R511Surface engine,R511Ledger ledger) throws Exception {
        JSONObject journey=readOnly(source);
        if(journey==null||!id.equals(journey.getString("journey_id"))) throw new IOException("source changed");
        JSONArray rows=new JSONArray();
        append(rows,existing.spans(),null);
        append(rows,existing.majorSpans(),FootReferenceResidual.select(journey,existing));
        JSONObject metadata=new JSONObject().put("protectedSpans",rows);
        JSONObject result=engine.prepare(journey,metadata);
        synchronized(JourneyStore.class){
            if(!source.isFile()||!token.equals(JourneyStore.fileToken(source)))throw new IOException("stale source");
            boolean use=result.optBoolean("indexed")&&result.getJSONArray("claims").length()>0;
            boolean edited=result.optBoolean("edited");
            ledger.replace(id,use?result:new JSONObject().put("claims",new JSONArray()),
                edited||!use?"327/"+token:token,use);
            return use?(edited?2:1):0;
        }
    }

    private static JSONArray point(Point p)throws JSONException{
        return new JSONArray().put(ukLongitude(p)).put(ukLatitude(p));
    }
    private static void append(JSONArray rows,Map<Edge,List<Interval>> edges,Set<String> verified) throws Exception{
        for(Map.Entry<Edge,List<Interval>> entry:edges.entrySet()){
            Edge e=entry.getKey();
            if(verified!=null&&!verified.contains(e.id()))continue;
            boolean forward=e.from<e.to;
            for(Interval span:entry.getValue()){
                if(e.mm<=0||span.start()<0||span.end()>e.mm||span.end()<=span.start())
                    throw new IOException("invalid source interval");
                double l=(double)span.start()/e.mm,h=(double)span.end()/e.mm;
                rows.put(new JSONArray().put(Math.min(e.from,e.to)+":"+Math.max(e.from,e.to))
                    .put(point(forward?e.a:e.b)).put(point(forward?e.b:e.a))
                    .put(forward?l:1-h).put(forward?h:1-l).put(Long.toString(e.way)).put(verified!=null)
                    .put(e.label).put(e.footOnly?"footway":"road"));
            }
        }
    }
}
