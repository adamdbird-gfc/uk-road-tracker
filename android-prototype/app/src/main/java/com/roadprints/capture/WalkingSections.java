package com.roadprints.capture;

import java.util.*;
import org.json.*;

/** Independent observation intervals. Adjacent windows share one fix and no legs. */
final class WalkingSections {
    record Range(int start,int end) {}
    interface Request { JSONObject send(JSONArray points) throws Exception; }
    interface Save { void checkpoint() throws Exception; }

    static List<Range> windows(int size,List<Integer> breaks) {
        List<Range> ranges=new ArrayList<>();
        int start=0;
        for(int i=0;i<=breaks.size();i++){
            int end=(i==breaks.size()?size:breaks.get(i))-1;
            int count=Math.max(1,(end-start+69)/70);
            if(breaks.isEmpty()&&size>=6)count=Math.max(2,count);
            for(int k=0;k<count;k++)ranges.add(new Range(start+(end-start)*k/count,start+(end-start)*(k+1)/count));
            start=end+1;
        }
        return ranges;
    }

    static JSONObject match(JSONArray points,List<Integer> breaks,JSONObject attempt,Request request,Save save)throws Exception{
        String key=NcnJson.digest(new JSONArray().put(points).put(new JSONArray(breaks)));
        JSONObject progress=attempt.optJSONObject("walking_progress");
        if(progress==null||!key.equals(progress.optString("key"))){
            progress=new JSONObject().put("key",key);
            attempt.put("walking_progress",progress);
        }
        List<JSONObject> results=new ArrayList<>();
        boolean[] matched=new boolean[points.length()];
        List<Range> ranges=windows(points.length(),breaks);
        if(ranges.size()>12)throw new CaptureEvidenceFailure("Too many walking interruptions to match safely.");
        JSONArray failed=new JSONArray();
        for(int at:breaks)failed.put(new JSONObject().put("detail","moving_gps_gap")
                .put("start_point_index",at-1).put("end_point_index",at));
        for(Range range:ranges){
            int n=range.end-range.start+1;
            String id=range.start+"-"+range.end;
            JSONObject part=progress.optJSONObject(id);
            if(part==null){
                JSONArray section=new JSONArray();
                for(int i=range.start;i<=range.end;i++)section.put(points.get(i));
                try {part=request.send(section);}
                catch(MatchFailure limit){
                    // After the server cooldown, skip the exhausted interval and try
                    // untouched siblings. Never issue another request during Retry-After.
                    if(limit.status==503&&String.valueOf(limit.getMessage()).toLowerCase(Locale.ROOT).contains("walking search work limit reached")){
                        progress.put(id,new JSONObject().put("omitted","pedestrian_work_limit"));
                        save.checkpoint();
                    }
                    throw limit;
                }
                if(!WalkingMatchOutcome.recordedOnly(part,n)){
                    double distance=part.optDouble("matched_distance_m",-1),observed=0;
                    for(int i=1;i<n;i++)observed+=TimelineRoadPreparation.distance(section.getJSONObject(i-1),section.getJSONObject(i));
                    boolean complete=part.optInt("input_points")==n&&part.optInt("matched_tracepoints")==n;
                    boolean reference=part.has("matched_path_evidence")&&complete;
                    if(!(distance>0&&distance<=Math.max(observed*1.6,observed+100))
                            ||!reference&&!part.optBoolean("matched_distance_is_deduplicated")
                            ||!complete&&!WalkingMatchOutcome.verifiedPartial(part,n))
                        throw new IllegalStateException("Unverified walking section distance or point accounting");
                }
                progress.put(id,part);
                save.checkpoint();
            }
            if(part.has("omitted")||WalkingMatchOutcome.recordedOnly(part,n)){
                failed.put(new JSONObject().put("detail",part.optString("omitted","no_route_found"))
                        .put("start_point_index",range.start).put("end_point_index",range.end));
                continue;
            }
            JSONArray indices=part.optJSONArray("matched_point_indices");
            for(int i=0;i<part.getInt("matched_tracepoints");i++)
                matched[range.start+(indices==null?i:indices.getInt(i))]=true;
            JSONArray failures=part.optJSONArray("failed_sections");
            if(failures!=null)for(int k=0;k<failures.length();k++){
                JSONObject copy=new JSONObject(failures.getJSONObject(k).toString());
                for(String field:new String[]{"start_point_index","end_point_index"})
                    if(copy.has(field))copy.put(field,range.start+copy.getInt(field));
                failed.put(copy);
            }
            results.add(part);
        }
        attempt.remove("walking_progress");
        if(results.isEmpty()){
            save.checkpoint();
            throw new MatchFailure(503,"Walking sections unresolved. Recording retained.",300);
        }
        JSONObject out=TimelineRoadPreparation.merge(results);
        JSONArray yes=new JSONArray(),no=new JSONArray();
        for(int i=0;i<matched.length;i++)(matched[i]?yes:no).put(i);
        return out.put("input_points",matched.length).put("matched_tracepoints",yes.length())
                .put("matched_point_indices",yes).put("unmatched_point_indices",no)
                .put("matched_distance_is_deduplicated",true).put("failed_sections",failed)
                .put("independent_sections",ranges.size()).put("walking_partial_match",failed.length()>0||no.length()>0);
    }
}
