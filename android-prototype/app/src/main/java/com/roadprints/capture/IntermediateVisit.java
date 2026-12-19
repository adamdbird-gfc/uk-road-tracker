package com.roadprints.capture;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** A return to the vehicle, independent of arrival and journey termination. */
final class IntermediateVisit {
    final long parked, resumed;
    final List<JSONArray> fixes = new ArrayList<>();

    private IntermediateVisit(long parked, long resumed) {
        this.parked = parked;
        this.resumed = resumed;
    }

    static List<IntermediateVisit> excursions(JSONObject journey) {
        List<IntermediateVisit> result = new ArrayList<>();
        JSONObject source = journey.optJSONObject("source");
        JSONArray history = journey.optJSONArray("activity_recognition_history");
        JSONArray samples = journey.optJSONArray("raw_capture_samples");
        if (samples == null) samples = journey.optJSONArray("capture_route_samples");
        if (source == null || !"android_activity_capture".equals(source.optString("type"))
                || history == null || samples == null) return result;
        long vehicle = 0, walk = 0, still = 0, back = 0, previous = 0;
        for (int i = 0; i < history.length(); i++) {
            JSONObject event = history.optJSONObject(i);
            if (event == null || !event.optBoolean("entering")) continue;
            long t;
            try { t = Instant.parse(event.optString("at_utc")).toEpochMilli(); }
            catch (DateTimeParseException invalid) { return new ArrayList<>(); }
            if (t <= previous) return new ArrayList<>();
            previous = t;
            switch (event.optString("activity")) {
                case "in a vehicle":
                    if (back > 0 && t - walk <= 15 * 60_000L) {
                        IntermediateVisit visit = check(samples, vehicle, walk, still, back, t);
                        if (visit != null) result.add(visit);
                    }
                    vehicle = t;
                    walk = still = back = 0;
                    break;
                case "walking":
                    if (vehicle > 0 && walk == 0) walk = t;
                    else if (still > 0 && back == 0) back = t;
                    break;
                case "still":
                    if (walk > 0 && still == 0) still = t;
                    break;
                default:
                    vehicle = walk = still = back = 0;
            }
        }
        return result;
    }

    private static boolean reliable(JSONArray p) {
        return p != null && Math.abs(p.optDouble(0)) <= 180 && Math.abs(p.optDouble(1)) <= 90
                && p.optDouble(2) > 0 && p.optDouble(2) <= 25
                && Double.isFinite(p.optDouble(4)) && p.optDouble(4) >= 0;
    }

    private static double distance(JSONArray a, JSONArray b) {
        return ServiceStationEvidence.metres(a.optDouble(1), a.optDouble(0), b.optDouble(1), b.optDouble(0));
    }

    private static IntermediateVisit check(JSONArray samples, long vehicle, long walk, long still,
                                           long back, long drive) {
        JSONArray arrival = null, departure = null, pause = null;
        long before = 0, after = 0, previous = 0;
        int outbound = 0, inbound = 0;
        for (int i = 0; i < samples.length(); i++) {
            JSONArray p = samples.optJSONArray(i);
            if (!reliable(p)) continue;
            long t = p.optLong(3);
            if (t < Math.max(vehicle, walk - 120_000) || t > drive + 120_000) continue;
            if (t <= previous) return null;
            previous = t;
            double speed = p.optDouble(4);
            if (t < walk) {
                if (speed >= 3) { before = t; arrival = null; }
                else if (before > 0 && arrival == null && speed <= 0.6) arrival = p;
            } else if (t >= drive && speed >= 3) {
                after = t;
                break;
            } else {
                if (speed > 2.5) return null;
                if (speed >= 0.7 && speed <= 2.2) {
                    if (t < still) outbound++;
                    if (t >= back) { inbound++; departure = null; }
                }
                if (speed <= 0.6) {
                    if (t >= still && t < back && (pause == null || p.optDouble(2) < pause.optDouble(2))) pause = p;
                    if (t >= back && inbound >= 2) departure = p;
                }
            }
        }
        if (arrival == null || departure == null || pause == null || after == 0 || outbound < 2
                || distance(arrival, departure) > 35
                || distance(arrival, pause) <= arrival.optDouble(2) + pause.optDouble(2) + 10
                || distance(departure, pause) <= departure.optDouble(2) + pause.optDouble(2) + 10) return null;
        IntermediateVisit visit = new IntermediateVisit(arrival.optLong(3), departure.optLong(3));
        long last = visit.parked;
        for (int i = 0; i < samples.length(); i++) {
            JSONArray p = samples.optJSONArray(i);
            if (!reliable(p)) continue;
            long t = p.optLong(3);
            if (t < visit.parked || t > visit.resumed) continue;
            if (t - last > 60_000 || p.optDouble(4) > 2.5) return null;
            last = t;
            visit.fixes.add(p);
        }
        return visit;
    }

    // Every reliable uncertainty disc must fit the same site. Never use catalogue order.
    VenueStopDetector.Stop identify(JSONArray venues, double radius) {
        JSONObject site = null;
        double worst = 0;
        for (JSONArray p : fixes) {
            double lat = p.optDouble(1), lng = p.optDouble(0), accuracy = p.optDouble(2);
            worst = Math.max(worst, accuracy);
            JSONObject found = null;
            for (int i = 0; i < venues.length(); i++) {
                JSONObject v = venues.optJSONObject(i);
                if (v == null || !VenueCollection.supports(v, lat, lng, accuracy, radius)) continue;
                if (found != null || v.optString("id").isEmpty()) return null;
                found = v;
            }
            if (found == null || (site != null && found != site)) return null;
            site = found;
        }
        JSONArray first = fixes.get(0);
        return new VenueStopDetector.Stop(site.optString("id"), parked, resumed,
                first.optDouble(1), first.optDouble(0), worst, true);
    }
}
