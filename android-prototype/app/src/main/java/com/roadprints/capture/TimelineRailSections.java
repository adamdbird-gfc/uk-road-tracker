package com.roadprints.capture;

import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reuse saved route points without inventing timestamps or GPS accuracy. */
final class TimelineRailSections {
    static final String CACHE = "rail-display-v3-"+NetworkFirstRailway.SHA256+"-"+NationalRailwayCatalogue.VERSION;
    private final Context app;
    private NetworkFirstRailway catalogue;

    TimelineRailSections(Context app) { this.app = app; }

    private NationalRailSections national;
    private boolean unavailable;

    private String national(java.util.List<RailwayMatcher.Fix> fixes,NetworkFirstRailway regional) throws Exception {
        if (unavailable || fixes.size()<3) return "";
        if (national==null) {
            try { national=NationalRailwayCatalogue.displayGraph(app); }
            catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
            catch (Exception error) {
                unavailable=true;
                throw error;
            }
        }
        return national.project(fixes,regional);
    }

    static boolean missingEndpoint(JSONObject row) {
        if (row==null) return false;
        String reason=row.optString("reason");
        return "missing_station_attachment".equals(reason) || "missing_endpoint_observation".equals(reason);
    }

    JSONObject sections(CompactJourneyCache cache,File file,boolean recorded) throws Exception {
        try {
            return cache.get(file,f -> {
                String path=recorded ? national(RailwayTrialWorker.displayFixes(f),null) :
                        project(JourneyStore.readRailSource(f));
                return unavailable && path.isEmpty()?null:new JSONObject().put("track_e6",path);
            });
        } catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
        catch (Exception unavailableSource) { return null; }
    }


    String project(JSONObject journey) throws Exception {
        if (journey == null || !"train".equals(journey.optString("mode"))) return "";
        JSONObject source = journey.optJSONObject("source");
        if (source == null || !"timeline_import".equals(source.optString("type"))) return "";
        JSONObject evidence = journey.optJSONObject("timeline_source_evidence");
        if (evidence != null) {
            var type = TimelineTransport.rail(evidence.optString("original_activity_type"));
            if (type != null && type != TimelineTransport.Rail.RAIL && type != TimelineTransport.Rail.HEAVY) return "";
        }
        var geometry = journey.optJSONObject("route_geometry");
        JSONArray points = geometry == null ? null : geometry.optJSONArray("coordinates");
        if (points == null || points.length()<3 || points.length()>RailwayMatcher.MAX_FIXES) return "";
        var fixes = new ArrayList<RailwayMatcher.Fix>();
        for (int i=0; i<points.length(); i++) {
            JSONArray pair = points.optJSONArray(i);
            if (pair == null) return "";
            double lon=pair.optDouble(0), lat=pair.optDouble(1);
            if (!(lon>=-10 && lon<=4 && lat>=48 && lat<=62)) return "";
            fixes.add(RailwayProjection.fix(lon,lat,0,0));
        }
        var thread = Thread.currentThread();
        if (catalogue == null) catalogue = NetworkFirstRailway.open(
                app.getAssets().open("railway/network-first-r1.bin.gzip"), thread::isInterrupted);
        String regional=catalogue.timelineSections(fixes,thread::isInterrupted);
        if (regional.isEmpty()) return national(fixes,null);
        if (!catalogue.extendsBeyondRegion(fixes)) return regional;
        try {
            String extra=national(fixes,catalogue);
            if (extra.isEmpty()) return regional;
            var decoder=java.util.Base64.getDecoder();
            byte[] base=decoder.decode(regional), more=decoder.decode(extra);
            if (base.length+more.length>RailGeometry.MAX_EDGES*16) return regional;
            byte[] all=java.util.Arrays.copyOf(base,base.length+more.length);
            System.arraycopy(more,0,all,base.length,more.length);
            return java.util.Base64.getEncoder().encodeToString(all);
        } catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
        catch (Exception missingNational) { return regional; }
    }
}
