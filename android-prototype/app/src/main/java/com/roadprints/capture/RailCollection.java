package com.roadprints.capture;

import android.content.Context;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

/** Read-only snapshot. Repeated mileage is activity, not unique network length. */
final class RailCollection {
    final RailGeometry.Layer map = new RailGeometry.Layer(60000);
    final Map<String,String> stations = new TreeMap<>();
    int mapped, events;
    double travelled;

    static RailCollection load(Context app) throws Exception {
        RailCollection result = new RailCollection();
        var decisions = RailVisits.store(app);
        RailStationCatalog catalog = null;
        Set<String> paths = new HashSet<>();
        try (CompactJourneyCache modes = new CompactJourneyCache(app, "rail-collection-v1")) {
            for (var file : JourneyStore.archiveFiles(app)) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                String id = JourneyStore.archiveId(file);
                JSONObject row = RailwayTrialWorker.currentRoute(app,id);
                boolean reviewed = decisions.contains("from:"+id) || decisions.contains("to:"+id);
                if (row == null && !reviewed) continue;
                JSONObject summary = modes.get(file, JourneyStore::readSummary);
                if (summary == null || !"train".equals(summary.optString("mode"))
                        || !id.equals(summary.optString("journey_id"))) continue;
                if (row != null) {
                    String path = row.optString("network_path_sha256");
                    if (paths.contains(path) || result.map.add(row.optString("track_e6"))) {
                        paths.add(path);
                        result.mapped++;
                        result.travelled += row.getDouble("inferred_m");
                    }
                }
                if (!reviewed) continue;
                if (catalog == null) {
                    try (var input = new InputStreamReader(app.getAssets().open("rail-stations/stations.csv"),
                            StandardCharsets.UTF_8)) {
                        catalog = RailStationCatalog.read(input);
                    }
                }
                for (var candidate : RailVisits.candidates(JourneyStore.get(app,id),catalog)) {
                    if (!RailVisits.confirmed(decisions,candidate)) continue;
                    result.stations.put(candidate.code(),candidate.name());
                    result.events++;
                }
            }
        }
        return result;
    }
}
