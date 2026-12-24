package com.roadprints.capture;

import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reuse saved route points without inventing timestamps or GPS accuracy. */
final class TimelineRailSections {
    static final String CACHE = "rail-display-v1-"+NetworkFirstRailway.SHA256;
    private final Context app;
    private NetworkFirstRailway catalogue;

    TimelineRailSections(Context app) { this.app = app; }

    JSONObject read(File file) throws Exception {
        JSONObject journey = JourneyStore.readRailSource(file);
        return new JSONObject().put("track_e6",project(journey));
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
        return catalogue.timelineSections(fixes,thread::isInterrupted);
    }
}
