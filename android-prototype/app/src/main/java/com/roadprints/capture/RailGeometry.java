package com.roadprints.capture;

import java.nio.ByteBuffer;
import java.util.*;
import org.json.JSONArray;

/** Directed, independent track segments in microdegrees. Never draw across a gap. */
final class RailGeometry {
    static final int MAX_EDGES = 24000;
    private static final int SCALE = 1000000;
    private final ByteBuffer bytes;

    RailGeometry(int count) {
        bytes = count > 0 && count <= MAX_EDGES ? ByteBuffer.allocate(count * 16) : null;
    }

    void append(RailwayMatcher.Edge edge, boolean forward) {
        if (bytes == null) return;
        put(forward ? edge.ax() : edge.bx(), forward ? edge.ay() : edge.by());
        put(forward ? edge.bx() : edge.ax(), forward ? edge.by() : edge.ay());
    }

    // Invert the same pinned UTM approximation used to select the edge.
    private void put(double x, double y) {
        bytes.putLong(pointKey(x,y));
    }

    static long pointKey(double x,double y) {
        double lat = y / 111000, lon = -3;
        for (int i = 0; i < 7; i++) {
            var p = RailwayProjection.fix(lon, lat, 0, 0);
            if (Math.hypot(p.x()-x, p.y()-y) < .01) break;
            lon += (x-p.x()) / (111320*Math.cos(Math.toRadians(lat)));
            lat += (y-p.y()) / 111000;
        }
        var check = RailwayProjection.fix(lon, lat, 0, 0);
        if (!(Math.hypot(check.x()-x, check.y()-y) < .1)) lat = 0;
        return (Math.round(lon*SCALE)<<32) | (Math.round(lat*SCALE)&0xffffffffL);
    }

    String encode() {
        return bytes == null || bytes.hasRemaining() ? "" : Base64.getEncoder().encodeToString(bytes.array());
    }

    private record Segment(long low, long high) {}

    static final class Layer {
        private final Set<Segment> seen = new HashSet<>();
        final List<JSONArray> lines = new ArrayList<>();
        private final int limit;
        boolean limited;

        Layer(int limit) { this.limit = limit; }

        static boolean valid(long point) {
            int lon = (int)(point >> 32), lat = (int)point;
            return lon >= -10*SCALE && lon <= 4*SCALE && lat >= 48*SCALE && lat <= 62*SCALE;
        }

        private static JSONArray coordinate(long point) throws org.json.JSONException {
            return new JSONArray().put((point >> 32)/(double)SCALE).put((int)point/(double)SCALE);
        }

        boolean add(String encoded) throws org.json.JSONException {
            if (encoded.isEmpty() || encoded.length() > MAX_EDGES*16*4/3+4) return false;
            ByteBuffer data;
            try { data = ByteBuffer.wrap(Base64.getDecoder().decode(encoded)); }
            catch (IllegalArgumentException bad) { return false; }
            if (data.remaining()==0 || data.remaining()%16!=0 || data.remaining()>MAX_EDGES*16) return false;
            while (data.hasRemaining()) if (!valid(data.getLong())) return false;
            data.rewind();
            long last = 0;
            JSONArray line = null;
            boolean valid = false;
            while (data.hasRemaining()) {
                long a = data.getLong(), b = data.getLong();
                if (a == b) continue;
                valid = true;
                Segment key = new Segment(Math.min(a,b), Math.max(a,b));
                if (seen.contains(key)) continue;
                if (seen.size() >= limit) { limited = true; break; }
                seen.add(key);
                if (line == null || last != a || line.length() >= 1400) {
                    line = new JSONArray().put(coordinate(a));
                    lines.add(line);
                }
                line.put(coordinate(b));
                last = b;
            }
            return valid;
        }
    }
}
