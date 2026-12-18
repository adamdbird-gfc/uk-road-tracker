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
    // Limits in units of 16 bytes. Combined coordinate storage stays <= 2.5 MiB.
    static final int COVERED_LIMIT = 65536, REMAINING_LIMIT = 98304;
    private static final int WORDS = 1024;
    private static final double UNIT = 1073741824.0;
    private final int limit;
    private final ArrayList<Block> blocks = new ArrayList<>();
    private int edges;
    int sections, held;

    private static final class Block {
        final int[] xy = new int[WORDS];
        int count, minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        void point(int x, int y) {
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);

        }
        boolean intersects(double left, double top, double right, double bottom) {
            return maxX >= left && minX <= right && maxY >= top && minY <= bottom;
        }
    }

    ARoadDisplayBuffer(int limit) { this.limit = limit; }
    int edges() { return edges; }
    boolean used() { return sections != 0 || held != 0; }

    int coordinateBytes() { return blocks.size() * WORDS * 4; }
    private static final int WIDE = Integer.MAX_VALUE;
    // Negative words reset the pen. Nonnegative words encode an exact signed
    // 15/16-bit offset from the previous endpoint. Escape larger offsets.
    private static int delta(int dx, int dy) {
        if (dx < -16384 || dx > 16383 || dy < -32768 || dy > 32767) return WIDE;
        return ((dx & 32767) << 16) | (dy & 65535);
    }

    void add(JSONArray line) {
        if (line == null || line.length() < 2 || line.length()-1 > 4L*limit - edges) {
            held++; return;
        }
        int initial = blocks.size();
        Block b = initial == 0 ? null : blocks.get(initial-1);
        int saved = b == null ? 0 : b.count;
        int minX = b == null ? 0 : b.minX, minY = b == null ? 0 : b.minY;
        int maxX = b == null ? 0 : b.maxX, maxY = b == null ? 0 : b.maxY;
        int ax = 0, ay = 0;
        for (int i = 0; i < line.length(); i++) {
            JSONArray p = line.optJSONArray(i);
            double lon = p == null ? Double.NaN : p.optDouble(0);
            double lat = p == null ? Double.NaN : p.optDouble(1);
            if (!(Math.abs(lon)<=180 && Math.abs(lat)<=85)) break;
            int x = (int)Math.round((lon + 180) / 360 * UNIT);
            int y = (int)Math.round((.5 - MapRenderGeometry.y(lat)
                    / (2 * Math.PI * 6378137)) * UNIT);
            if (i > 0) {
                int d = delta(x-ax, y-ay);
                int size = d == WIDE ? 3 : 1;
                if (b == null || b.count + size + (i==1 ? 2 : 0) > WORDS) {
                    if ((long)blocks.size()*WORDS >= 4L*limit) break;
                    b = new Block();
                    blocks.add(b);
                }
                boolean reset = i==1 || b.count==0;
                if ((long)(blocks.size()-1)*WORDS + b.count + size + (reset ? 2 : 0) > 4L*limit) break;
                if (reset) {
                    b.xy[b.count++] = ~ax;
                    b.xy[b.count++] = ay;
                    b.point(ax,ay);
                }
                b.xy[b.count++] = d;
                if (d == WIDE) {
                    b.xy[b.count++] = x;
                    b.xy[b.count++] = y;
                }
                b.point(x,y);
            }
            ax = x; ay = y;
            if (i == line.length()-1) {
                edges += i;
                sections++;
                return;
            }
        }
        // Construction is single-threaded. Undo the entire rejected section.
        while (blocks.size() > initial) blocks.remove(blocks.size()-1);
        if (initial > 0) {
            b = blocks.get(initial-1);
            b.count = saved;
            b.minX = minX; b.minY = minY; b.maxX = maxX; b.maxY = maxY;
        }
        held++;
    }

    private static class Cursor {
        int ax, ay, bx, by, index;
        boolean next(Block b) {
            if (index >= b.count) return false;
            int d = b.xy[index++];
            if (d < 0) {
                ax = ~d; ay = b.xy[index++];
                d = b.xy[index++];
            } else { ax = bx; ay = by; }
            if (d == WIDE) {
                bx = b.xy[index++]; by = b.xy[index++];
            } else {
                bx = ax + ((d << 1) >> 17);
                by = ay + (short)d;
            }
            return true;
        }
    }

    void draw(Canvas canvas, Paint paint, double ox, double oy, double world,
              int width, int height, float[] batch) {
        double scale = world / UNIT, pad = paint.getStrokeWidth() + 2;
        double left = (-pad - ox) / scale, right = (width + pad - ox) / scale;
        double top = (-pad - oy) / scale, bottom = (height + pad - oy) / scale;
        int used = 0;
        Cursor c = new Cursor();
        for (int j = 0; j < blocks.size(); j++) {
            Block b = blocks.get(j);
            if (!b.intersects(left, top, right, bottom)) continue;
            c.index = 0;
            while (c.next(b)) {
                int ax = c.ax, ay = c.ay, bx = c.bx, by = c.by;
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
        Cursor c = new Cursor();
        for (Block b : blocks) {
            if (!b.intersects(px-best, py-best, px+best, py+best)) continue;
            c.index = 0;
            while (c.next(b)) {
                double ax = c.ax, ay = c.ay, dx = c.bx-ax, dy = c.by-ay;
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

    void writeTo(java.io.DataOutput out)throws java.io.IOException{
        out.writeInt(sections);
        out.writeInt(edges);
        out.writeInt(blocks.size());
        for(Block b:blocks){
            out.writeInt(b.count);
            out.writeInt(b.minX); out.writeInt(b.minY);
            out.writeInt(b.maxX); out.writeInt(b.maxY);
            for(int i=0;i<b.count;i++)out.writeInt(b.xy[i]);
        }
    }
    void restore(java.io.DataInput in)throws java.io.IOException{
        sections=in.readInt();
        edges=in.readInt();
        int n=in.readInt();
        if(n<0 || (long)n*WORDS>4L*limit || edges<0 || edges>4*limit || sections<0 || sections>edges)
            throw new java.io.IOException();
        while(n-->0){
            Block b=new Block();
            b.count=in.readInt();
            if(b.count<=0 || b.count>WORDS)throw new java.io.IOException();
            b.minX=in.readInt(); b.minY=in.readInt();
            b.maxX=in.readInt(); b.maxY=in.readInt();
            for(int i=0;i<b.count;i++)b.xy[i]=in.readInt();
            blocks.add(b);
        }
    }
}
