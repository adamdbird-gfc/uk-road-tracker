package com.roadprints.capture;

import android.graphics.Canvas;
import android.graphics.Paint;
import org.json.JSONArray;
import java.util.ArrayList;

/**
 * Canonical A-road sections past the JSON layer's line/point budgets.
 * Each edge is independent, so a bucket, section or component boundary
 * cannot link unrelated roads. No road matching or credit is performed.
 */
final class ARoadDisplayBuffer {
    // 16 bytes per edge. Both layers together use <= 2.5 MiB of coordinate data.
    static final int COVERED_LIMIT = 65536, REMAINING_LIMIT = 98304;
    private static final int EDGES = 256;
    private static final double UNIT = 1073741824.0;
    private final int limit;
    private final ArrayList<Block> blocks = new ArrayList<>();
    private int edges;
    int sections, held;

    private static final class Block {
        final int[] xy = new int[EDGES * 4];
        int count, minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        void point(int x, int y) {
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
            xy[count++] = x; xy[count++] = y;
        }
        boolean intersects(double left, double top, double right, double bottom) {
            return maxX >= left && minX <= right && maxY >= top && minY <= bottom;
        }
    }

    ARoadDisplayBuffer(int limit) { this.limit = limit; }
    int edges() { return edges; }
    boolean used() { return sections != 0 || held != 0; }

    void add(JSONArray line) {
        if (line == null || line.length() < 2 || line.length() - 1 > limit - edges) {
            held++; return;
        }
        // Admit whole sections. Validate before publishing any part.
        for (int i = 0; i < line.length(); i++) {
            JSONArray p = line.optJSONArray(i);
            if (p == null || !(Math.abs(p.optDouble(0)) <= 180)
                    || !(Math.abs(p.optDouble(1)) <= 85)) { held++; return; }
        }
        int ax = 0, ay = 0;
        for (int i = 0; i < line.length(); i++) {
            JSONArray p = line.optJSONArray(i);
            int x = (int)Math.round((p.optDouble(0) + 180) / 360 * UNIT);
            int y = (int)Math.round((.5 - MapRenderGeometry.y(p.optDouble(1))
                    / (2 * Math.PI * 6378137)) * UNIT);
            if (i > 0) {
                if (edges % EDGES == 0) blocks.add(new Block());
                Block b = blocks.get(blocks.size() - 1);
                b.point(ax, ay); b.point(x, y);
                edges++;
            }
            ax = x; ay = y;
        }
        sections++;
    }

    void draw(Canvas canvas, Paint paint, double ox, double oy, double world,
              int width, int height, float[] batch) {
        double scale = world / UNIT, pad = paint.getStrokeWidth() + 2;
        double left = (-pad - ox) / scale, right = (width + pad - ox) / scale;
        double top = (-pad - oy) / scale, bottom = (height + pad - oy) / scale;
        int used = 0;
        for (int j = 0; j < blocks.size(); j++) {
            Block b = blocks.get(j);
            if (!b.intersects(left, top, right, bottom)) continue;
            for (int i = 0; i < b.count; i += 4) {
                int ax = b.xy[i], ay = b.xy[i+1], bx = b.xy[i+2], by = b.xy[i+3];
                if (Math.max(ax,bx) < left || Math.min(ax,bx) > right
                        || Math.max(ay,by) < top || Math.min(ay,by) > bottom) continue;
                batch[used++] = (float)(ox + ax * scale);
                batch[used++] = (float)(oy + ay * scale);
                batch[used++] = (float)(ox + bx * scale);
                batch[used++] = (float)(oy + by * scale);
                if (used == batch.length) { canvas.drawLines(batch, 0, used, paint); used = 0; }
            }
        }
        if (used > 0) canvas.drawLines(batch, 0, used, paint);
    }

    record Hit(double x, double y, double distance) {}
    Hit nearest(double x, double y, double tolerance) {
        double px = x * UNIT, py = y * UNIT, best = tolerance * UNIT;
        Hit result = null;
        for (Block b : blocks) {
            if (!b.intersects(px-best, py-best, px+best, py+best)) continue;
            for (int i = 0; i < b.count; i += 4) {
                double ax = b.xy[i], ay = b.xy[i+1], dx = b.xy[i+2]-ax, dy = b.xy[i+3]-ay;
                double length2 = dx*dx + dy*dy;
                double t = length2 == 0 ? 0 : Math.max(0, Math.min(1,
                        ((px-ax)*dx + (py-ay)*dy) / length2));
                double sx = ax + dx*t, sy = ay + dy*t;
                double distance = Math.hypot(px-sx, py-sy);
                if (distance < best) {
                    best = distance;
                    result = new Hit(sx / UNIT, sy / UNIT, distance / UNIT);
                }
            }
        }
        return result;
    }
}
