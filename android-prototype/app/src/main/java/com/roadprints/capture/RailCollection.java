package com.roadprints.capture;

import android.content.Context;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only snapshot. Partial sections never supply whole-trip distance. */
final class RailCollection {
    final RailGeometry.Layer map;
    RailCollection(int limit) { map = new RailGeometry.Layer(limit); }
    final Map<String,String> stations = new TreeMap<>();
    int trains, mapped, partial, pending, events, unreadable;
    double travelled;

    String status() {
        if (trains == 0) return unreadable > 0 ? "Some journeys couldn’t be read." : "No train journeys in this selection.";
        int unresolved = trains - mapped - pending - partial;
        return trains+" train journeys · "+mapped+" inferred · "+partial+" partial"
                +(pending>0 ? " · "+pending+" awaiting checks" : "")
                +(unresolved>0 ? " · "+unresolved+" unresolved" : "")
                +(unreadable>0 ? " · "+unreadable+" unreadable" : "");
    }

    static RailCollection load(Context app) throws Exception { return load(app, null); }

    static RailCollection load(Context app, JourneyFilters filter) throws Exception {
        return load(app,filter,null);
    }

    static RailCollection load(Context app, JourneyFilters filter, RailExplorer explorer) throws Exception {
        RailCollection result = new RailCollection(filter == null ? 60000 : 30000);
        var zone = java.time.ZoneId.systemDefault();
        var today = java.time.LocalDate.now(zone);
        var decisions = RailVisits.store(app);
        RailStationCatalog catalog = null;
        Set<String> paths = new HashSet<>();
        var display = new TimelineRailSections(app);
        try (CompactJourneyCache modes = new CompactJourneyCache(app, "rail-overview-v2");
             CompactJourneyCache projections = new CompactJourneyCache(app, TimelineRailSections.CACHE)) {
            for (var file : JourneyStore.archiveFiles(app)) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                String id = JourneyStore.archiveId(file);
                JSONObject summary;
                try {
                    summary = modes.get(file, source -> {
                        JSONObject mode = RailwayTrialWorker.readMode(source,Thread.currentThread()::isInterrupted);
                        return "train".equals(mode.optString("mode")) ? JourneyStore.readSummary(source) : mode;
                    });
                } catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
                catch (Exception malformed) { result.unreadable++; continue; }
                if (summary == null || !"train".equals(summary.optString("mode"))
                        || !id.equals(summary.optString("journey_id"))) continue;
                if (filter != null && !filter.matches(summary,today,zone)) continue;
                result.trains++;
                JSONObject row = RailwayTrialWorker.currentAssessment(app,id);
                if(explorer!=null) {
                    try {
                        var started=java.time.Instant.parse(summary.getString("started_at"));
                        if(started.isBefore(java.time.Instant.parse(summary.getString("ended_at"))))
                            explorer.track(id,started,row);
                    }
                    catch(java.time.DateTimeException | org.json.JSONException invalid) { result.unreadable++; }
                }
                JSONObject sections=null;
                boolean shown = false;
                if (row != null && RailwayMileage.qualifies(row)) {
                    String path = row.optString("network_path_sha256");
                    // The collection constructs its own layer from credited edges.
                    // Avoid keeping a second, unverified display layer during assessment.
                    if (explorer!=null || paths.contains(path) || result.map.add(row.optString("track_e6"))) {
                        paths.add(path);
                        result.mapped++;
                        result.travelled += row.getDouble("inferred_m");
                        shown = true;
                    }
                }
                if (!shown) {
                    JSONObject source = summary.optJSONObject("source");
                    boolean recorded=source!=null && "android_activity_capture".equals(source.optString("type"));
                    if ((source != null && "timeline_import".equals(source.optString("type")))
                            || (recorded && TimelineRailSections.missingEndpoint(row))) {
                        sections = display.sections(projections,file,recorded);
                        if (sections != null && (explorer!=null || result.map.add(sections.optString("track_e6")))) result.partial++;
                    } else if (row == null) result.pending++;
                }
                if (filter != null || explorer==null && !(decisions.contains("from:"+id) || decisions.contains("to:"+id))) continue;
                if (catalog == null) {
                    try (var input = new InputStreamReader(app.getAssets().open("rail-stations/stations.csv"),
                            StandardCharsets.UTF_8)) {
                        catalog = RailStationCatalog.read(input);
                    }
                }
                JSONObject journey=JourneyStore.readRailSource(file);
                if(journey==null || !id.equals(journey.optString("journey_id"))) { result.unreadable++; continue; }
                if(explorer!=null && sections!=null && (row==null || !RailwayMileage.qualifies(row))) {
                    try {
                        var start=java.time.Instant.parse(journey.optString("started_at"));
                        if(start.isBefore(java.time.Instant.parse(journey.optString("ended_at"))))
                            explorer.sections(id,start,sections);
                    } catch(java.time.DateTimeException invalid) { result.unreadable++; }
                }
                var options=RailVisits.options(journey,catalog);
                for(boolean boarding:new boolean[]{true,false}) {
                    var end=new ArrayList<RailVisits.Candidate>();
                    for(var c:options) if(c.boarding()==boarding) end.add(c);
                    if(end.isEmpty()) continue;
                    var time=java.time.Instant.parse(journey.getString(boarding?"started_at":"ended_at"));
                    resolve(result,explorer,decisions,id,time,end);
                }
            }
        }
        return result;
    }
    // One boarding and one alighting at most. Never promote a neighbour by elimination.
    static void resolve(RailCollection result,RailExplorer explorer,android.content.SharedPreferences decisions,
                        String id,java.time.Instant time,List<RailVisits.Candidate> options) {
        if(explorer!=null && !options.isEmpty()) {
            String key=options.get(0).key();
            explorer.reviewedValues.put(key,decisions.getString(key,null));
        }
        for(var c:options) if(RailVisits.confirmed(decisions,c)) {
            if(explorer!=null) explorer.endpoint(id,time,c,true);
            result.stations.put(c.code(),c.name());
            result.events++;
            return;
        }
        if(explorer==null) return;
        RailVisits.Candidate match=null;
        for(var c:options) if(explorer.supported(id,c)) {
            if(match!=null) { match=null; break; }
            match=c;
        }
        if(match!=null && !RailVisits.denied(decisions,match)) {
            explorer.decide(id,time,match,false,false);
            return;
        }
        for(var c:options) if(!RailVisits.denied(decisions,c)) explorer.endpoint(id,time,c,false);
    }
}
