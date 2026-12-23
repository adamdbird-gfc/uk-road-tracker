package com.roadprints.capture;

import java.util.List;
import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;

/** Backtrack only an already confirmed vehicle transition. The last parked fix
 * is shared between legs. Never assign an unknown vehicle to a road network. */
final class VehicleDeparture {
    private VehicleDeparture() {}

    static int parked(List<FootTraceValidator.Sample> fixes, long event, int fast) {
        if (fast < 3 || fast >= fixes.size() || event <= 0) return -1;
        FootTraceValidator.Sample end = fixes.get(fast);
        if (end.time < event || end.time-event > 150000 || !usable(end) || end.speed < 6) return -1;
        long last=end.time, firstSlow=0;
        int moving=0;
        for (int i=fast-1;i>=1;i--) {
            FootTraceValidator.Sample p=fixes.get(i);
            if (p.time<event-75000) break;
            if (!usable(p) || p.time==last) continue;
            if (p.time>last || last-p.time>35000) return -1;
            if (FootTraceValidator.metres(p,end)>35*(end.time-p.time)/1000.0+50) return -1;
            last=p.time;
            if (p.speed>=2.8) moving++;
            if (p.time>event) continue;
            if (p.speed<=.65 && moving>=3 && FootTraceValidator.metres(p,end)>150) {
                if (firstSlow==0) firstSlow=p.time;
                else if (firstSlow-p.time>=7000) {
                    for (int k=i+1;k<fast;k++) if (fixes.get(k).time==firstSlow
                            && usable(fixes.get(k)) && fixes.get(k).speed<=.65
                            && FootTraceValidator.metres(p,fixes.get(k))<=30) return k;
                    return -1;
                }
            } else if (firstSlow!=0 && p.speed>1.4) break;
        }
        return -1;
    }

    private static boolean usable(FootTraceValidator.Sample p) {
        return p.time>0 && p.accuracy>0 && p.accuracy<=25 && Double.isFinite(p.speed)
                && p.speed>=0 && Math.abs(p.lat)<=90 && Math.abs(p.lon)<=180;
    }

    static int saved(JSONObject journey,List<FootTraceValidator.Sample> fixes) {
        JSONObject decisions=journey.optJSONObject("capture_decisions");
        JSONArray history=journey.optJSONArray("activity_recognition_history");
        JSONArray raw=journey.optJSONArray("raw_capture_samples");
        if (!"walking".equals(journey.optString("mode")) || !"automatic".equals(journey.optString("capture_intent"))
                || decisions==null || !"mode_change_confirmed".equals(decisions.optString("ended_reason"))
                || history==null || raw==null || fixes.size()<4) return -1;
        long event=0;
        for (int i=history.length()-1;i>=0;i--) {
            JSONObject row=history.optJSONObject(i);
            if (row==null || !row.optBoolean("entering")) continue;
            if (!"in a vehicle".equals(row.optString("activity"))) return -1;
            try { event=Instant.parse(row.optString("at_utc")).toEpochMilli(); }
            catch (RuntimeException invalid) {return -1;}
            break;
        }
        int fast=fixes.size()-1;
        FootTraceValidator.Sample end=fixes.get(fast);
        int boundary=parked(fixes,event,fast);
        if(boundary<1)return -1;
        // The recorder retains confirmation samples after the saved leg ends.
        long last=end.time;
        int count=1;
        for(int i=0;i<raw.length();i++){
            JSONArray p=raw.optJSONArray(i);
            if(p==null || p.length()<5 || p.optLong(3)<=last)continue;
            if(p.optLong(3)-end.time>60000)break;
            FootTraceValidator.Sample next=new FootTraceValidator.Sample(p.optDouble(0),p.optDouble(1),
                    p.optDouble(2),p.optLong(3),p.optDouble(4),i);
            if(!usable(next))continue;
            if(next.speed<6 || next.time-last>25000) return -1;
            last=next.time;
            double distance=FootTraceValidator.metres(end,next);
            if(distance>45*(last-end.time)/1000.0+50)return -1;
            if(++count>=3 && last-end.time>=20000 && distance>=100)return boundary;
        }
        return -1;
    }
}
