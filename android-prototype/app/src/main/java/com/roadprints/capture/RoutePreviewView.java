package com.roadprints.capture;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RoutePreviewView extends View {
    private static final int TILE_SIZE = 256;
    private static final int MAX_ZOOM = 18;
    private static final long DEFAULT_TILE_TTL_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final ExecutorService TILE_EXECUTOR = Executors.newFixedThreadPool(3);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private boolean travelVisible=true,motorwayVisible=true,aRoadVisible=true,remainingVisible=true,boundaryVisible=true;
    private JSONArray coordinates;
    private final List<JSONArray> matchedSegments;
    private final List<JSONArray> routeExtensions = new ArrayList<>();
    private final List<JSONArray> motorwaySegments = new ArrayList<>();
    private final List<JSONArray> incompleteMotorwaySegments = new ArrayList<>();
    private final List<JSONArray> coveredMotorwaySegments = new ArrayList<>();
    private final List<JSONArray> incompleteARoadSegments = new ArrayList<>();
    private final List<JSONArray> coveredARoadSegments = new ArrayList<>();
    private final List<JSONArray> settlementBoundaryRings = new ArrayList<>();
    private final Paint aRoadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint aRoadIncompletePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint settlementBoundaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean interactive;
    private final boolean showEmptyMessage;
    private boolean overviewLoading;
    private final boolean showEndpointMarkers;
    private boolean routeEditMode;
    private Set<Integer> removedRouteEdges = Collections.emptySet();
    private Set<Integer> selectedRouteEdges = Collections.emptySet();
    private boolean restoreRouteMode;
    private java.util.List<NcnMapOverlay.Line> ncnOverlay;
    private long lastSlowFrameReport;
    private final MapRenderGeometry renderGeometry=new MapRenderGeometry();
    String ncnLoadingStatus;
    private java.util.function.Consumer<java.util.Set<String>> ncnTap;
    private final Paint ncnCompleted=new Paint(Paint.ANTI_ALIAS_FLAG),ncnRemaining=new Paint(Paint.ANTI_ALIAS_FLAG);
    private void ncnPaints(){for(Paint p:new Paint[]{ncnCompleted,ncnRemaining}){p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(dp(3));p.setStrokeJoin(Paint.Join.ROUND);}ncnCompleted.setColor(0xFF8D55C7);ncnRemaining.setColor(NcnProgressUi.ORANGE);ncnRemaining.setPathEffect(null);}
    void setNcnOverlay(java.util.List<NcnMapOverlay.Line> lines,java.util.function.Consumer<java.util.Set<String>> tap){ncnOverlay=lines;ncnTap=tap;ncnPaints();invalidate();}
    void setNcnCoverageSegments(List<JSONArray> remaining,List<JSONArray> travelled){ncnPaints();motorwayIncompletePaint.setColor(NcnProgressUi.ORANGE);motorwayIncompletePaint.setPathEffect(null);motorwayPaint.setColor(0xFF8D55C7);setMotorwayCoverageSegments(remaining,travelled);}
    private void drawNcn(Canvas canvas){if(ncnOverlay==null)return;for(NcnMapOverlay.Line line:ncnOverlay){float left=screenX(line.west),right=screenX(line.east),top=screenY(line.north),bottom=screenY(line.south);if(right<0||left>getWidth()||bottom<0||top>getHeight())continue;drawRoute(canvas,line.points,line.completed?ncnCompleted:ncnRemaining,null);}}
    private boolean tapNcn(float x,float y){if(ncnOverlay==null||ncnTap==null)return false;float nearest=dp(24);java.util.Set<String> routes=new java.util.LinkedHashSet<>();
        for(NcnMapOverlay.Line line:ncnOverlay)for(int i=1;i<line.points.length();i++){float distance=editableEdgeDistance(line.points,i,x,y);if(distance<nearest-1){nearest=distance;routes.clear();routes.add(line.route);}else if(distance<=nearest+1)routes.add(line.route);}
        if(routes.isEmpty())return false;ncnTap.accept(routes);return true;
    }
    private MilepostMapOverlay mileposts;
    private boolean milepostsVisible;
    private android.location.Location mapLocation;
    private MapLocationControl.Indicator locationIndicator;

    void showMapLocation(android.location.Location location){
        mapLocation=location;
        if(locationIndicator==null)
            locationIndicator=new MapLocationControl.Indicator(getResources().getDisplayMetrics().density);
        // Keep the reported area in view for approximate fixes as well as GPS fixes.
        double zoom=16;
        if(location.hasAccuracy()&&location.getAccuracy()>0){
            double radius=MapLocationControl.Indicator.radiusPixels(clampLatitude(location.getLatitude()),
                    mapTileSize(),location.getAccuracy());
            double available=Math.min(getWidth(),getHeight())*.30;
            if(available>0)zoom=Math.min(zoom,log2(available/radius));
        }
        restoreCameraState(location.getLongitude(),location.getLatitude(),zoom);
    }

    void clearMapLocation(){
        mapLocation=null;
        invalidate();
    }

    private void drawMapLocation(Canvas canvas){
        if(mapLocation==null)return;
        double latitude=clampLatitude(mapLocation.getLatitude());
        float radius=mapLocation.hasAccuracy()?MapLocationControl.Indicator.radiusPixels(latitude,
                mapTileSize()*Math.pow(2,cameraZoom),mapLocation.getAccuracy()):0;
        locationIndicator.draw(canvas,screenX(mapLocation.getLongitude()),screenY(latitude),radius);
    }
    private final MilepostMapOverlay.Projection milepostProjection=new MilepostMapOverlay.Projection(){
        public float x(double lon){return screenX(lon);}public float y(double lat){return screenY(lat);}
    };
    void setMileposts(MilepostCatalogue.MapLocations markers,java.util.Map<String,MilepostPresentationReader.Discovery> discoveries){
        if(mileposts==null||mileposts.markers!=markers)
            mileposts=new MilepostMapOverlay(markers,getResources().getDisplayMetrics().density);
        if(discoveries!=null)mileposts.setDiscoveries(discoveries);
        invalidate();
    }
    private void drawMileposts(Canvas canvas){
        if(!milepostsVisible||mileposts==null)return;
        mileposts.project(centerLongitude,centerLatitude,cameraZoom,getWidth(),getHeight(),dp(48),milepostProjection);
        mileposts.draw(canvas,getResources().getDisplayMetrics().density);
    }
    private boolean tapMilepost(float x,float y){
        if(!milepostsVisible||mileposts==null)return false;
        int i=mileposts.hit(x,y,dp(24));if(i<0)return false;
        if(mileposts.counts[i]>1&&cameraZoom<MAX_ZOOM){zoomAt(2,x,y);return true;}
        if(mileposts.counts[i]>1){
            java.util.List<Integer> members=mileposts.members(i);
            CharSequence[] labels=new CharSequence[members.size()];
            for(int j=0;j<members.size();j++){
                int marker=members.get(j);
                labels[j]=mileposts.discovered(marker)
                        ?MilepostDetailsDialog.discoveredTitle(mileposts.markers.name[marker],mileposts.markers.design[marker])+" · Discovered"
                        :"Undiscovered Milepost";
            }
            new RoadprintsDialog.Builder(getContext()).setTitle("Nearby Millennium Mileposts")
                .setItems(labels,(dialog,which)->showMilepost(members.get(which))).setNegativeButton("Close",null).show();
        }else showMilepost(mileposts.indices[i]);
        return true;
    }
    private void showMilepost(int marker){
        MilepostDetailsDialog.show(getContext(),mileposts.discovery(marker),mileposts.markers.name[marker],
                mileposts.markers.design[marker],mileposts.markers.latitude[marker],mileposts.markers.longitude[marker]);
    }
    private boolean correctionDrawMode;
    private final List<JSONArray> correctionTrace = new ArrayList<>();
    private JSONArray activeCorrectionTrace;
    private OnCorrectionTraceListener correctionTraceListener;
    private final Paint selectedRoutePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint correctionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint correctionHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zoomControlBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zoomControlTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int pressedZoomControl;
    private OnRouteEdgeTapListener routeEdgeTapListener;
    private final Paint removedRoutePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint motorwayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint motorwayIncompletePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routeHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint attributionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint attributionBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint serviceStationPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint serviceStationOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private JSONArray serviceStations = new JSONArray();
    private String collectionKind=CollectionAccessStore.SERVICES;
    private Set<String> visitedServiceStationIds = Collections.emptySet();
    private final Paint messagePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private volatile boolean renderingActive=true;
    void setRenderingActive(boolean active){
        renderingActive=active;
        if(!active){tileBitmaps.evictAll();}else invalidate();
    }
    private final LruCache<String, Bitmap> tileBitmaps = new LruCache<>(48);
    private final Set<String> loadingTiles =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private double centerLongitude = -3.0;
    private double centerLatitude = 54.5;
    private double cameraZoom = 5.5;
    private double lastTouchX;
    private double lastTouchY;
    private boolean coordinatesValid;
    private boolean routeFitPending;
    private boolean overviewUpdate;
    private List<JSONArray> focusedFitGeometry;
    private boolean flatRoadMapStyle;

    public RoutePreviewView(Context context, JSONArray coordinates) {
        this(context, coordinates, Collections.emptyList());
    }

    public RoutePreviewView(
            Context context, JSONArray coordinates, List<JSONArray> matchedSegments) {
        this(context, coordinates, matchedSegments, false, false, true);
    }

    public RoutePreviewView(
            Context context, List<JSONArray> routeSections, boolean interactive) {
        this(context, null, routeSections, interactive, false, false);
    }

    /** Refresh an open journey aperture after matching without rebuilding its form. */
    private DiscoveryReplay discoveryReplay;
    private android.animation.ValueAnimator discoveryAnimator;
    private float discoveryFraction;
    private Runnable discoveryComplete;
    private final Paint replayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public void startDiscoveryReplay(DiscoveryReplay replay, Runnable complete) {
        stopDiscoveryReplay();
        discoveryReplay = replay;
        discoveryFraction = 0;
        discoveryComplete = complete;
        fitDiscoveryReplay();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            discoveryFraction = 1;
            invalidate(); completeDiscoveryReplay(); return;
        }
        discoveryAnimator = android.animation.ValueAnimator.ofFloat(0, 1);
        discoveryAnimator.setDuration(5500);
        discoveryAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
        discoveryAnimator.addUpdateListener(animator -> {
            discoveryFraction = (float) animator.getAnimatedValue(); invalidate();
        });
        discoveryAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator animator) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator animator) {
                if (!cancelled) completeDiscoveryReplay();
            }
        });
        discoveryAnimator.start();
    }

    /** Add confirmed highlights without restarting animation or changing the camera. */
    public void updateDiscoveryReplay(DiscoveryReplay replay) {
        if(discoveryReplay==null)return;
        discoveryReplay=replay;invalidate();
    }

    private void fitDiscoveryReplay() {
        DiscoveryReplay replay = discoveryReplay;
        if (replay == null || getWidth() <= 0 || getHeight() <= 0) return;
        double minX = 1, maxX = 0, minY = 1, maxY = 0;
        for (DiscoveryReplay.Section section : replay.routes) {
            for (int i = 0; i < section.points.length(); i++) {
                JSONArray point = section.points.optJSONArray(i);
                if (point == null) continue;
                double x = longitudeToUnitX(point.optDouble(0));
                double y = latitudeToUnitY(point.optDouble(1));
                minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            }
        }
        if (maxX >= minX && maxY >= minY) {
            double zoomX = log2(Math.max(1, getWidth() - dp(100)) / (Math.max(.000001, maxX - minX) * mapTileSize()));
            double zoomY = log2(Math.max(1, getHeight() - dp(260)) / (Math.max(.000001, maxY - minY) * mapTileSize()));
            restoreCameraState((minX + maxX) * 180 - 180, unitYToLatitude((minY + maxY) / 2),
                    Math.min(zoomX, zoomY));
        }
    }

    public void stopDiscoveryReplay() {
        if (discoveryAnimator != null) { discoveryAnimator.cancel(); discoveryAnimator = null; }
        discoveryReplay = null;
        discoveryComplete = null;
        invalidate();
    }

    /** Freeze the final journey overlay without restoring the overview camera. */
    public void finishDiscoveryReplay() {
        if (discoveryReplay == null) return;
        if (discoveryAnimator != null) { discoveryAnimator.cancel(); discoveryAnimator = null; }
        discoveryFraction = 1;
        invalidate();
        completeDiscoveryReplay();
    }

    private void completeDiscoveryReplay() {
        Runnable complete = discoveryComplete;
        discoveryComplete = null;
        if (complete != null) complete.run();
    }

    @Override protected void onDetachedFromWindow() {
        finishDiscoveryReplay();
        super.onDetachedFromWindow();
    }

    private void drawDiscoveryReplay(Canvas canvas) {
        if (discoveryReplay == null) return;
        float routeFraction = Math.min(1, discoveryFraction / .65f);
        int total = 0;
        for (DiscoveryReplay.Section section : discoveryReplay.routes) total += section.points.length();
        for(int pass=0;pass<2;pass++){
            float remaining = total * routeFraction;
            for (DiscoveryReplay.Section section : discoveryReplay.routes) {
                float fraction = Math.min(1, Math.max(0, remaining / section.points.length()));
                drawReplaySection(canvas, section, fraction, false,pass==0);
                remaining -= section.points.length();
            }
        }
        if (discoveryFraction > .65f) {
            float fraction = Math.min(1, (discoveryFraction - .65f) / .35f);
            for(int pass=0;pass<2;pass++)for (DiscoveryReplay.Section section : discoveryReplay.discoveries)
                drawReplaySection(canvas, section, fraction, true,pass==0);
        }
    }

    private void drawReplaySection(Canvas canvas, DiscoveryReplay.Section section, float fraction, boolean fresh,boolean halo) {
        if (fraction <= 0) return;
        Path path = new Path();
        for (int i = 0; i < section.points.length(); i++) {
            JSONArray point = section.points.optJSONArray(i);
            if (point == null) continue;
            float x = screenX(point.optDouble(0)), y = screenY(point.optDouble(1));
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        android.graphics.PathMeasure measure = new android.graphics.PathMeasure(path, false);
        Path visible = new Path();
        measure.getSegment(0, measure.getLength() * fraction, visible, true);
        replayPaint.setStyle(Paint.Style.STROKE);
        replayPaint.setStrokeCap(Paint.Cap.ROUND);
        replayPaint.setStrokeJoin(Paint.Join.ROUND);
        replayPaint.setColor(halo?Color.WHITE:fresh?0xFFF7C450:section.color);
        replayPaint.setStrokeWidth(dp(halo?(fresh?11:9):(fresh?8:5)));
        canvas.drawPath(visible, replayPaint);
        if (!halo && !fresh && fraction < 1) {
            float[] head = new float[2];
            measure.getPosTan(measure.getLength() * fraction, head, null);
            replayPaint.setStyle(Paint.Style.FILL); replayPaint.setColor(0xFFF7C450);
            canvas.drawCircle(head[0], head[1], dp(6), replayPaint);
        }
    }

    public void setReplayContext(List<JSONArray> roads, List<JSONArray> motorways, List<JSONArray> aRoads) {
        double[] camera = cameraState();
        setRouteData(null, roads);
        setMotorwaySegments(motorways);
        setARoadCoverageSegments(java.util.Collections.emptyList(), aRoads);
        restoreCameraState(camera[0], camera[1], camera[2]);
        routeFitPending = false;
    }

    private LocalRoadLayer localRoadLayer;
    // UI-owned, read-only during drawing. No per-journey raw polylines.
    // The preview uses a strict ~2MiB conservative geometry/index budget.
    // It is disposable and never retains attribution history or GPS tracks.
    private final CanonicalPreviewIndex<CanonicalPreviewGeometry> progressiveLocalRoadLayers =
            new CanonicalPreviewIndex<>(8_192, 16_384, 2 * 1024 * 1024);
    void clearProgressiveLocalRoadLayers() {
        progressiveLocalRoadLayers.clear();
        invalidate();
    }
    void replaceProgressiveLocalRoadSections(
            java.util.List<CanonicalPreviewGeometry> replacements) {
        boolean changed = false;
        for (CanonicalPreviewGeometry section : replacements) {
            if (progressiveLocalRoadLayers.replace(section.id, section, section.lineCount()))
                changed = true;
        }
        if (changed) {
            localRoadPaint.setColor(MapLayerPreferences.LOCAL_ROAD_COLOR);
            localRoadPaint.setStyle(Paint.Style.STROKE);
            localRoadPaint.setStrokeWidth(dp(4));
            localRoadPaint.setStrokeCap(Paint.Cap.BUTT);
            coordinatesValid = true;
            invalidate();
        }
    }
    int progressivePreviewSections() { return progressiveLocalRoadLayers.sectionCount(); }
    int progressivePreviewLines() { return progressiveLocalRoadLayers.lineCount(); }
    int progressivePreviewEstimatedBytes() { return progressiveLocalRoadLayers.estimatedBytes(); }
    int progressivePreviewRejectedUpdates() { return progressiveLocalRoadLayers.rejectedUpdates(); }
    private final float[] localRoadBatch = new float[4096];
    private final Paint localRoadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<JSONArray> ferrySegments=new ArrayList<>();
    private final Paint ferryPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    void setLocalRoadLayer(LocalRoadLayer layer) {
        progressiveLocalRoadLayers.clear();
        localRoadLayer = layer;
        localRoadPaint.setColor(MapLayerPreferences.LOCAL_ROAD_COLOR);
        localRoadPaint.setStyle(Paint.Style.STROKE);
        localRoadPaint.setStrokeWidth(dp(4));
        localRoadPaint.setStrokeCap(Paint.Cap.BUTT);
        if (layer != null && !layer.isEmpty()) {
            coordinatesValid = true;
            routeFitPending = true;
            fitRouteIfReady();
        }
        invalidate();
    }

    private final Paint railPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<JSONArray> railSections = Collections.emptyList();

    RailStationOverlay stationOverlay;
    private List<JSONArray> remainingTracks=Collections.emptyList();
    void remainingTracks(List<JSONArray> tracks) {
        renderGeometry.invalidateLayer(remainingTracks);
        remainingTracks=tracks;
        invalidate();
    }
    boolean hasRailSections() { return !railSections.isEmpty(); }
    private boolean trainOnly;
    void setTrainOnly(boolean enabled) {
        if (trainOnly && !enabled) focusedFitGeometry=null;
        trainOnly=enabled;
        invalidate();
    }

    void setRailCollectionSections(List<JSONArray> lines) {
        setRailSections(lines);
        railPaint.setColor(0xff008343);
    }

    void setRailSections(List<JSONArray> lines) {
        if (railSections == lines) return;
        renderGeometry.invalidateLayer(railSections);
        railSections = lines;
        railPaint.setColor(MapLayerPreferences.Layer.RAIL.color);
        railPaint.setStyle(Paint.Style.STROKE);
        railPaint.setStrokeWidth(dp(4));
        railPaint.setStrokeCap(Paint.Cap.ROUND);
        railPaint.setStrokeJoin(Paint.Join.ROUND);
        invalidate();
    }

    public void setFerrySegments(List<JSONArray> routes) {
        renderGeometry.invalidateLayer(ferrySegments);
        ferrySegments.clear();
        if(routes!=null)for(JSONArray route:routes)if(hasRoutePoints(route))ferrySegments.add(route);
        ferryPaint.setColor(0xFF008A99);ferryPaint.setStyle(Paint.Style.STROKE);ferryPaint.setStrokeWidth(4*getResources().getDisplayMetrics().density);
        ferryPaint.setStrokeCap(Paint.Cap.ROUND);
        coordinatesValid=hasRoutePoints(coordinates)||!matchedSegments.isEmpty()||!ferrySegments.isEmpty();
        routeFitPending=coordinatesValid;invalidate();
    }

    interface ContinuationTap { void onTap(double lat, double lon, List<String> ids); }
    private List<OverseasContinuation> continuations = java.util.Collections.emptyList();
    private ContinuationTap continuationTap;
    void setContinuations(List<OverseasContinuation> lines, ContinuationTap listener) {
        continuations = lines;
        continuationTap = listener;
        invalidate();
    }

    public void setRouteData(JSONArray coordinates, List<JSONArray> sections) {
        continuations = java.util.Collections.emptyList();
        continuationTap = null;
        // A caller may republish a mutated array with the same point count.
        // Identity lookup avoids structural JSON hashing while retiring its old world path.
        java.util.IdentityHashMap<JSONArray,Boolean> previous=new java.util.IdentityHashMap<>();
        if(this.coordinates!=null)previous.put(this.coordinates,true);
        for(JSONArray row:matchedSegments)previous.put(row,true);
        if(coordinates!=null&&previous.containsKey(coordinates))MapRenderGeometry.invalidatePrepared(coordinates);
        if(sections!=null)for(JSONArray row:sections)if(previous.containsKey(row))MapRenderGeometry.invalidatePrepared(row);
        renderGeometry.clear();
        this.coordinates = coordinates;
        matchedSegments.clear();
        if (sections != null) for (JSONArray section : sections)
            if (hasRoutePoints(section)) matchedSegments.add(section);
        coordinatesValid = hasRoutePoints(coordinates) || !matchedSegments.isEmpty();
        routeFitPending = coordinatesValid;
        invalidate();
    }

    public interface OnRouteEdgeTapListener {
        void onRouteEdgesTap(Set<Integer> edgeIndices);
    }

    public interface OnServiceStationTapListener {
        void onServiceStationTap(org.json.JSONObject station);
    }

    public interface OnMapRoadTapListener {
        void onMapRoadTap(double latitude, double longitude);
    }

    interface OnLocalRoadTapListener {
        void onLocalRoadTap(LocalRoadCoverage.Line line, double fraction);
    }

    private OnLocalRoadTapListener localRoadTapListener;

    void setLocalRoadTapListener(OnLocalRoadTapListener listener) {
        localRoadTapListener = listener;
    }

    private OnMapRoadTapListener mapRoadTapListener;

    public void setMapRoadTapListener(OnMapRoadTapListener listener) {
        mapRoadTapListener = listener;
    }

    private OnServiceStationTapListener serviceStationTapListener;

    public void setServiceStationTapListener(OnServiceStationTapListener listener) {
        serviceStationTapListener = listener;
    }

    public interface OnCorrectionTraceListener {
        void onCorrectionTrace(JSONArray coordinates);
    }

    public void setCorrectionTraceListener(OnCorrectionTraceListener listener) {
        correctionTraceListener = listener;
    }

    public void setCorrectionDrawMode(boolean enabled) {
        correctionDrawMode = enabled;
        if (!enabled) activeCorrectionTrace = null;
        invalidate();
    }

    public void setCorrectionTrace(JSONArray coordinates) {
        correctionTrace.clear();
        if (hasRoutePoints(coordinates)) correctionTrace.add(coordinates);
        invalidate();
    }

    public RoutePreviewView(Context context, JSONArray coordinates,
                            List<JSONArray> matchedSegments, Set<Integer> removedEdges,
                            OnRouteEdgeTapListener listener) {
        this(context, coordinates, matchedSegments, true, false, true);
        this.routeEditMode = true;
        this.removedRouteEdges = removedEdges == null ? Collections.emptySet() : removedEdges;
        this.routeEdgeTapListener = listener;
        removedRoutePaint.setColor(Color.rgb(190, 55, 55));
        removedRoutePaint.setStyle(Paint.Style.STROKE);
        removedRoutePaint.setStrokeWidth(dp(4));
        removedRoutePaint.setStrokeCap(Paint.Cap.ROUND);
        removedRoutePaint.setStrokeJoin(Paint.Join.ROUND);
        removedRoutePaint.setPathEffect(new android.graphics.DashPathEffect(
                new float[]{dp(7), dp(5)}, 0));
    }

    /** Overview maps do not label endpoints from unrelated saved journeys. */
    public static RoutePreviewView overview(Context context) {
        return new RoutePreviewView(context, null, Collections.emptyList(), true, true, false);
    }

    public RoutePreviewView(Context context) {
        this(context, null, Collections.emptyList(), true, true, true);
    }

    private RoutePreviewView(
            Context context, JSONArray coordinates, List<JSONArray> matchedSegments,
            boolean interactive, boolean showEmptyMessage, boolean showEndpointMarkers) {
        super(context);
        this.coordinates = coordinates;
        this.matchedSegments = new ArrayList<>();
        if (matchedSegments != null) {
            for (JSONArray segment : matchedSegments) {
                if (hasRoutePoints(segment)) this.matchedSegments.add(segment);
            }
        }
        this.interactive = interactive;
        this.showEmptyMessage = showEmptyMessage;
        this.showEndpointMarkers = showEndpointMarkers;
        this.coordinatesValid = hasRoutePoints(coordinates) || !this.matchedSegments.isEmpty();
        this.routeFitPending = coordinatesValid;

        routePaint.setColor(MapLayerPreferences.Layer.TRAVEL.color);
        routePaint.setStyle(Paint.Style.STROKE);
        routePaint.setStrokeWidth(dp(7));
        routePaint.setStrokeCap(Paint.Cap.ROUND);
        routePaint.setStrokeJoin(Paint.Join.ROUND);
        motorwayPaint.setColor(MapLayerPreferences.Layer.MOTORWAYS.color);
        motorwayPaint.setStyle(Paint.Style.STROKE);
        motorwayPaint.setStrokeWidth(dp(4));
        motorwayPaint.setStrokeCap(Paint.Cap.ROUND);
        motorwayPaint.setStrokeJoin(Paint.Join.ROUND);
        motorwayIncompletePaint.setColor(MapLayerPreferences.Layer.REMAINING.color);
        motorwayIncompletePaint.setStyle(Paint.Style.STROKE);
        motorwayIncompletePaint.setStrokeWidth(dp(4));
        motorwayIncompletePaint.setStrokeCap(Paint.Cap.ROUND);
        motorwayIncompletePaint.setStrokeJoin(Paint.Join.ROUND);
        aRoadPaint.setColor(MapLayerPreferences.Layer.A_ROADS.color);
        aRoadPaint.setStyle(Paint.Style.STROKE);
        aRoadPaint.setStrokeWidth(dp(4));
        aRoadPaint.setStrokeCap(Paint.Cap.ROUND);
        aRoadPaint.setStrokeJoin(Paint.Join.ROUND);
        aRoadIncompletePaint.setColor(MapLayerPreferences.Layer.REMAINING.color);
        aRoadIncompletePaint.setStyle(Paint.Style.STROKE);
        aRoadIncompletePaint.setStrokeWidth(dp(4));
        aRoadIncompletePaint.setStrokeCap(Paint.Cap.ROUND);
        aRoadIncompletePaint.setStrokeJoin(Paint.Join.ROUND);
        settlementBoundaryPaint.setColor(Color.rgb(228, 87, 87));
        settlementBoundaryPaint.setStyle(Paint.Style.STROKE);
        settlementBoundaryPaint.setStrokeWidth(dp(3));
        settlementBoundaryPaint.setStrokeCap(Paint.Cap.ROUND);
        settlementBoundaryPaint.setStrokeJoin(Paint.Join.ROUND);
        routeHaloPaint.setColor(Color.WHITE);
        routeHaloPaint.setStyle(Paint.Style.STROKE);
        routeHaloPaint.setStrokeWidth(dp(10));
        routeHaloPaint.setStrokeCap(Paint.Cap.ROUND);
        routeHaloPaint.setStrokeJoin(Paint.Join.ROUND);
        selectedRoutePaint.setColor(Color.rgb(218, 55, 55));
        selectedRoutePaint.setStyle(Paint.Style.STROKE);
        selectedRoutePaint.setStrokeWidth(dp(12));
        selectedRoutePaint.setStrokeCap(Paint.Cap.ROUND);
        selectedRoutePaint.setStrokeJoin(Paint.Join.ROUND);
        correctionPaint.setColor(Color.rgb(20, 160, 145));
        correctionPaint.setStyle(Paint.Style.STROKE);
        correctionPaint.setStrokeWidth(dp(8));
        correctionPaint.setStrokeCap(Paint.Cap.ROUND);
        correctionPaint.setStrokeJoin(Paint.Join.ROUND);
        correctionHaloPaint.setColor(Color.WHITE);
        correctionHaloPaint.setStyle(Paint.Style.STROKE);
        correctionHaloPaint.setStrokeWidth(dp(14));
        correctionHaloPaint.setStrokeCap(Paint.Cap.ROUND);
        correctionHaloPaint.setStrokeJoin(Paint.Join.ROUND);
        zoomControlBackgroundPaint.setColor(Color.WHITE);
        zoomControlTextPaint.setColor(Color.rgb(18, 37, 75));
        zoomControlTextPaint.setTextAlign(Paint.Align.CENTER);
        zoomControlTextPaint.setTextSize(dp(28));
        zoomControlTextPaint.setTypeface(android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL));
        markerTextPaint.setColor(Color.WHITE);
        markerTextPaint.setTextAlign(Paint.Align.CENTER);
        markerTextPaint.setTextSize(dp(11));
        markerTextPaint.setTypeface(android.graphics.Typeface.create(
                "sans-serif", android.graphics.Typeface.BOLD));
        serviceStationPaint.setStyle(Paint.Style.FILL);
        serviceStationOutlinePaint.setStyle(Paint.Style.FILL);
        serviceStationOutlinePaint.setColor(Color.WHITE);
        attributionPaint.setColor(Color.rgb(18, 37, 75));
        attributionPaint.setTextSize(dp(10));
        attributionPaint.setTypeface(android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL));
        attributionBackgroundPaint.setColor(0xEFFFFFFF);
        messagePaint.setColor(Color.rgb(35, 55, 86));
        messagePaint.setTextAlign(Paint.Align.CENTER);
        messagePaint.setTextSize(dp(13));
        setBackgroundColor(Color.rgb(239, 246, 250));
        setMinimumHeight(Math.round(dp(180)));

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                if (!RoutePreviewView.this.interactive) return false;
                zoomAt(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent event) {
                if (RoutePreviewView.this.routeEditMode) {
                    int zoomControl = zoomControlAt(event.getX(), event.getY());
                    if (zoomControl != 0) applyZoomControl(zoomControl, event.getX(), event.getY());
                    else if (!RoutePreviewView.this.correctionDrawMode)
                        tapNearestRouteEdge(event.getX(), event.getY());
                    return true;
                }
                if(stationOverlay!=null && stationOverlay.tap(event.getX(),event.getY())) return true;
                if(tapMilepost(event.getX(),event.getY()))return true;
                if (tapNcn(event.getX(),event.getY()))return true;
                if (tapServiceStation(event.getX(), event.getY())) return true;
                return tapMapRoad(event.getX(), event.getY());
            }

            @Override
            public boolean onDoubleTap(MotionEvent event) {
                if (!RoutePreviewView.this.interactive) return false;
                zoomAt(1.6, event.getX(), event.getY());
                return true;
            }
        });
    }

    /** Adds the local service-station catalogue as map pins. */
    public void setServiceStations(JSONArray stations, Set<String> visitedIds) {
        setCollectionVenues(CollectionAccessStore.SERVICES,stations,visitedIds);
    }
    public void setCollectionVenues(String id,JSONArray stations,Set<String> visitedIds) {
        collectionKind=id;
        serviceStations = stations == null ? new JSONArray() : stations;
        visitedServiceStationIds = visitedIds == null
                ? Collections.emptySet() : new java.util.HashSet<>(visitedIds);
        if (serviceStations.length() > 0) {
            coordinatesValid = true;
            routeFitPending = true;
            fitRouteIfReady();
        }
        invalidate();
    }

    /** Adds the POC-style blue motorway evidence over the normal journey map. */
    public void setMotorwaySegments(List<JSONArray> segments) {
        renderGeometry.invalidateLayer(motorwaySegments);
        motorwaySegments.clear();
        if (segments != null) {
            for (JSONArray segment : segments) {
                if (hasRoutePoints(segment)) motorwaySegments.add(segment);
            }
        }
        if (!motorwaySegments.isEmpty()) {
            coordinatesValid = true;
            routeFitPending = true;
            fitRouteIfReady();
        }
        invalidate();
    }

    public void setMotorwayCoverageSegments(List<JSONArray> incomplete, List<JSONArray> covered) {
        replaceSegments(incompleteMotorwaySegments, incomplete);
        replaceSegments(coveredMotorwaySegments, covered);
        if (!incompleteMotorwaySegments.isEmpty() || !coveredMotorwaySegments.isEmpty()) {
            coordinatesValid = true;
            routeFitPending = true;
            fitRouteIfReady();
        }
        invalidate();
    }

    private ARoadDisplayBuffer extraRemaining, extraCovered;

    void setARoadBuffers(ARoadDisplayBuffer remaining, ARoadDisplayBuffer covered) {
        extraRemaining = remaining;
        extraCovered = covered;
        invalidate();
    }

    private void drawARoadBuffer(Canvas canvas, ARoadDisplayBuffer buffer, Paint paint) {
        if (buffer == null || buffer.edges() == 0) return;
        double scale = mapTileSize() * Math.pow(2.0, cameraZoom);
        buffer.draw(canvas, paint, getWidth() / 2.0 - longitudeToUnitX(centerLongitude) * scale,
                getHeight() / 2.0 - latitudeToUnitY(centerLatitude) * scale,
                scale, getWidth(), getHeight(), localRoadBatch);
    }

    public void setARoadCoverageSegments(List<JSONArray> incomplete, List<JSONArray> covered) {
        extraRemaining = extraCovered = null;
        replaceSegments(incompleteARoadSegments, incomplete);
        replaceSegments(coveredARoadSegments, covered);
        if (!incompleteARoadSegments.isEmpty() || !coveredARoadSegments.isEmpty()) {
            coordinatesValid = true;
            routeFitPending = true;
            fitRouteIfReady();
        }
        invalidate();
    }

    public void setSettlementBoundary(org.json.JSONObject boundary) {
        settlementBoundaryRings.clear();
        collectSettlementRings(boundary);
        if (!settlementBoundaryRings.isEmpty()) {
            coordinatesValid = true;
            routeFitPending = true;
            fitRouteIfReady();
        }
        invalidate();
    }

    private void collectSettlementRings(org.json.JSONObject value) {
        if (value == null) return;
        String type = value.optString("type", "");
        if ("FeatureCollection".equals(type)) {
            org.json.JSONArray features = value.optJSONArray("features");
            if (features != null) for (int index = 0; index < features.length(); index++)
                collectSettlementRings(features.optJSONObject(index));
            return;
        }
        if ("Feature".equals(type)) {
            collectSettlementRings(value.optJSONObject("geometry"));
            return;
        }
        org.json.JSONArray coordinates = value.optJSONArray("coordinates");
        if ("Polygon".equals(type) && coordinates != null) {
            addBoundaryRing(coordinates.optJSONArray(0));
        } else if ("MultiPolygon".equals(type) && coordinates != null) {
            for (int index = 0; index < coordinates.length(); index++)
                addBoundaryRing(coordinates.optJSONArray(index) == null ? null
                        : coordinates.optJSONArray(index).optJSONArray(0));
        }
    }

    private void addBoundaryRing(JSONArray ring) {
        if (ring != null && ring.length() >= 4) settlementBoundaryRings.add(ring);
    }

    private void replaceSegments(List<JSONArray> target, List<JSONArray> source) {
        renderGeometry.invalidateLayer(target);
        target.clear();
        if (source == null) return;
        for (JSONArray segment : source) {
            if (hasRoutePoints(segment)) target.add(segment);
        }
    }

    public void setFlatRoadMapStyle(boolean flat) {
        flatRoadMapStyle = flat;
        if (flat) routePaint.setStrokeWidth(dp(5));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        fitRouteIfReady();
        if (discoveryReplay != null) fitDiscoveryReplay();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long frameStarted=android.os.SystemClock.elapsedRealtime();
        super.onDraw(canvas);
        if(routeEditMode)renderGeometry.clear();
        canvas.drawColor(Color.rgb(239, 246, 250));
        boolean hasTiles = drawTiles(canvas);
        if (!routeEditMode) renderGeometry.beginViewport(mapTileSize() * Math.pow(2.0, cameraZoom) / (2 * Math.PI * 6378137),
                MapRenderGeometry.x(centerLongitude), MapRenderGeometry.y(centerLatitude), getWidth(), getHeight());
        long tilesFinished=android.os.SystemClock.elapsedRealtime();

        // Composite the existing road overlays as one layer so overlaps also stay at 50%.
        int roadsLayer = !coordinatesValid || discoveryReplay == null && ncnOverlay==null ? -1
                : canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), ncnOverlay==null?128:65);
        if (coordinatesValid) {
            if(boundaryVisible) for (JSONArray ring : settlementBoundaryRings)
                drawRoute(canvas, ring, settlementBoundaryPaint, null);
            boolean hasMatchedRoute = !matchedSegments.isEmpty();
            if (travelVisible && hasMatchedRoute) {
                if (routeEditMode) {
                    for(JSONArray extension:routeExtensions)drawRoute(canvas,extension,routeHaloPaint,null);
                    drawEditableRoutes(canvas);
                    for (JSONArray extension : routeExtensions) {
                        drawRoute(canvas, extension, routePaint,null);
                    }
                } else {
                    // Paint every outline before any centreline. A later
                    // section's round white cap must not cut the preceding line.
                    if (!flatRoadMapStyle) drawRoadLayer(canvas, matchedSegments, routeHaloPaint);
                    drawRoadLayer(canvas, matchedSegments, routePaint);
                }
            } else if (travelVisible && hasRoutePoints(coordinates)) {
                drawRoute(canvas, coordinates, routePaint,
                        flatRoadMapStyle ? null : routeHaloPaint);
            }
            if (travelVisible && !continuations.isEmpty()) {
                double scale = mapTileSize() * Math.pow(2.0, cameraZoom);
                double left = getWidth() / 2.0 - longitudeToUnitX(centerLongitude) * scale;
                double top = getHeight() / 2.0 - latitudeToUnitY(centerLatitude) * scale;
                for (OverseasContinuation part : continuations)
                    part.draw(canvas, routePaint, left, top, scale, getWidth(), getHeight(), localRoadBatch);
            }
            if (travelVisible && ((localRoadLayer != null && !localRoadLayer.isEmpty())
                    || progressiveLocalRoadLayers.sectionCount() != 0)) {
                double world = mapTileSize() * Math.pow(2.0, cameraZoom);
                double xOffset = getWidth() / 2.0 - longitudeToUnitX(centerLongitude) * world;
                double yOffset = getHeight() / 2.0 - latitudeToUnitY(centerLatitude) * world;
                if (localRoadLayer != null && !localRoadLayer.isEmpty())
                    localRoadLayer.draw(canvas, localRoadPaint, xOffset, yOffset,
                            world, getWidth(), getHeight(), localRoadBatch);
                int previewBatchFloats = 0;
                for (CanonicalPreviewGeometry chunk : progressiveLocalRoadLayers.layers())
                    previewBatchFloats = chunk.appendVisibleLines(canvas, localRoadPaint,
                            xOffset, yOffset, world, getWidth(), getHeight(),
                            localRoadBatch, previewBatchFloats);
                if (previewBatchFloats != 0)
                    canvas.drawLines(localRoadBatch, 0, previewBatchFloats, localRoadPaint);
            }
            if (remainingVisible) {
                drawRoadLayer(canvas, incompleteMotorwaySegments, motorwayIncompletePaint);
                drawRoadLayer(canvas, incompleteARoadSegments, aRoadIncompletePaint);
                drawARoadBuffer(canvas, extraRemaining, aRoadIncompletePaint);
            }
            if (aRoadVisible) {
                drawRoadLayer(canvas, coveredARoadSegments, aRoadPaint);
                drawARoadBuffer(canvas, extraCovered, aRoadPaint);
            }
            if (motorwayVisible) {
                drawRoadLayer(canvas, coveredMotorwaySegments, motorwayPaint);
                drawRoadLayer(canvas, motorwaySegments, motorwayPaint);
            }
            drawRoadLayer(canvas, ferrySegments, ferryPaint);
            if (showEndpointMarkers) {
                JSONArray startEndRoute = hasRoutePoints(coordinates)
                        ? coordinates : hasMatchedRoute ? matchedSegments.get(0)
                        : firstMotorwayRoute();
                JSONArray endRoute = hasRoutePoints(coordinates)
                        ? coordinates : hasMatchedRoute
                                ? matchedSegments.get(matchedSegments.size() - 1)
                                : lastMotorwayRoute();
                if (hasRoutePoints(startEndRoute))
                    drawEndpoint(canvas, startEndRoute, 0, Color.rgb(35, 140, 75), "S");
                if (hasRoutePoints(endRoute))
                    drawEndpoint(canvas, endRoute, endRoute.length() - 1,
                            Color.rgb(190, 55, 55), "E");
            }
        } else if (!trainOnly && discoveryReplay == null && railSections.isEmpty()) {
            if (showEmptyMessage) { if (!overviewLoading && ncnOverlay==null && mapLocation==null) drawEmptyMessage(canvas); }
            else drawMessage(canvas, "Not enough GPS points for a route preview");
        }

        if (roadsLayer >= 0) canvas.restoreToCount(roadsLayer);
        if(stationOverlay!=null && !remainingTracks.isEmpty()) drawRoadLayer(canvas,remainingTracks,stationOverlay.track);
        if (!railSections.isEmpty() && discoveryReplay == null) drawRoadLayer(canvas, railSections, railPaint);
        if(stationOverlay!=null) stationOverlay.draw(canvas);
        long roadsFinished=android.os.SystemClock.elapsedRealtime();
        drawNcn(canvas);
        long ncnFinished=android.os.SystemClock.elapsedRealtime();
        drawServiceStations(canvas);
        drawMileposts(canvas);
        if(discoveryReplay==null)drawMapLocation(canvas);
        drawDiscoveryReplay(canvas);
        drawAttribution(canvas);
        if (!hasTiles) {
            if(mapLocation!=null&&discoveryReplay==null)
                drawMessage(canvas,"Basemap unavailable",Math.max(getHeight()/2f,getHeight()-dp(100)));
            else drawMessage(canvas,(coordinatesValid || discoveryReplay != null)
                    ? "Map tiles unavailable · showing route only"
                    : "Map tiles unavailable · check connection");
        }
        if (routeEditMode) {
            drawCorrectionTraces(canvas);
            if (correctionDrawMode) drawCorrectionModeHint(canvas);
            drawZoomControls(canvas);
        }
        long frameMs=android.os.SystemClock.elapsedRealtime()-frameStarted;
        if(frameMs>=100&&frameStarted-lastSlowFrameReport>=5000){lastSlowFrameReport=frameStarted;
            PerformanceDiagnostics.timing("map_slow_frame",frameMs,"tiles_ms="+(tilesFinished-frameStarted)+" roads_ms="+(roadsFinished-tilesFinished)
                    +" ncn_ms="+(ncnFinished-roadsFinished)+" other_ms="+(android.os.SystemClock.elapsedRealtime()-ncnFinished)
                    +" path_builds="+renderGeometry.builds+" path_hits="+renderGeometry.hits+" culled="+renderGeometry.culled
                    +" road_sections="+matchedSegments.size()+" ncn_lines="+(ncnOverlay==null?0:ncnOverlay.size())+" heap_mb="+((Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576));}
    }

    public void setMapLayersFromPreferences(){
        milepostsVisible=MapLayerPreferences.milepostsVisible(getContext());
        travelVisible=MapLayerPreferences.visible(getContext(),MapLayerPreferences.Layer.TRAVEL);
        motorwayVisible=MapLayerPreferences.visible(getContext(),MapLayerPreferences.Layer.MOTORWAYS);
        aRoadVisible=MapLayerPreferences.visible(getContext(),MapLayerPreferences.Layer.A_ROADS);
        remainingVisible=MapLayerPreferences.visible(getContext(),MapLayerPreferences.Layer.REMAINING);
        boundaryVisible=MapLayerPreferences.visible(getContext(),MapLayerPreferences.Layer.BOUNDARIES);
        invalidate();
    }

    private void drawCorrectionModeHint(Canvas canvas) {
        Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
        background.setColor(0xE610285D);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.WHITE);
        text.setTextSize(dp(13));
        text.setTypeface(android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL));
        text.setTextAlign(Paint.Align.LEFT);
        String label = "TRACE MODE · drag to draw";
        float left = dp(12), top = dp(12);
        float width = text.measureText(label) + dp(22), height = dp(38);
        canvas.drawRoundRect(new RectF(left, top, left + width, top + height),
                dp(9), dp(9), background);
        canvas.drawText(label, left + dp(11),
                top + height / 2f - (text.ascent() + text.descent()) / 2f, text);
    }

    private void drawCorrectionTraces(Canvas canvas) {
        for (JSONArray correction : correctionTrace) {
            drawRoute(canvas, correction, correctionHaloPaint, null);
            drawRoute(canvas, correction, correctionPaint, null);
        }
        if (activeCorrectionTrace != null) {
            drawRoute(canvas, activeCorrectionTrace, correctionHaloPaint, null);
            drawRoute(canvas, activeCorrectionTrace, correctionPaint, null);
        }
    }

    private RectF zoomControlRect(int index) {
        float size = dp(44);
        float right = getWidth() - dp(14);
        float top = dp(14) + index * dp(52);
        return new RectF(right - size, top, right, top + size);
    }

    private int zoomControlAt(float x, float y) {
        if (!routeEditMode) return 0;
        if (zoomControlRect(0).contains(x, y)) return 1;
        if (zoomControlRect(1).contains(x, y)) return -1;
        return 0;
    }

    private void drawZoomControls(Canvas canvas) {
        for (int control : new int[]{1, -1}) {
            RectF rect = zoomControlRect(control == 1 ? 0 : 1);
            canvas.drawRoundRect(rect, dp(9), dp(9), zoomControlBackgroundPaint);
            canvas.drawText(control == 1 ? "+" : "−", rect.centerX(),
                    rect.centerY() - (zoomControlTextPaint.ascent()
                            + zoomControlTextPaint.descent()) / 2,
                    zoomControlTextPaint);
        }
    }

    private void applyZoomControl(int control, float x, float y) {
        zoomAt(control > 0 ? 1.5 : 1.0 / 1.5, x, y);
    }

    /** Fit newly supplied focused geometry now or after layout, once per geometry publication. */
    void fitRoadGeometry(List<JSONArray> geometry) {
        focusedFitGeometry=new ArrayList<>();
        if(geometry!=null)for(JSONArray line:geometry){if(line==null)continue;JSONArray valid=new JSONArray();
            for(int i=0;i<line.length();i++){JSONArray p=line.optJSONArray(i);if(p!=null&&Double.isFinite(p.optDouble(0,Double.NaN))&&Double.isFinite(p.optDouble(1,Double.NaN)))valid.put(p);}
            if(valid.length()>0)focusedFitGeometry.add(valid);
        }
        if(focusedFitGeometry.isEmpty())return;
        routeFitPending=true;fitRouteIfReady();invalidate();
    }

    void beginOverviewUpdate(){overviewUpdate=true;}
    void endOverviewUpdate(boolean fit){
        overviewUpdate=false;
        if(fit)fitRouteIfReady();else routeFitPending=false;
        invalidate();
    }
    private void fitRouteIfReady() {
        if (overviewUpdate || !routeFitPending || getWidth() <= 0 || getHeight() <= 0) return;
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        try {
            // Local settlement views are framed by their boundary. Matched
            // roads may continue far beyond town limits and must not zoom out
            // the map just to include those off-screen ends.
            List<JSONArray> fitRoutes = new ArrayList<>();
            if(focusedFitGeometry!=null)fitRoutes.addAll(focusedFitGeometry);
            else if (!settlementBoundaryRings.isEmpty()) {
                fitRoutes.addAll(settlementBoundaryRings);
            } else {
                fitRoutes.addAll(ferrySegments);
                fitRoutes.addAll(matchedSegments);
                if (localRoadLayer != null && !localRoadLayer.isEmpty()) {
                    minX = longitudeToUnitX(localRoadLayer.west);
                    maxX = longitudeToUnitX(localRoadLayer.east);
                    minY = latitudeToUnitY(localRoadLayer.north);
                    maxY = latitudeToUnitY(localRoadLayer.south);
                }
                fitRoutes.addAll(routeExtensions);
                if (hasRoutePoints(coordinates)) fitRoutes.add(coordinates);
                fitRoutes.addAll(motorwaySegments);
                fitRoutes.addAll(incompleteMotorwaySegments);
                fitRoutes.addAll(coveredMotorwaySegments);
                fitRoutes.addAll(incompleteARoadSegments);
                fitRoutes.addAll(coveredARoadSegments);
            }
            for (JSONArray routeCoordinates : fitRoutes) {
                for (int index = 0; index < routeCoordinates.length(); index++) {
                    org.json.JSONArray point = routeCoordinates.getJSONArray(index);
                    double lon = point.getDouble(0);
                    double lat = clampLatitude(point.getDouble(1));
                    minX = Math.min(minX, longitudeToUnitX(lon));
                    maxX = Math.max(maxX, longitudeToUnitX(lon));
                    minY = Math.min(minY, latitudeToUnitY(lat));
                    maxY = Math.max(maxY, latitudeToUnitY(lat));
                }
            }
            if (focusedFitGeometry==null&&settlementBoundaryRings.isEmpty()) {
                for (int i = 0; i < serviceStations.length(); i++) {
                    org.json.JSONObject station = serviceStations.optJSONObject(i);
                    if (station == null) continue;
                    double lon = station.optDouble("lng", Double.NaN);
                    double lat = station.optDouble("lat", Double.NaN);
                    if (!Double.isFinite(lon) || !Double.isFinite(lat)) continue;
                    minX = Math.min(minX, longitudeToUnitX(lon));
                    maxX = Math.max(maxX, longitudeToUnitX(lon));
                    minY = Math.min(minY, latitudeToUnitY(lat));
                    maxY = Math.max(maxY, latitudeToUnitY(lat));
                }
            }
            if(minX==Double.MAX_VALUE)return;
            double spanX = Math.max(0.000001, maxX - minX);
            double spanY = Math.max(0.000001, maxY - minY);
            double availableWidth = Math.max(1, getWidth() - dp(72));
            double availableHeight = Math.max(1, getHeight() - dp(72));
            double zoomX = log2(availableWidth / (spanX * mapTileSize()));
            double zoomY = log2(availableHeight / (spanY * mapTileSize()));
            cameraZoom = clampZoom(Math.min(MAX_ZOOM, Math.min(zoomX, zoomY)));
            centerLongitude = ((minX + maxX) / 2.0) * 360.0 - 180.0;
            centerLatitude = unitYToLatitude((minY + maxY) / 2.0);
            routeFitPending = false;
        } catch (Exception ignored) {
            coordinatesValid = false;
            routeFitPending = false;
        }
    }

    private JSONArray firstMotorwayRoute() {
        if (!motorwaySegments.isEmpty()) return motorwaySegments.get(0);
        if (!coveredMotorwaySegments.isEmpty()) return coveredMotorwaySegments.get(0);
        if (!incompleteMotorwaySegments.isEmpty()) return incompleteMotorwaySegments.get(0);
        if (!coveredARoadSegments.isEmpty()) return coveredARoadSegments.get(0);
        return incompleteARoadSegments.isEmpty() ? null : incompleteARoadSegments.get(0);
    }

    private JSONArray lastMotorwayRoute() {
        if (!motorwaySegments.isEmpty()) return motorwaySegments.get(motorwaySegments.size() - 1);
        if (!coveredMotorwaySegments.isEmpty()) {
            return coveredMotorwaySegments.get(coveredMotorwaySegments.size() - 1);
        }
        if (!incompleteMotorwaySegments.isEmpty()) return incompleteMotorwaySegments.get(incompleteMotorwaySegments.size() - 1);
        if (!coveredARoadSegments.isEmpty()) return coveredARoadSegments.get(coveredARoadSegments.size() - 1);
        return incompleteARoadSegments.isEmpty() ? null
                : incompleteARoadSegments.get(incompleteARoadSegments.size() - 1);
    }

    private boolean drawTiles(Canvas canvas) {
        int tileZoom = tileZoom();
        double scale = Math.pow(2.0, cameraZoom - tileZoom);
        double tilePixels = mapTileSize();
        double tileScreenSize = tilePixels * scale;
        double worldSize = tilePixels * Math.pow(2.0, cameraZoom);
        double centerX = longitudeToUnitX(centerLongitude) * worldSize;
        double centerY = latitudeToUnitY(centerLatitude) * worldSize;
        int tileCount = 1 << tileZoom;
        int firstX = (int) Math.floor((centerX - getWidth() / 2.0) / tileScreenSize);
        int lastX = (int) Math.floor((centerX + getWidth() / 2.0) / tileScreenSize);
        int firstY = (int) Math.floor((centerY - getHeight() / 2.0) / tileScreenSize);
        int lastY = (int) Math.floor((centerY + getHeight() / 2.0) / tileScreenSize);
        boolean drawn = false;

        for (int y = firstY; y <= lastY; y++) {
            if (y < 0 || y >= tileCount) continue;
            for (int x = firstX; x <= lastX; x++) {
                int wrappedX = ((x % tileCount) + tileCount) % tileCount;
                String key = tileZoom + "/" + wrappedX + "/" + y;
                Bitmap bitmap = tileBitmaps.get(key);
                if (bitmap == null || bitmap.isRecycled()) {
                    requestTile(tileZoom, wrappedX, y, key);
                    continue;
                }
                float left = (float) (getWidth() / 2.0 + x * tileScreenSize - centerX);
                float top = (float) (getHeight() / 2.0 + y * tileScreenSize - centerY);
                canvas.drawBitmap(bitmap, null, new RectF(left, top,
                        left + (float) tileScreenSize, top + (float) tileScreenSize), null);
                drawn = true;
            }
        }
        return drawn;
    }

    public void setRouteExtensions(List<JSONArray> extensions) {
        routeExtensions.clear();
        if (extensions != null) {
            for (JSONArray route : extensions) if (hasRoutePoints(route)) routeExtensions.add(route);
        }
        routeFitPending = true;
        fitRouteIfReady();
        invalidate();
    }

    public void setRouteEditState(Set<Integer> removedEdges, Set<Integer> selectedEdges,
                                   boolean restoreMode) {
        this.removedRouteEdges = removedEdges == null ? Collections.emptySet() : removedEdges;
        this.selectedRouteEdges = selectedEdges == null ? Collections.emptySet() : selectedEdges;
        this.restoreRouteMode = restoreMode;
        invalidate();
    }

    private void drawEditableRoutes(Canvas canvas) {
        List<Path> activePaths=new ArrayList<>(),selectedPaths=new ArrayList<>(),removedPaths=new ArrayList<>();
        List<float[]> selectedMarkers=new ArrayList<>();
        int edgeIndex = 0;
        for (JSONArray route : matchedSegments) {
            Path activePath = new Path();
            boolean hasActivePath = false;
            for (int index = 1; index < route.length(); index++, edgeIndex++) {
                try {
                    JSONArray first = route.getJSONArray(index - 1);
                    JSONArray second = route.getJSONArray(index);
                    float x1 = screenX(first.getDouble(0));
                    float y1 = screenY(first.getDouble(1));
                    float x2 = screenX(second.getDouble(0));
                    float y2 = screenY(second.getDouble(1));
                    boolean removed = removedRouteEdges.contains(edgeIndex);
                    boolean selected = selectedRouteEdges.contains(edgeIndex);
                    if (removed || selected) {
                        if (hasActivePath) {
                            activePaths.add(activePath);
                            activePath = new Path();
                            hasActivePath = false;
                        }
                        Path edge = new Path();
                        edge.moveTo(x1, y1);
                        edge.lineTo(x2, y2);
                        if (selected) {
                            selectedPaths.add(edge);
                            selectedMarkers.add(new float[]{(x1+x2)/2f,(y1+y2)/2f});
                        } else if (restoreRouteMode) {
                            removedPaths.add(edge);
                        }
                    } else {
                        if (!hasActivePath) {
                            activePath.moveTo(x1, y1);
                            hasActivePath = true;
                        }
                        activePath.lineTo(x2, y2);
                    }
                } catch (Exception ignored) {
                    if (hasActivePath) {
                        activePaths.add(activePath);
                        activePath = new Path();
                        hasActivePath = false;
                    }
                }
            }
            if (hasActivePath) {
                activePaths.add(activePath);
            }
        }
        for(Path path:activePaths)canvas.drawPath(path,routeHaloPaint);
        for(Path path:selectedPaths)canvas.drawPath(path,routeHaloPaint);
        for(Path path:activePaths)canvas.drawPath(path,routePaint);
        for(Path path:selectedPaths)canvas.drawPath(path,selectedRoutePaint);
        for(Path path:removedPaths)canvas.drawPath(path,removedRoutePaint);
        markerPaint.setColor(Color.rgb(218,55,55));
        for(float[] marker:selectedMarkers)canvas.drawCircle(marker[0],marker[1],dp(5),markerPaint);
    }

    private void tapNearestRouteEdge(float tapX, float tapY) {
        int nearestIndex = -1;
        float nearestDistance = Float.MAX_VALUE;
        RouteRemoval.Segment nearest = null;
        int edgeIndex = 0;
        for (JSONArray route : matchedSegments) {
            for (int index = 1; index < route.length(); index++, edgeIndex++) {
                float distance = editableEdgeDistance(route, index, tapX, tapY);
                if (Float.isFinite(distance)
                        && removedRouteEdges.contains(edgeIndex) == restoreRouteMode
                        && distance < nearestDistance) {
                    nearestDistance = distance;
                    nearestIndex = edgeIndex;
                    nearest = RouteRemoval.segment(route.optJSONArray(index - 1), route.optJSONArray(index));
                }
            }
        }
        // Keep selection precise: unmatched endpoint traces and nearby roads may be
        // visible, but they are not editable matched sections. Ignore taps that are
        // too far from a matched edge instead of snapping to another line.
        if (nearestIndex < 0 || nearestDistance > dp(32) || routeEdgeTapListener == null) return;

        Set<Integer> selected = new java.util.LinkedHashSet<>();
        selected.add(nearestIndex);
        if (nearest != null) {
            double scaleX = 111_195.08 * Math.cos(Math.toRadians(nearest.a().y()));
            RouteRemoval.Segment target = RouteRemoval.metres(nearest, scaleX, 111_195.08);
            edgeIndex = 0;
            for (JSONArray route : matchedSegments) {
                for (int index = 1; index < route.length(); index++, edgeIndex++) {
                    if (edgeIndex == nearestIndex || removedRouteEdges.contains(edgeIndex) != restoreRouteMode
                            || editableEdgeDistance(route, index, tapX, tapY) > nearestDistance + dp(4)) continue;
                    RouteRemoval.Segment edge = RouteRemoval.segment(route.optJSONArray(index - 1), route.optJSONArray(index));
                    if (edge != null && RouteRemoval.sameSection(target, RouteRemoval.metres(edge, scaleX, 111_195.08)))
                        selected.add(edgeIndex);
                }
            }
        }
        if (!selected.isEmpty()) {
            routeEdgeTapListener.onRouteEdgesTap(selected);
            invalidate();
        }
    }

    private float editableEdgeDistance(JSONArray route, int index, float tapX, float tapY) {
        try {
            JSONArray first = route.getJSONArray(index - 1);
            JSONArray second = route.getJSONArray(index);
            float x1 = screenX(first.getDouble(0));
            float y1 = screenY(first.getDouble(1));
            float x2 = screenX(second.getDouble(0));
            float y2 = screenY(second.getDouble(1));
            float dx = x2 - x1;
            float dy = y2 - y1;
            float lengthSquared = dx * dx + dy * dy;
            float amount = lengthSquared == 0 ? 0 : Math.max(0, Math.min(1,
                    ((tapX - x1) * dx + (tapY - y1) * dy) / lengthSquared));
            return (float) Math.hypot(tapX - (x1 + amount * dx), tapY - (y1 + amount * dy));
        } catch (Exception ignored) {
            return Float.NaN;
        }
    }

    private boolean tapMapRoad(float x, float y) {
        if (mapRoadTapListener == null) return false;
        float nearest = Float.MAX_VALUE;
        double selectedLongitude = Double.NaN;
        double selectedLatitude = Double.NaN;
        LocalRoadCoverage.Line selectedLocalRoad = null;
        float selectedFraction = 0;
        List<List<JSONArray>> groups = new ArrayList<>();
        if (travelVisible && localRoadTapListener != null && localRoadLayer != null) {
            double world = mapTileSize() * Math.pow(2.0, cameraZoom);
            LocalRoadLayer.Hit hit = localRoadLayer.nearest(
                    longitudeToUnitX(centerLongitude) + (x - getWidth() / 2.0) / world,
                    latitudeToUnitY(centerLatitude) + (y - getHeight() / 2.0) / world, dp(42) / world);
            if (hit != null) {
                selectedLocalRoad = hit.line();
                selectedFraction = (float) hit.fraction();
                selectedLongitude = hit.x() * 360 - 180;
                selectedLatitude = unitYToLatitude(hit.y());
                nearest = (float) (hit.distance() * world);
            }
        }
        if(travelVisible) groups.add(matchedSegments);
        if(travelVisible) groups.add(routeExtensions);
        if(motorwayVisible) groups.add(motorwaySegments);
        if(remainingVisible) groups.add(incompleteMotorwaySegments);
        if(motorwayVisible) groups.add(coveredMotorwaySegments);
        if(remainingVisible) groups.add(incompleteARoadSegments);
        if(aRoadVisible) groups.add(coveredARoadSegments);
        for (List<JSONArray> group : groups) {
            // The cumulative stroke is drawn over saved journey traces. Honour
            // that order for a tap inside the stroke while keeping distinct lines selectable.
            if (selectedLocalRoad != null && nearest <= localRoadPaint.getStrokeWidth() / 2
                    && (group == matchedSegments || group == routeExtensions)) continue;
            for (JSONArray route : group) {
                for (int i = 1; i < route.length(); i++) {
                    JSONArray a = route.optJSONArray(i - 1);
                    JSONArray b = route.optJSONArray(i);
                    if (a == null || b == null || a.length() < 2 || b.length() < 2) continue;
                    float x1 = screenX(a.optDouble(0)), y1 = screenY(a.optDouble(1));
                    float x2 = screenX(b.optDouble(0)), y2 = screenY(b.optDouble(1));
                    float dx = x2 - x1, dy = y2 - y1;
                    float lengthSquared = dx * dx + dy * dy;
                    float amount = lengthSquared == 0 ? 0 : Math.max(0, Math.min(1,
                            ((x - x1) * dx + (y - y1) * dy) / lengthSquared));
                    float projectedX = x1 + amount * dx, projectedY = y1 + amount * dy;
                    float distance = (float) Math.hypot(x - projectedX, y - projectedY);
                    if (distance >= nearest) continue;
                    nearest = distance;
                    selectedLocalRoad = null;
                    selectedFraction = amount;
                    double ax = longitudeToUnitX(a.optDouble(0));
                    double bx = longitudeToUnitX(b.optDouble(0));
                    double ay = latitudeToUnitY(clampLatitude(a.optDouble(1)));
                    double by = latitudeToUnitY(clampLatitude(b.optDouble(1)));
                    selectedLongitude = (ax + amount * (bx - ax)) * 360.0 - 180.0;
                    selectedLatitude = unitYToLatitude(ay + amount * (by - ay));
                }
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            ARoadDisplayBuffer buffer = pass == 0 ? extraCovered : extraRemaining;
            if (buffer == null || buffer.edges() == 0 || !(pass == 0 ? aRoadVisible : remainingVisible)) continue;
            double scale = mapTileSize() * Math.pow(2.0, cameraZoom);
            ARoadDisplayBuffer.Hit hit = buffer.nearest(
                    longitudeToUnitX(centerLongitude) + (x - getWidth() / 2.0) / scale,
                    latitudeToUnitY(centerLatitude) + (y - getHeight() / 2.0) / scale,
                    Math.min(nearest, dp(42)) / scale);
            if (hit != null) {
                nearest = (float)(hit.distance() * scale);
                selectedLocalRoad = null;
                selectedLongitude = hit.x() * 360 - 180;
                selectedLatitude = unitYToLatitude(hit.y());
            }
        }
        if (travelVisible && continuationTap != null && !continuations.isEmpty()
                && (selectedLocalRoad == null || nearest > localRoadPaint.getStrokeWidth() / 2)) {
            double world = mapTileSize() * Math.pow(2.0, cameraZoom);
            double wx = longitudeToUnitX(centerLongitude) + (x - getWidth() / 2.0) / world;
            double wy = latitudeToUnitY(centerLatitude) + (y - getHeight() / 2.0) / world;
            double limit = Math.min(nearest, dp(42)) / world;
            OverseasContinuation.Hit best = null;
            List<String> ids = new ArrayList<>();
            for (OverseasContinuation part : continuations) {
                OverseasContinuation.Hit hit = part.nearest(wx, wy, limit);
                if (hit == null) continue;
                if (best == null || hit.distance() < limit) {
                    best = hit;
                    limit = hit.distance();
                    ids.clear();
                }
                if (hit.x() == best.x() && hit.y() == best.y()) ids.add(hit.source());
            }
            if (best != null) {
                continuationTap.onTap(unitYToLatitude(best.y()), best.x() * 360 - 180, ids);
                return true;
            }
        }
        // Resolve from the closest point on the rendered road line, not the finger
        // coordinate. This compensates for thick strokes and low zoom levels.
        if (nearest > dp(42) || !Double.isFinite(selectedLatitude)
                || !Double.isFinite(selectedLongitude)) return false;
        if (selectedLocalRoad != null) localRoadTapListener.onLocalRoadTap(selectedLocalRoad, selectedFraction);
        else mapRoadTapListener.onMapRoadTap(selectedLatitude, selectedLongitude);
        return true;
    }

    private List<CollectionMapClusters.Cluster> collectionClusters() {
        return CollectionMapClusters.build(serviceStations,visitedServiceStationIds,
                new CollectionMapClusters.Projection(){
                    public float x(double longitude){return screenX(longitude);}
                    public float y(double latitude){return screenY(latitude);}
                },getWidth(),getHeight(),dp(54));
    }
    private boolean tapServiceStation(float x,float y) {
        if(serviceStationTapListener==null||serviceStations.length()==0)return false;
        CollectionMapClusters.Cluster cluster=CollectionMapClusters.hit(collectionClusters(),x,y,dp(38));
        if(cluster==null)return false;
        if(cluster.venues.size()==1){serviceStationTapListener.onServiceStationTap(cluster.venues.get(0));return true;}
        org.json.JSONObject first=cluster.venues.get(0);boolean coincident=true;
        for(org.json.JSONObject venue:cluster.venues)if(ServiceStationEvidence.metres(
                first.optDouble("lat"),first.optDouble("lng"),venue.optDouble("lat"),venue.optDouble("lng"))>2){coincident=false;break;}
        if(!coincident&&cameraZoom<MAX_ZOOM-.5){zoomAt(2.0,cluster.x(),cluster.y());return true;}
        String[] names=new String[cluster.venues.size()];
        for(int i=0;i<names.length;i++)names[i]=cluster.venues.get(i).optString("name","Venue");
        new RoadprintsDialog.Builder(getContext()).setTitle("Choose a venue")
                .setItems(names,(dialog,which)->serviceStationTapListener.onServiceStationTap(cluster.venues.get(which)))
                .setNegativeButton("Cancel",null).show();return true;
    }

    private void drawServiceStations(Canvas canvas) {
        float singleRadius = dp(10);
        List<CollectionMapClusters.Cluster> clusters=collectionClusters();
        float originalTextSize = markerTextPaint.getTextSize();
        int originalTextColor = markerTextPaint.getColor();
        markerTextPaint.setTextSize(dp(10));
        markerTextPaint.setTextAlign(Paint.Align.CENTER);
        for (CollectionMapClusters.Cluster cluster : clusters) {
            float x = cluster.x();
            float y = cluster.y();
            boolean visited = cluster.visited > 0;
            serviceStationPaint.setColor(visited ? 0xFFF7C450 : CollectionAccessStore.known(collectionKind)?VenueCollection.definition(collectionKind).pinColor:0xFF74829A);
            if (cluster.venues.size() > 1) {
                float radius = dp(14);
                canvas.drawCircle(x, y, radius + dp(1.5f), serviceStationOutlinePaint);
                canvas.drawCircle(x, y, radius, serviceStationPaint);
                markerTextPaint.setColor(Color.WHITE);
                String label = cluster.venues.size() > 99 ? "99+" : String.valueOf(cluster.venues.size());
                canvas.drawText(label, x,
                        y - (markerTextPaint.ascent() + markerTextPaint.descent()) / 2,
                        markerTextPaint);
            } else {
                canvas.drawCircle(x, y, singleRadius + dp(2), serviceStationOutlinePaint);
                canvas.drawCircle(x, y, singleRadius, serviceStationPaint);
                markerPaint.setColor(Color.WHITE);
                if(CollectionAccessStore.known(collectionKind)&&!VenueCollection.definition(collectionKind).pinLabel.isEmpty()) {
                    markerTextPaint.setColor(Color.WHITE);canvas.drawText(VenueCollection.definition(collectionKind).pinLabel,x,
                            y-(markerTextPaint.ascent()+markerTextPaint.descent())/2,markerTextPaint);
                } else canvas.drawCircle(x,y,dp(2.5f),markerPaint);
            }
        }
        markerTextPaint.setTextSize(originalTextSize);
        markerTextPaint.setColor(originalTextColor);
    }

    private void drawRoadLayer(Canvas canvas, List<JSONArray> segments, Paint paint) {
        if (routeEditMode) {
            for (JSONArray segment : segments) drawRoute(canvas, segment, paint, null);
        } else {
            try { renderGeometry.drawLayer(canvas, segments, paint); }
            catch (Exception invalid) { drawMessage(canvas, "Route preview unavailable"); }
        }
    }

    private void drawRoute(Canvas canvas, JSONArray coordinates, Paint paint, Paint haloPaint) {
        try {
            double world=mapTileSize()*Math.pow(2.0,cameraZoom);
            renderGeometry.draw(canvas,coordinates,paint,haloPaint,world/(2*Math.PI*6378137),
                    MapRenderGeometry.x(centerLongitude),MapRenderGeometry.y(centerLatitude),getWidth(),getHeight(),!routeEditMode);
        } catch (Exception ignored) {
            drawMessage(canvas, "Route preview unavailable");
        }
    }

    private boolean hasRoutePoints(JSONArray points) {
        return points != null && points.length() >= 2;
    }

    private void drawEndpoint(
            Canvas canvas, JSONArray coordinates, int index, int color, String label) {
        try {
            org.json.JSONArray point = coordinates.getJSONArray(index);
            float x = screenX(point.getDouble(0));
            float y = screenY(point.getDouble(1));
            float radius = dp(12);
            markerPaint.setColor(Color.WHITE);
            canvas.drawCircle(x, y, radius + dp(2), markerPaint);
            markerPaint.setColor(color);
            canvas.drawCircle(x, y, radius, markerPaint);
            canvas.drawText(label, x,
                    y - (markerTextPaint.ascent() + markerTextPaint.descent()) / 2,
                    markerTextPaint);
        } catch (Exception ignored) {
            // The route still renders if an endpoint is malformed.
        }
    }

    void setOverviewLoading(boolean loading) {
        overviewLoading = loading;
        invalidate();
    }

    private void drawEmptyMessage(Canvas canvas) {
        String title = "Your Roadprints start here";
        String subtitle = "Matched journeys will light up the roads you travel.";
        float centerY = getHeight() * 0.76f;
        Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
        background.setColor(0xEFFFFFFF);
        RectF box = new RectF(dp(16), centerY - dp(40),
                getWidth() - dp(16), centerY + dp(40));
        canvas.drawRoundRect(box, dp(12), dp(12), background);
        Paint titlePaint = new Paint(messagePaint);
        titlePaint.setTypeface(android.graphics.Typeface.create(
                "sans-serif", android.graphics.Typeface.BOLD));
        titlePaint.setTextSize(dp(14));
        canvas.drawText(title, getWidth() / 2f, centerY - dp(6), titlePaint);
        messagePaint.setTextSize(dp(11));
        canvas.drawText(subtitle, getWidth() / 2f, centerY + dp(15), messagePaint);
        messagePaint.setTextSize(dp(13));
    }

    private void drawMessage(Canvas canvas, String message) {
        drawMessage(canvas,message,getHeight()/2f);
    }

    private void drawMessage(Canvas canvas, String message, float centerY) {
        Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
        background.setColor(0xEFFFFFFF);
        float textWidth = messagePaint.measureText(message);
        float horizontalPadding = dp(10);
        float centerX = getWidth() / 2f;
        canvas.drawRoundRect(new RectF(centerX - textWidth / 2f - horizontalPadding,
                centerY - dp(18), centerX + textWidth / 2f + horizontalPadding,
                centerY + dp(8)), dp(6), dp(6), background);
        canvas.drawText(message, centerX, centerY, messagePaint);
    }

    private void drawAttribution(Canvas canvas) {
        String text = "© OpenStreetMap contributors";
        float paddingX = dp(5);
        float paddingY = dp(3);
        float width = attributionPaint.measureText(text);
        float right = getWidth() - dp(6);
        float bottom = getHeight() - dp(6);
        RectF background = new RectF(right - width - paddingX * 2,
                bottom - dp(17) - paddingY, right, bottom);
        canvas.drawRoundRect(background, dp(3), dp(3), attributionBackgroundPaint);
        canvas.drawText(text, background.left + paddingX,
                background.bottom - paddingY - attributionPaint.descent(), attributionPaint);
    }

    private void requestTile(int tileZoom, int tileX, int tileY, String key) {
        if (!renderingActive||!loadingTiles.add(key)) return;
        TILE_EXECUTOR.execute(() -> {
            try {
                File tile = tileFile(key, ".png");
                File expiryFile = tileFile(key, ".expiry");
                Bitmap cached = tile.exists()
                        ? BitmapFactory.decodeFile(tile.getAbsolutePath()) : null;
                if (cached != null) {
                    if(renderingActive)tileBitmaps.put(key, cached);
                    MAIN_HANDLER.post(this::invalidate);
                }
                if (cached != null && readExpiry(expiryFile) > System.currentTimeMillis()) return;
                fetchTile(tileZoom, tileX, tileY, tile, expiryFile);
                Bitmap fresh = tile.exists()
                        ? BitmapFactory.decodeFile(tile.getAbsolutePath()) : null;
                if (fresh != null&&renderingActive) tileBitmaps.put(key, fresh);
            } finally {
                loadingTiles.remove(key);
                MAIN_HANDLER.post(this::invalidate);
            }
        });
    }

    private void fetchTile(
            int tileZoom, int tileX, int tileY, File tile, File expiryFile) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("https://tile.openstreetmap.org/"
                    + tileZoom + "/" + tileX + "/" + tileY + ".png");
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setRequestProperty("User-Agent",
                    "Roadprints/" + BuildConfig.VERSION_NAME
                            + " (https://github.com/adamdbird-gfc/uk-road-tracker)");
            connection.setRequestProperty("Accept", "image/png");
            File etagFile = tileFile(tile.getName(), ".etag");
            File modifiedFile = tileFile(tile.getName(), ".modified");
            String etag = readText(etagFile);
            String lastModified = readText(modifiedFile);
            if (etag.length() > 0) connection.setRequestProperty("If-None-Match", etag);
            if (lastModified.length() > 0) {
                connection.setRequestProperty("If-Modified-Since", lastModified);
            }
            int responseCode = connection.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) {
                writeExpiry(expiryFile, responseExpiry(connection));
                return;
            }
            if (responseCode != HttpURLConnection.HTTP_OK) return;

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
            }
            File directory = tile.getParentFile();
            if (directory != null && !directory.exists() && !directory.mkdirs()) return;
            File temporary = new File(directory, tile.getName() + ".tmp");
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(bytes.toByteArray());
            }
            if (tile.exists()) tile.delete();
            if (!temporary.renameTo(tile)) temporary.delete();

            writeExpiry(expiryFile, responseExpiry(connection));
            writeText(etagFile, connection.getHeaderField("ETag"));
            writeText(modifiedFile, connection.getHeaderField("Last-Modified"));
        } catch (Exception ignored) {
            // Cached tiles and the journey route remain available if the network is offline.
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private long responseExpiry(HttpURLConnection connection) {
        long now = System.currentTimeMillis();
        String cacheControl = connection.getHeaderField("Cache-Control");
        if (cacheControl != null) {
            Matcher matcher = Pattern.compile("max-age=(\\d+)", Pattern.CASE_INSENSITIVE)
                    .matcher(cacheControl);
            if (matcher.find()) {
                try {
                    return now + Long.parseLong(matcher.group(1)) * 1000L;
                } catch (Exception ignored) {
                    // Fall back to Expires or a modest local cache duration.
                }
            }
        }
        long expires = connection.getExpiration();
        return expires > now ? expires : now + DEFAULT_TILE_TTL_MS;
    }

    private void writeExpiry(File file, long expiry) {
        writeText(file, String.valueOf(expiry));
    }

    private void writeText(File file, String value) {
        if (value == null || value.length() == 0) return;
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(value.getBytes("UTF-8"));
        } catch (Exception ignored) { }
    }

    private String readText(File file) {
        if (!file.exists()) return "";
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] data = new byte[(int) Math.min(file.length(), 2048)];
            int length = input.read(data);
            if (length <= 0) return "";
            return new String(data, 0, length, "UTF-8");
        } catch (Exception ignored) {
            return "";
        }
    }

    private long readExpiry(File file) {
        if (!file.exists()) return 0;
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] data = new byte[(int) Math.min(file.length(), 32)];
            int length = input.read(data);
            if (length <= 0) return 0;
            return Long.parseLong(new String(data, 0, length, "UTF-8"));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private File tileFile(String key, String extension) {
        File directory = new File(getContext().getCacheDir(), "roadprints_osm_tiles");
        if (!directory.exists()) directory.mkdirs();
        return new File(directory, key.replace('/', '_') + extension);
    }

    /** Returns the current map centre and zoom for restoring the user's view. */
    public double[] cameraState() {
        return new double[]{centerLongitude, centerLatitude, cameraZoom};
    }

    /** Bounds of the pixels currently visible to the user, for explicit export. */
    MapCorridorGeometry.Bounds visibleGeometryWindow() {
        double[] camera = cameraState();
        return MapCorridorGeometry.visibleWindow(camera[0],camera[1],camera[2],
                getWidth(),getHeight(),mapTileSize());
    }

    /** Restores a saved view and prevents the initial route fit from replacing it. */
    public void restoreCameraState(double longitude, double latitude, double zoom) {
        if (!Double.isFinite(longitude) || !Double.isFinite(latitude)
                || !Double.isFinite(zoom)) return;
        centerLongitude = clampUnitX((longitude + 180.0) / 360.0) * 360.0 - 180.0;
        centerLatitude = Math.max(-85.05112878, Math.min(85.05112878, latitude));
        cameraZoom = clampZoom(zoom);
        routeFitPending = false;
        invalidate();
    }

    public void zoomIn() {
        zoomAt(1.5, getWidth() / 2f, getHeight() / 2f);
    }

    public void zoomOut() {
        zoomAt(1.0 / 1.5, getWidth() / 2f, getHeight() / 2f);
    }

    private void zoomAt(double factor, float focusX, float focusY) {
        double oldZoom = cameraZoom;
        double oldWorld = mapTileSize() * Math.pow(2.0, oldZoom);
        double focusUnitX = longitudeToUnitX(centerLongitude)
                + (focusX - getWidth() / 2.0) / oldWorld;
        double focusUnitY = latitudeToUnitY(centerLatitude)
                + (focusY - getHeight() / 2.0) / oldWorld;
        cameraZoom = clampZoom(cameraZoom + log2(factor));
        double newWorld = mapTileSize() * Math.pow(2.0, cameraZoom);
        centerLongitude = clampUnitX(focusUnitX
                - (focusX - getWidth() / 2.0) / newWorld) * 360.0 - 180.0;
        centerLatitude = unitYToLatitude(clampUnitY(focusUnitY
                - (focusY - getHeight() / 2.0) / newWorld));
        invalidate();
    }

    private void addCorrectionPoint(float x, float y) {
        if (activeCorrectionTrace == null) return;
        double world = mapTileSize() * Math.pow(2.0, cameraZoom);
        double unitX = longitudeToUnitX(centerLongitude) + (x - getWidth() / 2.0) / world;
        double unitY = latitudeToUnitY(centerLatitude) + (y - getHeight() / 2.0) / world;
        double longitude = unitX * 360.0 - 180.0;
        double latitude = unitYToLatitude(unitY);
        try {
            if (activeCorrectionTrace.length() == 0) {
                activeCorrectionTrace.put(new JSONArray().put(longitude).put(latitude));
                return;
            }
            JSONArray previous = activeCorrectionTrace.optJSONArray(activeCorrectionTrace.length() - 1);
            double previousX = previous == null ? Double.NaN : screenX(previous.optDouble(0));
            double previousY = previous == null ? Double.NaN : screenY(previous.optDouble(1));
            if (previous == null || Math.hypot(previousX - x, previousY - y) >= dp(6))
                activeCorrectionTrace.put(new JSONArray().put(longitude).put(latitude));
        } catch (org.json.JSONException ignored) {
            // A missing sample is safer than interrupting map interaction.
        }
    }

    float screenX(double longitude) {
        double world = mapTileSize() * Math.pow(2.0, cameraZoom);
        return (float) (getWidth() / 2.0
                + (longitudeToUnitX(longitude) - longitudeToUnitX(centerLongitude)) * world);
    }

    float screenY(double latitude) {
        double world = mapTileSize() * Math.pow(2.0, cameraZoom);
        return (float) (getHeight() / 2.0
                + (latitudeToUnitY(clampLatitude(latitude))
                - latitudeToUnitY(centerLatitude)) * world);
    }

    private double longitudeToUnitX(double longitude) {
        return (longitude + 180.0) / 360.0;
    }

    private double latitudeToUnitY(double latitude) {
        double radians = Math.toRadians(clampLatitude(latitude));
        return (1.0 - Math.log(Math.tan(radians) + 1.0 / Math.cos(radians))
                / Math.PI) / 2.0;
    }

    private double unitYToLatitude(double unitY) {
        double y = clampUnitY(unitY);
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1.0 - 2.0 * y))));
    }

    private double clampLatitude(double latitude) {
        return Math.max(-85.05112878, Math.min(85.05112878, latitude));
    }

    private double clampUnitX(double x) {
        if (x < 0) return x + 1.0;
        if (x > 1) return x - 1.0;
        return x;
    }

    private double clampUnitY(double y) {
        return Math.max(0.0, Math.min(1.0, y));
    }

    private double mapTileSize() { return dp(TILE_SIZE); }

    private int tileZoom() {
        return Math.max(0, Math.min(MAX_ZOOM, (int) Math.floor(cameraZoom)));
    }

    private double clampZoom(double value) {
        return Math.max(2.0, Math.min(MAX_ZOOM, value));
    }

    private double log2(double value) {
        return Math.log(value) / Math.log(2.0);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!interactive || overviewLoading) return false;
        if (routeEditMode && correctionDrawMode) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                pressedZoomControl = zoomControlAt(event.getX(), event.getY());
                if (pressedZoomControl != 0) return true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (activeCorrectionTrace == null) activeCorrectionTrace = new JSONArray();
                addCorrectionPoint(event.getX(), event.getY());
                invalidate();
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (pressedZoomControl != 0) return true;
                if (activeCorrectionTrace == null) activeCorrectionTrace = new JSONArray();
                addCorrectionPoint(event.getX(), event.getY());
                invalidate();
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                if (pressedZoomControl != 0) {
                    int control = pressedZoomControl;
                    pressedZoomControl = 0;
                    if (zoomControlAt(event.getX(), event.getY()) == control)
                        applyZoomControl(control, event.getX(), event.getY());
                    return true;
                }
                addCorrectionPoint(event.getX(), event.getY());
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                // A tap should not finish drawing mode. Keep the map armed so the
                // user's next drag is captured as the replacement path, not a pan.
                if (activeCorrectionTrace != null && activeCorrectionTrace.length() >= 2) {
                    JSONArray completed = activeCorrectionTrace;
                    activeCorrectionTrace = null;
                    correctionDrawMode = false;
                    if (correctionTraceListener != null)
                        correctionTraceListener.onCorrectionTrace(completed);
                }
                invalidate();
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                pressedZoomControl = 0;
                activeCorrectionTrace = null;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;
            }
            return true;
        }
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            lastTouchX = event.getX();
            lastTouchY = event.getY();
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                && !scaleDetector.isInProgress()) {
            double scale = Math.pow(2.0, cameraZoom);
            double tilePixels = mapTileSize();
            double centerX = longitudeToUnitX(centerLongitude) * tilePixels * scale;
            double centerY = latitudeToUnitY(centerLatitude) * tilePixels * scale;
            centerX -= event.getX() - lastTouchX;
            centerY -= event.getY() - lastTouchY;
            centerLongitude = clampUnitX(centerX / (tilePixels * scale)) * 360.0 - 180.0;
            centerLatitude = unitYToLatitude(centerY / (tilePixels * scale));
            lastTouchX = event.getX();
            lastTouchY = event.getY();
            invalidate();
            return true;
        }
        return true;
    }
}





