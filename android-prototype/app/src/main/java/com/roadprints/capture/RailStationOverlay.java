package com.roadprints.capture;

import android.graphics.Canvas;
import android.graphics.Paint;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Only installed in the collection dialog. Draw and hit-test the same visible markers. */
final class RailStationOverlay {
    final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pin=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RoutePreviewView view;
    private RailExplorer explorer;
    private final ExecutorService worker;
    private final Consumer<RailExplorer.Entry> select;
    private final Consumer<String> message;
    private final float dp;
    private final ArrayList<RailExplorer.Entry> visible=new ArrayList<>();
    private final BitSet cells=new BitSet();
    private List<RailExplorer.Entry> entries=Collections.emptyList();
    private double[] last;
    private int width,height;
    private Future<?> pending;
    private int generation;
    private boolean enabled;
    private final Runnable refresh=this::query;

    RailStationOverlay(RoutePreviewView view,RailExplorer explorer,ExecutorService worker,
                       Consumer<RailExplorer.Entry> select,Consumer<String> message) {
        this.view=view;
        this.explorer=explorer;
        this.worker=worker;
        this.select=select;
        this.message=message;
        dp=view.getResources().getDisplayMetrics().density;
        track.setStyle(Paint.Style.STROKE);
        track.setColor(0xff000000);
        track.setStrokeWidth(2*dp);
    }

    void replace(RailExplorer data) {
        explorer=data;
        toggle(enabled);
        view.invalidate();
    }

    void filter(List<RailExplorer.Entry> entries) {
        this.entries=entries;
        visible.clear();
        view.invalidate();
    }

    void toggle(boolean show) {
        enabled=show;
        last=null;
        reset();
        message.accept("");
    }

    private void reset() {
        generation++;
        view.removeCallbacks(refresh);
        if(pending!=null) pending.cancel(true);
        view.remainingTracks(Collections.emptyList());
    }

    private void query() {
        if(!enabled || worker.isShutdown()) return;
        int request=generation;
        if(!view.isShown() || view.getWidth()<=0 || view.getHeight()<=0) {
            last=null;
            return;
        }
        MapCorridorGeometry.Bounds bounds;
        try { bounds=view.visibleGeometryWindow(); }
        catch(IllegalArgumentException invalid) { message.accept("Zoom in for remaining tracks"); return; }
        pending=worker.submit(()->{
            try {
                var layer=explorer.graph.remaining(explorer.explored,bounds);
                view.post(()->{
                    if(request!=generation) return;
                    view.remainingTracks(layer.lines);
                    message.accept(layer.limited?"Zoom in for remaining tracks":"");
                });
            } catch(Exception failure) {
                view.post(()->{ if(request==generation) message.accept("Remaining tracks unavailable"); });
            }
        });
    }

    void draw(Canvas canvas) {
        double[] camera=view.cameraState();
        if(enabled && (!Arrays.equals(camera,last) || width!=view.getWidth() || height!=view.getHeight())) {
            width=view.getWidth();
            height=view.getHeight();
            last=camera;
            reset();
            if(camera[2]>=11) view.postDelayed(refresh,220);
            view.post(()->{ if(enabled && last==camera) message.accept(camera[2]<11?
                    "Zoom in for remaining tracks":"Checking remaining tracks…"); });
        }
        visible.clear();
        cells.clear();
        float size=(camera[2]<9?24:14)*dp;
        int columns=(int)(view.getWidth()/size)+1;
        for(var e:entries) {
            float x=view.screenX(e.station.longitude), y=view.screenY(e.station.latitude);
            if(x<0 || y<0 || x>=view.getWidth() || y>=view.getHeight()) continue;
            int cell=(int)(x/size)+columns*(int)(y/size);
            if(camera[2]<14 && cells.get(cell)) continue;
            cells.set(cell);
            visible.add(e);
            float radius=(e.status()==RailExplorer.Status.NEW?3:5)*dp;
            pin.setColor(0xffffffff);
            canvas.drawCircle(x,y,radius+1.5f*dp,pin);
            pin.setColor(e.status()==RailExplorer.Status.VISITED?0xff008343:0xff000000);
            canvas.drawCircle(x,y,radius,pin);
        }
    }

    boolean tap(float x,float y) {
        double best=20*dp;
        RailExplorer.Entry hit=null;
        for(var e:visible) {
            double d=Math.hypot(x-view.screenX(e.station.longitude),y-view.screenY(e.station.latitude));
            if(d<best) { best=d; hit=e; }
        }
        if(hit==null) return false;
        select.accept(hit);
        return true;
    }
}
