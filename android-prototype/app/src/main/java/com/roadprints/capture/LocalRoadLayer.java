package com.roadprints.capture;

import android.graphics.Canvas;
import android.graphics.Paint;

import java.util.List;

/** One compact projected line array, prepared off the UI thread for drawing and hit tests. */
final class LocalRoadLayer {
    record Hit(LocalRoadCoverage.Line line, double fraction, double distance, double x, double y) {}

    private final List<LocalRoadCoverage.Line> lines;
    private final double[] coordinates;
    // Bounds use the existing order, so culling cannot change painting or hit order.
    private static final int BLOCK=32;
    private final double[] bounds;
    private final java.util.BitSet joins=new java.util.BitSet();
    private final Paint joinPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int detailStart;
    private final Paint[] styles=new Paint[3];
    final double west, south, east, north;

    LocalRoadLayer(List<LocalRoadCoverage.Line> lines) {
        this.lines = lines;
        detailStart=lines.size();
        coordinates = new double[lines.size() * 4];
        double minLon = Double.POSITIVE_INFINITY, minLat = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY, maxLat = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < lines.size(); i++) {
            if(lines.get(i).section().id.startsWith("detail:"))detailStart=Math.min(detailStart,i);
            for (int endpoint = 0; endpoint < 2; endpoint++) {
                LocalRoadCoverage.Line line = lines.get(i);
                double lon = line.longitude(endpoint == 1), lat = line.latitude(endpoint == 1);
                minLon = Math.min(minLon, lon);
                minLat = Math.min(minLat, lat);
                maxLon = Math.max(maxLon, lon);
                maxLat = Math.max(maxLat, lat);
                int offset = i * 4 + endpoint * 2;
                coordinates[offset] = (lon + 180) / 360;
                coordinates[offset + 1] = .5 - MapRenderGeometry.y(lat) / (2 * Math.PI * 6378137);
            }
        }
        bounds=new double[((lines.size()+BLOCK-1)/BLOCK)*4];
        for(int i=0;i<coordinates.length;i+=4){
            int n=i/(4*BLOCK)*4;
            if(i%(4*BLOCK)==0){
                bounds[n]=bounds[n+2]=coordinates[i];
                bounds[n+1]=bounds[n+3]=coordinates[i+1];
            }
            for(int j=i;j<i+4;j+=2){
                bounds[n]=Math.min(bounds[n],coordinates[j]);
                bounds[n+1]=Math.min(bounds[n+1],coordinates[j+1]);
                bounds[n+2]=Math.max(bounds[n+2],coordinates[j]);
                bounds[n+3]=Math.max(bounds[n+3],coordinates[j+1]);
            }
        }
        // Butt ends stay exact at partial coverage. Round only a proven shared
        // vertex. No extension of a dangling end or connector across a gap.
        long[] keys=new long[2*detailStart];
        for(int i=0;i<keys.length;i++)keys[i]=vertex(i);
        java.util.Arrays.sort(keys);
        java.util.BitSet seen=new java.util.BitSet(keys.length);
        for(int i=0;i<keys.length;i++){
            long key=vertex(i);
            int j=java.util.Arrays.binarySearch(keys,key);
            if(!seen.get(j) && ((j>0&&keys[j-1]==key)||(j+1<keys.length&&keys[j+1]==key))){joins.set(i);seen.set(j);}
        }
        west = minLon;
        south = minLat;
        east = maxLon;
        north = maxLat;
    }

    private long vertex(int i){
        LocalRoadCoverage.Line line=lines.get(i/2);
        return (Math.round(line.longitude((i&1)!=0)*1e7)<<32)
                ^ (Math.round(line.latitude((i&1)!=0)*1e7)&0xffffffffL);
    }

    boolean isEmpty() { return lines.isEmpty(); }

    void draw(Canvas canvas, Paint paint, double xOffset, double yOffset, double scale,
              int width, int height, float[] batch) {
        double padding = paint.getStrokeWidth() + 2;
        int count = 0;
        for (int i = 0; i < coordinates.length; i += 4) {
            if(i%(4*BLOCK)==0){
                int n=i/(4*BLOCK)*4;
                if(xOffset+bounds[n+2]*scale < -padding || xOffset+bounds[n]*scale > width+padding
                        || yOffset+bounds[n+3]*scale < -padding || yOffset+bounds[n+1]*scale > height+padding){
                    i+=4*(BLOCK-1);
                    continue;
                }
            }
            double x1 = xOffset + coordinates[i] * scale, y1 = yOffset + coordinates[i + 1] * scale;
            double x2 = xOffset + coordinates[i + 2] * scale, y2 = yOffset + coordinates[i + 3] * scale;
            if (Math.max(x1, x2) < -padding || Math.min(x1, x2) > width + padding
                    || Math.max(y1, y2) < -padding || Math.min(y1, y2) > height + padding) continue;
            if(i/4>=detailStart){
                String key=lines.get(i/4).section().id;
                if(key.startsWith("detail:")){
                    int n=key.charAt(7)-'2';
                    if(styles[n]==null){
                        Paint p=new Paint(paint);
                        p.setColor(n==0?0xff64748b:n==1?0xff995905:0xff824add);
                        p.setPathEffect(new android.graphics.DashPathEffect(new float[]{n==0?6:8,6},0));
                        styles[n]=p;
                    }
                    styles[n].setStrokeWidth(paint.getStrokeWidth());
                    canvas.drawLine((float)x1,(float)y1,(float)x2,(float)y2,styles[n]);
                    continue;
                }
            }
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
        if(scale<4194304 || joins.isEmpty() || paint.getStrokeWidth()<2 || paint.getAlpha()!=255)return;
        joinPaint.set(paint);
        joinPaint.setStrokeCap(Paint.Cap.ROUND);
        count=0;
        for(int i=joins.nextSetBit(0);i>=0;i=joins.nextSetBit(i+1)){
            double x=xOffset+coordinates[2*i]*scale,y=yOffset+coordinates[2*i+1]*scale;
            if(x< -padding||y< -padding||x>width+padding||y>height+padding)continue;
            batch[count++]=(float)x;
            batch[count++]=(float)y;
            if(count==batch.length){canvas.drawPoints(batch,0,count,joinPaint);count=0;}
        }
        if(count!=0)canvas.drawPoints(batch,0,count,joinPaint);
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
                hit = new Hit(lines.get(i / 4), fraction, distance, px, py);
        }
        return hit;
    }
}
