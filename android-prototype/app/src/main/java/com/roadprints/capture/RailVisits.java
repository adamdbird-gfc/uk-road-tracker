package com.roadprints.capture;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Endpoint candidates need independent platform evidence or a traveller decision. Never scan intermediate calls. */
final class RailVisits {
    record Candidate(String key, String evidence, String code, String name, boolean boarding) {}
    static SharedPreferences store(Context context) {
        return context.getSharedPreferences("rail-endpoint-confirmations-v1", Context.MODE_PRIVATE);
    }

    static void forget(Context context, String id) {
        store(context).edit().remove("from:"+id).remove("to:"+id).apply();
    }

    static List<Candidate> candidates(JSONObject journey, RailStationCatalog catalog) {
        var options=options(journey,catalog);
        var unique=new ArrayList<Candidate>();
        for(var c:options) if(options.stream().filter(o->o.key.equals(c.key)).count()==1) unique.add(c);
        return unique;
    }

    // Keep the legacy single-choice API conservative for callers without a station review UI.
    static List<Candidate> options(JSONObject journey, RailStationCatalog catalog) {
        List<Candidate> result = new ArrayList<>();
        if (catalog == null || journey == null || !"train".equals(journey.optString("mode"))) return result;
        String id = journey.optString("journey_id");
        JSONObject geometry = journey.optJSONObject("route_geometry");
        JSONArray points = geometry == null ? null : geometry.optJSONArray("coordinates");
        if (id.isEmpty() || points == null || points.length()<2) return result;
        JSONObject source = journey.optJSONObject("timeline_source_evidence");
        if (source != null) {
            var subtype = TimelineTransport.rail(source.optString("original_activity_type"));
            if (subtype != null && subtype != TimelineTransport.Rail.HEAVY
                    && subtype != TimelineTransport.Rail.RAIL) return result;
        }
        String start = journey.optString("started_at"), end = journey.optString("ended_at");
        try {
            if (!java.time.Instant.parse(start).isBefore(java.time.Instant.parse(end))) return result;
        } catch (java.time.DateTimeException invalid) { return result; }
        JSONArray first = points.optJSONArray(0), last = points.optJSONArray(points.length()-1);
        if (first == null || last == null) return result;
        double distance = RailStationCatalog.metres(first.optDouble(1), first.optDouble(0),
                last.optDouble(1), last.optDouble(0));
        if (!(distance > 0)) return result;
        for (boolean boarding : new boolean[]{true,false}) {
            JSONArray p = boarding ? first : last;
            double lat = p.optDouble(1), lon = p.optDouble(0);
            Set<String> seen = new HashSet<>();
            for (var station : catalog.stations) {
                if (Math.abs(lat-station.latitude)>.01 || Math.abs(lon-station.longitude)>.02) continue;
                if (!(RailStationCatalog.metres(lat,lon,station.latitude,station.longitude)<=station.radius)) continue;
                if (!station.code.matches("[A-Z]{3}") || distance <= station.radius || !seen.add(station.code)) continue;
                String key = (boarding ? "from:" : "to:")+id;
                String evidence = start+"|"+end+"|"+station.code+"|"+lat+"|"+lon;
                result.add(new Candidate(key,evidence,station.code,station.name,boarding));
            }
        }
        return result;
    }

    static boolean denied(SharedPreferences store,Candidate candidate) {
        String saved=store.getString(candidate.key,"");
        return Arrays.asList(saved.split("\\n")).contains("!"+candidate.evidence);
    }

    static String decision(String original,Candidate candidate,boolean confirm) {
        // Multiple rejected neighbours share a single endpoint. Retain only current evidence.
        StringBuilder saved=new StringBuilder();
        if(original!=null) for(String row:original.split("\\n")) {
            if(!row.equals("!"+candidate.evidence) && row.startsWith("!") && row.replaceFirst("\\|[A-Z]{3}\\|","|"+candidate.code+"|").equals("!"+candidate.evidence))
                saved.append(row).append('\n');
        }
        if(!confirm) saved.append('!');
        return saved.append(candidate.evidence).toString();
    }

    static boolean confirmed(SharedPreferences store, Candidate candidate) {
        String saved=store.getString(candidate.key,"");
        return candidate.evidence.equals(saved) || saved.endsWith("\n"+candidate.evidence);
    }
}
