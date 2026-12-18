package com.roadprints.capture;

import android.graphics.Canvas;
import android.graphics.Paint;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;

/**
 * Display only. The existing JSON prefix retains its original budgets, union
 * and contributor handling. Store remaining eligible legs as independent
 * endpoint pairs. Never infer an edge at a gap, edit or feature boundary.
 */
final class OverseasContinuation {
    static final int PER_SOURCE = 8192;
    static final int TOTAL = 32768; // at most 1 MiB of projected doubles per map
    private static final int BYTES = 4 * Double.BYTES;
    private final double[] coordinates;
    final String journeyId;
    record Hit(String source, double fraction, double distance, double x, double y) {}

    static void encode(JSONObject result, List<JSONArray> lines, List<JSONArray> prefix,
                       OverseasMatchedGeometry.ReferenceProximity reference) throws Exception {
        int skip = 0;
        for (JSONArray row : prefix) skip += row.length() - 1;
        ByteBuffer data = ByteBuffer.allocate(PER_SOURCE * BYTES);
        for (JSONArray line : lines) {
            if (Thread.currentThread().isInterrupted())
                throw new java.util.concurrent.CancellationException();
            for (int i = 1; i < line.length(); i++) {
                JSONArray a = line.optJSONArray(i - 1), b = line.optJSONArray(i);
                if (!OverseasMatchedGeometry.eligibleLeg(a, b, reference)) continue;
                if (skip > 0) { skip--; continue; }
                if (data.remaining() < BYTES) return; // retain prefix and explicit hold
                for (int j = 0; j < 2; j++) {
                    JSONArray p = j == 0 ? a : b;
                    data.putDouble(p.optDouble(0)).putDouble(p.optDouble(1));
                }
            }
        }
        if (skip != 0) return;
        result.put("continuation", Base64.getEncoder().encodeToString(
                java.util.Arrays.copyOf(data.array(), data.position())));
    }

    static OverseasContinuation decode(String id, String encoded, int remaining) {
        if (id == null || id.isBlank() || encoded == null ||
                encoded.length() > 4 * ((PER_SOURCE * BYTES + 2) / 3)) return null;
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(encoded); }
        catch (IllegalArgumentException bad) { return null; }
        if (bytes.length % BYTES != 0 || bytes.length / BYTES > Math.min(remaining, PER_SOURCE)) return null;
        return new OverseasContinuation(id, ByteBuffer.wrap(bytes));
    }

    private OverseasContinuation(String source, ByteBuffer data) {
        journeyId = source;
        coordinates = new double[data.remaining() / Double.BYTES];
        for (int i = 0; i < coordinates.length; i += 2) {
            coordinates[i] = (data.getDouble() + 180) / 360;
            coordinates[i + 1] = .5 - MapRenderGeometry.y(data.getDouble()) / (2 * Math.PI * 6378137);
        }
    }

    int size() { return coordinates.length / 4; }

    void draw(Canvas canvas, Paint paint, double xOffset, double yOffset, double scale,
              int width, int height, float[] batch) {
        double padding = paint.getStrokeWidth() + 2;
        int count = 0;
        for (int i = 0; i < coordinates.length; i += 4) {
            double x1 = xOffset + coordinates[i] * scale, y1 = yOffset + coordinates[i + 1] * scale;
            double x2 = xOffset + coordinates[i + 2] * scale, y2 = yOffset + coordinates[i + 3] * scale;
            if (Math.max(x1, x2) < -padding || Math.min(x1, x2) > width + padding
                    || Math.max(y1, y2) < -padding || Math.min(y1, y2) > height + padding) continue;
            batch[count++] = (float) x1;
            batch[count++] = (float) y1;
            batch[count++] = (float) x2;
            batch[count++] = (float) y2;
            if (count == batch.length) {
                canvas.drawLines(batch, 0, count, paint);
                count = 0;
            }
        }
        if (count != 0) canvas.drawLines(batch, 0, count, paint);
    }

    Hit nearest(double x, double y, double tolerance) {
        Hit hit = null;
        for (int i = 0; i < coordinates.length; i += 4) {
            double ax = coordinates[i], ay = coordinates[i + 1], bx = coordinates[i + 2], by = coordinates[i + 3];
            if (x < Math.min(ax, bx) - tolerance || x > Math.max(ax, bx) + tolerance
                    || y < Math.min(ay, by) - tolerance || y > Math.max(ay, by) + tolerance) continue;
            double dx = bx - ax, dy = by - ay;
            double squared = dx * dx + dy * dy;
            double fraction = squared == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / squared));
            double px = ax + fraction * dx, py = ay + fraction * dy;
            double distance = Math.hypot(x - px, y - py);
            if (distance <= tolerance && (hit == null || distance < hit.distance))
                hit = new Hit(journeyId, fraction, distance, px, py);
        }
        return hit;
    }

    private OverseasContinuation(String id,double[] xy){
        journeyId=id;
        coordinates=xy;
    }
    void writeTo(java.io.DataOutput out)throws java.io.IOException{
        out.writeUTF(journeyId);
        out.writeInt(size());
        for(double d:coordinates)out.writeDouble(d);
    }
    static OverseasContinuation restore(java.io.DataInput in,int remaining)throws java.io.IOException{
        String id=in.readUTF();
        int n=in.readInt();
        if(n<1 || n>Math.min(PER_SOURCE,remaining))throw new java.io.IOException();
        double[] xy=new double[n*4];
        for(int i=0;i<xy.length;i++)xy[i]=in.readDouble();
        return new OverseasContinuation(id,xy);
    }
}
