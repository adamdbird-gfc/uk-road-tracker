package com.roadprints.capture;

import android.app.Activity;
import android.content.Context;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.ScrollView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MapActivity extends Activity {
    /** Development-only entry from Utilities; the regular Map has no diagnostic gesture. */
    static final String EXTRA_GEOMETRY_EXPORT_MODE = "roadprints.geometry_export_mode";
    private final NavigationTrace navigation=new NavigationTrace("main_map");
    private static final int NAVY = 0xFF0B1C50;
    private static final int NAV_BAR = 0xFF10275D;
    private static final int MUTED = 0xFFB9C5D8;
    private static final int GOLD = 0xFFF7C450;
    private static final int LOCATE_PERMISSION_REQUEST=307;
    private final MapLocationRequest locationRequest=new MapLocationRequest();
    private android.widget.ImageButton locateControl;
    private double[] cameraBeforeLocate;
    private boolean locateAfterPermission;
    private static final int MAX_MAP_POINTS = 350_000;
    private static final int MAX_MOTORWAY_POINTS = 120_000;
    private static final int MAX_POINTS_PER_ROUTE = 1_400;
    private static final int MAX_SETTLEMENT_POINTS_PER_ROUTE = 1_200;
    private static final int MAX_SETTLEMENT_POINTS = 45_000;
    private static final int MAX_MAP_ROUTES = 5_000;
    private static final Object MAP_CACHE_LOCK = new Object();
    private static MapRoutes processMapCache;
    private static java.lang.ref.WeakReference<MapRoutes> displayedMapCache =
            new java.lang.ref.WeakReference<>(null);
    private static long processMapCacheRevision = Long.MIN_VALUE;
    private MapRoutes displayedRoutes;
    private static final int EXPORT_VISIBLE_MAP_DOCUMENT = 4821;
    private MapRoutes pendingEvidenceRoutes;
    private MapCorridorGeometry.Bounds pendingEvidenceBounds;
    private double[] pendingEvidenceCamera;
    private long pendingEvidenceRevision;
    private String pendingEvidenceFilter;
    private boolean mapEvidenceExportBusy;
    private TextView mapSubtitle, legendButton;
    private MapLoadingView loadingCard;
    private volatile boolean progressiveMapActive;
    private double[] progressiveSavedCamera;
    private final java.util.concurrent.atomic.AtomicInteger progressivePending = new java.util.concurrent.atomic.AtomicInteger();
    private static final int PROGRESSIVE_MAX_QUEUED = 1;
    private static final int PROGRESSIVE_MAX_PREVIEW_LINES = 4_096;
    private GrowingStatusControl mapStatus;
    private final WalkingRetry walkingRetry=new WalkingRetry();
    static final class WalkingRetry {
        private long revision=Long.MIN_VALUE, earliest;
        int attempts;
        boolean resume(long current,int pending,long now) {
            if (current!=revision || pending==0) {
                revision=current; attempts=0; earliest=0;
            }
            if (pending<=0 || attempts>=2 || now<earliest) return false;
            attempts++;
            earliest=now+60000;
            return true;
        }
    }
    private boolean skipDiskMapCache,forceMapReload;
    private FrameLayout mapFrame;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile int mapLoadGeneration;
    private Map<String, Double> roadPercentages = new HashMap<>();
    private List<RoadCoverageSegment> incompleteRoadSegments = new ArrayList<>();
    private RoutePreviewView mapView;
    private boolean milepostsRequested;
    private long displayedMilepostRevision=Long.MIN_VALUE;
    private RoutePreviewView milepostTarget;
    private JourneyFilters mapFilters = JourneyFilters.all();
    private TextView mapFilterSummary;
    private View mapFilterControls, zoomControls;
    private boolean mapReady, recapVisible, mapLoadFailed, hasDisplayedMap;
    private JourneyFilters displayedFilters = JourneyFilters.all();
    private java.util.concurrent.Future<?> mapPending;
    private Runnable mapDeadline;
    private long mapStartedAt;
    private volatile String mapLoadStage = "idle";
    private volatile long mapStageStartedAt;
    private volatile MapScanDeadline scanDeadline = new MapScanDeadline();
    private View mapRecovery;
    static final long MAP_TIMEOUT_MS = 120_000; // Initial hard limit unless useful archive work is advancing.
    static final long MAP_PROGRESS_GRACE_MS = MapScanDeadline.WINDOW_MS;
    // Compatibility for callers checking one window. Each new window now
    // requires another completed record in MapScanDeadline.
    static boolean allowMapProgressGrace(String phase, long progressAgeMs, boolean alreadyExtended) {
        return !alreadyExtended && "journey_records_scanning".equals(phase)
                && progressAgeMs >= 0 && progressAgeMs <= 15_000;
    }
    interface MapRouteLoader {
        MapRoutes load(MapActivity screen, JourneyFilters selection, java.time.LocalDate today, java.time.ZoneId zone) throws Exception;
    }
    static MapRouteLoader mapRouteLoader = MapActivity::readMapRoutes;
    private static String filterKey(JourneyFilters f) {return f.mode+"|"+f.status+"|"+f.date.preset+"|"+f.date.from+"|"+f.date.to;}
    private boolean sameFilters(JourneyFilters a, JourneyFilters b) {return filterKey(a).equals(filterKey(b));}
    private android.app.AlertDialog filterDialog;
    private int filterDialogGeneration;
    private static final String FILTER_PREFS = "roadprints_map_journey_filters";
    private long displayedMapRevision = Long.MIN_VALUE;
    private double savedCameraLongitude, savedCameraLatitude, savedCameraZoom;
    private boolean hasSavedCamera;
    private long loadingMapRevision = Long.MIN_VALUE;
    private boolean recapLoading, replayPreparing, active;
    private Object ncnSnapshot;private String ncnMode;
    private int recapGeneration;
    private final java.util.concurrent.ExecutorService recapIo = java.util.concurrent.Executors.newSingleThreadExecutor();
    private View recapCard;
    private TextView replayMessage;
    private List<JSONObject> recapJourneys = new ArrayList<>();
    private Set<String> replayIds = new HashSet<>();
    private double[] beforeReplayCamera;
    private final Runnable observeChanges = new Runnable() {
        @Override public void run() {
            if (!active || getIntent().hasExtra("settlement_code")) return;
            if (!replayPreparing && replayMessage == null && displayedMapRevision != mapDataRevision()) refreshMap();
            refreshRecap();
            if (railChecking && railKey!=null && railLoad != null && railLoad.isDone()) refreshRailLayer();
            if(CollectionAccessStore.NCN.equals(CollectionAccessStore.selected(MapActivity.this))&&(ncnSnapshot!=NcnProgressStore.current()||!java.util.Objects.equals(ncnMode,NcnProgressStore.mode(MapActivity.this)))){ncnSnapshot=NcnProgressStore.current();ncnMode=NcnProgressStore.mode(MapActivity.this);NcnMapOverlay.apply(MapActivity.this,mapView);}
            loadMileposts();
            updateMapStatus();
            mainHandler.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        android.content.SharedPreferences selection = getSharedPreferences(FILTER_PREFS, MODE_PRIVATE);
        mapFilters = new JourneyFilters(selection.getInt("mode", 0), selection.getString("status", "all"),
                JourneyDateFilter.restore(selection.getString("date", "all"), selection.getString("from", null), selection.getString("to", null)));
        consumeRailRequest(getIntent());
        getWindow().getDecorView().post(()->ContextConsent.maybeExplain(this));
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(false);
        androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(false);
        getWindow().setStatusBarColor(NAVY);
        getWindow().setNavigationBarColor(NAV_BAR);
        if (state != null && state.containsKey("map_camera_longitude")) {
            savedCameraLongitude = state.getDouble("map_camera_longitude");
            savedCameraLatitude = state.getDouble("map_camera_latitude");
            savedCameraZoom = state.getDouble("map_camera_zoom");
            hasSavedCamera = true;
        }

        if (!hasSavedCamera && !getIntent().hasExtra("settlement_code")) {
            android.content.SharedPreferences camera = getSharedPreferences("roadprints_map_camera", MODE_PRIVATE);
            if (camera.contains("longitude")) {
                savedCameraLongitude = Double.longBitsToDouble(camera.getLong("longitude", 0));
                savedCameraLatitude = Double.longBitsToDouble(camera.getLong("latitude", 0));
                savedCameraZoom = Double.longBitsToDouble(camera.getLong("zoom", 0));
                hasSavedCamera = true;
            }
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(NAVY);

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(dp(18), dp(18), dp(18), dp(14));

        LinearLayout brand = RoadprintsHeader.create(this);
        brand.setPadding(0, 0, 0, dp(6));
        heading.addView(brand);

        TextView eyebrow = new TextView(this);
        eyebrow.setText("YOUR TRAVEL RECORD");
        eyebrow.setTextSize(12);
        eyebrow.setTypeface(null, Typeface.BOLD);
        eyebrow.setTextColor(0xFF67D5CC);

        TextView title = new TextView(this);
        title.setText("Map");
        title.setTextSize(28);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);

        mapSubtitle = new TextView(this);
        mapSubtitle.setTextSize(14);
        mapSubtitle.setTextColor(0xFFD3DCED);
        mapSubtitle.setPadding(0, dp(4), 0, 0);


        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        titleRow.addView(title);
        String settlementCode = getIntent().getStringExtra("settlement_code");
        if (settlementCode != null && !settlementCode.isEmpty()) {
            TextView close = RoadprintsDialog.closeControl(this,this::finish);
            titleRow.addView(close);
        }
                if (getIntent().hasExtra("settlement_code")) heading.addView(titleRow);
        heading.addView(mapSubtitle);
        root.addView(heading);

        mapFrame = new FrameLayout(this);
        mapFrame.setBackgroundColor(NAVY);
        root.addView(mapFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        mapView = RoutePreviewView.overview(this);
        mapView.setFlatRoadMapStyle(true);
        mapView.setContentDescription("Interactive OpenStreetMap. Pinch to zoom and drag to move.");
        mapFrame.addView(mapView, new FrameLayout.LayoutParams(-1, -1));
        if (hasSavedCamera) mapView.restoreCameraState(
                savedCameraLongitude, savedCameraLatitude, savedCameraZoom);
        addZoomControls(mapFrame, mapView);
        legendButton=new TextView(this);legendButton.setText("☷ Legend");legendButton.setTextSize(14);legendButton.setTextColor(NAVY);
        legendButton.setTypeface(null,Typeface.BOLD);legendButton.setGravity(Gravity.CENTER);legendButton.setMinHeight(dp(48));
        legendButton.setPadding(dp(14),dp(10),dp(14),dp(10));legendButton.setBackground(roundRect(GOLD,dp(14)));legendButton.setTag("map_legend_button");
        legendButton.setContentDescription("Legend and map layers.");
        legendButton.setOnClickListener(v->MapLegendPanel.show(this,getIntent().hasExtra("settlement_code"),this::applyCollectionLayer));
        // No hidden long-press diagnostics on the regular Map's Legend.
        FrameLayout.LayoutParams legendParams=new FrameLayout.LayoutParams(-2,-2,Gravity.START|Gravity.BOTTOM);
        legendParams.setMargins(dp(12),dp(12),dp(12),dp(12));mapFrame.addView(legendButton,legendParams);
        if (getIntent().getBooleanExtra(EXTRA_GEOMETRY_EXPORT_MODE, false)
                && !getIntent().hasExtra("settlement_code")) {
            TextView exportControl = new TextView(this);
            exportControl.setText("Save visible geometry");
            exportControl.setTextColor(NAVY);
            exportControl.setTextSize(14);
            exportControl.setTypeface(null, Typeface.BOLD);
            exportControl.setGravity(Gravity.CENTER);
            exportControl.setMinHeight(dp(48));
            exportControl.setPadding(dp(14), dp(10), dp(14), dp(10));
            exportControl.setBackground(roundRect(GOLD, dp(14)));
            exportControl.setContentDescription(
                    "Save private cumulative Map geometry for the visible area");
            exportControl.setTag("utilities_map_geometry_export");
            exportControl.setOnClickListener(v -> requestVisibleMapEvidenceExport());
            FrameLayout.LayoutParams exportParams = new FrameLayout.LayoutParams(
                    -2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            exportParams.setMargins(dp(8), dp(12), dp(8), dp(12));
            mapFrame.addView(exportControl, exportParams);
        }
        if (!getIntent().hasExtra("settlement_code")){
            addMapFilters();
            locateControl=MapLocationControl.add(mapFrame,this::locateMe);
        }
        mapView.setMapLayersFromPreferences();
        showMapLoading(false);

        View bottomNavigation = buildBottomNavigation();
        mapStatus=(GrowingStatusControl)GrowingStatusControl.create(this);
        root.addView(mapStatus);
        mapStatus.setScreenStatus("Loading map…");
        root.addView(bottomNavigation);
        setContentView(root);
        applySystemBarInsets(root, heading, bottomNavigation);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Map navigation must not start historical railway scans while the
        // full archive and national road network are being prepared.
        // Journey-detail screens can resume the railway worker independently.
        RailwayTrialWorker.pause();
        navigation.resume(this);if(hasDisplayedMap&&mapView!=null){navigation.frame(mapView,"first_map","cache=retained current="+(displayedMapRevision==mapDataRevision()));if(displayedMapRevision==mapDataRevision())navigation.frame(mapView,"ready","cache=retained");}
        active = true;
        if (hasDisplayedMap && displayedRoutes!=null && replayMessage==null
                && !getIntent().hasExtra("settlement_code") && !mapLoadFailed
                && loadingMapRevision==Long.MIN_VALUE && sameFilters(mapFilters,displayedFilters)
                && displayedMapRevision==mapDataRevision()
                && walkingRetry.resume(displayedMapRevision,displayedRoutes.labPending+displayedRoutes.footMajorPending,
                        android.os.SystemClock.elapsedRealtime())) {
            // Reuse the completed contribution rows, never a pending view or snapshot.
            forceMapReload=true;
            skipDiskMapCache=true;
            clearProcessMapCache();
            PerformanceDiagnostics.timing("map_walking_retry",0,"attempt="+walkingRetry.attempts);
        }
        startLocateAfterPermission();
        if(mapView!=null)mapView.setRenderingActive(true);
        if (replayMessage == null && mapFrame != null && mapSubtitle != null) refreshMap();
        String requestedCollection=getIntent().getStringExtra("collection_id");
        if(requestedCollection!=null){CollectionAccessStore.select(this,requestedCollection);getIntent().removeExtra("collection_id");}
        applyCollectionLayer();
        for(VenueCollection.Definition collection:VenueCollection.all())VenueVisitStore.ensureHistory(this,collection.id,()->{
            if(active&&!isFinishing()&&!isDestroyed())applyCollectionLayer();
        });
        CollectionCatalogueUpdates.refreshIfDue(this,()->{
            if(active&&!isFinishing()&&!isDestroyed())applyCollectionLayer();
        });
        if (loadingCard != null) loadingCard.start();
        // Queue lightweight summaries before the heavier route/coverage preparation.
        refreshRecap();
        if (replayMessage == null && mapFrame != null && mapSubtitle != null) refreshMap();
        mainHandler.removeCallbacks(observeChanges);
        mainHandler.postDelayed(observeChanges, 3000);
    }

    @Override
    protected void onPause() {
        RailwayTrialWorker.pause();
        active = false;
        clearRailLayer();
        // Screen transitions must not leave a costly cumulative scan running
        // behind Progress/Journeys, nor occupy the single Map lane on return.
        // Completed per-journey contributions are transactionally cached.
        if (mapPending != null) {
            PerformanceDiagnostics.timing("map_cancelled_on_pause",
                    android.os.SystemClock.elapsedRealtime() - mapStartedAt,
                    "phase=" + mapLoadStage);
            mapLoadGeneration++;
            cancelMapWork();
            clearProgressivePreview();
            hideMapLoading();
        }
        locationRequest.cancel();
        if(locateControl!=null)locateControl.setEnabled(true);
        if(mapView!=null)mapView.setRenderingActive(false);
        synchronized (MAP_CACHE_LOCK) {
            if (processMapCache != null && processMapCache.snapshotPoints() > 360_000) {
                processMapCache = null;
                processMapCacheRevision = Long.MIN_VALUE;
            }
        }
        if (filterDialog != null) filterDialog.dismiss();
        if (loadingCard != null) loadingCard.stop();
        mainHandler.removeCallbacks(observeChanges);
        if (replayPreparing) stopReplay(false);
        else if (mapView != null) mapView.finishDiscoveryReplay();
        if(cameraBeforeLocate!=null&&mapView!=null){
            mapView.clearMapLocation();
            mapView.restoreCameraState(cameraBeforeLocate[0],cameraBeforeLocate[1],cameraBeforeLocate[2]);
            cameraBeforeLocate=null;
            locateControl.setContentDescription("Locate me");
        }
        saveMapCamera();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        saveMapCamera();
        if (hasSavedCamera) {
            state.putDouble("map_camera_longitude", savedCameraLongitude);
            state.putDouble("map_camera_latitude", savedCameraLatitude);
            state.putDouble("map_camera_zoom", savedCameraZoom);
        }
        super.onSaveInstanceState(state);
    }

    private boolean hasLocationPermission(String permission){
        return checkSelfPermission(permission)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void locateMe(){
        if(!active||!mapReady||recapVisible||locateControl==null)return;
        if(!hasLocationPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                &&!hasLocationPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)){
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION},LOCATE_PERMISSION_REQUEST);
            return;
        }
        locateControl.setEnabled(false);
        locateControl.announceForAccessibility("Finding your location");
        boolean precise=hasLocationPermission(android.Manifest.permission.ACCESS_FINE_LOCATION);
        locationRequest.start(token->MapLocationRequest.currentLocation(this,precise,token),location->{
            locateControl.setEnabled(true);
            if(!active||isFinishing()||isDestroyed()||mapView==null)return;
            if(location==null){
                locationMessage("Couldn’t find your location. Check that device Location is on and try again.");
                return;
            }
            if(cameraBeforeLocate==null)cameraBeforeLocate=mapView.cameraState();
            mapView.showMapLocation(location);
            String message=location.hasAccuracy()?"Location shown · within about "
                    +Math.max(1,Math.round(location.getAccuracy()))+" m":"Location shown";
            locateControl.setContentDescription("Locate me. "+message);
            locationMessage(message);
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] results){
        super.onRequestPermissionsResult(requestCode,permissions,results);
        if(requestCode!=LOCATE_PERMISSION_REQUEST)return;
        if(hasLocationPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                ||hasLocationPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)){
            locateAfterPermission=true;
            startLocateAfterPermission();
        }else locationMessage("Allow location access to use Locate me.");
    }

    private void startLocateAfterPermission(){
        if(!locateAfterPermission||!active||!mapReady||recapVisible)return;
        locateAfterPermission=false;
        locateMe();
    }

    private void locationMessage(String message){
        android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_SHORT).show();
    }

    private void saveMapCamera() {
        if (mapView == null || getIntent().hasExtra("settlement_code")) return;
        double[] camera = cameraBeforeLocate != null ? cameraBeforeLocate
                : beforeReplayCamera != null ? beforeReplayCamera : mapView.cameraState();
        if (camera == null || camera.length < 3) return;
        savedCameraLongitude = camera[0];
        savedCameraLatitude = camera[1];
        savedCameraZoom = camera[2];
        hasSavedCamera = true;
        getSharedPreferences("roadprints_map_camera", MODE_PRIVATE).edit()
                .putLong("longitude", Double.doubleToLongBits(savedCameraLongitude))
                .putLong("latitude", Double.doubleToLongBits(savedCameraLatitude))
                .putLong("zoom", Double.doubleToLongBits(savedCameraZoom)).apply();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacks(observeChanges);
        cancelMapWork();
        clearProgressivePreview();
        hideMapLoading();
        mapLoadGeneration++;
        recapGeneration++;
        recapIo.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String previous = getIntent().getStringExtra("settlement_code");
        setIntent(intent);
        if (!java.util.Objects.equals(previous, intent.getStringExtra("settlement_code"))) recreate();
        else if (consumeRailRequest(intent)) applyMapFilters(mapFilters);
        else {String requested=intent.getStringExtra("collection_id");
            if(requested!=null){CollectionAccessStore.select(this,requested);intent.removeExtra("collection_id");}
            applyCollectionLayer();}
    }

    private void applyCollectionLayer() {
        if(mapView==null)return;
        mapView.setMapLayersFromPreferences();
        String selected=CollectionAccessStore.selected(this);
        boolean townMap=getIntent().hasExtra("settlement_code");
        if(townMap)return;
        refreshRailLayer();
        loadMileposts();
        refreshVenuePins(selected);
        NcnMapOverlay.apply(this,mapView);
        VenueVisitUi.offerPending(this, () -> active, this::applyCollectionLayer);
        mapView.setServiceStationTapListener(venue->{
            if(CollectionAccessStore.SERVICES.equals(CollectionAccessStore.selected(this)))
                showServiceStationCard(venue,displayedVenueVisits.contains(venue.optString("id")));
            else if(CollectionAccessStore.known(CollectionAccessStore.selected(this)))showPubCard(venue);
        });
    }

    private java.util.concurrent.Future<?> railLoad;
    private int railGeneration;
    private String railKey;
    private RoutePreviewView railTarget;

    private void clearRailLayer() {
        if (railChecking) RailwayTrialWorker.pause();
        railChecking=false;
        railGeneration++;
        if (railLoad != null) railLoad.cancel(true);
        if (railTarget != null) railTarget.setRailSections(java.util.Collections.emptyList());
        railTarget = null;
        railLoad = null;
        railKey = null;
    }

    private boolean railChecking;
    private boolean consumeRailRequest(Intent intent) {
        if (!intent.getBooleanExtra("show_rail",false)) return false;
        intent.removeExtra("show_rail");
        int mode=java.util.Arrays.asList(JourneyFilters.FILTER_VALUES).indexOf("train");
        mapFilters=new JourneyFilters(mode,"all",JourneyDateFilter.all());
        return true;
    }

    private void refreshRailLayer() {
        JourneyFilters filter = displayedFilters;
        boolean trains = "train".equals(JourneyFilters.FILTER_VALUES[filter.mode]);
        boolean enabled = MapLayerPreferences.visible(this,MapLayerPreferences.Layer.RAIL);
        if (mapView!=null && mapReady && !getIntent().hasExtra("settlement_code")) {
            mapView.setTrainOnly(trains);
            if (trains && !enabled) mapSubtitle.setText("Turn on Rail journeys in the legend.");
        }
        if (!active || !mapReady || mapView == null || getIntent().hasExtra("settlement_code")
                || !MapLayerPreferences.visible(this, MapLayerPreferences.Layer.RAIL)
                || filter.mode != 0 && !"train".equals(JourneyFilters.FILTER_VALUES[filter.mode])) {
            clearRailLayer();
            return;
        }
        String key = filterKey(filter)+"|"+JourneyStore.geometryRevision(this)+"|"+RailwayTrialWorker.assessmentRevision();
        if (mapView == railTarget && key.equals(railKey)) return;
        if (railLoad != null) railLoad.cancel(true);
        railGeneration++;
        if (railChecking && !trains) {
            RailwayTrialWorker.pause();
            railChecking=false;
        }
        if (!railChecking && trains) {
            railChecking=true;
            RailwayTrialWorker.resume(this);
        }
        if (trains) mapSubtitle.setText("Checking saved train journeys…");
        railTarget = mapView;
        railKey = key;
        int generation = railGeneration;
        Context app = getApplicationContext();
        railLoad = recapIo.submit(() -> {
            try {
                RailCollection rail = RailCollection.load(app,filter);
                mainHandler.post(() -> {
                    if (!active || generation != railGeneration || mapView != railTarget) return;
                    boolean firstLines = !railTarget.hasRailSections();
                    railTarget.setRailSections(rail.map.lines);
                    if (trains) {
                        mapSubtitle.setText(rail.status());
                        if (firstLines && !rail.map.lines.isEmpty()) railTarget.fitRoadGeometry(rail.map.lines);
                    }
                    if (rail.map.limited) android.widget.Toast.makeText(this,
                            "Rail layer limited to 30,000 sections. Narrow the date filter to see more.",
                            android.widget.Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                mainHandler.post(() -> {
                    if (!active || generation != railGeneration) return;
                    railKey=null;
                    if (trains) mapSubtitle.setText("Rail journeys couldn’t be loaded. Reopen the rail layer to retry.");
                    android.widget.Toast.makeText(this,"Rail layer unavailable",android.widget.Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private boolean venuePinsLoading;
    private String displayedVenueKey;
    private RoutePreviewView displayedVenueView;
    private Set<String> displayedVenueVisits = java.util.Collections.emptySet();

    private String venueKey(String selection) {
        if (!CollectionAccessStore.known(selection)) return "";
        return selection + ":" + VenueCollection.revision(this, selection) + ":"
                + CollectionCatalogueUpdates.revision();
    }

    private void refreshVenuePins(String selection) {
        RoutePreviewView target = mapView;
        String key = venueKey(selection);
        if (venuePinsLoading || (target == displayedVenueView && key.equals(displayedVenueKey))) return;
        if (key.isEmpty()) {
            displayedVenueView = target;
            displayedVenueKey = key;
            displayedVenueVisits = java.util.Collections.emptySet();
            target.setCollectionVenues(selection, new JSONArray(), displayedVenueVisits);
            return;
        }
        Context app = getApplicationContext();
        venuePinsLoading = true;
        ScreenDataLoader.venues(() -> {
            JSONArray pins;
            Set<String> visits;
            try {
                pins = VenueCollection.catalogue(app, selection);
                visits = VenueCollection.completed(app, selection);
            } catch (RuntimeException error) {
                android.util.Log.w("Roadprints", "Venue overlay unavailable", error);
                mainHandler.post(() -> venuePinsLoading = false);
                return;
            }
            mainHandler.post(() -> {
                venuePinsLoading = false;
                if (isFinishing() || isDestroyed() || !active || mapView == null) return;
                String current = CollectionAccessStore.selected(this);
                if (target != mapView || !key.equals(venueKey(current))) {
                    refreshVenuePins(current);
                    return;
                }
                displayedVenueView = target;
                displayedVenueKey = key;
                displayedVenueVisits = visits;
                double[] camera = target.cameraState();
                target.setCollectionVenues(selection, pins, visits);
                if (camera != null) target.restoreCameraState(camera[0], camera[1], camera[2]);
            });
        });
    }

    private void loadMileposts(){
        if(mapView==null||milepostsRequested||getIntent().hasExtra("settlement_code")||!MapLayerPreferences.milepostsVisible(this))return;
        long revision=MilepostReconciliationJob.resultRevision();
        RoutePreviewView target=mapView;
        if(milepostTarget==target&&displayedMilepostRevision==revision)return;
        milepostsRequested=true;
        ScreenDataLoader.execute(()->{
            try{
                MilepostCatalogue.MapLocations locations=MilepostCatalogue.mapLocations(getApplicationContext());
                // Static pins are usable even if the ledger is busy or unavailable.
                mainHandler.post(()->{
                    if(!isDestroyed()&&!isFinishing()&&mapView==target)
                        target.setMileposts(locations,MilepostPresentationReader.cachedMapDiscoveries());
                });
                java.util.Map<String,MilepostPresentationReader.Discovery> discoveries=MilepostPresentationReader.mapDiscoveries(getApplicationContext());
                mainHandler.post(()->{
                    milepostsRequested=false;
                    if(isDestroyed()||isFinishing()||mapView!=target)return;
                    milepostTarget=target;displayedMilepostRevision=revision;
                    target.setMileposts(locations,discoveries);
                });
            }catch(Exception unavailable){
                mainHandler.post(()->milepostsRequested=false);
                android.util.Log.w("Roadprints","Milepost map data unavailable",unavailable);
            }
        });
    }

    private void showMapLoading(boolean updating) {
        hideMapLoading();
        setMapReady(false);
        mapSubtitle.setText(updating ? "Updating your map…" : "Bringing your roads into view…");
        loadingCard = new MapLoadingView(this, updating);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        params.setMargins(dp(16), dp(16), dp(16), dp(32));
        mapFrame.addView(loadingCard, params);
        if (active) loadingCard.start();
        if (updating) showMapRecovery(false);
    }

    private void cancelMapWork() {
        if(mapDeadline!=null)mainHandler.removeCallbacks(mapDeadline);
        if(mapPending!=null){mapPending.cancel(true);mapPending=null;}
        progressiveMapActive=false;
        loadingMapRevision=Long.MIN_VALUE;
    }
    private void clearProgressivePreview() {
        progressiveMapActive = false;
        if (mapView != null) {
            mapView.clearProgressiveLocalRoadLayers();
            if (progressiveSavedCamera != null)
                mapView.restoreCameraState(progressiveSavedCamera[0],
                        progressiveSavedCamera[1], progressiveSavedCamera[2]);
        }
        progressiveSavedCamera = null;
    }

    /** Scan-time immutable canonical-edge replacements; no raw journey lines.
     * Called only from the single serial archive worker at a batch boundary. */
    private void publishProgressiveChangedRoads(LocalRoadCoverage local, int scanned,
            int generation, long revision) throws Exception {
        if (local == null || !progressiveMapActive || local.deltaOverflowed()
                || progressivePending.get() != 0 || generation != mapLoadGeneration
                || loadingMapRevision != revision || mapDataRevision() != revision
                || local.pendingChangedEdges() == 0) return;
        Runtime runtime = Runtime.getRuntime();
        long headroom = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
        if (headroom < 96L * 1024L * 1024L) {
            mainHandler.post(() -> {
                if (generation == mapLoadGeneration && progressiveMapActive && mapView != null) {
                    mapView.clearProgressiveLocalRoadLayers();
                    progressiveMapActive = false;
                    PerformanceDiagnostics.timing("map_progressive_disabled", 0,
                            "reason=heap_headroom");
                }
            });
            return;
        }
        if (!MapCoverageBatchGate.canPublish(headroom, Thread.currentThread().isInterrupted(),
                true, true) || !progressivePending.compareAndSet(0, 1)) return;
        try {
            java.util.List<CanonicalPreviewGeometry> changes =
                    local.drainChangedPreview(32);
            if (changes.isEmpty()) { progressivePending.decrementAndGet(); return; }
            int lines = 0;
            for (CanonicalPreviewGeometry section : changes)
                lines += section.lineCount();
            final int projectedLines = lines;
            final int sectionCount = changes.size();
            if (!mainHandler.post(() -> {
                try {
                    if (!progressiveMapActive || generation != mapLoadGeneration
                            || loadingMapRevision != revision || mapView == null) return;
                    mapView.replaceProgressiveLocalRoadSections(changes);
                    PerformanceDiagnostics.timing("map_progressive_publish", 0,
                            "processed=" + scanned + " sections=" + sectionCount
                                    + " lines=" + projectedLines
                                    + " retained_sections=" + mapView.progressivePreviewSections()
                                    + " retained_lines=" + mapView.progressivePreviewLines()
                                    + " estimated_bytes=" + mapView.progressivePreviewEstimatedBytes()
                                    + " budget_rejections=" + mapView.progressivePreviewRejectedUpdates());
                } finally { progressivePending.decrementAndGet(); }
            })) progressivePending.decrementAndGet();
        } catch (Exception failure) {
            progressivePending.decrementAndGet();
            // A disposable preview must never stop authoritative accumulation.
            PerformanceDiagnostics.timing("map_progressive_disabled", 0,
                    "reason=preview_projection_error");
            progressiveMapActive = false;
        }
    }

    private void showMapRecovery(boolean failed) {
        if(mapRecovery!=null)mapFrame.removeView(mapRecovery);
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER);row.setPadding(dp(12),dp(6),dp(12),dp(6));
        row.setBackground(roundRect(0xFF0B1C50,12));row.setTag("map_load_recovery");
        if(failed){TextView retry=mapFilterButton("RETRY","Retry loading map journeys");retry.setTag("map_load_retry");retry.setOnClickListener(v->retryMap());row.addView(retry);}
        if(hasDisplayedMap){TextView cancel=mapFilterButton("CANCEL","Cancel map refresh and keep previous results");cancel.setTag("map_load_cancel");cancel.setOnClickListener(v->cancelMapRefresh());row.addView(cancel);}
        TextView reset=mapFilterButton("RESET","Reset map journey filters");reset.setTag("map_load_reset");reset.setOnClickListener(v->applyMapFilters(JourneyFilters.all()));row.addView(reset);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);lp.topMargin=dp(12);mapFrame.addView(row,lp);mapRecovery=row;updateMapControls();
    }
    private void retryMap() {
        mapLoadFailed=false;skipDiskMapCache=true;forceMapReload=true;clearProcessMapCache();refreshMap();
    }
    private void completeMapWork() {
        if(mapDeadline!=null)mainHandler.removeCallbacks(mapDeadline);
        mapPending=null;loadingMapRevision=Long.MIN_VALUE;
    }
    private void cancelMapRefresh() {
        mapLoadGeneration++;cancelMapWork();clearProgressivePreview();mapLoadFailed=false;forceMapReload=false;hideMapLoading();
        mapFilters=displayedFilters;persistMapFilters();mapFilterSummary.setText(mapFilters.summary());
        mapSubtitle.setOnClickListener(null);mapSubtitle.setText("Map refresh cancelled. Previous results retained.");setMapReady(hasDisplayedMap);
        android.util.Log.i("RoadprintsTiming","map_outcome=cancelled total_ms="+(android.os.SystemClock.elapsedRealtime()-mapStartedAt));
    }
    /** Lightweight live-heap markers, without forcing GC or retaining heap samples.
     * Compare these with the existing sampled peak to identify the growth stage. */
    private static void markMapHeap(String stage) {
        Runtime runtime = Runtime.getRuntime();
        long allocated = runtime.totalMemory();
        long used = allocated - runtime.freeMemory();
        PerformanceDiagnostics.timing("map_heap_stage", 0,
                "stage=" + stage
                        + " used_mib=" + used / (1024 * 1024)
                        + " committed_mib=" + allocated / (1024 * 1024)
                        + " limit_mib=" + runtime.maxMemory() / (1024 * 1024));
    }

    private void markMapStage(String stage, long started) {
        mapLoadStage = stage;
        mapStageStartedAt = android.os.SystemClock.elapsedRealtime();
        PerformanceDiagnostics.timing("map_stage", mapStageStartedAt - started,
                "phase=" + stage + " request=" + mapLoadGeneration);
    }

    private void mapFailure(int request,String message,Exception error) {
        if(request!=mapLoadGeneration||isFinishing()||isDestroyed())return;
        String origin="";
        if(error!=null){
            origin=" exception="+error.getClass().getSimpleName();
            for(StackTraceElement frame:error.getStackTrace()){
                if(frame.getClassName().startsWith("com.roadprints.capture.")){
                    origin+=" at="+frame.getFileName()+"_"+frame.getLineNumber();
                    break;
                }
            }
        }
        PerformanceDiagnostics.timing(error==null?"map_timeout_stage":"map_failure_stage",
                android.os.SystemClock.elapsedRealtime() - mapStageStartedAt,
                "phase=" + mapLoadStage + " total_ms="
                        + (android.os.SystemClock.elapsedRealtime() - mapStartedAt)
                        + " completed=" + scanDeadline.completed() + " build=" + BuildConfig.VERSION_CODE + origin);
        mapLoadGeneration++;cancelMapWork();clearProgressivePreview();hideMapLoading();mapLoadFailed=true;
        mapSubtitle.setText(message);mapSubtitle.setOnClickListener(v->retryMap());
        setMapReady(false);showMapRecovery(true);
        android.util.Log.i("RoadprintsTiming","map_outcome=failure total_ms="+(android.os.SystemClock.elapsedRealtime()-mapStartedAt));
    }

    private void hideMapLoading() {
        if(mapRecovery!=null){mapFrame.removeView(mapRecovery);mapRecovery=null;}
        if (loadingCard != null) {
            loadingCard.stop();
            mapFrame.removeView(loadingCard);
            loadingCard = null;
        }
    }

    private void setMapReady(boolean ready) {
        mapReady=ready;
        refreshRailLayer();
        updateMapStatus();
        updateMapControls();
        if(recapCard!=null)recapCard.setVisibility(View.VISIBLE);
    }
    private void updateMapStatus(){
        if(mapStatus==null)return;
        String state=mapReady?"Map ready":mapLoadFailed?"Map needs retry":"Loading map…";
        if(mapReady&&mapView!=null&&CollectionAccessStore.NCN.equals(CollectionAccessStore.selected(this))&&mapView.ncnLoadingStatus!=null)
            state="assessment".equals(mapView.ncnLoadingStatus)?NcnProgressStore.status():mapView.ncnLoadingStatus;
        mapStatus.setScreenStatus(state);
    }
    private void updateMapControls() {
        boolean interactive=mapReady&&!recapVisible;
        for(View control:new View[]{legendButton,mapFilterControls,zoomControls,locateControl})
            if(control!=null)control.setVisibility(interactive?View.VISIBLE:View.GONE);
        if(mapView!=null)mapView.setOverviewLoading(recapVisible||(!interactive&&!hasDisplayedMap));
        if(mapRecovery!=null)mapRecovery.setVisibility(recapVisible?View.GONE:View.VISIBLE);
        startLocateAfterPermission();
    }

    private void refreshMap() {
        String settlementCode = getIntent().getStringExtra("settlement_code");
        if (!forceMapReload && mapView != null && displayedMapRevision == mapDataRevision() && sameFilters(mapFilters,displayedFilters)) {
            if(hasDisplayedMap){hideMapLoading();setMapReady(true);}
            PerformanceDiagnostics.timing("map_navigation", 0, "source=retained_view");
            return;
        }
        final long requestedRevision = mapDataRevision();
        if (loadingMapRevision != Long.MIN_VALUE || mapLoadFailed) return;
        saveMapCamera();
        final int generation = ++mapLoadGeneration;
        if (settlementCode != null && !settlementCode.isEmpty()) {
            refreshSettlementMap(generation, settlementCode,
                    getIntent().getStringExtra("settlement_name"),
                    getIntent().getStringExtra("settlement_journey_ids"));
            return;
        }
        final long revision = mapDataRevision();
        final JourneyFilters selection = mapFilters;
        final java.time.LocalDate today = java.time.LocalDate.now();
        final java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        MapRoutes cached = null;
        synchronized (MAP_CACHE_LOCK) {
            if (selection.isAll() && processMapCacheRevision == revision) {
                cached = processMapCache != null ? processMapCache : displayedMapCache.get();
            }
            else if (selection.isAll() && processMapCacheRevision != revision) {
                processMapCache = null;
                processMapCacheRevision = Long.MIN_VALUE;
            }
        }
        mapStartedAt=android.os.SystemClock.elapsedRealtime();
        PerformanceDiagnostics.timing("map_cache_identity", 0,
                "pid=" + android.os.Process.myPid()
                        + " activity=" + System.identityHashCode(this)
                        + " displayed=" + hasDisplayedMap
                        + " revision=" + revision + " displayed_revision=" + displayedMapRevision
                        + " process_revision=" + processMapCacheRevision
                        + " reuse=" + (cached != null));
        mapLoadStage="request";
        mapStageStartedAt=mapStartedAt;
        final MapScanDeadline deadline = new MapScanDeadline();
        scanDeadline = deadline;
        loadingMapRevision = revision;
        if (cached != null) {
            PerformanceDiagnostics.timing("map_navigation", 0, "source=process_snapshot");
            displayMapRoutes(cached, generation);
            return;
        }
        mapLoadFailed=false;
        showMapLoading(hasDisplayedMap);
        progressiveMapActive = !hasDisplayedMap && selection.isAll();
        progressivePending.set(0);
        if (progressiveMapActive) {
            RoutePreviewView preview = mapView;
            if (preview == null) {
                preview = RoutePreviewView.overview(this);
                mapFrame.addView(preview, 0, new FrameLayout.LayoutParams(-1, -1));
                mapView = preview;
            }
            progressiveSavedCamera = preview.cameraState();
            preview.setFlatRoadMapStyle(true);
            preview.setOverviewLoading(true);
            preview.clearProgressiveLocalRoadLayers();
            preview.restoreCameraState(-3.5d, 54.5d, 5.0d);
        }
        mapDeadline = new Runnable() {
            @Override public void run() {
                if (generation != mapLoadGeneration || mapDeadline != this || isDestroyed() || isFinishing()) return;
                long now = android.os.SystemClock.elapsedRealtime();
                long delay = deadline.nextDelay(mapStartedAt, now);
                PerformanceDiagnostics.timing("map_deadline_check", now - mapStartedAt,
                        "phase=" + mapLoadStage + " completed=" + deadline.completed()
                                + " build=" + BuildConfig.VERSION_CODE + " scan_finished=" + deadline.finished() + " extra_ms=" + delay);
                if (delay > 0) mainHandler.postDelayed(this, delay);
                else mapFailure(generation, "Loading took too long. Retry or Reset your filters.",null);
            }
        };
        mainHandler.postDelayed(mapDeadline,MAP_TIMEOUT_MS);
        final long queuedAt = android.os.SystemClock.elapsedRealtime();mapStartedAt=queuedAt;
        PerformanceDiagnostics.timing("map_request_queued", 0, "generation=" + generation);
        mapPending=ScreenDataLoader.map(() -> {
            markMapStage("worker_started", queuedAt);
            long workerStarted = android.os.SystemClock.elapsedRealtime();
            MapRoutes mapRoutes;
            boolean archivePrepared;
            PerformanceDiagnostics.HeapSample heap = new PerformanceDiagnostics.HeapSample();
            try (BetaMeasurement.Operation measurement = BetaMeasurement.operation(this, "map_data_load")) {
                boolean[] fromArchive = {false};
                markMapStage("archive_lock_wait", queuedAt);
                mapRoutes = ScreenDataLoader.prepareArchive(() -> {
                    markMapStage("archive_lock_acquired", queuedAt);
                    long cacheStarted = android.os.SystemClock.elapsedRealtime();
                    boolean diskCacheEligible = selection.isAll() && !skipDiskMapCache;
                    if(diskCacheEligible){
                        MapRoutes ready=PreparedMapCache.read(getCacheDir(),revision);
                        if(ready!=null && revision==mapDataRevision() && generation==mapLoadGeneration)return ready;
                    }
                    JSONObject saved = diskCacheEligible
                            ? PersistentScreenCache.read(getApplicationContext(), "map-routes", revision) : null;
                    MapRoutes restored = null;
                    try { if (saved != null) restored = mapRoutesFromCache(saved); }
                    catch (Exception malformedCache) { /* Rebuild from the compact records. */ }
                    PerformanceDiagnostics.timing("map_cache",
                            android.os.SystemClock.elapsedRealtime() - cacheStarted,
                            "source=" + (restored != null ? "hit" : diskCacheEligible ? "miss" : "bypass")
                                    + " queue_ms=" + (workerStarted - queuedAt)
                                    + " archive_wait_ms=" + (cacheStarted - workerStarted));
                    if (restored != null) return restored;
                    fromArchive[0] = true;
                    markMapStage("archive_geometry_processing", queuedAt);
                    return mapRouteLoader.load(this, selection, today, zone);
                });
                archivePrepared = fromArchive[0];
                markMapStage("archive_prepared", queuedAt);
                if (Thread.currentThread().isInterrupted() || generation != mapLoadGeneration) return;
                android.util.Log.i("RoadprintsTiming", "map_prepare_ms="+measurement.duration());
            } catch (Exception error) {
                mainHandler.post(() -> mapFailure(generation,"Your roads could not be loaded. Retry or Reset your filters.",error));
                return;
            }
            if (mapRoutes.localRoadLayer == null) mapRoutes.localRoadLayer = new LocalRoadLayer(mapRoutes.localRoadSegments);
            long currentRevision = mapDataRevision();
            Runtime runtime = Runtime.getRuntime();
            long freeHeadroom = runtime.maxMemory()
                    - (runtime.totalMemory() - runtime.freeMemory());
            // Reopening the Map must reuse the SAME assembled geometry, even
            // when memory safeguards deferred some accepted A-road sections.
            // This is an in-process, explicitly incomplete interactive view,
            // NOT an authoritative disk snapshot. Do not materialise another
            // copy of its 44k local-road lines.
            boolean retainInteractive = mapRoutes.labPending==0 && mapRoutes.footMajorPending==0 && mapRoutes.canRetainInteractiveMap(freeHeadroom);
            if (retainInteractive && selection.isAll()
                    && generation == mapLoadGeneration && currentRevision == revision) {
                synchronized (MAP_CACHE_LOCK) {
                    processMapCache = mapRoutes;
                    displayedMapCache = new java.lang.ref.WeakReference<>(mapRoutes);
                    processMapCacheRevision = revision;
                }
            }
            PerformanceDiagnostics.timing("map_interactive_retention", 0,
                    "retained=" + retainInteractive
                            + " degraded=" + mapRoutes.localCoverageResourceDegraded
                            + " snapshot_points=" + mapRoutes.snapshotPoints()
                            + " free_headroom_mib=" + (freeHeadroom / (1024 * 1024)));
            markMapStage("render_path_preparation", queuedAt);
            long pathStarted=android.os.SystemClock.elapsedRealtime();
            PerformanceDiagnostics.ArchiveHeapSample pathHeap = new PerformanceDiagnostics.ArchiveHeapSample();
            for (java.util.List<JSONArray> lines : java.util.Arrays.asList(
                    mapRoutes.incompleteMotorwaySections, mapRoutes.coveredMotorwaySections,
                    mapRoutes.incompleteARoadSections, mapRoutes.coveredARoadSections)) {
                if (freeHeadroom >= 64L * 1024 * 1024) MapRenderGeometry.prepare(lines);
                else MapRenderGeometry.prepareBounds(lines);
                pathHeap.sample();
            }
            PerformanceDiagnostics.timing("map_paths_worker",android.os.SystemClock.elapsedRealtime()-pathStarted,
                    "snapshot_points=" + mapRoutes.snapshotPoints() + " " + pathHeap.description());
            markMapStage("render_queued", queuedAt);
            displayMapRoutes(mapRoutes, generation);
            // Publish usable geometry before optional JSON serialization/fsync. Cache work
            // must not hold the interactive map lane or delay the readiness transition.
            final MapRoutes prepared=mapRoutes;
            PerformanceDiagnostics.timing("map_navigation", android.os.SystemClock.elapsedRealtime()-queuedAt,
                    "source="+(archivePrepared?"archive":"disk_snapshot")+" "+heap.description());
            if(archivePrepared && selection.isAll() && PreparedMapCache.eligible(prepared)
                    && generation==mapLoadGeneration && currentRevision==revision){
                ScreenDataLoader.cache(()->{
                    if(generation==mapLoadGeneration && revision==mapDataRevision())
                        PreparedMapCache.write(getCacheDir(),revision,prepared);
                });
            }
            if(archivePrepared&&prepared.canCacheSnapshot()&&generation==mapLoadGeneration&&selection.isAll()
                    &&prepared.snapshotPoints()<=240000&&freeHeadroom>=96L*1024L*1024L)
                ScreenDataLoader.cache(()->{
                    Runtime cacheRuntime = Runtime.getRuntime();
                    long headroom = cacheRuntime.maxMemory() - (cacheRuntime.totalMemory() - cacheRuntime.freeMemory());
                    if(generation!=mapLoadGeneration||mapDataRevision()!=revision||headroom<96L*1024L*1024L)return;
                    try{PersistentScreenCache.write(getApplicationContext(),"map-routes",revision,mapRoutesToCache(prepared));}
                    catch(Exception ignored){android.util.Log.w("RoadprintsTiming","map_cache_write=skipped");}
                });
        });
    }

    static void clearProcessMapCache() {
        MapRenderGeometry.clearPrepared();
        synchronized (MAP_CACHE_LOCK) {
            processMapCache = null;
            displayedMapCache.clear();
            processMapCacheRevision = Long.MIN_VALUE;
        }
    }

    /** Drop extra strong ownership without invalidating geometry a live Map still owns. */
    static void trimProcessMapCache(int level) {
        MapRenderGeometry.clearPrepared();
        synchronized (MAP_CACHE_LOCK) {
            processMapCache = null;
            PerformanceDiagnostics.timing("map_cache_trim", 0,
                    "level=" + level + " live_snapshot=" + (displayedMapCache.get() != null));
        }
    }

    /** User-initiated save, no automatic telemetry or archive reread. */
    private void requestVisibleMapEvidenceExport() {
        if (mapEvidenceExportBusy || !mapReady || recapVisible
                || displayedRoutes == null || mapView == null
                || displayedMapRevision != mapDataRevision()) {
            android.widget.Toast.makeText(this,
                    "Open a ready, up-to-date Map before exporting.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        final MapCorridorGeometry.Bounds bounds;
        final double[] camera;
        try {
            bounds = mapView.visibleGeometryWindow();
            camera = mapView.cameraState();
        } catch (IllegalArgumentException invalidView) {
            android.widget.Toast.makeText(this,
                    "Zoom in to a smaller Map area first.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Save visible Map geometry")
                .setMessage("Save a private JSON file of the travelled Map lines visible "
                        + "at this camera position. This includes precise coordinates "
                        + "from your journeys. It does not change your Map or upload "
                        + "anything. Dense views may require zooming in.")
                .setNegativeButton("CANCEL",null)
                .setPositiveButton("SAVE", (dialog, which) -> {
                    pendingEvidenceRoutes=displayedRoutes;
                    pendingEvidenceBounds=bounds;
                    pendingEvidenceCamera=camera;
                    pendingEvidenceRevision=displayedMapRevision;
                    pendingEvidenceFilter=filterKey(displayedFilters);
                    mapEvidenceExportBusy=true;
                    try {
                        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        save.addCategory(Intent.CATEGORY_OPENABLE);
                        save.setType("application/json");
                        save.putExtra(Intent.EXTRA_TITLE,
                                "roadprints-visible-map-evidence.json");
                        startActivityForResult(save, EXPORT_VISIBLE_MAP_DOCUMENT);
                    } catch (Exception unavailable) {
                        clearPendingMapEvidence();
                        android.widget.Toast.makeText(this,
                                "No document-saving app available.",
                                android.widget.Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    @Override
    protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if (requestCode != EXPORT_VISIBLE_MAP_DOCUMENT) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null
                || pendingEvidenceRoutes == null || pendingEvidenceBounds == null) {
            clearPendingMapEvidence();
            return;
        }
        final android.net.Uri destination = data.getData();
        final MapRoutes source = pendingEvidenceRoutes;
        final MapCorridorGeometry.Bounds bounds = pendingEvidenceBounds;
        final double[] camera = pendingEvidenceCamera;
        final long revision = pendingEvidenceRevision;
        final String filter = pendingEvidenceFilter;
        // Keep the original prepared snapshot, not a later/partially
        // refreshed Map; reject if the source changed during the file picker.
        if (source != displayedRoutes || revision != displayedMapRevision) {
            clearPendingMapEvidence();
            android.widget.Toast.makeText(this,
                    "Map changed; reopen Save from the ready Map.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            String error = null;
            try {
                JSONObject evidence = MapGeometryEvidenceExport.capture(
                        source,bounds,camera,revision,filter);
                try (java.io.OutputStream output =
                        getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new java.io.IOException("No writable destination");
                    output.write(evidence.toString()
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    output.flush();
                }
            } catch (Exception failure) {
                error = failure instanceof IllegalArgumentException
                        ? failure.getMessage() : "Could not save Map evidence.";
            }
            final String message = error == null
                    ? "Visible Map geometry saved. Share only if you choose."
                    : error;
            mainHandler.post(() -> {
                clearPendingMapEvidence();
                if (!isFinishing() && !isDestroyed())
                    android.widget.Toast.makeText(this,message,
                            android.widget.Toast.LENGTH_LONG).show();
            });
        },"RoadprintsMapEvidenceExport").start();
    }

    private void clearPendingMapEvidence() {
        pendingEvidenceRoutes=null;
        pendingEvidenceBounds=null;
        pendingEvidenceCamera=null;
        pendingEvidenceFilter=null;
        pendingEvidenceRevision=Long.MIN_VALUE;
        mapEvidenceExportBusy=false;
    }

    private void displayMapRoutes(MapRoutes mapRoutes, int generation) {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed() || generation != mapLoadGeneration) return;
            try {
            markMapStage("render_started", mapStartedAt);
            long renderStarted = android.os.SystemClock.elapsedRealtime();
            // Leave the existing road-fact overlay in place until final layers
            // and camera have been installed on the Map.
            mapSubtitle.setOnClickListener(null);
            mapSubtitle.setText(overviewCoverageMessage(mapRoutes, mapFilters.isAll()));
            // The temporary UK framing must never override a saved camera or
            // the existing initial fit-to-coverage behaviour on readiness.
            double[] camera = progressiveSavedCamera != null ? null
                    : mapView == null ? null : mapView.cameraState();
            RoutePreviewView map = mapView;
            if (map == null) {
                map = RoutePreviewView.overview(this);
                mapFrame.addView(map, 0, new FrameLayout.LayoutParams(-1, -1));
            }
            map.beginOverviewUpdate();
            map.setOverviewLoading(false);
            // Canonical road coverage remains network-only here; the separate
            // ferry overlay restores historic recorded travel display without
            // letting legacy matched roads mask failed cumulative aggregation.
            map.setRouteData(null, mapRoutes.sections);
            map.setContinuations(mapRoutes.continuations, (lat, lon, ids) ->
                    loadInternationalRoadSummary(lat, lon, ids, false));
            map.setFerrySegments(mapRoutes.ferrySections);
            map.setLocalRoadLayer(mapRoutes.localRoadLayer);
            map.setFlatRoadMapStyle(true);
            // Covered/uncovered motorway and A-road reference layers remain unchanged.
            map.setMotorwaySegments(java.util.Collections.emptyList());
            map.setMotorwayCoverageSegments(mapRoutes.incompleteMotorwaySections,
                    mapRoutes.coveredMotorwaySections);
            map.setARoadCoverageSegments(mapRoutes.incompleteARoadSections,
                    mapRoutes.coveredARoadSections);
            map.setARoadBuffers(mapRoutes.extraRemaining, mapRoutes.extraCovered);
            PerformanceDiagnostics.timing("map_network_layers", 0,
                    "covered_motorways=" + mapRoutes.coveredMotorwaySections.size()
                            + " uncovered_motorways=" + mapRoutes.incompleteMotorwaySections.size()
                            + " covered_a_roads=" + mapRoutes.coveredARoadSections.size()
                            + " uncovered_a_roads=" + mapRoutes.incompleteARoadSections.size()
                            + " extra_a_covered=" + mapRoutes.extraCovered.sections
                        + " extra_a_remaining=" + mapRoutes.extraRemaining.sections
                        + " extra_a_edges=" + (mapRoutes.extraCovered.edges() + mapRoutes.extraRemaining.edges())
                        + " extra_a_covered_held=" + mapRoutes.extraCovered.held
                        + " extra_a_remaining_held=" + mapRoutes.extraRemaining.held
                        + " extra_a_covered_edges=" + mapRoutes.extraCovered.edges()
                        + " extra_a_remaining_edges=" + mapRoutes.extraRemaining.edges()
                        + " extra_a_bytes=" + (mapRoutes.extraCovered.coordinateBytes() + mapRoutes.extraRemaining.coordinateBytes())
                        + " extra_a_held=" + (mapRoutes.extraCovered.held + mapRoutes.extraRemaining.held)
                        + " cumulative_minor=" + mapRoutes.localRoadLines.size()
                            + " international_lines=" + mapRoutes.sections.size()
                            + " ferry_lines=" + mapRoutes.ferrySections.size()
                            + " ferry_points=" + mapRoutes.ferryPoints);
            mapView=map;
            applyCollectionLayer();
            roadPercentages = new HashMap<>(mapRoutes.roadPercentages);
            incompleteRoadSegments = new ArrayList<>(mapRoutes.incompleteRoadSegments);
            displayedCorridorSections = mapRoutes.sections;
            displayedCorridorContributors = mapRoutes.corridorContributorIds;
            displayedFootResidualIndices = mapRoutes.footResidualIndices;
            map.setMapRoadTapListener(this::loadOverviewRoadSummary);
            map.setLocalRoadTapListener((line, fraction) ->
                    loadLocalRoadSummary(line, fraction));
            map.setContentDescription("Interactive OpenStreetMap. Pinch to zoom and drag to move.");
            map.endOverviewUpdate(camera==null&&!hasSavedCamera);
            if (camera != null) map.restoreCameraState(camera[0], camera[1], camera[2]);
            else if (hasSavedCamera) {
                map.restoreCameraState(savedCameraLongitude, savedCameraLatitude, savedCameraZoom);
                hasSavedCamera = false;
            }
            mapView = map;
            displayedRoutes = mapRoutes;
            progressiveMapActive = false;
            progressiveSavedCamera = null;
            displayedMapRevision = loadingMapRevision == Long.MIN_VALUE ? mapDataRevision() : loadingMapRevision;
            displayedFilters=mapFilters;hasDisplayedMap=true;mapLoadFailed=false;skipDiskMapCache=false;forceMapReload=false;
            completeMapWork();
            markMapStage("ready", mapStartedAt);
            setMapReady(true);
            hideMapLoading();
            navigation.frame(mapView,"first_map","sections="+mapRoutes.sections.size());navigation.frame(mapView,"ready","sections="+mapRoutes.sections.size());
            android.util.Log.i("RoadprintsTiming","map_outcome=ready total_ms="+(android.os.SystemClock.elapsedRealtime()-mapStartedAt)+" selection="+filterKey(mapFilters));
            PerformanceDiagnostics.timing("map_render",android.os.SystemClock.elapsedRealtime()-renderStarted,"");
            PerformanceDiagnostics.timing("map_total",android.os.SystemClock.elapsedRealtime()-mapStartedAt,"");
            renderRecap();
            String replay = getIntent().getStringExtra("replay_journey_id");
            if (replay != null) {
                getIntent().removeExtra("replay_journey_id");
                startReplay(new HashSet<>(java.util.Collections.singleton(replay)));
            }
            }catch(Exception error){if(mapView!=null)mapView.endOverviewUpdate(false);mapFailure(generation,"Map display failed. Retry or Reset your filters.",error);}
        });
    }
    private void refreshSettlementMap(int generation, String code, String name,
                                      String journeyIdJson) {
        loadingMapRevision = mapDataRevision();
        showMapLoading(false);
        mapSubtitle.setText("Finding your roads in " + (name == null ? "this place" : name) + "…");
        ScreenDataLoader.execute(() -> {
            JSONObject boundary = null;
            List<JSONArray> roads = new ArrayList<>();
            int retainedSettlementPoints = 0;
            String failure = null;
            try {
                boundary = LocalRoadSettlementMatcher.boundary(this, code);
                JSONArray journeyIds = new JSONArray(journeyIdJson == null ? "[]" : journeyIdJson);
                for (int index = 0; index < journeyIds.length()
                        && roads.size() < MAX_MAP_ROUTES
                        && retainedSettlementPoints < MAX_SETTLEMENT_POINTS; index++) {
                    String journeyId = journeyIds.optString(index, "");
                    if (journeyId.isEmpty()) continue;
                    JSONObject journey = JourneyStore.get(getApplicationContext(), journeyId);
                    JSONObject result = journey == null ? null : journey.optJSONObject("processing_result");
                    JSONObject geojson = result == null ? null : result.optJSONObject("geojson");
                    JSONArray features = geojson == null ? null : geojson.optJSONArray("features");
                    if (features == null) continue;
                    for (int featureIndex = 0; featureIndex < features.length()
                            && roads.size() < MAX_MAP_ROUTES
                            && retainedSettlementPoints < MAX_SETTLEMENT_POINTS; featureIndex++) {
                        JSONObject feature = features.optJSONObject(featureIndex);
                        JSONObject geometry = feature == null ? null : feature.optJSONObject("geometry");
                        if (geometry == null) continue;
                        String type = geometry.optString("type", "");
                        JSONArray coordinates = geometry.optJSONArray("coordinates");
                        if (coordinates == null) continue;
                        if ("LineString".equals(type)) {
                            retainedSettlementPoints += appendClippedRoute(coordinates, boundary, roads,
                                    MAX_SETTLEMENT_POINTS - retainedSettlementPoints);
                        } else if ("MultiLineString".equals(type)) {
                            for (int lineIndex = 0; lineIndex < coordinates.length()
                                    && retainedSettlementPoints < MAX_SETTLEMENT_POINTS
                                    && roads.size() < MAX_MAP_ROUTES; lineIndex++) {
                                JSONArray line = coordinates.optJSONArray(lineIndex);
                                retainedSettlementPoints += appendClippedRoute(line, boundary, roads,
                                        MAX_SETTLEMENT_POINTS - retainedSettlementPoints);
                            }
                        }
                    }
                }
                if (boundary == null) failure = "The settlement boundary is not available yet.";
            } catch (Exception error) {
                failure = "The settlement map could not be loaded. Reopen it to retry.";
            }
            final JSONObject resultBoundary = boundary;
            final List<JSONArray> resultRoads = roads;
            final String resultFailure = failure;
            mainHandler.post(() -> {
                if (isFinishing() || generation != mapLoadGeneration) return;
                hideMapLoading();
                loadingMapRevision = Long.MIN_VALUE;
                displayedMapRevision = mapDataRevision();
                mapFrame.removeAllViews();
                mapSubtitle.setText((name == null ? "Settlement" : name)
                        + " · visited roads inside the red boundary");
                RoutePreviewView map = new RoutePreviewView(this, resultRoads, true);
                map.setFlatRoadMapStyle(true);
                map.setSettlementBoundary(resultBoundary);
                map.setContentDescription("Visited roads in " + name
                        + " inside the red settlement boundary. Pinch to zoom and drag to move.");
                mapFrame.addView(map, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                addZoomControls(mapFrame, map);
                setMapReady(resultFailure == null);
                if (resultFailure != null) mapSubtitle.setText(resultFailure);
            });
        });
    }

    private int appendClippedRoute(JSONArray route, JSONObject boundary,
                                   List<JSONArray> output, int pointBudget) {
        if (route == null || route.length() < 2 || pointBudget < 2) return 0;
        JSONArray current = null;
        int retained = 0;
        int stride = Math.max(1, (route.length() + MAX_SETTLEMENT_POINTS_PER_ROUTE - 1)
                / MAX_SETTLEMENT_POINTS_PER_ROUTE);
        for (int index = 1; index < route.length() && retained < pointBudget
                && output.size() < MAX_MAP_ROUTES; index++) {
            JSONArray a = route.optJSONArray(index - 1);
            JSONArray b = route.optJSONArray(index);
            if (a == null || b == null || a.length() < 2 || b.length() < 2) continue;
            double longitude = (a.optDouble(0) + b.optDouble(0)) / 2d;
            double latitude = (a.optDouble(1) + b.optDouble(1)) / 2d;
            if (settlementContains(boundary, longitude, latitude)) {
                if (current == null) {
                    current = new JSONArray();
                    current.put(copyCoordinate(a));
                    retained++;
                }
                if (index % stride == 0 || index == route.length() - 1) {
                    current.put(copyCoordinate(b));
                    retained++;
                    if (current.length() >= MAX_SETTLEMENT_POINTS_PER_ROUTE) {
                        if (current.length() >= 2) output.add(current);
                        current = new JSONArray();
                        current.put(copyCoordinate(b));
                        retained++;
                    }
                }
            } else if (current != null) {
                if (current.length() >= 2) output.add(current);
                current = null;
            }
        }
        if (current != null && current.length() >= 2 && output.size() < MAX_MAP_ROUTES)
            output.add(current);
        return retained;
    }

    private JSONArray copyCoordinate(JSONArray coordinate) {
        JSONArray copy = new JSONArray();
        try {
            copy.put(coordinate.optDouble(0));
            copy.put(coordinate.optDouble(1));
            if (coordinate.length() > 2) copy.put(coordinate.optDouble(2));
        } catch (org.json.JSONException ignored) {
            // Coordinates are numeric and the fresh array cannot otherwise fail.
        }
        return copy;
    }

    private boolean settlementContains(JSONObject value, double longitude, double latitude) {
        if (value == null) return false;
        String type = value.optString("type", "");
        if ("FeatureCollection".equals(type)) {
            JSONArray features = value.optJSONArray("features");
            if (features != null) for (int i = 0; i < features.length(); i++) {
                if (settlementContains(features.optJSONObject(i), longitude, latitude)) return true;
            }
            return false;
        }
        if ("Feature".equals(type))
            return settlementContains(value.optJSONObject("geometry"), longitude, latitude);
        JSONArray coordinates = value.optJSONArray("coordinates");
        if ("Polygon".equals(type)) return polygonContains(coordinates, longitude, latitude);
        if ("MultiPolygon".equals(type) && coordinates != null) {
            for (int i = 0; i < coordinates.length(); i++)
                if (polygonContains(coordinates.optJSONArray(i), longitude, latitude)) return true;
        }
        return false;
    }

    private boolean polygonContains(JSONArray rings, double longitude, double latitude) {
        if (rings == null || rings.length() == 0
                || !ringContains(rings.optJSONArray(0), longitude, latitude)) return false;
        for (int i = 1; i < rings.length(); i++)
            if (ringContains(rings.optJSONArray(i), longitude, latitude)) return false;
        return true;
    }

    private boolean ringContains(JSONArray ring, double longitude, double latitude) {
        if (ring == null || ring.length() < 4) return false;
        boolean inside = false;
        for (int i = 0, j = ring.length() - 1; i < ring.length(); j = i++) {
            JSONArray left = ring.optJSONArray(i), right = ring.optJSONArray(j);
            if (left == null || right == null || left.length() < 2 || right.length() < 2) continue;
            double x1 = left.optDouble(0), y1 = left.optDouble(1);
            double x2 = right.optDouble(0), y2 = right.optDouble(1);
            if ((y1 > latitude) != (y2 > latitude)
                    && longitude < (x2 - x1) * (latitude - y1) / (y2 - y1) + x1) inside = !inside;
        }
        return inside;
    }

    private static final long MAP_SNAPSHOT_REVISION = 3_100L + BuildConfig.VERSION_CODE
            + Integer.toUnsignedLong(RoadReference.ALGORITHM.hashCode());

    private record DeferredOverseasContribution(java.io.File source, String token, String journeyId) {}

    private record DeferredFootContribution(java.io.File source, String token, String journeyId,
            Map<LocalRoadNetwork.Edge, List<LocalRoadNetwork.Interval>> spans) {}

    // Build 313 persisted truncated worldwide projections without the accepted
    // prefix retained by the corrected extractor. Only migrate those affected
    // rows, preserving valid cached UK exclusions and complete worldwide rows.
    private static final int OVERSEAS_PROJECTION_VERSION = 3;

    private JSONObject overseasRows(JSONObject raw, OverseasMatchedGeometry.ReferenceProximity reference)
            throws Exception {
        List<JSONArray> corrected = matchedSegments(raw);
        boolean[] truncated = {false};
        List<JSONArray> prefix = OverseasMatchedGeometry.unsupportedFragments(
                corrected, 48, 350, reference, truncated);
        JSONArray rows = new JSONArray();
        for (JSONArray line : prefix) {
            JSONArray simplified = projectMapRoute(line, 120);
            if (simplified != null) rows.put(new JSONObject().put("points", simplified)
                    .put("original", line.length()));
        }
        JSONObject result = new JSONObject().put("rows", rows).put("truncated", truncated[0]);
        JSONObject edits = raw.optJSONObject("journey_corrections");
        if (truncated[0] && (edits == null || edits.length() == 0)) {
            // Never extend a manually edited journey beyond its existing presentation.
            try {
                OverseasContinuation.encode(result, corrected, prefix, reference);
            } catch (java.util.concurrent.CancellationException cancelled) {
                throw cancelled;
            } catch (Exception unavailable) {
                // Keep the original prefix and explicit hold if a later lookup fails.
            }
        }
        return result;
    }

    static JSONObject acceptedOverseasProjection(CompactJourneyCache cache, java.io.File source,
            CompactJourneyCache.Reader projector, boolean includeEmpty) throws Exception {
        java.util.function.Predicate<JSONArray> wanted = index -> includeEmpty || index.optInt(0, 1) != 0;
        java.util.function.Function<JSONObject, JSONArray> indexer = value ->
                new JSONArray().put(value.optBoolean("truncated", false)
                        || value.optJSONArray("rows") == null
                        || value.optJSONArray("rows").length() > 0 ? 1 : 0);
        CompactJourneyCache.Reader versioned = file -> {
            JSONObject projected = projector.read(file);
            if (projected != null) projected.put("projectionVersion", OVERSEAS_PROJECTION_VERSION);
            return projected;
        };
        JSONObject row = cache.get(source, versioned, wanted, indexer);
        if (row != null && row.optBoolean("truncated", false)
                && row.optInt("projectionVersion", 0) < OVERSEAS_PROJECTION_VERSION) {
            // A legacy row may still have usable fragments before its cutoff.
            // Keep those visible if the replacement cannot be computed yet.
            String token = JourneyStore.fileToken(source);
            JSONObject refreshed;
            try {
                refreshed = versioned.read(source);
            } catch (java.util.concurrent.CancellationException cancelled) {
                throw cancelled;
            } catch (Exception unavailable) {
                return row;
            }
            if (!token.equals(JourneyStore.fileToken(source))) return null;
            if (refreshed == null) return row;
            cache.invalidate(source);
            row = cache.get(source, file -> token.equals(JourneyStore.fileToken(file))
                    ? refreshed : null, wanted, indexer);
        }
        return row;
    }

    private static JSONObject acceptedFootProjection(CompactJourneyCache cache,
            ARoadProgressCalculator calculator, java.io.File source, String expectedToken,
            Map<LocalRoadNetwork.Edge, List<LocalRoadNetwork.Interval>> spans) throws Exception {
        if (!expectedToken.equals(JourneyStore.fileToken(source))) return null;
        CompactJourneyCache.Reader project = file -> {
            Runtime runtime = Runtime.getRuntime();
            long available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
            if(!expectedToken.equals(JourneyStore.fileToken(file)))return null;
            if(available>=40L*1024*1024)return calculator.acceptedFootContribution(spans);
            calculator.releaseWorkingSet();
            if(available<12L*1024*1024)return null;
            calculator.compactFoot=true;
            calculator.compactFootBatches++;
            try{return calculator.acceptedFootContribution(spans);}
            finally{calculator.compactFoot=false;calculator.releaseWorkingSet();}
        };
        JSONObject row = cache.get(source, project);
        if (row != null && !calculator.accepts(row.getJSONArray("rows"))) {
            cache.invalidate(source);
            row = cache.get(source, project);
        }
        return row;
    }

    private long mapDataRevision() {
        long revision = 31L * JourneyStore.mapRevision(getApplicationContext()) + MAP_SNAPSHOT_REVISION;
        // Relative date selections must refresh at local midnight even without a new journey.
        String preset = mapFilters.date.preset;
        if (!getIntent().hasExtra("settlement_code") && ("today".equals(preset)
                || "week".equals(preset) || "month".equals(preset))) {
            revision = 31L * revision + java.time.LocalDate.now().toEpochDay();
        }
        return revision;
    }

    private MapRoutes readMapRoutes(JourneyFilters selection, java.time.LocalDate today, java.time.ZoneId zone) throws Exception {
        final MapScanDeadline progress = scanDeadline;
        MapRoutes output = new MapRoutes();
        long initialiseStarted=System.nanoTime();
        long motorwayStarted = android.os.SystemClock.elapsedRealtime();
        markMapStage("motorway_reference_initialising", mapStartedAt);
        MotorwayProgressCalculator motorwayCalculator =
                new MotorwayProgressCalculator(getApplicationContext());
        PerformanceDiagnostics.timing("map_motorway_reference_init",
                android.os.SystemClock.elapsedRealtime() - motorwayStarted, "");
        long aRoadStarted = android.os.SystemClock.elapsedRealtime();
        markMapStage("a_road_reference_initialising", mapStartedAt);
        ARoadProgressCalculator aRoadCalculator =
                new ARoadProgressCalculator(getApplicationContext(), false);
        PerformanceDiagnostics.timing("map_a_road_reference_init",
                android.os.SystemClock.elapsedRealtime() - aRoadStarted, "");
        markMapStage("journey_records_initialising", mapStartedAt);
        PerformanceDiagnostics.timing("map_reference_init",(System.nanoTime()-initialiseStarted)/1_000_000,"");
        long evidenceStarted=System.nanoTime();
        long[] work=new long[3];int[] counts=new int[6];int[] unprocessedModes=new int[4];
        // Aggregated, non-location diagnostics reveal which travel modes have accepted A-road features.
        int[] modeAccepted = new int[3], modeWithARoad = new int[3], modeWithLocal = new int[3];
        int[] acceptedFootCanonicalA = {0}, deferredFootCanonicalA = {0};
        final List<DeferredFootContribution> deferredFoot = new ArrayList<>();
        final int[] pendingFootIntervals = {0};
        final int[] retriedFootSections = {0};
        final int[] overseasHolds = new int[4]; // projection, continuation, display, exception
        final int[] overseasCounts = new int[5]; // scanned, cached, matched, lines, held
        final int[] overseasPoints = {0};
        final int[] overseasExcludedCount = {0};
        final List<DeferredOverseasContribution> deferredOverseas = new ArrayList<>();
        final int[] overseasRetry = new int[3]; // attempted, recovered, still held
        final int[] footFallbackCounts = new int[3]; // lines, points, held
        final Map<String, Integer> corridorDisplayIndices = new HashMap<>();
        PerformanceDiagnostics.ArchiveHeapSample heap = new PerformanceDiagnostics.ArchiveHeapSample();
        final MapGcDiagnostics mapGc = new MapGcDiagnostics();
        long localRoadNanos[] = {0};
        try (R511Map lab = new R511Map(getApplicationContext());
             MapJourneyStore records = new MapJourneyStore(getApplicationContext());
             LocalRoadCoverage local = LocalRoadCoverage.open(getApplicationContext());
             CompactJourneyCache overseasCache = new CompactJourneyCache(getApplicationContext(), "map-overseas-v1");
             FootReferenceResidual footLinks = new FootReferenceResidual(getApplicationContext(), local==null ? "none" : local.referenceVersion());
             CompactJourneyCache footMajorCache = new CompactJourneyCache(getApplicationContext(), "map-foot-major-v1")) {
        final Map<String, String> overseasExcluded = overseasCache.excludedSources(
                index -> index.optInt(0, 1) != 0);
        output.localReferenceAvailable = local != null;
        if(local!=null && selection.isAll())local.audit=new RecoveryAudit(getApplicationContext());
        // Track only on actual first-use cold reconstruction; no extra index
        // or immutable snapshots on already-retained Map navigation.
        if (local != null && progressiveMapActive) local.enableIncrementalTracking();
        final int scanPreviewGeneration = mapLoadGeneration;
        final long scanPreviewRevision = loadingMapRevision;
        markMapStage("journey_records_scanning", mapStartedAt);
        final long archiveScanStarted = android.os.SystemClock.elapsedRealtime();
        final long[] lastProgressAt = {archiveScanStarted};
        // Stage A2.1: record-count/time boundaries without holding any additional
        // journey objects. Publishing geometry is deliberately deferred until
        // the canonical network layer can accept immutable deltas safely.
        final MapCoverageBatchGate batchGate = new MapCoverageBatchGate(archiveScanStarted);
        mapGc.checkpoint("scan_start", 0, 0, local == null ? 0 : local.pendingChangedEdges());
        records.forEach(() -> isDestroyed() || Thread.currentThread().isInterrupted(), record -> {
            JSONObject journey=record.header;
            ++counts[0];
            long boundaryAt = android.os.SystemClock.elapsedRealtime();
            if (batchGate.record(boundaryAt)) {
                int batchRecords = batchGate.finishBoundary(boundaryAt);
                Runtime batchRuntime = Runtime.getRuntime();
                long freeHeadroom = batchRuntime.maxMemory()
                        - (batchRuntime.totalMemory() - batchRuntime.freeMemory());
                PerformanceDiagnostics.timing("map_batch_boundary", 0,
                        "batch_records=" + batchRecords
                                + " processed=" + batchGate.scanned()
                                + " batch_number=" + batchGate.boundaries()
                                + " free_headroom_mib=" + freeHeadroom / (1024 * 1024)
                                + " phase=scan");
                publishProgressiveChangedRoads(local, counts[0] - 1,
                        scanPreviewGeneration, scanPreviewRevision);
            }
            // Entering record N proves N-1 returned, including filtered records.
            progress.record(counts[0] - 1, android.os.SystemClock.elapsedRealtime(), false);
            // Report bounded progress without persisting IDs, route coordinates or
            // titles. Detect a single expensive journey without treating it as
            // evidence of faulty matching.
            long progressAt = android.os.SystemClock.elapsedRealtime();
            if (counts[0] == 1 || counts[0] % 100 == 0
                    || progressAt - lastProgressAt[0] >= 10_000) {
                PerformanceDiagnostics.timing("map_archive_progress",
                        progressAt - archiveScanStarted,
                        "processed=" + counts[0] + " local_calculated=" + (local == null ? 0 : local.calculated)
                                + " local_reused=" + (local == null ? 0 : local.reused)
                                + " local_held=" + (local == null ? 0 : local.held)
                                + (local == null ? "" : local.cacheDiagnostics()));
                if (progressAt - archiveScanStarted >= 10_000 && progress.completed() > 0) {
                    mainHandler.post(() -> {
                        if (scanDeadline == progress && scanPreviewGeneration == mapLoadGeneration
                                && loadingCard != null && !progress.finished())
                            mapSubtitle.setText("Preparing map · " + progress.completed() + " journeys checked");
                    });
                }
                lastProgressAt[0] = progressAt;
            }
            if (counts[0] % 25 == 0) heap.sample();
            if (counts[0] % 250 == 0)
                mapGc.checkpoint("scan", counts[0], 0,
                        local == null ? 0 : local.pendingChangedEdges());
            long filterStarted=System.nanoTime();
            boolean selected=selection.matches(journey,today,zone);
            work[0]+=System.nanoTime()-filterStarted;
            if(!selected){counts[1]++;return;}
            // Restore the original, separate ferry overlay. Ferries remain
            // excluded from road/foot/cycle attribution and NCN completion.
            // Read only this ferry's recorded geometry, not full archive payloads
            // for road journeys or a new geometry/matching system.
            if ("ferry".equalsIgnoreCase(journey.optString("mode"))) {
                int remaining = 20_000 - output.ferryPoints;
                if (remaining < 2 || output.ferrySections.size() >= MAX_MAP_ROUTES) {
                    output.simplified = true;
                    counts[4]++;
                    return;
                }
                JSONArray ferries = prepareFerryRecord(journey).optJSONArray("ferries");
                int added = 0;
                if (ferries != null) for (int i = 0; i < ferries.length()
                        && output.ferrySections.size() < MAX_MAP_ROUTES; i++) {
                    JSONObject preparedFerry = ferries.optJSONObject(i);
                    JSONArray line = preparedFerry == null ? null : preparedFerry.optJSONArray("points");
                    if (line == null || line.length() < 2) continue;
                    if (line.length() > 20_000 - output.ferryPoints) {
                        output.simplified = true;
                        break;
                    }
                    output.ferrySections.add(line);
                    output.ferryPoints += line.length();
                    added++;
                }
                if (added > 0) { output.matchedJourneys++; counts[5]++; }
                else counts[4]++;
                return;
            }
            if (!"complete".equals(journey.optString("processing_status", ""))) {
                counts[2]++;
                String m=journey.optString("mode");
                if("train".equals(m))unprocessedModes[0]++;
                else if("plane".equals(m))unprocessedModes[1]++;
                else if(JourneyFilters.isUnknownMode(m))unprocessedModes[2]++;
                else unprocessedModes[3]++;
                return;
            }
            String mode=journey.optString("mode","").trim().toLowerCase(java.util.Locale.ROOT);
            if (!OverviewJourneyScope.contributesCorridorCoverage(mode)) { counts[3]++; return; }
            MapJourneyStore.Factory factory=raw->{
                long start=System.nanoTime();
                JSONObject prepared=new JSONObject().put("motorway",motorwayCalculator.contribution(raw))
                        .put("a_road",aRoadCalculator.contribution(raw));
                work[1]+=System.nanoTime()-start;
                // Legacy per-journey polyline geometry is never needed for
                // network-only overview rendering; the contribution reader
                // independently uses the accepted saved route.
                return prepared;
            };
            JSONObject prepared=record.prepared(factory);
            long coverageStarted=System.nanoTime();
            if(!motorwayCalculator.accepts(prepared.getJSONArray("motorway"))||!aRoadCalculator.accepts(prepared.getJSONArray("a_road"))) {
                work[1]+=System.nanoTime()-coverageStarted;
                prepared=record.rebuild(factory);
                coverageStarted=System.nanoTime();
            }
            motorwayCalculator.addContribution(journey.optString("journey_id"),prepared.getJSONArray("motorway"));
            aRoadCalculator.addContribution(journey.optString("journey_id"),prepared.getJSONArray("a_road"));
            int roadModeIndex = JourneyFilters.isFootMode(mode) ? 1 :
                    MatchingCoordinator.isCycle(mode) ? 2 : 0;
            modeAccepted[roadModeIndex]++;
            if (prepared.getJSONArray("a_road").length() > 0) modeWithARoad[roadModeIndex]++;
            work[1]+=System.nanoTime()-coverageStarted;
            // A successful saved match is accepted for cumulative attribution.
            // Do not restore individual black journey traces when attribution
            // is unavailable: absence of a canonical line must remain visible.
            boolean eligibleRoadTravel = AcceptedRoadRoute.eligibleMode(mode);
            if (local == null && eligibleRoadTravel) output.localCoverageDegraded = true;
            if (local != null && eligibleRoadTravel) {
                RoadReference.Statistics referenceBefore = local.referenceStatistics();
                int heldBefore = local.held;
                long started = System.nanoTime();
                LocalRoadCoverage.Prepared coverage = local.contribution(record,null,journey.optString("journey_id"));
                long contributionElapsed = (System.nanoTime() - started) / 1_000_000L;
                if (contributionElapsed >= 1500 || local.held > heldBefore) {
                    RoadReference.Statistics referenceAfter = local.referenceStatistics();
                    PerformanceDiagnostics.timing("map_slow_contribution", contributionElapsed,
                            "processed=" + counts[0] + " mode=" + (roadModeIndex == 1 ? "foot" : roadModeIndex == 2 ? "cycle" : "road")
                                    + " held=" + local.held
                                    + " newly_held=" + (local.held - heldBefore)
                                    + (local.held > heldBefore ? " held_reasons=" + local.failureBreakdown() : "")
                                    + " tile_decodes=" + (referenceAfter.decodes() - referenceBefore.decodes())
                                    + " tile_hits=" + (referenceAfter.hits() - referenceBefore.hits())
                                    + " nearby_queries=" + (referenceAfter.queries() - referenceBefore.queries())
                                    + " candidate_edges=" + (referenceAfter.candidates() - referenceBefore.candidates()));
                }
                String journeyId = journey.optString("journey_id");
                if (coverage != null && !journeyId.isEmpty()) {
                    boolean represented = roadModeIndex==1 && lab.accept(journeyId,record.source,record.token,coverage);
                    if(!represented && roadModeIndex==1 && !coverage.majorSpans().isEmpty())
                        footLinks.prepare(record.source,record.token,journeyId,coverage,true);
                    local.add(journeyId, coverage.spans());
                    if (!coverage.spans().isEmpty()) modeWithLocal[roadModeIndex]++;
                    // Residual matched walking/running segments too far from
                    // any UK reference edge may be displayed, not credited.
                    // Both this and canonical coverage originate in the same
                    // owner-corrected accepted projection and source-token cache.
                    if (!represented && roadModeIndex == 1 && coverage.residual() != null) {
                        JSONArray candidates = coverage.residual();
                        for (int i = 0; i < candidates.length(); i++) {
                            JSONArray points = candidates.optJSONArray(i);
                            if (points == null || points.length() < 2) continue;
                            JSONArray footPreparedLine = projectMapRoute(points, 120);
                            if (footPreparedLine == null || footPreparedLine.length() < 2) continue;
                            MatchedCorridorAccumulator.Result add = MatchedCorridorAccumulator.add(
                                    footPreparedLine, journeyId, true,
                                    output.sections, output.corridorContributorIds,
                                    output.footResidualIndices, corridorDisplayIndices,
                                    500, 4_000, footFallbackCounts[0], footFallbackCounts[1]);
                            if (add == MatchedCorridorAccumulator.Result.HELD) {
                                footFallbackCounts[2]++;
                                output.footFallbackIncomplete = true;
                                break;
                            }
                            if (add == MatchedCorridorAccumulator.Result.ADDED) {
                                output.retainedPoints += footPreparedLine.length();
                                footFallbackCounts[0]++;
                                footFallbackCounts[1] += footPreparedLine.length();
                            }
                        }
                    }
                    // Merge only exact accepted OSM-identified walking intervals
                    // through the existing A-road coverage ledger. Never draw
                    // an overlapping second polyline for these sections.
                    if (roadModeIndex == 1 && !coverage.majorSpans().isEmpty()) {
                        JSONObject footRow = acceptedFootProjection(footMajorCache, aRoadCalculator,
                                record.source, record.token, coverage.majorSpans());
                        if (footRow == null) {
                            deferredFootCanonicalA[0] += coverage.majorSpans().size();
                            int intervals = 0;
                            for (var values : coverage.majorSpans().values()) intervals += values.size();
                            if (pendingFootIntervals[0] + intervals <= 4096) {
                                deferredFoot.add(new DeferredFootContribution(record.source, record.token,
                                        journeyId, coverage.majorSpans()));
                                pendingFootIntervals[0] += intervals;
                            } else {
                                deferredFoot.add(new DeferredFootContribution(record.source,record.token,journeyId,null));
                            }
                        } else {
                            aRoadCalculator.addContribution(journeyId, footRow.getJSONArray("rows"));
                            acceptedFootCanonicalA[0] += footRow.getInt("sections");
                        }
                    }
                }
                localRoadNanos[0] += System.nanoTime() - started;
            }
            // Historical matched journey geometry lives in the same archive.
            // Reuse the existing, source-token invalidated compact cache.
            // UK-indexed tiles remain exclusive to canonical coverage; a tile-
            // absent accepted leg is eligible for bounded overseas presentation.
            boolean knownUkOnly = record.token.equals(overseasExcluded.get(record.source.getName()));
            if (knownUkOnly) overseasExcludedCount[0]++;
            if (local != null && journey.optBoolean("_has_stored_match", false) && !knownUkOnly) {
                overseasCounts[0]++;
                    try {
                        int hitsBefore = overseasCache.hits;
                        boolean[] projectionHeld = {false};
                        JSONObject projection = acceptedOverseasProjection(overseasCache, record.source, file -> {
                            long available = Runtime.getRuntime().maxMemory()
                                    - (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory());
                            // Cached empty UK rows and bounded worldwide rows are reusable
                            // even when a new full-journey decode would be unsafe.
                            if (available < 48L * 1024L * 1024L) {
                                projectionHeld[0] = true;
                                return null;
                            }
                            JSONObject raw = record.raw();
                            // Some legacy map-v1 projections stored major-road
                            // summaries without the accepted route GeoJSON.
                            // Use the original archive only for those rows;
                            // never treat an empty disposable cache as missing
                            // authoritative journey geometry.
                            if (matchedSegments(raw).isEmpty()
                                    && record.header.optBoolean("_has_stored_match", false))
                                raw = JourneyStore.mapEvidence(getApplicationContext(), file, true);
                            return overseasRows(raw, local::hasUkReferenceTile);
                        }, false);
                        if (projectionHeld[0]) {
                            deferredOverseas.add(new DeferredOverseasContribution(
                                    record.source, record.token, journey.optString("journey_id")));
                            if (projection == null) { overseasCounts[4]++; overseasHolds[0]++; }
                            output.internationalCoverageIncomplete = true;
                        }
                        if (overseasCache.hits > hitsBefore) overseasCounts[1]++;
                        JSONArray rows = projection == null ? null : projection.optJSONArray("rows");
                        if (projection != null && !output.acceptContinuation(projection, journey.optString("journey_id"))) {
                            { overseasCounts[4]++; overseasHolds[1]++; }
                            output.internationalCoverageIncomplete = true;
                        }
                        if (rows != null && rows.length() > 0) {
                            overseasCounts[2]++;
                            for (int i = 0; i < rows.length(); i++) {
                                JSONObject item = rows.optJSONObject(i);
                                JSONArray points = item == null ? null : item.optJSONArray("points");
                                if (points == null || points.length() < 2) continue;
                                // The same accepted corridor ledger also receives
                                // unmatched UK walking lines. Mode or geography
                                // must not create a second physical display stroke.
                                MatchedCorridorAccumulator.Result add = MatchedCorridorAccumulator.add(
                                        points, journey.optString("journey_id"), false,
                                        output.sections, output.corridorContributorIds,
                                        output.footResidualIndices, corridorDisplayIndices,
                                        500, 6_000, overseasCounts[3], overseasPoints[0]);
                                if (add == MatchedCorridorAccumulator.Result.HELD) {
                                    { overseasCounts[4]++; overseasHolds[2]++; }
                                    output.internationalCoverageIncomplete = true;
                                    break;
                                }
                                if (add == MatchedCorridorAccumulator.Result.ADDED) {
                                    output.retainedPoints += points.length();
                                    overseasPoints[0] += points.length();
                                    overseasCounts[3]++;
                                }
                            }
                        }
                    } catch (java.util.concurrent.CancellationException cancelled) {
                        throw cancelled;
                    } catch (Exception unsafe) {
                        { overseasCounts[4]++; overseasHolds[3]++; }
                        output.internationalCoverageIncomplete = true;
                    }
            }
            output.matchedJourneys++;counts[5]++;
        });
        progress.record(counts[0], android.os.SystemClock.elapsedRealtime(), true);
        markMapStage("archive_finalising", mapStartedAt);
        mainHandler.post(() -> {
            if (progress == scanDeadline && scanPreviewGeneration == mapLoadGeneration && loadingCard != null)
                mapSubtitle.setText("Preparing map layers…");
        });
        if (batchGate.hasPending()) {
            int tailRecords = batchGate.finishBoundary(android.os.SystemClock.elapsedRealtime());
            PerformanceDiagnostics.timing("map_batch_boundary", 0,
                    "batch_records=" + tailRecords + " processed=" + batchGate.scanned()
                            + " batch_number=" + batchGate.boundaries() + " phase=scan_tail");
        }
        publishProgressiveChangedRoads(local, counts[0],
                scanPreviewGeneration, scanPreviewRevision);
        // Bounded second chance for uncached accepted overseas fragments that
        // could not be decoded during a high-pressure archive scan. The scan
        // has released its per-row transient objects; retry before final
        // canonical layer assembly pushes the heap back towards its limit.
        for (DeferredOverseasContribution candidate : deferredOverseas) {
            long available = Runtime.getRuntime().maxMemory()
                    - (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory());
            if (available < 64L * 1024L * 1024L) break;
            if (!candidate.token().equals(JourneyStore.fileToken(candidate.source()))) continue;
            overseasRetry[0]++;
            try {
                JSONObject projection = acceptedOverseasProjection(overseasCache, candidate.source(), file -> {
                    if (!candidate.token().equals(JourneyStore.fileToken(file))) return null;
                    JSONObject raw = JourneyStore.mapEvidence(getApplicationContext(), file, true);
                    return overseasRows(raw, local::hasUkReferenceTile);
                }, true);
                if (projection == null) continue;
                JSONArray rows = projection.optJSONArray("rows");
                if (rows == null) continue;
                boolean addedOrReused = true;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject item = rows.optJSONObject(i);
                    JSONArray points = item == null ? null : item.optJSONArray("points");
                    if (points == null || points.length() < 2) continue;
                    MatchedCorridorAccumulator.Result add = MatchedCorridorAccumulator.add(
                            points, candidate.journeyId(), false,
                            output.sections, output.corridorContributorIds,
                            output.footResidualIndices, corridorDisplayIndices,
                            500, 6_000, overseasCounts[3], overseasPoints[0]);
                    if (add == MatchedCorridorAccumulator.Result.HELD) {
                        addedOrReused = false;
                        break;
                    }
                    if (add == MatchedCorridorAccumulator.Result.ADDED) {
                        output.retainedPoints += points.length();
                        overseasPoints[0] += points.length();
                        overseasCounts[3]++;
                    }
                }
                if (addedOrReused && output.acceptContinuation(projection, candidate.journeyId())) {
                    overseasRetry[1]++;
                    overseasCounts[4]--;
                    if (rows.length() > 0) overseasCounts[2]++;
                }
            } catch (java.util.concurrent.CancellationException cancelled) {
                throw cancelled;
            } catch (Exception unsafe) {
                // Keep the original hold; never turn a failed retry into credit.
            }
        }
        overseasRetry[2] = overseasCounts[4];
        output.internationalCoverageIncomplete = overseasCounts[4] > 0;
        deferredOverseas.clear();
        PerformanceDiagnostics.timing("map_international_retry", 0,
                "attempted=" + overseasRetry[0] + " recovered=" + overseasRetry[1]
                        + " held=" + overseasRetry[2]);
        mapGc.checkpoint("scan_end", counts[0], 0,
                local == null ? 0 : local.pendingChangedEdges());
        if (local != null) {
            long started = System.nanoTime();
            lab.releaseEngine();
            aRoadCalculator.releaseWorkingSet();
            // Retry a bounded exact-foot batch before finalising A-road layers.
            for (DeferredFootContribution pending : deferredFoot) {
                var spans=pending.spans();
                if(spans==null){
                    try{
                        var cached=local.cachedFoot(pending.source(),pending.token());
                        if(cached==null)continue;
                        spans=cached.majorSpans();
                    }catch(java.util.concurrent.CancellationException cancelled){throw cancelled;}
                    catch(Exception unavailable){continue;}
                }
                JSONObject footRow = acceptedFootProjection(footMajorCache, aRoadCalculator,
                        pending.source(), pending.token(), spans);
                if (footRow == null) continue;
                aRoadCalculator.addContribution(pending.journeyId(), footRow.getJSONArray("rows"));
                acceptedFootCanonicalA[0] += footRow.getInt("sections");
                deferredFootCanonicalA[0] -= spans.size();
                retriedFootSections[0] += spans.size();
            }
            deferredFoot.clear();
            output.footMajorPending=deferredFootCanonicalA[0];
            if (deferredFootCanonicalA[0] > 0) {
                output.localCoverageDegraded = true;
                output.localCoverageResourceDegraded = true;
            }
            PerformanceDiagnostics.timing("map_foot_major_retry", 0,
                    "retried_sections=" + retriedFootSections[0]
                            + " remaining=" + deferredFootCanonicalA[0]
                            + " compact_batches="+aRoadCalculator.compactFootBatches+" pending_interval_limit=4096");
            markMapHeap("before_local_sections");
            // Each section is already retained by MapRoutes; avoid a second
            // temporary all-sections list at the highest archive heap watermark.
            lab.finish(output,local,aRoadCalculator);
            // Display only. Share local section union and tap history, never
            // feed the progress ledger, canonical totals or disk snapshots.
            footLinks.finishDeferred(local);
            footLinks.drain(section -> output.localRoadSegments.addAll(section.lines));
            output.hasFootLinks |= footLinks.count>0;
            output.footFallbackIncomplete |= footLinks.held>0;
            PerformanceDiagnostics.timing("map_foot_links",0,
                    "intervals="+footLinks.count+" display_unique_mm="+footLinks.uniqueMm
                    +" held="+footLinks.held+" source_reads="+footLinks.reads+" credit_mm=0"
                    +" deferred="+footLinks.deferred+" resumed="+footLinks.resumed
                    +" unproven="+footLinks.unproven+" work_holds="+footLinks.workHolds
                    +" no_anchor="+footLinks.skipped+" heap_holds="+footLinks.heapHolds
                    +" large_files="+footLinks.largeFiles+" changed="+footLinks.changed
                    +" capacity="+footLinks.capacity+" errors="+footLinks.errors);
            markMapHeap("after_local_sections");
            mapGc.checkpoint("after_sections", counts[0], 0, local.pendingChangedEdges());
            output.localCoverageDegraded |= local.held > 0 || local.overBudget > 0 || local.unresolvedMm > 0;
            output.footFallbackIncomplete |= local.footResidualTruncated > 0;
            if(local.held>0)output.localCoverageResourceDegraded=true;
            if (local.overBudget > 0) {
                output.simplified = true;
                output.localCoverageResourceDegraded = true;
            }
            localRoadNanos[0] += System.nanoTime() - started;
            PerformanceDiagnostics.timing("map_local_roads", localRoadNanos[0] / 1_000_000,
                    "calculated=" + local.calculated + " reused=" + local.reused + " held=" + local.held
                            + " budget_holds=" + local.overBudget + " unresolved_mm=" + local.unresolvedMm
                            + " excluded_mm=" + local.excludedMm
                            + " sections=" + output.localRoadSections.size()
                            + " lines=" + output.localRoadLines.size() + " unique_mm=" + output.localRoadMillimetres
                            + " major_or_other_mm=" + local.majorOrOtherMm
                            + " unresolved_reasons=" + local.unresolvedLegReasons
                            + " foot_unresolved_mm=" + local.footUnresolvedMm
                            + " foot_major_or_other_mm=" + local.footMajorOrOtherMm
                            + " foot_major_intervals=" + local.footMajorIntervals
                            + " foot_major_heap_deferred=" + deferredFootCanonicalA[0]
                            + " foot_unresolved_reasons=" + local.footUnresolvedLegReasons
                            + (local.held == 0 ? "" : " hold_reasons=" + local.failureBreakdown()));
        }
        // Post-scan interval reconciliation runs once, off the UI thread, on
        // the SAME worldwide corridor display ledger. Atomic segments carry
        // contributor IDs only where the corresponding accepted journey
        // actually travelled. Canonical UK OSM/NCN credit stays untouched.
        int partialEligible = MatchedCorridorIntervalUnion.eligibleInputs(output.sections);
        int partialMerged = 0, partialAtoms = 0, partialAmbiguous = 0;
        String partialStatus = "not_needed";
        if (output.sections.size() >= 2) {
            Runtime runtime = Runtime.getRuntime();
            long headroom = runtime.maxMemory()
                    - (runtime.totalMemory() - runtime.freeMemory());
            if (headroom >= 48L * 1024L * 1024L) {
                long started = System.nanoTime();
                MatchedCorridorIntervalUnion.Result partial = MatchedCorridorIntervalUnion.reconcile(
                        output.sections, output.corridorContributorIds,
                        output.footResidualIndices, 500, 10_000);
                partialAmbiguous = partial.ambiguous();
                if (partial.budgetHeld()) {
                    partialStatus = "bounded_hold";
                } else {
                    partialMerged = partial.mergedInputs();
                    partialAtoms = partial.splitLines();
                    if (partialMerged > 0) {
                        int before = 0, after = 0;
                        for (JSONArray line : output.sections) before += line.length();
                        for (JSONArray line : partial.lines()) after += line.length();
                        output.sections.clear();
                        output.sections.addAll(partial.lines());
                        output.corridorContributorIds.clear();
                        output.corridorContributorIds.addAll(partial.contributors());
                        output.footResidualIndices.clear();
                        output.footResidualIndices.addAll(partial.footIndices());
                        output.retainedPoints += after - before;
                    }
                    partialStatus = partialMerged > 0 ? "applied" : "no_safe_partial_overlap";
                }
                PerformanceDiagnostics.timing("map_partial_corridor_work",
                        (System.nanoTime() - started) / 1_000_000,
                        "status=" + partialStatus + " merged_inputs=" + partialMerged
                                + " atomic_lines=" + partialAtoms
                                + " ambiguity_holds=" + partialAmbiguous);
            } else partialStatus = "heap_deferred";
        }
        PerformanceDiagnostics.timing("map_partial_corridors", 0,
                "status=" + partialStatus
                        + " merged_inputs=" + partialMerged
                        + " atomic_lines=" + partialAtoms
                        + " ambiguity_holds=" + partialAmbiguous
                        + " displayed_lines=" + output.sections.size()
                        + " section_contributors=" + output.corridorContributorIds.size()
                        + " canonical_credit_unchanged=true"
                        + " eligible_inputs=" + partialEligible);
        PerformanceDiagnostics.timing("map_shared_corridors", 0,
                "display_lines=" + output.sections.size()
                        + " foot_lines=" + footFallbackCounts[0]
                        + " other_lines=" + overseasCounts[3]
                        + " contributor_rows=" + output.corridorContributorIds.size()
                        + " unified=" + MatchedCorridorAccumulator.coherent(
                                output.sections, output.corridorContributorIds,
                                output.footResidualIndices)
                        + " canonical_ledger_separate=true");
        PerformanceDiagnostics.timing("map_foot_residual", 0,
                "lines=" + footFallbackCounts[0]
                        + " points=" + footFallbackCounts[1]
                        + " display_holds=" + footFallbackCounts[2]
                        + " cache_lines=" + (local == null ? 0 : local.footResidualLines)
                        + " near_reference_held=" + (local == null ? 0 : local.footResidualHeldNear)
                        + " long_held=" + (local == null ? 0 : local.footResidualHeldLong)
                        + " truncated=" + (local == null ? 0 : local.footResidualTruncated)
                        + " incomplete=" + output.footFallbackIncomplete
                        + " credited_canonical_mm=0");
        PerformanceDiagnostics.timing("map_records",(System.nanoTime()-evidenceStarted)/1_000_000,"reused="+records.reused+" rebuilt="+records.rebuilt
                +" source_reads="+records.sourceReads+" legacy_reads="+records.legacyReads+" oversized="+records.oversized
                + " payload_lookup_ms=" + records.payloadLookupNanos / 1_000_000
                + " payload_decode_ms=" + records.payloadDecodeNanos / 1_000_000
                + " payload_kib=" + records.payloadBytes / 1024
                + " a_road_reference_reads=" + aRoadCalculator.referenceReads() + " " + heap.description());
        }
        long evidenceDuration=System.nanoTime()-evidenceStarted;
        PerformanceDiagnostics.timing("map_evidence",Math.max(0,evidenceDuration-work[0]-work[1]-work[2])/1_000_000,"compact_records_or_archive");
        PerformanceDiagnostics.timing("map_ferry_overlay", 0,
                "lines=" + output.ferrySections.size()
                        + " points=" + output.ferryPoints
                        + " within_budget=" + (output.ferryPoints <= 20_000));
        PerformanceDiagnostics.timing("map_international", 0,
                "known_uk_excluded=" + overseasExcludedCount[0]
                        + " candidates=" + overseasCounts[0] + " cached=" + overseasCounts[1]
                        + " with_lines=" + overseasCounts[2]
                        + " rendered_lines=" + overseasCounts[3]
                        + " continuation_edges=" + output.continuationEdges
                    + " rendered_points=" + overseasPoints[0]
                        + " held=" + overseasCounts[4]
                        + " projection_holds="+overseasHolds[0]+" continuation_holds="+overseasHolds[1]
                        + " display_holds="+overseasHolds[2]+" processing_errors="+overseasHolds[3]
                        + " incomplete=" + output.internationalCoverageIncomplete);
        PerformanceDiagnostics.timing("map_mode_coverage", 0,
                "accepted_road=" + modeAccepted[0] + " accepted_foot=" + modeAccepted[1]
                + " foot_canonical_a_sections=" + acceptedFootCanonicalA[0]
                + " foot_canonical_a_heap_deferred=" + deferredFootCanonicalA[0]
                + " accepted_cycle=" + modeAccepted[2] + " aroad_road=" + modeWithARoad[0]
                + " aroad_foot=" + modeWithARoad[1] + " aroad_cycle=" + modeWithARoad[2]
                + " minor_road=" + modeWithLocal[0] + " minor_foot=" + modeWithLocal[1]
                + " minor_cycle=" + modeWithLocal[2]);
        PerformanceDiagnostics.timing("map_filter",work[0]/1_000_000,"total="+counts[0]+" filtered="+counts[1]+" unprocessed="+counts[2]+" hidden_mode="+counts[3]+" no_geometry="+counts[4]+" shown="+counts[5]+" unprocessed_train="+unprocessedModes[0]+" unprocessed_plane="+unprocessedModes[1]+" unprocessed_unknown="+unprocessedModes[2]+" unprocessed_other="+unprocessedModes[3]);
        PerformanceDiagnostics.timing("map_coverage_add",work[1]/1_000_000,"");
        PerformanceDiagnostics.timing("map_geometry",work[2]/1_000_000,"");
        long finishStarted=System.nanoTime();
        PerformanceDiagnostics.ArchiveHeapSample coverageHeap = new PerformanceDiagnostics.ArchiveHeapSample();
        int referenceReadsBeforeFinish = aRoadCalculator.referenceReads();
        motorwayCalculator.finish(road -> {
            output.roadPercentages.put(road.ref.toUpperCase(java.util.Locale.ROOT), road.percent());
            if (selection.isAll()) appendCanonicalSections(output, road.incompleteMapSections, false);
            appendCanonicalSections(output, road.coveredMapSections, true);
            if (selection.isAll()) addIncompleteRoadSegments(output, road.ref, road.region, road.percent(),
                    road.matchedMetres, road.journeyIds.size(), road.incompleteMapSections);
            road.incompleteMapSections.clear();
            road.coveredMapSections.clear();
        });
        coverageHeap.sample();
        markMapHeap("after_motorway_finish");
        ARoadProgressCalculator.Summary aSummary = aRoadCalculator.finish();
        for (ARoadProgressCalculator.Road road : aSummary.roads) {
            if (!road.referenceAvailable) continue;
            output.roadPercentages.put(road.ref.toUpperCase(java.util.Locale.ROOT), road.percent());
            aRoadCalculator.populateMapSections(road);
            if (selection.isAll()) appendARoadSections(output, road.incompleteMapSections, false);
            appendARoadSections(output, road.coveredMapSections, true);
            if (selection.isAll()) addIncompleteRoadSegments(output, road.ref, road.region, road.percent(),
                    road.matchedMetres, road.journeyIds.size(), road.incompleteMapSections);
            road.incompleteMapSections.clear();
            road.coveredMapSections.clear();
            coverageHeap.sample();
        }
        markMapHeap("after_a_road_finish");
        mapGc.checkpoint("after_major_roads", counts[0], 0, 0);
        PerformanceDiagnostics.timing("map_coverage_finish",(System.nanoTime()-finishStarted)/1_000_000,
                "peak_a_road_anchors="+aRoadCalculator.peakRetainedAnchors()
                        + " a_road_reference_reads=" + (aRoadCalculator.referenceReads() - referenceReadsBeforeFinish)
                        + " snapshot_points=" + output.snapshotPoints() + " " + coverageHeap.description());
        return output;
    }


    private JSONObject prepareFerryRecord(JSONObject header) throws Exception {
        JSONObject geometry=JourneyStore.recordedGeometry(getApplicationContext(),header.optString("journey_id"));
        JSONObject recorded=new JSONObject();if(geometry!=null)recorded.put("route_geometry",geometry);
        return new JSONObject().put("motorway",new JSONArray()).put("a_road",new JSONArray())
                .put("roads",new JSONArray()).put("motorways",new JSONArray())
                .put("ferries",preparedLines(recordedSegments(recorded)));
    }

    static JSONArray preparedLines(List<JSONArray> routes) throws Exception {
        JSONArray result=new JSONArray();
        for(JSONArray route:routes) {
            JSONArray projected=projectMapRoute(route,MAX_POINTS_PER_ROUTE);
            if(projected!=null)result.put(new JSONObject().put("points",projected).put("original",route.length()));
        }
        return result;
    }
    private void appendPreparedLines(MapRoutes output,JSONArray rows,boolean motorway) throws Exception {
        List<JSONArray> target=motorway?output.motorwaySections:output.sections;
        int limit=motorway?MAX_MOTORWAY_POINTS:MAX_MAP_POINTS;
        int used=motorway?output.motorwayRetainedPoints:output.retainedPoints;
        for(int i=0;i<rows.length();i++) {
            if(used>=limit||target.size()>=MAX_MAP_ROUTES){output.simplified=true;break;}
            JSONObject row=rows.getJSONObject(i);JSONArray points=row.getJSONArray("points");
            int allowed=Math.min(MAX_POINTS_PER_ROUTE,limit-used);
            JSONArray projected=points.length()<=allowed?points:projectMapRoute(points,allowed);
            if(projected!=null){target.add(projected);used+=projected.length();if(projected.length()<row.getInt("original"))output.simplified=true;}
        }
        if(motorway)output.motorwayRetainedPoints=used;else output.retainedPoints=used;
    }

    private void addIncompleteRoadSegments(MapRoutes output, String ref, String region,
                                           double percent, double travelledMetres,
                                           int journeyCount, List<JSONArray> sections) {
        String label = "NI".equalsIgnoreCase(region) ? ref + " · Northern Ireland" : ref;
        for (JSONArray section : sections)
            output.incompleteRoadSegments.add(new RoadCoverageSegment(label, section,
                    percent, travelledMetres, journeyCount));
    }

    private void appendCanonicalSections(MapRoutes output, List<JSONArray> routes,
                                         boolean covered) {
        List<JSONArray> target = covered ? output.coveredMotorwaySections
                : output.incompleteMotorwaySections;
        int used = covered ? output.coveredMotorwayPoints : output.incompleteMotorwayPoints;
        for (JSONArray route : routes) {
            if (used >= MAX_MOTORWAY_POINTS || target.size() >= MAX_MAP_ROUTES) {
                output.simplified = true;
                break;
            }
            int allowed = Math.min(MAX_POINTS_PER_ROUTE, MAX_MOTORWAY_POINTS - used);
            JSONArray projected = projectMapRoute(route, allowed);
            if (projected == null) continue;
            target.add(projected);
            used += projected.length();
            if (projected.length() < route.length()) output.simplified = true;
        }
        if (covered) output.coveredMotorwayPoints = used;
        else output.incompleteMotorwayPoints = used;
    }

    static void appendARoadSections(MapRoutes output, List<JSONArray> routes, boolean covered) {
        List<JSONArray> target=covered?output.coveredARoadSections:output.incompleteARoadSections;
        int used=covered?output.coveredARoadPoints:output.incompleteARoadPoints;
        for(JSONArray route:routes){
            // Preserve complete curves at the layer boundary. Never resample a
            // whole junction down to the last two available points.
            if (route.length() > Math.min(MAX_POINTS_PER_ROUTE, MAX_MOTORWAY_POINTS - used)
                    || target.size() >= MAX_MAP_ROUTES) {
                (covered ? output.extraCovered : output.extraRemaining).add(route);
                continue;
            }
            if(route.length()>=2){target.add(route);used+=route.length();}
        }
        if(covered)output.coveredARoadPoints=used;else output.incompleteARoadPoints=used;
    }

    private static JSONArray projectMapRoute(JSONArray route, int maxPoints) {
        return RoadShape.project(route, maxPoints, 0.85);
    }

    private List<JSONArray> recordedSegments(JSONObject journey) {
        List<JSONArray> routes = new ArrayList<>();
        JSONObject geometry = journey.optJSONObject("route_geometry");
        JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
        if (coordinates == null) return routes;
        String type = geometry.optString("type", "LineString");
        if ("LineString".equals(type) && hasLinePoints(coordinates)) {
            routes.add(coordinates);
        } else if ("MultiLineString".equals(type)) {
            for (int index = 0; index < coordinates.length(); index++) {
                JSONArray segment = coordinates.optJSONArray(index);
                if (hasLinePoints(segment)) routes.add(segment);
            }
        }
        return routes;
    }

    private List<JSONArray> matchedSegments(JSONObject journey) {
        List<JSONArray> routes = new ArrayList<>();
        JSONObject result = journey.optJSONObject("processing_result");
        JSONObject geojson = result == null ? null : result.optJSONObject("geojson");
        JSONArray features = geojson == null ? null : geojson.optJSONArray("features");
        if (features == null) return routes;
        for (int index = 0; index < features.length(); index++) {
            JSONObject feature = features.optJSONObject(index);
            JSONObject geometry = feature == null ? null : feature.optJSONObject("geometry");
            if (geometry == null) continue;
            String type = geometry.optString("type", "");
            JSONArray coordinates = geometry.optJSONArray("coordinates");
            if ("LineString".equals(type) && hasLinePoints(coordinates)) {
                routes.add(coordinates);
            } else if ("MultiLineString".equals(type) && coordinates != null) {
                for (int line = 0; line < coordinates.length(); line++) {
                    JSONArray segment = coordinates.optJSONArray(line);
                    if (hasLinePoints(segment)) routes.add(segment);
                }
            }
        }
        JSONObject corrections = journey.optJSONObject("journey_corrections");
        JSONArray removedValues = corrections == null
                ? null : corrections.optJSONArray("removed_matched_segments");
        Set<Integer> removedEdges = new HashSet<>();
        if (removedValues != null) {
            for (int index = 0; index < removedValues.length(); index++) {
                int edge = removedValues.optInt(index, -1);
                if (edge >= 0) removedEdges.add(edge);
            }
        }
        if (removedEdges.isEmpty()) return routes;

        List<JSONArray> visible = new ArrayList<>();
        int edgeIndex = 0;
        for (JSONArray route : routes) {
            JSONArray current = null;
            for (int index = 1; index < route.length(); index++, edgeIndex++) {
                if (removedEdges.contains(edgeIndex)) {
                    if (current != null && current.length() >= 2) visible.add(current);
                    current = null;
                    continue;
                }
                if (current == null) {
                    current = new JSONArray();
                    current.put(route.optJSONArray(index - 1));
                }
                current.put(route.optJSONArray(index));
            }
            if (current != null && current.length() >= 2) visible.add(current);
        }
        return visible;
    }

    private List<JSONArray> motorwaySegments(JSONObject journey) {
        List<JSONArray> routes = new ArrayList<>();
        String mode = journey.optString("mode", "").toLowerCase(java.util.Locale.ROOT);
        if (!("driving".equals(mode) || "bus".equals(mode))) return routes;
        JSONObject result = journey.optJSONObject("processing_result");
        JSONObject geojson = result == null ? null : result.optJSONObject("motorway_geojson");
        JSONArray features = geojson == null ? null : geojson.optJSONArray("features");
        if (features == null) return routes;
        for (int index = 0; index < features.length(); index++) {
            JSONObject feature = JourneyCorrectionUtils.retainedRoadFeature(journey, features.optJSONObject(index));
            if (feature == null) continue;
            JSONObject geometry = feature == null ? null : feature.optJSONObject("geometry");
            if (geometry == null) continue;
            String type = geometry.optString("type", "");
            JSONArray coordinates = geometry.optJSONArray("coordinates");
            if ("LineString".equals(type) && hasLinePoints(coordinates)) {
                routes.add(coordinates);
            } else if ("MultiLineString".equals(type) && coordinates != null) {
                for (int line = 0; line < coordinates.length(); line++) {
                    JSONArray segment = coordinates.optJSONArray(line);
                    if (hasLinePoints(segment)) routes.add(segment);
                }
            }
        }
        return routes;
    }

    private boolean hasLinePoints(JSONArray points) {
        return points != null && points.length() >= 2;
    }

    private void showPubCard(JSONObject pub) {
        if(pub==null||isFinishing())return;
        String collection=CollectionAccessStore.selected(this);
        boolean visited=VenueCollection.completed(this,collection).contains(pub.optString("id"));
        LinearLayout content=cardContainer();
        addCardLabel(content,CollectionAccessStore.name(collection).toUpperCase(java.util.Locale.ROOT));addCardTitle(content,pub.optString("name","Pub"));
        if(!pub.optString("town").isEmpty())addCardBody(content,pub.optString("town"));
        addCardBody(content,visited?"Visited":"Not visited");
        if(!pub.optString("location_label").isEmpty())addCardBody(content,pub.optString("location_label"));
        if(!pub.optString("attribution").isEmpty())addCardBody(content,pub.optString("attribution"));
        AlertDialog popup=new AlertDialog.Builder(this).setView(content).create();
        LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        TextView detail=cardAction(visited?"VISIT DETAILS":"CHECK IN",true);
        detail.setOnClickListener(v->{popup.dismiss();if(visited)VenueVisitUi.details(this,collection,pub,this::applyCollectionLayer);
            else VenueVisitUi.live(this,collection,pub,this::applyCollectionLayer,null);});
        TextView close=cardAction("CLOSE",false);close.setOnClickListener(v->popup.dismiss());
        actions.addView(detail);content.addView(actions);RoadprintsDialog.placeClose(content,close);
        popup.setOnShowListener(dialog->{if(popup.getWindow()!=null)popup.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));});
        popup.show();
    }

    private void showServiceStationCard(JSONObject station, boolean visited) {
        if (station == null || isFinishing()) return;
        String name = station.optString("name", "Service station");
        LinearLayout content = cardContainer();
        addCardLabel(content, "SERVICE STATION");
        addCardTitle(content, name);
        addCardBody(content, visited ? "Visited" : "Not visited");
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView close = cardAction("CLOSE", false);
        close.setOnClickListener(v -> stationDialog.dismiss());
        if (visited) {
            TextView related = cardAction("VIEW RELATED JOURNEYS", true);
            related.setOnClickListener(v -> {
                stationDialog.dismiss();
                loadRelatedServiceStationJourneys(station);
            });
            actions.addView(related);
        }
        TextView checkin=cardAction(visited?"VISIT DETAILS":"CHECK IN",true);
        checkin.setOnClickListener(v->{stationDialog.dismiss();
            if(visited)VenueVisitUi.details(this,CollectionAccessStore.SERVICES,station,this::applyCollectionLayer);
            else VenueVisitUi.live(this,CollectionAccessStore.SERVICES,station,this::applyCollectionLayer,null);});
        actions.addView(checkin);
        RoadprintsDialog.placeClose(content,close);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, -2);
        actionParams.topMargin = dp(14);
        content.addView(actions, actionParams);
        stationDialog = new AlertDialog.Builder(this).setView(content).create();
        stationDialog.setOnShowListener(dialog -> {
            if (stationDialog.getWindow() != null)
                stationDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        });
        stationDialog.show();
    }

    private AlertDialog stationDialog;

    private LinearLayout cardContainer() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(20), dp(22), dp(14));
        card.setBackground(roundRect(0xFF10275D, dp(20)));
        return card;
    }

    private void addCardLabel(LinearLayout parent, String value) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(0xFF67D5CC);
        label.setTextSize(12);
        label.setTypeface(null, Typeface.BOLD);
        parent.addView(label);
    }

    private void addCardTitle(LinearLayout parent, String value) {
        TextView title = new TextView(this);
        title.setText(value);
        title.setTextColor(Color.WHITE);
        title.setTextSize(21);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, dp(5), 0, dp(4));
        parent.addView(title);
    }

    private void addCardBody(LinearLayout parent, String value) {
        TextView body = new TextView(this);
        body.setText(value);
        body.setTextColor(0xFFD3DCED);
        body.setTextSize(16);
        parent.addView(body);
    }

    private TextView cardAction(String value, boolean primary) {
        TextView button = new TextView(this);
        button.setText(value);
        button.setTextColor(primary ? GOLD : 0xFF67D5CC);
        button.setTextSize(13);
        button.setTypeface(null, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void loadRelatedServiceStationJourneys(JSONObject station) {
        String stationId = station.optString("id", "");
        String stationName = station.optString("name", "Service station");
        double latitude = station.optDouble("lat", Double.NaN);
        double longitude = station.optDouble("lng", Double.NaN);
        ScreenDataLoader.execute(() -> {
            List<VisitTimeWindow> confirmedVisits = new ArrayList<>();
            List<JSONObject> related = new ArrayList<>();
            Set<String> relatedJourneyIds = new HashSet<>();
            try {
                for (String journeyId : ServiceStationVisitStore.journeyIdsForStation(
                        getApplicationContext(), stationId)) {
                    JSONObject linked = JourneyStore.get(getApplicationContext(), journeyId);
                    if (linked != null) {
                        related.add(linked);
                        relatedJourneyIds.add(journeyId);
                    }
                }
                JSONArray visits = TimelineVisitStore.all(getApplicationContext());
                JSONArray catalogue = ServiceStationStore.stations(getApplicationContext());
                for (int i = 0; i < visits.length(); i++) {
                    JSONObject visit = visits.optJSONObject(i);
                    if (visit == null || !Double.isFinite(latitude) || !Double.isFinite(longitude))
                        continue;
                    double visitLat = visit.optDouble("lat", Double.NaN);
                    double visitLng = visit.optDouble("lng", Double.NaN);
                    JSONObject nearestStation = null;
                    double nearestDistance = Double.MAX_VALUE;
                    for (int j = 0; j < catalogue.length(); j++) {
                        JSONObject candidate = catalogue.optJSONObject(j);
                        if (candidate == null) continue;
                        double distance = distanceMetres(visitLat, visitLng,
                                candidate.optDouble("lat", Double.NaN),
                                candidate.optDouble("lng", Double.NaN));
                        if (distance < nearestDistance) {
                            nearestDistance = distance;
                            nearestStation = candidate;
                        }
                    }
                    if (nearestStation == null || nearestDistance > 350.0
                            || !stationId.equals(nearestStation.optString("id", ""))) continue;
                    long visitStart = parseTimelineTime(visit.optString("start", ""));
                    long visitEnd = parseTimelineTime(visit.optString("end", ""));
                    String fingerprint = visit.optString("source_file_fingerprint", "");
                    if (fingerprint.isEmpty() || visitStart < 0 || visitEnd < 0) continue;
                    confirmedVisits.add(new VisitTimeWindow(fingerprint,
                            Math.min(visitStart, visitEnd), Math.max(visitStart, visitEnd)));
                }
                if (!confirmedVisits.isEmpty()) {
                    JourneyStore.forEach(getApplicationContext(), journey -> {
                        if (!"complete".equals(journey.optString("processing_status", ""))
                                || relatedJourneyIds.contains(journey.optString("journey_id", ""))) return;
                        JSONObject source = journey.optJSONObject("source");
                        String fingerprint = source == null ? ""
                                : source.optString("source_file_fingerprint", "");
                        if (fingerprint.isEmpty()) return;
                        long journeyStart = parseTimelineTime(journey.optString("started_at", ""));
                        long journeyEnd = parseTimelineTime(journey.optString("ended_at", ""));
                        if (journeyStart < 0 || journeyEnd < 0
                                || !hasMatchingTimelineVisit(confirmedVisits, fingerprint,
                                        journeyStart, journeyEnd)) return;
                        String mode = journey.optString("mode", "")
                                .toLowerCase(java.util.Locale.ROOT);
                        if (!("driving".equals(mode) || "bus".equals(mode)
                                || "walking".equals(mode) || "running".equals(mode)
                                || "pedestrian".equals(mode))) return;
                        for (JSONArray route : matchedSegments(journey)) {
                            if (routeNearStation(route, latitude, longitude, 600.0)) {
                                related.add(journey);
                                break;
                            }
                        }
                    });
                }
            } catch (Exception error) {
                android.util.Log.w("Roadprints", "Could not load service station journeys", error);
            }
            mainHandler.post(() -> showRelatedServiceStationJourneys(stationName, related));
        });
    }

    private static final class VisitTimeWindow {
        final String fingerprint;
        final long start;
        final long end;

        VisitTimeWindow(String fingerprint, long start, long end) {
            this.fingerprint = fingerprint;
            this.start = start;
            this.end = end;
        }
    }

    private boolean hasMatchingTimelineVisit(List<VisitTimeWindow> visits, String fingerprint,
                                             long journeyStart, long journeyEnd) {
        long allowance = 30L * 60L * 1000L;
        for (VisitTimeWindow visit : visits) {
            if (fingerprint.equals(visit.fingerprint)
                    && visit.start <= journeyEnd + allowance
                    && visit.end + allowance >= journeyStart) return true;
        }
        return false;
    }

    private long parseTimelineTime(String value) {
        if (value == null || value.isEmpty()) return -1;
        try {
            return java.time.Instant.parse(value).toEpochMilli();
        } catch (Exception ignored) {
            return -1;
        }
    }

    private boolean routeNearStation(JSONArray route, double latitude, double longitude,
                                     double thresholdMetres) {
        if (route == null || route.length() == 0) return false;
        for (int i = 0; i < route.length(); i++) {
            JSONArray point = route.optJSONArray(i);
            if (point == null || point.length() < 2) continue;
            double lng = point.optDouble(0, Double.NaN);
            double lat = point.optDouble(1, Double.NaN);
            if (!Double.isFinite(lat) || !Double.isFinite(lng)) continue;
            if (distanceMetres(latitude, longitude, lat, lng) <= thresholdMetres) return true;
            if (i == 0) continue;
            JSONArray previous = route.optJSONArray(i - 1);
            if (previous == null || previous.length() < 2) continue;
            double prevLng = previous.optDouble(0, Double.NaN);
            double prevLat = previous.optDouble(1, Double.NaN);
            if (Double.isFinite(prevLat) && Double.isFinite(prevLng)
                    && pointSegmentDistanceMetres(longitude, latitude, prevLng, prevLat,
                            lng, lat) <= thresholdMetres) return true;
        }
        return false;
    }

    private double distanceMetres(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6_371_000 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static double pointSegmentDistanceMetres(double lng, double lat,
            double ax, double ay, double bx, double by) {
        double metresX = 111320.0 * Math.cos(Math.toRadians(lat));
        double px = (lng - ax) * metresX, py = (lat - ay) * 111320.0;
        double dx = (bx - ax) * metresX, dy = (by - ay) * 111320.0;
        double lengthSquared = dx * dx + dy * dy;
        double t = lengthSquared <= 0 ? 0
                : Math.max(0, Math.min(1, (px * dx + py * dy) / lengthSquared));
        return Math.hypot(px - t * dx, py - t * dy);
    }

    private void showRelatedServiceStationJourneys(String stationName, List<JSONObject> journeys) {
        if (isFinishing()) return;
        LinearLayout content = cardContainer();
        addCardLabel(content, "RELATED JOURNEYS");
        addCardTitle(content, stationName);
        if (journeys.isEmpty()) {
            addCardBody(content, "No matched journeys were found close to this service station.");
        } else {
            ScrollView scroll = new ScrollView(this);
            LinearLayout rows = new LinearLayout(this);
            rows.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < journeys.size(); i++) {
                JSONObject journey = journeys.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(14), dp(12), dp(14), dp(12));
                row.setBackground(roundRect(i % 2 == 0 ? 0xFF1B356E : 0xFF203E78, dp(12)));
                TextView title = new TextView(this);
                title.setText(journey.optString("title", journey.optString("name", "Journey")));
                title.setTextColor(Color.WHITE);
                title.setTextSize(15);
                title.setTypeface(null, Typeface.BOLD);
                TextView date = new TextView(this);
                date.setText(formatJourneyDate(journey.optString("started_at", "")));
                date.setTextColor(0xFF67D5CC);
                date.setTextSize(13);
                date.setPadding(0, dp(4), 0, 0);
                row.addView(title);
                row.addView(date);
                row.setClickable(true);
                row.setFocusable(true);
                row.setOnClickListener(v -> {
                    String journeyId = journey.optString("journey_id", "");
                    if (journeyId.isEmpty()) return;
                    journeyListDialog.dismiss();
                    Intent editor = new Intent(this, JourneyMapEditorActivity.class);
                    editor.putExtra("journey_id", journeyId);
                    startActivity(editor);
                });
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                rowParams.bottomMargin = dp(8);
                rows.addView(row, rowParams);
            }
            scroll.addView(rows);
            content.addView(scroll, new LinearLayout.LayoutParams(-1, dp(330)));
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        TextView close = cardAction("CLOSE", false);
        close.setOnClickListener(v -> journeyListDialog.dismiss());
        RoadprintsDialog.placeClose(content,close);
        content.addView(actions);
        journeyListDialog = new AlertDialog.Builder(this).setView(content).create();
        journeyListDialog.setOnShowListener(dialog -> {
            if (journeyListDialog.getWindow() != null)
                journeyListDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        });
        journeyListDialog.show();
    }

    private AlertDialog journeyListDialog;

    private String formatJourneyDate(String value) {
        if (value == null || value.isEmpty()) return "Date unavailable";
        try {
            java.time.Instant instant = java.time.Instant.parse(value);
            return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm",
                    java.util.Locale.UK).withZone(java.time.ZoneId.systemDefault()).format(instant);
        } catch (Exception ignored) {
            return "Date unavailable";
        }
    }

    private static final class RoadFeatureMatch {
        final JSONObject journey;
        final String journeyId;
        final String key;
        final String label;
        final double distanceFromTap;
        final double travelledMetres;

        RoadFeatureMatch(JSONObject journey, String key, String label,
                         double distanceFromTap, double travelledMetres) {
            this.journey = journey;
            this.journeyId = journey.optString("journey_id", "");
            this.key = key;
            this.label = label;
            this.distanceFromTap = distanceFromTap;
            this.travelledMetres = travelledMetres;
        }
    }

    private void loadLocalRoadSummary(LocalRoadCoverage.Line line, double fraction) {
        if (line == null || !mapReady || recapVisible) return;
        // The canonical accumulator already knows exactly which accepted
        // journeys cover the tapped physical interval. Never walk the entire
        // historical road GeoJSON archive to rediscover this answer.
        final List<String> ids = line.contributors(fraction);
        final String sectionLabel = line.section().label;
        final int requestId = ++roadSummaryRequestId;
        showRoadSummaryLoadingCard();
        ScreenDataLoader.execute(() -> {
            List<JSONObject> related = new ArrayList<>();
            boolean foot = false;
            int unavailable = 0;
            for (String id : ids) {
                if (Thread.currentThread().isInterrupted() || requestId != roadSummaryRequestId) return;
                try {
                    JSONObject summary = JourneyStore.readSummary(
                            JourneyStore.archiveFile(getApplicationContext(), id));
                    if (summary == null) { unavailable++; continue; }
                    related.add(summary);
                    foot |= JourneyFilters.isFootMode(summary.optString("mode"));
                } catch (Exception missing) {
                    unavailable++;
                }
            }
            related.sort(java.util.Comparator.comparing(
                    (JSONObject row) -> row.optString("started_at", "")).reversed());
            final String label = sectionLabel.isBlank()
                    ? (foot ? "Public footpath" : "Unnamed road") : sectionLabel;
            final int count = related.size();
            final long travelledMm = line.contributorMillimetresAt(fraction);
            final double travelled = unavailable == 0 ? travelledMm / 1000.0 : Double.NaN;
            final String key = MapRoadTapSelection.key(label);
            final double percent = sectionLabel.isBlank() ? Double.NaN
                    : roadPercentages.getOrDefault(key, Double.NaN);
            final boolean missingSummaries = unavailable != 0;
            PerformanceDiagnostics.timing("map_canonical_foot_tap", 0,
                    "source_ids=" + ids.size() + " resolved=" + count
                            + " missing=" + unavailable + " geometry_scans=0");
            mainHandler.post(() -> {
                if (isFinishing() || requestId != roadSummaryRequestId) return;
                showRoadSummaryCard(label, travelled, count, percent, related,
                        missingSummaries ?
                                "Some saved journey summaries are unavailable; distance is incomplete." : null);
            });
        });
    }

    private void loadOverviewRoadSummary(double latitude, double longitude) {
        // The renderer hands us the nearest point on the actual displayed line,
        // not the raw finger location. Resolve that identical visual geometry to
        // its compact source-ID ledger, avoiding a 1,700-journey tap rescan.
        int nearestIndex = -1;
        double nearest = 15.0;
        for (int i = 0; i < displayedCorridorSections.size()
                && i < displayedCorridorContributors.size(); i++) {
            double metres = lineDistanceMetres(displayedCorridorSections.get(i),
                    latitude, longitude);
            if (metres < nearest) { nearest = metres; nearestIndex = i; }
        }
        if (nearestIndex >= 0) {
            loadInternationalRoadSummary(latitude, longitude,
                    new ArrayList<>(displayedCorridorContributors.get(nearestIndex)),
                    displayedFootResidualIndices.contains(nearestIndex));
        } else loadRoadSummaryAt(latitude, longitude);
    }

    private void loadInternationalRoadSummary(double latitude, double longitude,
                                               List<String> sourceIds, boolean unmatchedFootpath) {
        if (!mapReady || recapVisible || sourceIds.isEmpty()) return;
        final int requestId = ++roadSummaryRequestId;
        showRoadSummaryLoadingCard();
        ScreenDataLoader.execute(() -> {
            List<JSONObject> related = new ArrayList<>();
            String roadName = null;
            String fallback = "Unnamed road";
            int nameEvidenceReads = 0;
            for (String id : sourceIds) {
                if (Thread.currentThread().isInterrupted() || requestId != roadSummaryRequestId) return;
                try {
                    java.io.File source = JourneyStore.archiveFile(getApplicationContext(), id);
                    JSONObject summary = JourneyStore.readSummary(source);
                    if (summary == null) continue;
                    related.add(summary);
                    if (JourneyFilters.isFootMode(summary.optString("mode"))) fallback = "Public footpath";
                    if (roadName != null || nameEvidenceReads >= 3) continue;
                    nameEvidenceReads++;
                    // Selective matched geometry only, never original GPS
                    // samples. Corrected features cannot restore removed legs.
                    JSONObject evidence = JourneyStore.mapEvidence(getApplicationContext(), source, true);
                    JSONObject result = evidence.optJSONObject("processing_result");
                    JSONArray features = roadFeaturesForTap(result);
                    if (features == null && result != null) {
                        JSONObject matched = result.optJSONObject("geojson");
                        features = matched == null ? null : matched.optJSONArray("features");
                    }
                    if (features == null) continue;
                    double nearest = 20.0;
                    for (int i = 0; i < features.length(); i++) {
                        JSONObject retained = JourneyCorrectionUtils.retainedRoadFeature(
                                evidence, features.optJSONObject(i));
                        if (retained == null) continue;
                        double metres = featureDistanceMetres(retained, latitude, longitude);
                        if (metres >= nearest) continue;
                        nearest = metres;
                        roadName = MapRoadTapSelection.label(
                                retained.optJSONObject("properties"), summary.optString("mode"));
                    }
                } catch (Exception unavailable) {
                    // A missing or unreadable journey is not a reason to
                    // withdraw any other accepted contributor from the card.
                }
            }
            related.sort(java.util.Comparator.comparing(
                    (JSONObject j) -> j.optString("started_at", "")).reversed());
            final String label = roadName == null ? fallback : roadName;
            final int count = related.size();
            final String note = (unmatchedFootpath
                    ? "Accepted walking or running trace outside the canonical road network"
                    : "International road or pathway") + " · " + count
                    + " saved journey" + (count == 1 ? "" : "s")
                    + ". This line does not grant UK road or NCN completion.";
            PerformanceDiagnostics.timing("map_international_tap", 0,
                    "contributors=" + sourceIds.size() + " resolved=" + count
                            + " name_evidence_reads=" + nameEvidenceReads);
            mainHandler.post(() -> {
                if (isFinishing() || requestId != roadSummaryRequestId) return;
                showRoadSummaryCard(label, Double.NaN, count, Double.NaN, related, note);
            });
        });
    }

    private void loadRoadSummaryAt(double latitude, double longitude) {
        loadRoadSummaryAt(latitude, longitude, null, java.util.Collections.emptyList());
    }

    private void loadRoadSummaryAt(double latitude, double longitude, String selectedRoad,
                                   List<String> sectionContributors) {
        if(!mapReady||recapVisible)return; // Panning can continue; summaries require the committed selection.
        final JourneyFilters selection = mapFilters;
        final int requestId = ++roadSummaryRequestId;
        showRoadSummaryLoadingCard();
        ScreenDataLoader.execute(() -> {
            RoadCoverageSegment incomplete = selectedRoad == null
                    ? nearestIncompleteRoad(latitude, longitude) : null;
            if (incomplete != null && incomplete.distanceMetres <= 85.0) {
                mainHandler.post(() -> {
                    if (isFinishing() || requestId != roadSummaryRequestId) return;
                    showIncompleteRoadSummaryCard(incomplete);
                });
                return;
            }
            List<RoadFeatureMatch> candidates = new ArrayList<>();
            try {
                JourneyStore.forEachRoadEvidence(getApplicationContext(),
                        () -> Thread.currentThread().isInterrupted(), journey -> {
                    if (!selection.matches(journey, java.time.LocalDate.now(), java.time.ZoneId.systemDefault())) return;
                    if (!"complete".equals(journey.optString("processing_status", ""))) return;
                    String mode = journey.optString("mode", "").toLowerCase(java.util.Locale.ROOT);
                    if (!(mode.equals("driving") || mode.equals("bus") || mode.equals("walking")
                            || mode.equals("running") || mode.equals("pedestrian") || MatchingCoordinator.isCycle(mode))) return;
                    JSONObject result = journey.optJSONObject("processing_result");
                    JSONArray features = roadFeaturesForTap(result);
                    if (features == null) return;
                    for (int i = 0; i < features.length(); i++) {
                        JSONObject feature = JourneyCorrectionUtils.retainedRoadFeature(journey, features.optJSONObject(i));
                        if (feature == null) continue;
                        JSONObject properties = feature.optJSONObject("properties");
                        String label = MapRoadTapSelection.label(properties, mode);
                        double distance = featureDistanceMetres(feature, latitude, longitude);
                        // The map callback supplies the nearest rendered line point,
                        // which lets us allow for small offsets between matched traces
                        // and the road catalogue without relying on the finger position.
                        if (distance > 120.0) continue;
                        String key = MapRoadTapSelection.key(label);
                        double travelled = properties.optDouble("distance_m", 0);
                        if (travelled <= 0) travelled = featureLengthMetres(feature);
                        candidates.add(new RoadFeatureMatch(
                                tapJourneySummary(journey), key, label, distance, travelled));
                    }
                });
            } catch (Exception error) {
                android.util.Log.w("Roadprints", "Could not calculate the tapped road summary", error);
            }

            String selectedKey = selectedRoad == null ? null : selectedRoad.toUpperCase(java.util.Locale.ROOT);
            RoadFeatureMatch nearest = null;
            for (RoadFeatureMatch candidate : candidates) {
                if (selectedKey != null && !selectedKey.equals(candidate.key)) continue;
                if (nearest == null || candidate.distanceFromTap < nearest.distanceFromTap)
                    nearest = candidate;
            }
            final String roadName = selectedRoad != null ? selectedRoad : nearest == null ? null : nearest.label;
            final String roadKey = selectedKey != null ? selectedKey : nearest == null ? null : nearest.key;
            final List<JSONObject> related = new ArrayList<>();
            double totalMetres = 0;
            Map<String, JSONObject> journeysById = new java.util.LinkedHashMap<>();
            if (nearest != null) {
                Map<String, Double> distancesById = new HashMap<>();
                for (RoadFeatureMatch candidate : candidates) {
                    if (!MapRoadTapSelection.sameLocalFeature(roadName, candidate.label,
                            nearest.distanceFromTap, candidate.distanceFromTap)
                            || candidate.journeyId.isEmpty()) continue;
                    journeysById.putIfAbsent(candidate.journeyId, candidate.journey);
                    distancesById.put(candidate.journeyId,
                            distancesById.getOrDefault(candidate.journeyId, 0d)
                                    + candidate.travelledMetres);
                }
                for (double distance : distancesById.values()) totalMetres += distance;
            }
            boolean distancesComplete = true;
            for (String id : sectionContributors) {
                if (requestId != roadSummaryRequestId) return;
                if (journeysById.containsKey(id)) continue;
                try {
                    JSONObject summary = JourneyStore.readSummary(JourneyStore.archiveFile(getApplicationContext(), id));
                    if (summary != null) {
                        journeysById.put(id, summary);
                        distancesComplete = false;
                    }
                } catch (java.io.IOException | org.json.JSONException unavailable) {
                    // The journey may have been removed while the summary was loading.
                }
            }
            related.addAll(journeysById.values());
            if (selectedRoad != null)
                related.sort(java.util.Comparator.comparing((JSONObject row) -> row.optString("started_at")).reversed());
            final double travelled = distancesComplete ? totalMetres : Double.NaN;
            final int times = related.size();
            final double percent = roadKey == null ? Double.NaN
                    : roadPercentages.getOrDefault(roadKey, Double.NaN);
            mainHandler.post(() -> {
                if (isFinishing() || requestId != roadSummaryRequestId) return;
                if (roadName == null) {
                    showRoadSummaryCard("Road not identified",
                            0, 0, Double.NaN, new ArrayList<>(),
                            "Try zooming in and tapping the centre of the road.");
                    return;
                }
                showRoadSummaryCard(roadName, travelled, times, percent, related, null);
            });
        });
    }

    private static JSONObject tapJourneySummary(JSONObject journey) {
        JSONObject row = new JSONObject();
        try {
            for (String field : new String[]{"journey_id", "title", "name", "started_at", "ended_at",
                    "mode", "distance_meters"}) if (journey.has(field)) row.put(field, journey.get(field));
        } catch (org.json.JSONException invalid) {
            throw new IllegalArgumentException(invalid);
        }
        return row;
    }

    private RoadCoverageSegment nearestIncompleteRoad(double latitude, double longitude) {
        if(!MapLayerPreferences.visible(this,MapLayerPreferences.Layer.REMAINING))return null;
        RoadCoverageSegment nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (RoadCoverageSegment segment : incompleteRoadSegments) {
            double distance = segment.distanceTo(latitude, longitude);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = segment;
            }
        }
        if (nearest == null) return null;
        nearest.distanceMetres = nearestDistance;
        return nearest;
    }

    private void showIncompleteRoadSummaryCard(RoadCoverageSegment road) {
        double remaining = Math.max(0, 100.0 - road.completedPercent);
        LinearLayout content = cardContainer();
        addCardLabel(content, "ROAD DISCOVERY");
        addCardTitle(content, road.label);
        addRoadMetric(content, "Distance travelled", DistanceUnits.format(this, road.travelledMetres));
        addRoadMetric(content, "Times travelled", Integer.toString(road.journeyCount));
        addRoadMetric(content, "Road completed",
                String.format(java.util.Locale.UK, "%.1f%%", road.completedPercent));
        addRoadMetric(content, "Remaining to complete",
                String.format(java.util.Locale.UK, "%.1f%%", remaining));
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        TextView close = cardAction("CLOSE", false);
        close.setOnClickListener(v -> roadDialog.dismiss());
        RoadprintsDialog.placeClose(content,close);
        content.addView(actions);
        presentRoadSummaryContent(content);
    }

    private JSONArray roadFeaturesForTap(JSONObject result) {
        if (result == null) return null;
        JSONObject roadGeoJson = result.optJSONObject("road_geojson");
        JSONArray features = roadGeoJson == null ? null : roadGeoJson.optJSONArray("features");
        if (features != null && features.length() > 0) return features;
        JSONArray combined = new JSONArray();
        appendFeatureArray(combined, result.optJSONObject("motorway_geojson"));
        appendFeatureArray(combined, result.optJSONObject("a_road_geojson"));
        return combined.length() == 0 ? null : combined;
    }

    private void appendFeatureArray(JSONArray target, JSONObject collection) {
        JSONArray features = collection == null ? null : collection.optJSONArray("features");
        if (features == null) return;
        for (int i = 0; i < features.length(); i++) target.put(features.optJSONObject(i));
    }

    private double featureDistanceMetres(JSONObject feature, double latitude, double longitude) {
        JSONObject geometry = feature.optJSONObject("geometry");
        if (geometry == null) return Double.MAX_VALUE;
        String type = geometry.optString("type", "");
        JSONArray coordinates = geometry.optJSONArray("coordinates");
        double nearest = Double.MAX_VALUE;
        if ("LineString".equals(type)) return lineDistanceMetres(coordinates, latitude, longitude);
        if ("MultiLineString".equals(type) && coordinates != null)
            for (int i = 0; i < coordinates.length(); i++)
                nearest = Math.min(nearest, lineDistanceMetres(
                        coordinates.optJSONArray(i), latitude, longitude));
        return nearest;
    }

    private double lineDistanceMetres(JSONArray line, double latitude, double longitude) {
        if (line == null) return Double.MAX_VALUE;
        double nearest = Double.MAX_VALUE;
        for (int i = 1; i < line.length(); i++) {
            JSONArray a = line.optJSONArray(i - 1), b = line.optJSONArray(i);
            if (a == null || b == null || a.length() < 2 || b.length() < 2) continue;
            nearest = Math.min(nearest, pointSegmentDistanceMetres(longitude, latitude,
                    a.optDouble(0), a.optDouble(1), b.optDouble(0), b.optDouble(1)));
        }
        return nearest;
    }

    private double featureLengthMetres(JSONObject feature) {
        JSONObject geometry = feature == null ? null : feature.optJSONObject("geometry");
        if (geometry == null) return 0;
        String type = geometry.optString("type", "");
        JSONArray coordinates = geometry.optJSONArray("coordinates");
        double length = 0;
        if ("LineString".equals(type)) return lineLengthMetres(coordinates);
        if ("MultiLineString".equals(type) && coordinates != null)
            for (int i = 0; i < coordinates.length(); i++)
                length += lineLengthMetres(coordinates.optJSONArray(i));
        return length;
    }

    private double lineLengthMetres(JSONArray line) {
        double length = 0;
        if (line == null) return length;
        for (int i = 1; i < line.length(); i++) {
            JSONArray a = line.optJSONArray(i - 1), b = line.optJSONArray(i);
            if (a == null || b == null || a.length() < 2 || b.length() < 2) continue;
            length += distanceMetres(a.optDouble(1), a.optDouble(0),
                    b.optDouble(1), b.optDouble(0));
        }
        return length;
    }

    private void showRoadSummaryCard(String road, double metres, int times,
                                    double percent, List<JSONObject> journeys, String note) {
        LinearLayout content = cardContainer();
        addCardLabel(content, "ROAD SUMMARY");
        addCardTitle(content, road);
        if (note != null) {
            addCardBody(content, note);
        } else {
            addRoadMetric(content, "Distance travelled",
                    Double.isFinite(metres) ? DistanceUnits.format(this, metres) : "Distance unavailable");
            addRoadMetric(content, "Times travelled", Integer.toString(times));
            addRoadMetric(content, "Road completed",
                    Double.isFinite(percent) ? String.format(java.util.Locale.UK, "%.1f%%", percent)
                            : "Percentage unavailable");
        }
        if (!journeys.isEmpty()) {
            TextView subheading = new TextView(this);
            subheading.setText("MATCHED JOURNEYS");
            subheading.setTextColor(0xFF67D5CC);
            subheading.setTextSize(12);
            subheading.setTypeface(null, Typeface.BOLD);
            subheading.setPadding(0, dp(12), 0, dp(8));
            content.addView(subheading);
            ScrollView scroll = new ScrollView(this);
            LinearLayout rows = new LinearLayout(this);
            rows.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < journeys.size(); i++) {
                JSONObject journey = journeys.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(14), dp(12), dp(14), dp(12));
                row.setBackground(roundRect(i % 2 == 0 ? 0xFF1B356E : 0xFF203E78, dp(12)));
                TextView title = new TextView(this);
                title.setText(journey.optString("title", journey.optString("name", "Journey")));
                title.setTextColor(Color.WHITE); title.setTextSize(15);
                title.setTypeface(null, Typeface.BOLD);
                TextView date = new TextView(this);
                date.setText(formatJourneyDate(journey.optString("started_at", "")));
                date.setTextColor(0xFF67D5CC); date.setTextSize(13);
                date.setPadding(0, dp(4), 0, 0);
                row.addView(title); row.addView(date);
                row.setClickable(true); row.setFocusable(true);
                row.setOnClickListener(v -> {
                    String id = journey.optString("journey_id", "");
                    if (id.isEmpty()) return;
                    roadDialog.dismiss();
                    Intent editor = new Intent(this, JourneyMapEditorActivity.class);
                    editor.putExtra("journey_id", id);
                    startActivity(editor);
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.bottomMargin = dp(8); rows.addView(row, params);
            }
            scroll.addView(rows);
            content.addView(scroll, new LinearLayout.LayoutParams(-1, dp(250)));
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        TextView close = cardAction("CLOSE", false);
        close.setOnClickListener(v -> {
            roadSummaryRequestId++;
            roadDialog.dismiss();
        });
        content.addView(actions);RoadprintsDialog.placeClose(content,close);
        presentRoadSummaryContent(content);
    }

    private AlertDialog roadDialog;
    private volatile int roadSummaryRequestId;
    private List<JSONArray> displayedCorridorSections = java.util.Collections.emptyList();
    private List<Set<String>> displayedCorridorContributors = java.util.Collections.emptyList();
    private Set<Integer> displayedFootResidualIndices = java.util.Collections.emptySet();
    private LinearLayout roadDialogContent;

    private void showRoadSummaryLoadingCard() {
        LinearLayout content = cardContainer();
        addCardLabel(content, "ROAD SUMMARY");
        addCardTitle(content, "Finding road details…");
        LinearLayout loading = new LinearLayout(this);
        loading.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF67D5CC));
        loading.addView(spinner, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView text = new TextView(this);
        text.setText("Loading distance, coverage and journeys");
        text.setTextColor(0xFFD3DCED);
        text.setTextSize(14);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-2, -2);
        textParams.leftMargin = dp(12);
        loading.addView(text, textParams);
        LinearLayout.LayoutParams loadingParams = new LinearLayout.LayoutParams(-1, -2);
        loadingParams.topMargin = dp(12);
        content.addView(loading, loadingParams);
        TextView close=RoadprintsDialog.closeControl(this,()->{roadSummaryRequestId++;if(roadDialog!=null)roadDialog.dismiss();});
        RoadprintsDialog.placeClose(content,close);
        presentRoadSummaryContent(content);
    }

    private void presentRoadSummaryContent(LinearLayout content) {
        if (roadDialog != null && roadDialog.isShowing()) {
            // AlertDialog.setView() only takes effect before show() on several Android
            // versions. Move the fetched card rows into the already visible root instead.
            roadDialogContent.removeAllViews();
            while (content.getChildCount() > 0) {
                View child = content.getChildAt(0);
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
                content.removeViewAt(0);
                roadDialogContent.addView(child, params);
            }
            return;
        }
        roadDialogContent = content;
        roadDialog = new AlertDialog.Builder(this).setView(content).create();
        roadDialog.setOnShowListener(dialog -> {
            if (roadDialog.getWindow() != null)
                roadDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        });
        roadDialog.setOnDismissListener(dialog -> {
            roadSummaryRequestId++;
            roadDialogContent = null;
        });
        roadDialog.show();
    }

    private void addRoadMetric(LinearLayout parent, String heading, String value) {
        TextView label = new TextView(this);
        label.setText(heading);
        label.setTextColor(0xFF67D5CC);
        label.setTextSize(13);
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(0, dp(8), 0, 0);
        TextView number = new TextView(this);
        number.setText(value);
        number.setTextColor(Color.WHITE);
        number.setTextSize(17);
        parent.addView(label);
        parent.addView(number);
    }

    private void addMapFilters() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(8), dp(10), dp(8));
        panel.setBackground(roundRect(0xF50B1C50, dp(14)));
        panel.setElevation(dp(4));
        LinearLayout row = new LinearLayout(this);
        TextView filter = mapFilterButton("☷ FILTER JOURNEYS", "Filter map journeys");
        android.graphics.drawable.Drawable icon = getDrawable(R.drawable.ic_roadprints_filter).mutate();
        icon.setTint(Color.WHITE); icon.setBounds(0, 0, dp(20), dp(20));
        filter.setText("FILTER JOURNEYS");
        filter.setCompoundDrawablesRelative(icon, null, null, null);
        filter.setCompoundDrawablePadding(dp(6));
        filter.setTag("map_filters_open");
        filter.setOnClickListener(v -> showMapFilters());
        LinearLayout.LayoutParams open = new LinearLayout.LayoutParams(0, dp(48), 1);
        open.rightMargin = dp(8);
        row.addView(filter, open);
        TextView reset = mapFilterButton("RESET", "Reset map journey filters");
        reset.setTextColor(GOLD);
        reset.setBackground(roundRect(NAVY, dp(10)));
        reset.setTag("map_filters_reset");
        reset.setOnClickListener(v -> applyMapFilters(JourneyFilters.all()));
        row.addView(reset, new LinearLayout.LayoutParams(dp(76), dp(48)));
        panel.addView(row);
        mapFilterSummary = new TextView(this);
        mapFilterSummary.setTextColor(0xFF67D5CC);
        mapFilterSummary.setTextSize(12);
        mapFilterSummary.setPadding(dp(2), dp(6), dp(2), 0);
        mapFilterSummary.setText(mapFilters.summary());
        panel.addView(mapFilterSummary);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        params.setMargins(dp(12), dp(12), dp(12), 0);
        mapFrame.addView(panel, params);
        mapFilterControls = panel;
        panel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> { if (b-t != ob-ot) renderRecap(); });
    }

    private TextView mapFilterButton(String label, String description) {
        TextView button = new TextView(this);
        button.setText(label); button.setTextSize(12); button.setTextColor(Color.WHITE);
        button.setTypeface(null, Typeface.BOLD); button.setGravity(Gravity.CENTER);
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setBackground(roundRect(0xFF233B78, dp(10)));
        button.setContentDescription(description); button.setFocusable(true);
        button.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        return button;
    }

    private void showMapFilters() {
        if (!active || !mapReady || recapVisible || (filterDialog != null && filterDialog.isShowing())) return;
        filterDialog = new JourneyFilterPanel(this, null, mapFilters, true, this::applyMapFilters).show();
    }

    private void applyMapFilters(JourneyFilters selection) {
        if(mapLoadFailed){skipDiskMapCache=true;forceMapReload=true;clearProcessMapCache();}
        mapFilters = selection;
        persistMapFilters();
        mapFilterSummary.setText(selection.summary());
        filterDialogGeneration++;
        roadSummaryRequestId++;
        if (roadDialog != null) roadDialog.dismiss();
        stopReplay(false);
        mapLoadGeneration++;
        cancelMapWork();mapLoadFailed=false;
        android.util.Log.i("RoadprintsTiming","map_filter_apply selection="+filterKey(selection));
        refreshMap();
    }

    private void persistMapFilters() {
        getSharedPreferences(FILTER_PREFS, MODE_PRIVATE).edit().putInt("mode", mapFilters.mode)
                .putString("status", mapFilters.status).putString("date", mapFilters.date.preset)
                .putString("from", mapFilters.date.from == null ? null : mapFilters.date.from.toString())
                .putString("to", mapFilters.date.to == null ? null : mapFilters.date.to.toString()).apply();
    }

    private void addZoomControls(FrameLayout frame, RoutePreviewView map) {
        zoomControls=MapZoomControls.add(frame,map);updateMapControls();
    }

    private GradientDrawable roundRect(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private void applySystemBarInsets(View root, View heading, View bottomNavigation) {
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            root.setPadding(safe.left, 0, safe.right, 0);
            heading.setPadding(dp(18), dp(12) + safe.top, dp(18), dp(8));
            LinearLayout.LayoutParams navParams = (LinearLayout.LayoutParams) bottomNavigation.getLayoutParams();
            navParams.height = dp(68) + safe.bottom;
            bottomNavigation.setPadding(dp(8), 0, dp(8), safe.bottom);
            bottomNavigation.setLayoutParams(navParams);
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    private long recapRevision = Long.MIN_VALUE;

    private void refreshRecap() {
        if (getIntent().hasExtra("settlement_code") || recapLoading) return;
        long revision = JourneyStore.dataRevision(getApplicationContext());
        if (recapRevision == revision) return;
        recapLoading = true;
        int generation = ++recapGeneration;
        final long observedAt = System.currentTimeMillis();
        recapIo.execute(() -> {
            try {
                List<JSONObject> inbox = ReturnRecapStore.pending(getApplicationContext());
                if (ReturnRecapStore.inboxReady(getApplicationContext())) {
                    mainHandler.post(() -> {
                        if (isFinishing() || generation != recapGeneration) return;
                        recapLoading=false;recapRevision=revision;recapJourneys=inbox;renderRecap();
                    });
                    return;
                }
                mainHandler.post(() -> {
                    if (!active || isFinishing() || generation != recapGeneration || inbox.isEmpty()) return;
                    recapJourneys = inbox;
                    renderRecap();
                });
                List<JSONObject> rows = JourneyListActivity.preloadSummaries(getApplicationContext(), revision);
                if (JourneyStore.dataRevision(getApplicationContext()) != revision) {
                    mainHandler.post(() -> { if (generation == recapGeneration) { recapLoading = false; if (active) refreshRecap(); } });
                    return;
                }
                ReturnRecapStore.collect(getApplicationContext(), rows, observedAt);
                ReturnRecapStore.inboxReady(getApplicationContext(),true);
                // Migration can receive an older or partial summary. Display the
                // committed inbox, including captures missing from that summary.
                List<JSONObject> pending = ReturnRecapStore.pending(getApplicationContext());
                mainHandler.post(() -> {
                    if (isFinishing() || generation != recapGeneration) return;
                    recapLoading = false;
                    recapRevision = revision;
                    recapJourneys = pending;
                    renderRecap();
                });
            } catch (Exception error) {
                mainHandler.post(() -> { if (generation == recapGeneration) recapLoading = false; });
            }
        });
    }

    private Set<String> recapIds() {
        Set<String> ids = new HashSet<>();
        for (JSONObject journey : recapJourneys) ids.add(journey.optString("journey_id"));
        return ids;
    }

    private TextView recapText(CharSequence value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(null, Typeface.BOLD);
        return text;
    }

    private TextView recapMetric(String title, String value) {
        android.text.SpannableStringBuilder row = new android.text.SpannableStringBuilder(title + ": " + value);
        row.setSpan(new android.text.style.ForegroundColorSpan(0xFF67D5CC), 0, title.length() + 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        row.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, title.length() + 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return recapText(row, 13, Color.WHITE, false);
    }

    private void renderRecap() {
        if (mapFrame == null || replayMessage != null) return;
        if (recapCard != null) mapFrame.removeView(recapCard);
        recapCard = null;
        recapVisible=false;updateMapControls();
        if (recapJourneys.isEmpty()) return;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.setBackground(roundRect(0xF50B1C50, dp(16)));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(recapText("Welcome back", 18, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        final Set<String> shownIds = recapIds();
        TextView dismiss = recapText("DISMISS", 11, GOLD, true);
        dismiss.setPadding(dp(8), dp(12), dp(8), dp(12));
        dismiss.setContentDescription("Dismiss new journey recap");
        dismiss.setOnClickListener(view -> dismissRecap(shownIds));
        titleRow.addView(dismiss);
        card.addView(titleRow);
        int complete = 0, failed = 0;
        double distance = 0;
        for (JSONObject journey : recapJourneys) {
            if ("complete".equals(journey.optString("processing_status"))) complete++;
            else if ("failed".equals(journey.optString("processing_status"))) failed++;
            double value = journey.optDouble("distance_meters", 0);
            if (Double.isFinite(value) && value > 0) distance += value;
        }
        card.addView(recapMetric("Journeys recorded", DistanceUnits.formatPointCount(recapJourneys.size())));
        card.addView(recapMetric("Distance", DistanceUnits.format(this, distance)));
        int pending = recapJourneys.size() - complete - failed;
        card.addView(recapMetric("Matching", DistanceUnits.formatPointCount(complete) + " complete"
                + (pending > 0 ? " · " + DistanceUnits.formatPointCount(pending) + " pending" : "")
                + (failed > 0 ? " · " + DistanceUnits.formatPointCount(failed) + " need retry" : "")));
        LinearLayout actions = new LinearLayout(this);
        TextView journeys = recapText("VIEW NEW JOURNEYS", 12, Color.WHITE, true);
        journeys.setPadding(0, dp(14), dp(8), dp(10));
        journeys.setOnClickListener(view -> {
            ArrayList<String> ids=new ArrayList<>(shownIds);dismissRecap(shownIds);
            startActivity(new Intent(this,JourneyListActivity.class).putStringArrayListExtra("recap_journey_ids",ids));
        });
        actions.addView(journeys, new LinearLayout.LayoutParams(0, -2, 1));
        if (complete > 0) {
            TextView replay = recapText("SEE WHAT’S NEW", 12, GOLD, true);
            replay.setPadding(dp(8), dp(14), 0, dp(10));
            replay.setOnClickListener(view -> {dismissRecap(shownIds);startReplay(shownIds);});
            actions.addView(replay);
        }
        card.addView(actions);
        FrameLayout overlay=new FrameLayout(this);overlay.setTag("welcome_back_overlay");overlay.setBackgroundColor(0x66000000);
        overlay.setClickable(true);overlay.setFocusable(true);overlay.setElevation(dp(12));
        ScrollView scroll=new ScrollView(this){
            @Override protected void onMeasure(int w,int h){super.onMeasure(w,View.MeasureSpec.makeMeasureSpec(Math.max(dp(120),(int)(View.MeasureSpec.getSize(h)*.72)),View.MeasureSpec.AT_MOST));}
        };
        scroll.addView(card);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        params.setMargins(dp(12),dp(12),dp(12),dp(12));overlay.addView(scroll,params);
        mapFrame.addView(overlay,new FrameLayout.LayoutParams(-1,-1));recapCard=overlay;
        recapVisible=true;updateMapControls();
        PerformanceDiagnostics.timing("new_journeys_presented", 0, "count=" + shownIds.size());
    }
    private void dismissRecap(Set<String> shownIds) {
        ReturnRecapStore.dismiss(this,shownIds);recapGeneration++;recapLoading=false;recapRevision=Long.MIN_VALUE;
        recapJourneys.removeIf(journey->shownIds.contains(journey.optString("journey_id")));renderRecap();
        if(active)refreshRecap();
    }
    @Override public void onBackPressed(){
        if(recapVisible){dismissRecap(recapIds());return;}super.onBackPressed();
    }

    private void startReplay(Set<String> ids) {
        startActivity(new Intent(this, JourneyReplayActivity.class)
                .putStringArrayListExtra("journey_ids", new ArrayList<>(ids)));
    }

    static final class ReplayContext {
        final List<JSONArray> roads = new ArrayList<>(), motorways = new ArrayList<>(), aRoads = new ArrayList<>();
        int points;
    }

    /** Reuse already displayed overview geometry; no disk read or archive scan on Play. */
    static ReplayContext cachedReplayContext(Context context) {
        long revision=31L*JourneyStore.geometryRevision(context)+MAP_SNAPSHOT_REVISION;
        synchronized(MAP_CACHE_LOCK) {
            if(processMapCache==null||processMapCacheRevision!=revision)return null;
            ReplayContext result=new ReplayContext();
            result.roads.addAll(processMapCache.sections);
            result.roads.addAll(processMapCache.localRoadLines);
            result.motorways.addAll(processMapCache.coveredMotorwaySections);
            if(result.motorways.isEmpty())result.motorways.addAll(processMapCache.motorwaySections);
            result.aRoads.addAll(processMapCache.coveredARoadSections);
            return result;
        }
    }

    static ReplayContext readReplayContext(Context context, DiscoveryReplay trace,
            java.util.function.BooleanSupplier cancelled) throws Exception {
        ReplayContext output = new ReplayContext();
        double west=180,east=-180,south=90,north=-90;
        for (DiscoveryReplay.Section section : trace.routes) for(int i=0;i<section.points.length();i++) {
            JSONArray p=section.points.optJSONArray(i);if(p==null)continue;
            west=Math.min(west,p.optDouble(0));east=Math.max(east,p.optDouble(0));
            south=Math.min(south,p.optDouble(1));north=Math.max(north,p.optDouble(1));
        }
        final double w=west-.03,e=east+.03,s=south-.02,n=north+.02;
        JourneyStore.forEachRoadEvidence(context,cancelled,journey->{
            if(!"complete".equals(journey.optString("processing_status")))return;
            JSONObject result=journey.optJSONObject("processing_result");if(result==null)return;
            String[] keys={"road_geojson","motorway_geojson","a_road_geojson"};
            List<List<JSONArray>> targets=java.util.Arrays.asList(output.roads,output.motorways,output.aRoads);
            for(int k=0;k<keys.length;k++) {
                JSONObject collection=result.optJSONObject(keys[k]);
                JSONArray features=collection==null?null:collection.optJSONArray("features");if(features==null)continue;
                for(int f=0;f<features.length();f++) {
                    JSONObject feature = JourneyCorrectionUtils.retainedRoadFeature(journey, features.optJSONObject(f));
                    if (feature == null) continue;
                    for(JSONArray line:DiscoveryReplay.lines(feature.optJSONObject("geometry"))) {
                        JSONArray retained=new JSONArray();
                        for(int i=0;i<line.length();i++) {
                            JSONArray p=line.optJSONArray(i);
                            boolean nearby=p!=null&&p.optDouble(0)>=w&&p.optDouble(0)<=e&&p.optDouble(1)>=s&&p.optDouble(1)<=n;
                            if(!nearby||output.points>=45000||output.roads.size()+output.motorways.size()+output.aRoads.size()>=2000) {
                                if(retained.length()>1)targets.get(k).add(retained);
                                retained=new JSONArray();continue;
                            }
                            retained.put(p);output.points++;
                        }
                        if(retained.length()>1)targets.get(k).add(retained);
                    }
                }
            }
        });
        return output;
    }

    private void stopReplay(boolean showRecap) {
        if (mapView != null) mapView.stopDiscoveryReplay();
        if (replayMessage != null) mapFrame.removeView((View) replayMessage.getTag());
        replayMessage = null;
        replayPreparing = false;
        if (beforeReplayCamera != null && mapView != null)
            mapView.restoreCameraState(beforeReplayCamera[0], beforeReplayCamera[1], beforeReplayCamera[2]);
        beforeReplayCamera = null;
        if (showRecap) renderRecap();
    }

    private View buildBottomNavigation() {
        return RoadprintsNavigation.create(this, 0);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private JSONObject mapRoutesToCache(MapRoutes routes) throws Exception {
        JSONObject root = new JSONObject();
        putRouteArrays(root, "sections", routes.sections);
        JSONArray overseasContributors = new JSONArray();
        for (Set<String> ids : routes.corridorContributorIds)
            overseasContributors.put(new JSONArray(ids));
        root.put("corridorContributorIds", overseasContributors);
        putRouteArrays(root,"ferries",routes.ferrySections);
        JSONArray localRoads = new JSONArray();
        for (LocalRoadCoverage.Section section : routes.localRoadSections) localRoads.put(section.encode());
        root.put("localRoads", localRoads);
        putRouteArrays(root, "motorways", routes.motorwaySections);
        putRouteArrays(root, "incompleteMotorways", routes.incompleteMotorwaySections);
        putRouteArrays(root, "coveredMotorways", routes.coveredMotorwaySections);
        putRouteArrays(root, "incompleteARoads", routes.incompleteARoadSections);
        putRouteArrays(root, "coveredARoads", routes.coveredARoadSections);
        root.put("stations", routes.serviceStations);
        JSONArray visited = new JSONArray();
        for (String id : routes.visitedServiceStationIds) visited.put(id);
        root.put("visited", visited);
        root.put("matchedJourneys", routes.matchedJourneys);
        root.put("retainedPoints", routes.retainedPoints);
        root.put("motorwayRetainedPoints", routes.motorwayRetainedPoints);
        root.put("incompleteMotorwayPoints", routes.incompleteMotorwayPoints);
        root.put("coveredMotorwayPoints", routes.coveredMotorwayPoints);
        root.put("incompleteARoadPoints", routes.incompleteARoadPoints);
        root.put("coveredARoadPoints", routes.coveredARoadPoints);
        root.put("simplified", routes.simplified);
        root.put("localCoverageDegraded", routes.localCoverageDegraded);
        root.put("localCoverageResourceDegraded", routes.localCoverageResourceDegraded);
        root.put("internationalCoverageIncomplete", routes.internationalCoverageIncomplete);
        root.put("footFallbackIncomplete", routes.footFallbackIncomplete);
        root.put("footResidualIndices", new JSONArray(routes.footResidualIndices));
        root.put("localReferenceAvailable", routes.localReferenceAvailable);
        JSONObject percentages = new JSONObject();
        for (Map.Entry<String, Double> entry : routes.roadPercentages.entrySet())
            percentages.put(entry.getKey(), entry.getValue());
        root.put("percentages", percentages);
        JSONArray incomplete = new JSONArray();
        for (RoadCoverageSegment segment : routes.incompleteRoadSegments) {
            incomplete.put(new JSONObject().put("label", segment.label)
                    .put("coordinates", segment.toJson())
                    .put("completedPercent", segment.completedPercent)
                    .put("travelledMetres", segment.travelledMetres)
                    .put("journeyCount", segment.journeyCount)
                    .put("distanceMetres", segment.distanceMetres));
        }
        root.put("incompleteRoadSegments", incomplete);
        return root;
    }

    private MapRoutes mapRoutesFromCache(JSONObject root) throws Exception {
        MapRoutes routes = new MapRoutes();
        if (!root.has("sections") || !root.has("stations")
                || !root.has("localCoverageDegraded")
                || !root.has("localCoverageResourceDegraded")) return null;
        getRouteArrays(root, "sections", routes.sections);
        JSONArray overseasContributors = root.optJSONArray("corridorContributorIds");
        if (overseasContributors != null) for (int i = 0; i < overseasContributors.length(); i++) {
            JSONArray ids = overseasContributors.optJSONArray(i);
            Set<String> sourceIds = new HashSet<>();
            if (ids != null) for (int j = 0; j < ids.length(); j++) {
                String id = ids.optString(j, "");
                if (!id.isEmpty()) sourceIds.add(id);
            }
            routes.corridorContributorIds.add(sourceIds);
        }
        if (!MatchedCorridorAccumulator.coherent(
                routes.sections, routes.corridorContributorIds, routes.footResidualIndices)) return null;
        getRouteArrays(root,"ferries",routes.ferrySections);
        for (JSONArray ferry : routes.ferrySections) routes.ferryPoints += ferry.length();
        JSONArray localRoads = root.getJSONArray("localRoads");
        for (int i = 0; i < localRoads.length(); i++)
            routes.addLocalRoad(LocalRoadCoverage.Section.decode(localRoads.getJSONObject(i)));
        getRouteArrays(root, "motorways", routes.motorwaySections);
        getRouteArrays(root, "incompleteMotorways", routes.incompleteMotorwaySections);
        getRouteArrays(root, "coveredMotorways", routes.coveredMotorwaySections);
        getRouteArrays(root, "incompleteARoads", routes.incompleteARoadSections);
        getRouteArrays(root, "coveredARoads", routes.coveredARoadSections);
        routes.serviceStations = root.optJSONArray("stations");
        if (routes.serviceStations == null) routes.serviceStations = new JSONArray();
        JSONArray visited = root.optJSONArray("visited");
        if (visited != null)
            for (int i = 0; i < visited.length(); i++)
                routes.visitedServiceStationIds.add(visited.optString(i));
        routes.matchedJourneys = root.optInt("matchedJourneys");
        routes.retainedPoints = root.optInt("retainedPoints");
        routes.motorwayRetainedPoints = root.optInt("motorwayRetainedPoints");
        routes.incompleteMotorwayPoints = root.optInt("incompleteMotorwayPoints");
        routes.coveredMotorwayPoints = root.optInt("coveredMotorwayPoints");
        routes.incompleteARoadPoints = root.optInt("incompleteARoadPoints");
        routes.coveredARoadPoints = root.optInt("coveredARoadPoints");
        routes.simplified = root.optBoolean("simplified");
        routes.localCoverageDegraded = root.optBoolean("localCoverageDegraded");
        routes.localCoverageResourceDegraded = root.optBoolean("localCoverageResourceDegraded");
        routes.internationalCoverageIncomplete = root.optBoolean("internationalCoverageIncomplete", false);
        routes.footFallbackIncomplete = root.optBoolean("footFallbackIncomplete", false);
        JSONArray footIndices = root.optJSONArray("footResidualIndices");
        if (footIndices != null) for (int i = 0; i < footIndices.length(); i++) {
            int idx = footIndices.optInt(i, -1);
            if (idx < 0 || idx >= routes.sections.size()) return null;
            routes.footResidualIndices.add(idx);
        }
        if (!MatchedCorridorAccumulator.coherent(
                routes.sections, routes.corridorContributorIds, routes.footResidualIndices)) return null;
        routes.localReferenceAvailable = root.optBoolean("localReferenceAvailable", false);
        JSONObject percentages = root.optJSONObject("percentages");
        if (percentages != null) {
            java.util.Iterator<String> keys = percentages.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                routes.roadPercentages.put(key, percentages.optDouble(key));
            }
        }
        JSONArray incomplete = root.optJSONArray("incompleteRoadSegments");
        if (incomplete != null) {
            for (int i = 0; i < incomplete.length(); i++) {
                JSONObject item = incomplete.optJSONObject(i);
                JSONArray coordinates = item == null ? null : item.optJSONArray("coordinates");
                if (item == null || coordinates == null) continue;
                RoadCoverageSegment segment = new RoadCoverageSegment(item.optString("label"),
                        coordinates, item.optDouble("completedPercent"),
                        item.optDouble("travelledMetres"), item.optInt("journeyCount"));
                segment.distanceMetres = item.optDouble("distanceMetres", Double.MAX_VALUE);
                routes.incompleteRoadSegments.add(segment);
            }
        }
        return routes;
    }

    private void putRouteArrays(JSONObject root, String name, List<JSONArray> values)
            throws Exception {
        JSONArray array = new JSONArray();
        for (JSONArray value : values) array.put(value);
        root.put(name, array);
    }

    private void getRouteArrays(JSONObject root, String name, List<JSONArray> target) {
        JSONArray array = root.optJSONArray(name);
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            JSONArray route = array.optJSONArray(i);
            if (route != null) target.add(route);
        }
    }

    /**
     * No fallback to legacy journey traces: report degraded canonical coverage
     * explicitly, even when motorway/A-road reference geometry is visible.
     */
    static String overviewCoverageMessage(MapRoutes routes, boolean allJourneys) {
        if (routes.extraCovered.held > 0)
            return "Some explored A-road sections could not be shown. See diagnostics.";
        if (routes.extraRemaining.held > 0)
            return "Some unexplored A-road sections could not be shown. See diagnostics.";
        if(routes.footMajorPending>0)return "Walking coverage pending on "+routes.footMajorPending+" road edges · red may change. Limited retries on return.";
        if (routes.labPending>0) return "Walking routes using saved coverage · "+routes.labPending+". Limited retries on return · see diagnostics.";
        if (routes.footFallbackIncomplete)
            return "Walking and running pathway display is partial · saved journeys and verified canonical coverage are preserved.";
        if (routes.internationalCoverageIncomplete)
            return "Some international route sections could not be displayed · see diagnostics.";
        if (routes.localCoverageDegraded)
            return "Cumulative minor-road coverage incomplete · see diagnostics. "
                    + "Saved journeys remain available in the archive.";
        if (routes.localRoadLines.isEmpty() && routes.matchedJourneys > 0)
            return "No cumulative minor-road coverage available yet · saved journeys remain in the archive.";
        if (routes.matchedJourneys == 0 && routes.localRoadLines.isEmpty())
            return allJourneys ? "No mapped coverage yet." : "No coverage matches these filters. Try Reset.";
        return String.format(java.util.Locale.UK, "%,d journeys assessed · cumulative road network%s",
                routes.matchedJourneys, routes.simplified ? " · simplified for performance." : ".");
    }

    static final class MapRoutes {
        final List<JSONArray> sections = new ArrayList<>();
        final Set<Integer> footResidualIndices = new HashSet<>();
        final List<Set<String>> corridorContributorIds = new ArrayList<>();
        final List<JSONArray> ferrySections = new ArrayList<>();
        final List<LocalRoadCoverage.Section> localRoadSections = new ArrayList<>();
        // Keep only compact interval objects in the interactive map. JSON
        // coordinates are generated lazily for replay/compatibility callers.
        final List<LocalRoadCoverage.Line> localRoadSegments = new ArrayList<>();
        final Map<JSONArray, LocalRoadCoverage.Line> localRoadByLine = new java.util.WeakHashMap<>();
        final List<JSONArray> localRoadLines = new java.util.AbstractList<>() {
            @Override public int size() { return localRoadSegments.size(); }
            @Override public JSONArray get(int index) {
                LocalRoadCoverage.Line line = localRoadSegments.get(index);
                JSONArray points = line.points();
                localRoadByLine.put(points, line);
                return points;
            }
        };
        LocalRoadLayer localRoadLayer;
        boolean localReferenceAvailable = true;
        boolean localCoverageDegraded;
        boolean localCoverageResourceDegraded;
        final List<OverseasContinuation> continuations = new ArrayList<>();
        int continuationEdges;
        boolean acceptContinuation(JSONObject projection, String id) {
            if (!projection.optBoolean("truncated", false)) return true;
            if (!projection.has("continuation")) return false;
            for (OverseasContinuation previous : continuations)
                if (previous.journeyId.equals(id)) return true;
            OverseasContinuation part = OverseasContinuation.decode(id,
                    projection.optString("continuation", null), OverseasContinuation.TOTAL - continuationEdges);
            if (part == null) return false;
            if (part.size() > 0) {
                continuations.add(part);
                continuationEdges += part.size();
            }
            return true;
        }
        boolean internationalCoverageIncomplete;
        boolean footFallbackIncomplete;
        long localRoadMillimetres;
        int labSources,labPending,footMajorPending;
        boolean hasFootLinks;

        /** A complete assessment with explicitly held source rows is reusable.
         * Never cache results where resource exhaustion skipped valid coverage. */
        boolean canCacheSnapshot() {
            if (hasFootLinks || extraCovered.used() || extraRemaining.used()) return false;
            return localReferenceAvailable && !localCoverageResourceDegraded
                    && !internationalCoverageIncomplete && continuations.isEmpty();
        }

        /** Reuse exactly the displayed immutable geometry on same-revision tab
         * navigation, even when the visualisation explicitly reports partial
         * coverage. Unlike canCacheSnapshot(), never serialise this result to
         * durable Map snapshot storage. Bound retention and leave 32 MiB heap
         * headroom for the rest of the app. */
        boolean canRetainInteractiveMap(long freeHeadroomBytes) {
            return localReferenceAvailable
                    && snapshotPoints() <= 360_000
                    && freeHeadroomBytes >= 32L * 1024L * 1024L;
        }

        void addLocalRoad(LocalRoadCoverage.Section section) {
            localRoadSections.add(section);
            localRoadMillimetres += section.uniqueMillimetres;
            localRoadSegments.addAll(section.lines);
        }
        int ferryPoints;
        final List<JSONArray> motorwaySections = new ArrayList<>();
        final List<JSONArray> incompleteMotorwaySections = new ArrayList<>();
        final List<JSONArray> coveredMotorwaySections = new ArrayList<>();
        final ARoadDisplayBuffer extraCovered = new ARoadDisplayBuffer(ARoadDisplayBuffer.COVERED_LIMIT);
        final ARoadDisplayBuffer extraRemaining = new ARoadDisplayBuffer(ARoadDisplayBuffer.REMAINING_LIMIT);
        final List<JSONArray> incompleteARoadSections = new ArrayList<>();
        final List<JSONArray> coveredARoadSections = new ArrayList<>();
        JSONArray serviceStations = new JSONArray();
        Set<String> visitedServiceStationIds = new HashSet<>();
        int matchedJourneys;
        long snapshotPoints() {
            long points = (long) retainedPoints + motorwayRetainedPoints + incompleteMotorwayPoints
                    + coveredMotorwayPoints + incompleteARoadPoints + coveredARoadPoints + ferryPoints
                    + 2L * localRoadLines.size() + 2L * continuationEdges
                    + 2L * (extraCovered.edges() + extraRemaining.edges());
            // The disk snapshot encodes tappable coverage lines separately.
            for (RoadCoverageSegment segment : incompleteRoadSegments) points += segment.points.length / 2;
            return points;
        }
        int retainedPoints;
        int motorwayRetainedPoints;
        int incompleteMotorwayPoints;
        int coveredMotorwayPoints;
        int incompleteARoadPoints;
        int coveredARoadPoints;
        boolean simplified;
        final Map<String, Double> roadPercentages = new HashMap<>();
        final List<RoadCoverageSegment> incompleteRoadSegments = new ArrayList<>();
    }

    static final class RoadCoverageSegment {
        final String label;
        final double[] points;
        final double completedPercent;
        final double travelledMetres;
        final int journeyCount;
        double distanceMetres = Double.MAX_VALUE;

        RoadCoverageSegment(String label, JSONArray coordinates, double completedPercent,
                            double travelledMetres, int journeyCount) {
            this.label = label;
            this.points = new double[coordinates.length() * 2];
            for (int i = 0; i < coordinates.length(); i++) {
                JSONArray point = coordinates.optJSONArray(i);
                points[i * 2] = point == null ? Double.NaN : point.optDouble(0);
                points[i * 2 + 1] = point == null ? Double.NaN : point.optDouble(1);
            }
            this.completedPercent = completedPercent;
            this.travelledMetres = travelledMetres;
            this.journeyCount = journeyCount;
        }

        double distanceTo(double latitude, double longitude) {
            double nearest = Double.MAX_VALUE;
            for (int point = 2; point < points.length; point += 2) {
                double distance = pointSegmentDistanceMetres(longitude, latitude,
                        points[point - 2], points[point - 1], points[point], points[point + 1]);
                if (distance < nearest) nearest = distance;
            }
            return nearest;
        }

        JSONArray toJson() throws org.json.JSONException {
            JSONArray coordinates = new JSONArray();
            for (int point = 0; point < points.length; point += 2) {
                JSONArray pair = new JSONArray();
                pair.put(Double.isFinite(points[point]) ? points[point] : JSONObject.NULL);
                pair.put(Double.isFinite(points[point + 1]) ? points[point + 1] : JSONObject.NULL);
                coordinates.put(pair);
            }
            return coordinates;
        }

    }
}








