package com.roadprints.capture;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Duration;
import java.time.Instant;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.concurrent.RejectedExecutionException;

public class JourneyListActivity extends Activity {
    private static final int SAVE_JOURNEY_DEBUG = 4102;
    private String pendingDebugJourneyId;
    private static final String API_BASE_URL = "https://uk-road-tracker-api.onrender.com";
    private static final int INITIAL_JOURNEY_CARDS = 12;
    private static final int ADDITIONAL_JOURNEY_CARDS = 40;
    private static final Object SUMMARY_CACHE_LOCK = new Object();
    private static List<JSONObject> processJourneySummaries;
    private static long processJourneyRevision = Long.MIN_VALUE;
    private static long processDiscoveryRevision = Long.MIN_VALUE;
    private static Map<String, List<String>> processNewRoadHighlights = Collections.emptyMap();
    private static int savedJourneyScrollY;
    private static int savedJourneyCardLimit = INITIAL_JOURNEY_CARDS;
    private static int savedJourneyFilter;
    private static String savedJourneyStatusFilter = "all";
    private static JourneyDateFilter savedJourneyDateFilter = JourneyDateFilter.all();
    private volatile RailStationCatalog placeStationCatalog;
    private final ExecutorService processor = Executors.newFixedThreadPool(3);
    private final ExecutorService journeyEdits = Executors.newSingleThreadExecutor();
    private final Handler matchObserver = new Handler(Looper.getMainLooper());
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final String[] FILTER_LABELS = JourneyFilters.FILTER_LABELS;
    private static final String[] FILTER_VALUES = JourneyFilters.FILTER_VALUES;

    private LinearLayout journeyList;
    private ScrollView journeyScroll;
    private boolean summariesPartial;
    private View journeyRoot;
    private final NavigationTrace navigation=new NavigationTrace("journeys");
    private final Map<String,View> cardViews=new LinkedHashMap<>();
    private final Map<String,String> cardTokens=new LinkedHashMap<>();
    private TextView count;
    private TextView readinessSummary;
    private boolean launchGrowingAfterLoad;
    private List<JSONObject> journeys;
    private int journeyCardLimit = INITIAL_JOURNEY_CARDS;
    private int refreshGeneration;
    private boolean listActive;
    private long displayedJourneyRevision = Long.MIN_VALUE;
    private long loadingJourneyRevision = Long.MIN_VALUE;
    private final Runnable observeJourneyChanges = new Runnable() {
        @Override public void run() {
            if (!listActive) return;
            long revision = JourneyStore.dataRevision(getApplicationContext());
            if (displayedJourneyRevision != revision && loadingJourneyRevision != revision) {
                savedJourneyScrollY = journeyScroll == null ? 0 : journeyScroll.getScrollY();
                refreshJourneysAsync();
            }
            mainHandler.postDelayed(this, 3000);
        }
    };
    private int activeFilter = 0;
    private String activeJourneyStatusFilter = "all";
    private JourneyDateFilter activeDateFilter = JourneyDateFilter.all();
    private TextView filterSummary;
    private static final String[] STATUS_VALUES = JourneyFilters.STATUS_VALUES;
    private static final String[] STATUS_LABELS = JourneyFilters.STATUS_LABELS;
    private Set<String> recapJourneyIds = Collections.emptySet();
    private Map<String, List<String>> newRoadHighlights = Collections.emptyMap();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) pendingDebugJourneyId = state.getString("debug_journey_id");
        ArrayList<String> recap = getIntent().getStringArrayListExtra("recap_journey_ids");
        if (recap != null) recapJourneyIds = new HashSet<>(recap);
        journeyCardLimit = Math.max(INITIAL_JOURNEY_CARDS, savedJourneyCardLimit);
        activeFilter = savedJourneyFilter;
        activeJourneyStatusFilter = savedJourneyStatusFilter;
        activeDateFilter = savedJourneyDateFilter;
        if (state != null) {
            activeFilter = Math.max(0, Math.min(FILTER_VALUES.length - 1, state.getInt("filter_mode", activeFilter)));
            activeJourneyStatusFilter = state.getString("filter_status", activeJourneyStatusFilter);
            activeDateFilter = JourneyDateFilter.restore(state.getString("filter_date", "all"), state.getString("filter_from"), state.getString("filter_to"));
        }
        if (!recapJourneyIds.isEmpty() && state == null) { activeFilter = 0; activeJourneyStatusFilter = "all"; activeDateFilter = JourneyDateFilter.all(); }
        Window window = getWindow();
        launchGrowingAfterLoad = getIntent().getBooleanExtra("open_growing", false);
        window.setStatusBarColor(0xFF0B1C50);
        window.setNavigationBarColor(0xFF10275D);
        buildScreen();
    }

    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);}

    @Override
    protected void onResume() {
        super.onResume();
        listActive = true;navigation.resume(this);
        String stationJourney=getIntent().getStringExtra("service_journey_id");
        if(stationJourney!=null && !stationJourney.isEmpty()){
            getIntent().removeExtra("service_journey_id");
            loadAndShowDetailsId(stationJourney);
        }
        RailwayTrialWorker.resume(this);
        refreshJourneysAsync();
        mainHandler.removeCallbacks(observeJourneyChanges);
        mainHandler.postDelayed(observeJourneyChanges, 3000);
    }

    @Override
    protected void onPause() {
        RailwayTrialWorker.pause();
        listActive = false;
        mainHandler.removeCallbacks(observeJourneyChanges);
        if (journeyScroll != null) savedJourneyScrollY = journeyScroll.getScrollY();
        savedJourneyCardLimit = journeyCardLimit;
        savedJourneyFilter = activeFilter;
        savedJourneyStatusFilter = activeJourneyStatusFilter;
        savedJourneyDateFilter = activeDateFilter;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        listActive = false;
        mainHandler.removeCallbacks(observeJourneyChanges);
        refreshGeneration++;
        matchObserver.removeCallbacksAndMessages(null);
        processor.shutdownNow();
        journeyEdits.shutdown();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("debug_journey_id", pendingDebugJourneyId);
        state.putInt("filter_mode", activeFilter);
        state.putString("filter_status", activeJourneyStatusFilter);
        state.putString("filter_date", activeDateFilter.preset);
        state.putString("filter_from", activeDateFilter.from == null ? null : activeDateFilter.from.toString());
        state.putString("filter_to", activeDateFilter.to == null ? null : activeDateFilter.to.toString());
        super.onSaveInstanceState(state);
    }

    private void exportJourneyDebug(String journeyId) {
        if (pendingDebugJourneyId != null) return;
        pendingDebugJourneyId = journeyId;
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType("application/json");
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
                .withZone(java.time.ZoneOffset.UTC).format(Instant.now());
        save.putExtra(Intent.EXTRA_TITLE, "roadprints-journey-" + stamp + ".json");
        try {
            startActivityForResult(save, SAVE_JOURNEY_DEBUG);
        } catch (android.content.ActivityNotFoundException error) {
            pendingDebugJourneyId = null;
            Toast.makeText(this, "No file-saving app is available.", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != SAVE_JOURNEY_DEBUG) return;
        String journeyId = pendingDebugJourneyId;
        pendingDebugJourneyId = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null || journeyId == null) return;
        android.net.Uri uri = data.getData();
        android.content.Context app = getApplicationContext();
        Toast.makeText(app, "Saving journey diagnostics…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String message;
            try (OutputStream output = app.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new java.io.IOException("Could not open selected file");
                JourneyDebugExporter.write(app, journeyId, output);
                message = "Journey diagnostics saved.";
            } catch (Exception error) {
                message = "Journey diagnostics could not be saved. Please try again.";
            }
            final String result = message;
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(app, result, Toast.LENGTH_LONG).show());
        }, "journey-debug-export").start();
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B1C50);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(26), dp(18), dp(12));

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        brandRow.setPadding(0, 0, 0, dp(28));
        brandRow.addView(RoadprintsHeader.create(this),
                new LinearLayout.LayoutParams(0, dp(44), 1));

        LinearLayout headingRow = new LinearLayout(this);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        headingRow.setPadding(0, 0, 0, 8);

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        TextView eyebrow = new TextView(this);
        eyebrow.setText("YOUR TRAVEL RECORD");
        eyebrow.setTextSize(13);
        eyebrow.setTypeface(null, android.graphics.Typeface.BOLD);
        eyebrow.setTextColor(0xFF67D5CC);

        TextView title = new TextView(this);
        title.setText("Journeys");
        title.setTextSize(36);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Color.WHITE);

        heading.addView(eyebrow);
        heading.addView(title);

        count = new TextView(this);
        count.setTextSize(22);
        count.setTypeface(null, android.graphics.Typeface.BOLD);
        count.setTextColor(0xFF0B1C50);
        count.setGravity(Gravity.CENTER);
        count.setPadding(22, 14, 22, 14);
        count.setBackground(pill(0xFFF7C450, 0xFFF7C450, 40));
        count.setVisibility(View.GONE);

        headingRow.addView(heading);
        headingRow.addView(count);

        TextView intro = new TextView(this);
        intro.setText("Choose a journey to inspect its route and correct any section that does not belong.");
        intro.setTextSize(16);
        intro.setTextColor(0xFFD3DCED);
        intro.setPadding(0, 8, 0, 12);

        readinessSummary = new TextView(this);
        readinessSummary.setTextSize(12);
        readinessSummary.setTextColor(0xFFB9C5D8);
        readinessSummary.setLineSpacing(0, 1.1f);
        readinessSummary.setPadding(0, 0, 0, dp(8));
        LinearLayout filters = new LinearLayout(this);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout openFilters = new LinearLayout(this);
        openFilters.setGravity(Gravity.CENTER);
        openFilters.setPadding(dp(16), 0, dp(16), 0);
        openFilters.setBackground(roundRect(0xFF233B78, 0xFF46649E, dp(12)));
        openFilters.setTag("journey_filters_open");
        openFilters.setContentDescription("Filter journeys");
        openFilters.setFocusable(true);
        openFilters.setOnClickListener(v -> showJourneyFilters());
        openFilters.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        ImageView filterIcon = RoadprintsIcons.image(this, R.drawable.ic_roadprints_filter, Color.WHITE, "");
        filterIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        openFilters.addView(filterIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView filterLabel = actionButton("FILTER JOURNEYS", 0xFF233B78, Color.WHITE);
        filterLabel.setBackground(null);
        filterLabel.setPadding(0, 0, 0, 0);
        filterLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.leftMargin = dp(8);
        openFilters.addView(filterLabel, labelParams);
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(0, dp(48), 1);
        openParams.rightMargin = dp(8);
        filters.addView(openFilters, openParams);
        TextView reset = actionButton("RESET", 0xFF0B1C50, 0xFFF7C450);
        reset.setOnClickListener(v -> { activeFilter = 0; activeJourneyStatusFilter = "all"; activeDateFilter = JourneyDateFilter.all(); applyJourneyFilters(); });
        filters.addView(reset, new LinearLayout.LayoutParams(dp(72), dp(48)));
        filterSummary = new TextView(this);
        filterSummary.setTextColor(0xFF67D5CC);
        filterSummary.setTextSize(13);
        filterSummary.setPadding(0, dp(8), 0, dp(4));
        filterSummary.setOnClickListener(v -> showJourneyFilters());

        journeyList = new LinearLayout(this);
        journeyList.setOrientation(LinearLayout.VERTICAL);
        journeyList.setPadding(0, dp(18), 0, dp(18));
        journeyList.addView(ScreenLoadingView.create(this, "Preparing your journeys",
                "Your saved journeys will appear here."));

        ScrollView scroll = new ScrollView(this);
        journeyScroll = scroll;
        scroll.addView(journeyList);
        scroll.setFillViewport(true);

        content.addView(brandRow);
        content.addView(headingRow);
        content.addView(intro);
        LinearLayout reviewRow=new LinearLayout(this);
        reviewRow.setGravity(Gravity.CENTER_VERTICAL);
        reviewRow.addView(readinessSummary,new LinearLayout.LayoutParams(0,-2,1));
        TextView matching=actionButton("MATCHING",0xFF0B1C50,0xFF67D5CC);
        matching.setOnClickListener(v->startActivity(new Intent(this,GrowingActivity.class)));
        reviewRow.addView(matching,new LinearLayout.LayoutParams(-2,dp(48)));
        content.addView(reviewRow);
        content.addView(filters);
        content.addView(filterSummary);
        if (!recapJourneyIds.isEmpty()) {
            TextView recapNotice = new TextView(this);
            recapNotice.setText("New recordings · tap to show all journeys");
            recapNotice.setTextColor(0xFF67D5CC);
            recapNotice.setPadding(0, dp(12), 0, dp(12));
            recapNotice.setOnClickListener(view -> {
                recapJourneyIds = Collections.emptySet();
                recapNotice.setVisibility(View.GONE);
                render();
            });
            content.addView(recapNotice);
        }
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        View bottomNavigation = buildBottomNavigation();
        root.addView(GrowingStatusControl.create(this));
        root.addView(bottomNavigation);
        journeyRoot = root;
        setContentView(root);
        applySystemBarInsets(root, content, bottomNavigation);
    }

    private void applySystemBarInsets(View root, View content, View bottomNavigation) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            content.setPadding(dp(18), dp(26) + top, dp(18), dp(12));
            bottomNavigation.setPadding(dp(8), 0, dp(8), bottom);
            LinearLayout.LayoutParams navParams =
                    (LinearLayout.LayoutParams) bottomNavigation.getLayoutParams();
            navParams.height = dp(68) + bottom;
            navParams.bottomMargin = 0;
            bottomNavigation.setLayoutParams(navParams);
            return insets;
        });
        root.requestApplyInsets();
    }

    private View buildBottomNavigation() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        nav.setPadding(dp(8), 0, dp(8), 0);
        nav.setBackgroundColor(0xFF10275D);

        int[] iconResources = {
                R.drawable.ic_nav_map, R.drawable.ic_nav_journeys, R.drawable.ic_nav_progress,
                R.drawable.ic_nav_achievements, R.drawable.ic_nav_collections
        };
        String[] labels = {"Map", "Journeys", "Progress", "Achievements", "Collections"};
        for (int index = 0; index < labels.length; index++) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(4), 0, 0);
            item.setClipChildren(false);

            ImageView icon = new ImageView(this);
            icon.setImageResource(iconResources[index]);
            icon.setContentDescription(labels[index]);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setColorFilter(index == 1 ? 0xFFF7C450 : 0xFFB9C5D8,
                    android.graphics.PorterDuff.Mode.SRC_IN);
            item.addView(icon, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(32)));

            TextView label = new TextView(this);
            label.setText(labels[index]);
            label.setTextSize(10);
            label.setGravity(Gravity.CENTER);
            label.setIncludeFontPadding(false);
            label.setMaxLines(1);
            label.setTextColor(index == 1 ? 0xFFF7C450 : 0xFFB9C5D8);
            item.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(24)));

            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(0, dp(68), 1);
            nav.addView(item, itemParams);
            if (index == 0 || index == 2 || index == 3 || index == 4) {
                final int selected = index;
                item.setClickable(true);
                item.setFocusable(true);
                item.setOnClickListener(v -> {
                    if (selected == 0) {
                        startActivity(new Intent(this, MapActivity.class));
                    } else if (selected == 2) {
                        startActivity(new Intent(this, ProgressActivity.class));
                    } else if (selected == 4) {
                        startActivity(new Intent(this, CollectionsActivity.class));
                    } else {
                        startActivity(new Intent(this, AchievementsActivity.class));
                    }
                    finish();
                });
            }
        }
        return nav;
    }

    private void render() {
        if (journeyList == null || journeys == null) return;
        synchronized(SUMMARY_CACHE_LOCK){if(processDiscoveryRevision==JourneyStore.geometryRevision(this))newRoadHighlights=processNewRoadHighlights;}
        long bindStarted=android.os.SystemClock.elapsedRealtime(),bindCpu=android.os.Debug.threadCpuTimeNanos();
        sortJourneysNewestFirst();
        journeyList.removeAllViews();
        updateFilterStyles();
        int visible = 0;
        int rendered = 0;
        Set<String> visibleIds = new HashSet<>();
        for (JSONObject journey : journeys) {
            if (!shouldShowJourney(journey) || !matchesActiveFilter(journey)) continue;
            visible++;
            if (rendered < journeyCardLimit) {
                String id=journey.optString("journey_id"),token=journey.toString()+String.valueOf(newRoadHighlights.get(id));
                visibleIds.add(id);
                View card=cardViews.get(id);
                if(card==null||!token.equals(cardTokens.get(id))){card=createCard(journey);cardViews.put(id,card);cardTokens.put(id,token);}
                journeyList.addView(card);
                rendered++;
            }
        }
        cardViews.keySet().retainAll(visibleIds);
        cardTokens.keySet().retainAll(visibleIds);
        PerformanceDiagnostics.timing("journeys_bind",android.os.SystemClock.elapsedRealtime()-bindStarted,"visible="+rendered+" total="+visible+" main_cpu_ms="+(android.os.Debug.threadCpuTimeNanos()-bindCpu)/1000000);
        navigation.frame(journeyList,"first_list","visible="+rendered+" total="+visible);
        if(!summariesPartial)navigation.frame(journeyList,"ready","summary_rows="+journeys.size());
        count.setText(String.format(java.util.Locale.UK, "%,d", visible));
        count.setVisibility(View.VISIBLE);
        readinessSummary.setText(summariesPartial?"Recent saved journeys · loading full history…":String.format(java.util.Locale.UK, "Showing: %,d journeys · newest first", visible));
        if(summariesPartial)count.setVisibility(View.GONE);
        if (visible == 0) {
            TextView empty = new TextView(this);
            empty.setText("No journeys match this filter.");
            empty.setTextSize(16);
            empty.setTextColor(0xFFD3DCED);
            empty.setPadding(0, 28, 0, 28);
            journeyList.addView(empty);
        } else if (visible > rendered) {
            Button more = styledModalButton("SHOW MORE JOURNEYS · " + String.format(java.util.Locale.UK, "%,d", visible - rendered)
                    + " REMAINING", 0xFF233B78, Color.WHITE);
            more.setOnClickListener(v -> {
                journeyCardLimit += ADDITIONAL_JOURNEY_CARDS;
                render();
            });
            journeyList.addView(more);
        }
    }

    /** Prepares only compact rows; Map uses these before scheduling route geometry. */
    static List<JSONObject> preloadSummaries(android.content.Context context, long revision) throws Exception {
        synchronized (SUMMARY_CACHE_LOCK) {
            if (processJourneySummaries != null && processJourneyRevision == revision)
                return new ArrayList<>(processJourneySummaries);
        }
        JSONObject saved = PersistentScreenCache.read(context, "journey-summaries", revision);
        JSONArray rows = saved == null ? null : saved.optJSONArray("rows");
        List<JSONObject> loaded = new ArrayList<>();
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i); if (row != null) loaded.add(row);
            }
        } else {
            loaded = JourneyStore.allSummaries(context);sortForScreen(loaded);
            JSONArray compact = new JSONArray(); for (JSONObject row : loaded) compact.put(row);
            if (JourneyStore.dataRevision(context) == revision)
                ScreenDataLoader.cache(()->{try{if(JourneyStore.dataRevision(context)==revision)PersistentScreenCache.write(context,"journey-summaries",revision,new JSONObject().put("rows",compact));}catch(Exception ignored){}});
        }
        sortForScreen(loaded);
        if (JourneyStore.dataRevision(context) == revision) {
            synchronized (SUMMARY_CACHE_LOCK) {
                processJourneySummaries = new ArrayList<>(loaded);
                processJourneyRevision = revision;
            }
        }
        return loaded;
    }

    private void refreshJourneysAsync() {
        if (journeyList == null) return;
        final android.content.Context appContext = getApplicationContext();
        final long initialRevision = JourneyStore.dataRevision(appContext);
        if(displayedJourneyRevision==initialRevision&&journeys!=null&&journeyList.getChildCount()>0){navigation.frame(journeyList,"first_list","cache=retained");navigation.frame(journeyList,"ready","cache=retained");return;}
        if (loadingJourneyRevision != Long.MIN_VALUE) return;
        final int generation = ++refreshGeneration;
        loadingJourneyRevision = initialRevision;
        List<JSONObject> cached = null;
        synchronized (SUMMARY_CACHE_LOCK) {
            if (processJourneySummaries != null && processJourneyRevision == initialRevision) {
                cached = new ArrayList<>(processJourneySummaries);
            }
        }
        if (cached != null) {
            journeys = cached;
            displayedJourneyRevision = initialRevision;
            loadingJourneyRevision = Long.MIN_VALUE;
            if (launchGrowingAfterLoad) {
                launchGrowingAfterLoad = false;
                startBatchMatch();
            } else {
                render();
                loadNewRoadHighlights(JourneyStore.geometryRevision(this), generation);
                restoreJourneyScroll();
            }
            return;
        }
        final boolean firstDisplay=displayedJourneyRevision==Long.MIN_VALUE&&!launchGrowingAfterLoad;
        ScreenDataLoader.summaries(() -> {
            List<JSONObject> loaded;
            try {
                if(firstDisplay){List<JSONObject> first=JourneyStore.firstSummaries(appContext,12);sortForScreen(first);mainHandler.post(()->{
                    if(listActive&&!isFinishing()&&generation==refreshGeneration){summariesPartial=true;journeys=first;render();}
                });}
                loaded=preloadSummaries(appContext,initialRevision);
            } catch (Exception error) {
                mainHandler.post(() -> {
                    if (isFinishing() || generation != refreshGeneration) return;
                    loadingJourneyRevision = Long.MIN_VALUE;
                    journeyList.removeAllViews();
                    TextView failure = new TextView(this);
                    failure.setText("Journeys could not be loaded. Return and try again.");
                    failure.setTextColor(0xFFD3DCED);
                    failure.setTextSize(16);
                    journeyList.addView(failure);
                });
                return;
            }
            final long resultRevision = JourneyStore.dataRevision(appContext);
            if (resultRevision == initialRevision) {
                synchronized (SUMMARY_CACHE_LOCK) {
                    processJourneySummaries = new ArrayList<>(loaded);
                    processJourneyRevision = resultRevision;
                }
            }
            mainHandler.post(() -> {
                if (isFinishing() || generation != refreshGeneration) return;
                loadingJourneyRevision = Long.MIN_VALUE;
                if (!listActive) return;
                if (JourneyStore.dataRevision(appContext) != initialRevision) {
                    if (listActive) refreshJourneysAsync();
                    return;
                }
                displayedJourneyRevision = initialRevision;
                summariesPartial=false;journeys = loaded;
                if (launchGrowingAfterLoad) {
                    launchGrowingAfterLoad = false;
                    startBatchMatch();
                } else {
                    render();
                    loadNewRoadHighlights(JourneyStore.geometryRevision(this), generation);
                    restoreJourneyScroll();
                }
            });
        });
    }

    private void restoreJourneyScroll() {
        if (journeyScroll != null && savedJourneyScrollY > 0) {
            journeyScroll.post(() -> journeyScroll.scrollTo(0, savedJourneyScrollY));
        }
    }

    private boolean shouldShowJourney(JSONObject journey) {
        String mode = journey.optString("mode", "unknown").trim().toLowerCase();
        // Journeys that cannot be matched because they lack route points add no
        // review value. Keep them in the archive, but omit them from this list.
        if (isRoadMode(mode) || isFootMode(mode) || MatchingCoordinator.isCycle(mode)) {
            return hasEnoughMatchingEvidence(journey);
        }
        return true;
    }

    private boolean matchesActiveFilter(JSONObject journey) {
        if (!recapJourneyIds.isEmpty() && !recapJourneyIds.contains(journey.optString("journey_id"))) return false;
        if (!matchesJourneyStatusFilter(journey)) return false;
        return matchesFilter(journey, activeFilter) && activeDateFilter.matches(journey, java.time.LocalDate.now(), ZoneId.systemDefault());
    }

    private boolean matchesJourneyStatusFilter(JSONObject journey) {
        return matchesJourneyStatusFilter(journey, activeJourneyStatusFilter);
    }

    private boolean matchesJourneyStatusFilter(JSONObject journey, String filter) {
        return JourneyFilters.matchesJourneyStatusFilter(journey, filter);
    }
    private boolean matchesFilter(JSONObject journey, int filterIndex) {
        return JourneyFilters.matchesFilter(journey, filterIndex);
    }

    private static void sortForScreen(List<JSONObject> rows){
        for(JSONObject row:rows)try{row.put("_sort_started",Instant.parse(row.optString("started_at")).toEpochMilli());}catch(Exception invalid){try{row.put("_sort_started",Long.MIN_VALUE);}catch(Exception ignored){}}
        rows.sort((a,b)->Long.compare(b.optLong("_sort_started"),a.optLong("_sort_started")));
    }
    private void sortJourneysNewestFirst() {
        journeys.sort((left, right) -> Long.compare(
                journeyStartMillis(right), journeyStartMillis(left)));
    }

    private long journeyStartMillis(JSONObject journey) {
        try {
            if(journey.has("_sort_started"))return journey.optLong("_sort_started");
            long time=Instant.parse(journey.optString("started_at")).toEpochMilli();journey.put("_sort_started",time);return time;
        } catch (Exception ignored) {
            return Long.MIN_VALUE;
        }
    }

    private void loadNewRoadHighlights(long revision, int generation) {
        if (processor.isShutdown()) return;
        synchronized (SUMMARY_CACHE_LOCK) {
            if (processDiscoveryRevision == revision) {
                newRoadHighlights = processNewRoadHighlights;
                return;
            }
        }
        try {
            processor.execute(() -> {
                if (isDestroyed() || revision != JourneyStore.geometryRevision(getApplicationContext())) return;
                synchronized (SUMMARY_CACHE_LOCK) {
                    if (processDiscoveryRevision == revision) return;
                }
                Map<String, List<String>> highlights = readDiscoveryCache(revision);
                boolean calculated = highlights != null;
                if (highlights == null) {
                    highlights = new LinkedHashMap<>();
                    try {
                        List<JourneyDiscoveryRecord> records = new ArrayList<>();
                        Context app = getApplicationContext();
                        long started = android.os.SystemClock.elapsedRealtime();
                        JourneyStore.prepareArchive(app);
                        try (CompactJourneyCache cache = new CompactJourneyCache(app, "road-discovery-v1")) {
                            for (java.io.File source : JourneyStore.archiveFiles(app)) {
                                if (Thread.currentThread().isInterrupted() || isDestroyed()) return;
                                JSONObject row = cache.get(source, file -> discoveryRow(JourneyStore.mapEvidence(app, file, false)));
                                if (row == null) continue;
                                JSONObject labels = row.getJSONObject("roads");
                                if (labels.length() == 0) continue;
                                Map<String, String> roads = new LinkedHashMap<>();
                                labels.keys().forEachRemaining(key -> roads.put(key, labels.optString(key)));
                                records.add(new JourneyDiscoveryRecord(row.getString("id"), row.getLong("started"), roads));
                            }
                            PerformanceDiagnostics.timing("journey_discovery_archive",
                                    android.os.SystemClock.elapsedRealtime() - started,
                                    "reads=" + cache.reads + " reused=" + cache.hits + " contributors=" + records.size());
                        }
                        records.sort(Comparator.comparingLong(record -> record.startedAt));
                        Set<String> seen = new HashSet<>();
                        for (JourneyDiscoveryRecord record : records) {
                            List<String> fresh = new ArrayList<>();
                            for (Map.Entry<String, String> road : record.roads.entrySet())
                                if (!seen.contains(road.getKey())) fresh.add(road.getValue());
                            if (!fresh.isEmpty()) highlights.put(record.journeyId, fresh);
                            seen.addAll(record.roads.keySet());
                        }
                        calculated = true;
                    } catch (Exception error) {
                        android.util.Log.w("Roadprints",
                                "Journey road highlights could not be calculated", error);
                    }
                }
                final Map<String, List<String>> result = highlights;
                if (calculated && JourneyStore.geometryRevision(getApplicationContext()) == revision) {
                    synchronized (SUMMARY_CACHE_LOCK) {
                        processDiscoveryRevision = revision;
                        processNewRoadHighlights = result;
                    }
                    writeDiscoveryCache(revision, result);
                }
                mainHandler.post(() -> {
                    if (isFinishing() || generation != refreshGeneration) return;
                    if (!newRoadHighlights.equals(result)) {
                        newRoadHighlights = result;
                        render();
                    }
                });
            });
        } catch (RejectedExecutionException ignored) {
            // The activity may be closing while its background queue is shutting down.
        }
    }

    private Map<String, List<String>> readDiscoveryCache(long revision) {
        JSONObject saved = PersistentScreenCache.read(getApplicationContext(),
                "journey-discovery-highlights", revision);
        JSONObject rows = saved == null ? null : saved.optJSONObject("rows");
        if (rows == null) return null;
        Map<String, List<String>> result = new LinkedHashMap<>();
        java.util.Iterator<String> keys = rows.keys();
        while (keys.hasNext()) {
            String journeyId = keys.next();
            JSONArray labels = rows.optJSONArray(journeyId);
            if (labels == null) continue;
            List<String> values = new ArrayList<>();
            for (int i = 0; i < labels.length(); i++) values.add(labels.optString(i));
            result.put(journeyId, values);
        }
        return result;
    }

    private void writeDiscoveryCache(long revision, Map<String, List<String>> highlights) {
        try {
            JSONObject rows = new JSONObject();
            for (Map.Entry<String, List<String>> entry : highlights.entrySet()) {
                JSONArray labels = new JSONArray();
                for (String label : entry.getValue()) labels.put(label);
                rows.put(entry.getKey(), labels);
            }
            PersistentScreenCache.write(getApplicationContext(), "journey-discovery-highlights",
                    revision, new JSONObject().put("rows", rows));
        } catch (Exception error) {
            android.util.Log.w("Roadprints", "Journey highlight cache could not be saved", error);
        }
    }

    private JSONObject discoveryRow(JSONObject journey) throws org.json.JSONException {
        JSONObject roads = new JSONObject();
        String mode = journey.optString("mode", "unknown").toLowerCase(java.util.Locale.ROOT);
        if ("complete".equals(journey.optString("processing_status"))
                && (isRoadMode(mode) || isFootMode(mode) || MatchingCoordinator.isCycle(mode))) {
            for (JSONObject feature : discoveryFeatures(journey)) {
                JSONObject props = feature.optJSONObject("properties");
                if (props == null) continue;
                String refs = props.optString("road_ref", props.optString("ref", ""));
                String name = props.optString("name", props.optString("road_name", "")).trim();
                for (String value : (refs.trim().isEmpty() ? new String[]{""} : refs.split("[;,/]"))) {
                    String ref = value.trim().toUpperCase(java.util.Locale.ROOT);
                    boolean numbered = !ref.isEmpty() && !ref.matches("\\d+(?:[.,]\\d+)?");
                    String label = numbered ? ref : name;
                    if (label.isEmpty() || label.matches("\\d+(?:[.,]\\d+)?")) continue;
                    String key = numbered ? "ref:" + ref : "name:" + label.toLowerCase(java.util.Locale.ROOT);
                    if (!roads.has(key)) roads.put(key, label);
                }
            }
        }
        return new JSONObject().put("id", journey.optString("journey_id"))
                .put("started", journeyStartMillis(journey)).put("roads", roads);
    }

    private List<JSONObject> discoveryFeatures(JSONObject journey) {
        JSONObject result = journey.optJSONObject("processing_result");
        JSONObject roadGeoJson = result == null ? null : result.optJSONObject("road_geojson");
        JSONArray features = roadGeoJson == null ? null : roadGeoJson.optJSONArray("features");
        if (features == null || features.length() == 0) {
            features = new JSONArray();
            appendDiscoveryFeatures(features, result == null ? null : result.optJSONObject("motorway_geojson"));
            appendDiscoveryFeatures(features, result == null ? null : result.optJSONObject("a_road_geojson"));
        }
        List<JSONObject> output = new ArrayList<>();
        for (int index = 0; index < features.length(); index++) {
            JSONObject feature = JourneyCorrectionUtils.retainedRoadFeature(journey, features.optJSONObject(index));
            if (feature != null)
                output.add(feature);
        }
        return output;
    }

    private void appendDiscoveryFeatures(JSONArray target, JSONObject geojson) {
        JSONArray features = geojson == null ? null : geojson.optJSONArray("features");
        if (features == null) return;
        for (int index = 0; index < features.length(); index++) target.put(features.opt(index));
    }

    private static final class JourneyDiscoveryRecord {
        final String journeyId;
        final long startedAt;
        final Map<String, String> roads;
        JourneyDiscoveryRecord(String journeyId, long startedAt, Map<String, String> roads) {
            this.journeyId = journeyId;
            this.startedAt = startedAt;
            this.roads = roads;
        }
    }

    private View createCard(JSONObject journey) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(roundRect(0xFF233B78, 0xFF46649E, dp(18)));
        card.setElevation(dp(2));

        String mode = journey.optString("mode", "unknown");
        double metres = journey.optDouble("distance_meters", 0);
        int points = pointCount(journey);

        JourneyCardHeader shared=new JourneyCardHeader(this,journey);
        LinearLayout details=shared.details;

        TextView evidence = new TextView(this);
        String statusText = journeyStatusText(journey, points);
        evidence.setText(statusText);
        evidence.setTextSize(14);
        evidence.setTextColor(statusText.startsWith("Insufficient")
                || statusText.startsWith("Processing failed")
                || statusText.startsWith("Partially matched")
                || statusText.startsWith("Processed, but no matched route")
                ? 0xFFF7C450 : 0xFF67D5CC);
        evidence.setPadding(0, 16, 0, 16);

        if (!"train".equals(mode)) details.addView(evidence);

        List<String> newRoads = newRoadHighlights.get(journey.optString("journey_id", ""));
        if (newRoads != null && !newRoads.isEmpty()) {
            TextView discoveries = new TextView(this);
            StringBuilder text = new StringBuilder("NEW ROADS · ").append(newRoads.size());
            int shown = Math.min(5, newRoads.size());
            for (int index = 0; index < shown; index++) {
                text.append(index == 0 ? "\n" : "  ·  ").append(newRoads.get(index));
            }
            if (newRoads.size() > shown) text.append("  ·  +").append(newRoads.size() - shown).append(" more");
            discoveries.setText(text.toString());
            discoveries.setTextSize(12);
            discoveries.setTypeface(null, android.graphics.Typeface.BOLD);
            discoveries.setTextColor(0xFFFFD36A);
            discoveries.setPadding(dp(11), dp(9), dp(11), dp(9));
            discoveries.setBackground(roundRect(0x332E5C9B, 0x887CB5EA, dp(10)));
            LinearLayout.LayoutParams discoveryParams = new LinearLayout.LayoutParams(-1, -2);
            discoveryParams.bottomMargin = dp(8);
            details.addView(discoveries, discoveryParams);
        }

        LinearLayout cardContent = new LinearLayout(this);
        cardContent.setOrientation(LinearLayout.HORIZONTAL);
        cardContent.setGravity(Gravity.TOP);
        cardContent.addView(details);

        cardContent.addView(shared.icon);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView inspect = actionButton("VIEW JOURNEY", 0xFF102047, Color.WHITE);
        inspect.setOnClickListener(v -> loadAndShowDetails(journey));
        actions.addView(inspect, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        card.addView(cardContent);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionParams.topMargin = dp(16);
        card.addView(actions, actionParams);
        card.setOnClickListener(v -> loadAndShowDetails(journey));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, dp(16));
        card.setLayoutParams(params);
        return card;
    }

    private int detailRequest;
    private AlertDialog detailsDialog;

    private void loadAndShowDetails(JSONObject summary) {
        loadAndShowDetailsId(summary.optString("journey_id",""));
    }

    private void loadAndShowDetailsId(String journeyId) {
        if (detailsDialog != null && detailsDialog.isShowing()) return;
        final int request = ++detailRequest;
        final NavigationTrace detailsTrace=new NavigationTrace("journey_detail");detailsTrace.resume(this);
        if (journeyId.isEmpty() || journeyId.contains("/") || journeyId.contains("\\")) return;
        processor.execute(() -> {
            JSONObject loaded;
            try {
                loaded = JourneyStore.get(getApplicationContext(), journeyId);
                if (placeStationCatalog == null) {
                    try (InputStreamReader stations = new InputStreamReader(
                            getAssets().open("rail-stations/stations.csv"), StandardCharsets.UTF_8)) {
                        placeStationCatalog = RailStationCatalog.read(stations);
                    } catch (Exception unavailable) { /* Do not invent station identity without reference data. */ }
                }
            } catch (Exception error) {
                loaded = null;
            }
            JSONObject journey = loaded;
            JourneyPreview railPreview = railPreview(journey);
            mainHandler.post(() -> {
                if (!listActive || isFinishing() || request != detailRequest
                        || (detailsDialog != null && detailsDialog.isShowing())) return;
                if (journey == null) {
                    Toast.makeText(this,
                            "This journey could not be loaded. Your saved data is unchanged.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                showDetails(journey, railPreview);detailsTrace.event("ready", "geometry=loaded");
            });
        });
    }

    private TextView actionButton(String text, int background, int foreground) {
        TextView button = new TextView(this);
        button.setText(text.toUpperCase());
        button.setTextSize(13);
        button.setGravity(Gravity.CENTER);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setTextColor(foreground);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(roundRect(background, 0xFF46649E, dp(12)));
        return button;
    }

    private void updateFilterStyles() {
        if (filterSummary != null) filterSummary.setText(FILTER_LABELS[activeFilter] + " · " + statusLabel(activeJourneyStatusFilter) + " · " + activeDateFilter.label());
    }

    private String statusLabel(String value) {
        for (int i = 0; i < STATUS_VALUES.length; i++) if (STATUS_VALUES[i].equals(value)) return STATUS_LABELS[i];
        return STATUS_LABELS[0];
    }

    private void applyJourneyFilters() {
        journeyCardLimit = INITIAL_JOURNEY_CARDS;
        render();
        if (journeyScroll != null) journeyScroll.post(() -> journeyScroll.scrollTo(0, 0));
    }

    private JourneyFilterPanel journeyFilterPanel() {
        List<JSONObject> archive = new ArrayList<>();
        if (journeys != null) for (JSONObject journey : journeys) {
            if (shouldShowJourney(journey) && (recapJourneyIds.isEmpty()
                    || recapJourneyIds.contains(journey.optString("journey_id")))) archive.add(journey);
        }
        return new JourneyFilterPanel(this, archive,
                new JourneyFilters(activeFilter, activeJourneyStatusFilter, activeDateFilter), false, filters -> {
                    activeFilter=filters.mode; activeJourneyStatusFilter=filters.status;
                    activeDateFilter=filters.date; applyJourneyFilters();
                });
    }

    private void showJourneyFilters() { journeyFilterPanel().show(); }

    private GradientDrawable roundRect(int fill, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        drawable.setStroke(1, stroke);
        return drawable;
    }

    private GradientDrawable pill(int fill, int stroke, int radius) {
        return roundRect(fill, stroke, radius);
    }

    private static List<JSONArray> matchedRouteSegments(JSONObject result) {
        List<JSONArray> segments = new ArrayList<>();
        if (result == null) return segments;
        JSONObject geojson = result.optJSONObject("geojson");
        JSONArray features = geojson == null ? null : geojson.optJSONArray("features");
        if (features == null) return segments;
        for (int index = 0; index < features.length(); index++) {
            JSONObject feature = features.optJSONObject(index);
            JSONObject geometry = feature == null ? null : feature.optJSONObject("geometry");
            if (geometry == null) continue;
            String type = geometry.optString("type", "");
            JSONArray coordinates = geometry.optJSONArray("coordinates");
            if ("LineString".equals(type) && coordinates != null
                    && coordinates.length() >= 2) {
                segments.add(coordinates);
            } else if ("MultiLineString".equals(type) && coordinates != null) {
                for (int segmentIndex = 0; segmentIndex < coordinates.length(); segmentIndex++) {
                    JSONArray segment = coordinates.optJSONArray(segmentIndex);
                    if (segment != null && segment.length() >= 2) segments.add(segment);
                }
            }
        }
        return segments;
    }

    static List<JSONArray> matchedRouteSegmentsForDisplay(JSONObject journey) {
        List<JSONArray> routes = matchedRouteSegments(
                journey.optJSONObject("processing_result"));
        JSONObject corrections = journey.optJSONObject("journey_corrections");
        JSONArray removedValues = corrections == null
                ? null : corrections.optJSONArray("removed_matched_segments");
        java.util.Set<Integer> removed = new java.util.HashSet<>();
        if (removedValues != null) {
            for (int index = 0; index < removedValues.length(); index++) {
                int edge = removedValues.optInt(index, -1);
                if (edge >= 0) removed.add(edge);
            }
        }
        if (removed.isEmpty()) return routes;

        List<JSONArray> visible = new ArrayList<>();
        int edgeIndex = 0;
        for (JSONArray route : routes) {
            JSONArray current = null;
            for (int index = 1; index < route.length(); index++, edgeIndex++) {
                if (removed.contains(edgeIndex)) {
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

    static final class JourneyPreview {
        final JSONArray coordinates;
        final List<JSONArray> matches;
        final String legend;
        JourneyPreview(JSONArray coordinates, List<JSONArray> matches, String legend) {
            this.coordinates = coordinates; this.matches = matches; this.legend = legend;
        }
    }

    static boolean retainedEditedMatch(JSONObject journey) {
        JSONObject attempt=journey.optJSONObject("last_match_attempt");
        return attempt!=null&&"retained_manual_edits".equals(attempt.optString("outcome"));
    }

    static JourneyPreview journeyPreview(JSONObject journey) {
        JSONObject geometry = journey.optJSONObject("route_geometry");
        JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
        String mode = journey.optString("mode", "unknown").trim().toLowerCase(java.util.Locale.ROOT);
        if (isPointToPointMode(mode)) return new JourneyPreview(endpointCoordinates(coordinates),
                java.util.Collections.emptyList(), "Point-to-point journey");
        JSONObject result = journey.optJSONObject("processing_result");
        if (!matchedRouteSegments(result).isEmpty()) {
            List<JSONArray> visible = matchedRouteSegmentsForDisplay(journey);
            boolean partial = isPartialMatchResult(result);
            return new JourneyPreview(null, visible, visible.isEmpty() ? "All matched sections removed"
                    : partial ? "Partially matched route · unmatched sections omitted" : "Matched route");
        }
        JSONArray recorded=journey.optJSONArray("recorded_walk_coordinates");
        if(recorded!=null && recorded.length()>=2 && "walking".equals(mode)
                && "validated_walk_before_vehicle".equals(journey.optString("distance_source")))
            return new JourneyPreview(recorded,java.util.Collections.emptyList(),
                    "Recorded walk · vehicle travel excluded · unmatched");
        List<JSONArray> supported=CaptureQualityValidator.displaySections(journey);
        if(supported!=null)return new JourneyPreview(null,supported,
                "Recorded sections · GPS gaps or unreliable fixes omitted");
        return new JourneyPreview(coordinates, java.util.Collections.emptyList(), "Recorded route");
    }

    private void refreshDetailPreview(AlertDialog dialog, JSONObject journey) {
        View root = dialog.getWindow() == null ? null : dialog.getWindow().getDecorView();
        if (root == null) return;
        RoutePreviewView preview = root.findViewWithTag("journey_route_preview");
        TextView legend = root.findViewWithTag("journey_route_legend");
        JourneyPreview route = journeyPreview(journey);
        if (preview != null) preview.setRouteData(route.coordinates, route.matches);
        if (legend != null) legend.setText(route.legend);
        View replayPlay = root.findViewWithTag("journey_replay_play");
        if (replayPlay != null) replayPlay.setVisibility(
                !isPointToPointMode(journey.optString("mode", "")) && hasStoredMatch(journey) && !route.matches.isEmpty()
                        ? View.VISIBLE : View.GONE);
    }

    private JourneyPreview railPreview(JSONObject journey) {
        if (journey == null || !"train".equals(journey.optString("mode"))) return null;
        JSONObject row = RailwayTrialWorker.currentRoute(this, journey.optString("journey_id"));
        try {
            var layer = new RailGeometry.Layer(RailGeometry.MAX_EDGES);
            if (row != null && layer.add(row.optString("track_e6")))
                return new JourneyPreview(null, layer.lines, "Inferred railway route");
            String id=journey.optString("journey_id");
            JSONObject source=journey.optJSONObject("source");
            String type=source==null?"":source.optString("type");
            boolean recorded="android_activity_capture".equals(type);
            if ("timeline_import".equals(type) || (recorded &&
                    TimelineRailSections.missingEndpoint(RailwayTrialWorker.currentAssessment(this,id)))) {
                try (var cache=new CompactJourneyCache(this,TimelineRailSections.CACHE)) {
                    var sections=new TimelineRailSections(getApplicationContext())
                            .sections(cache,JourneyStore.archiveFile(this,id),recorded);
                    if (sections!=null && layer.add(sections.optString("track_e6")))
                        return new JourneyPreview(null, layer.lines, "Partial rail route · display only");
                }
            }
        } catch (Exception invalid) { /* Keep the endpoint preview. */ }
        return null;
    }

    private void stationActions(LinearLayout fields, JSONObject journey) {
        var options=RailVisits.options(journey,placeStationCatalog);
        if(options.isEmpty()) return;
        var store=RailVisits.store(this);
        long revision=JourneyStore.dataRevision(this);
        for(boolean boarding:new boolean[]{true,false}) {
            var end=new ArrayList<RailVisits.Candidate>();
            for(var c:options) if(c.boarding()==boarding) end.add(c);
            if(end.isEmpty()) continue;
            var group=new LinearLayout(this);
            group.setOrientation(LinearLayout.VERTICAL);
            fields.addView(group);
            String key=end.get(0).key();
            class Controls {
                String expected=store.getString(key,null);
                void save(RailVisits.Candidate candidate,boolean confirm,String original) {
                    if(revision!=JourneyStore.dataRevision(JourneyListActivity.this) ||
                            !java.util.Objects.equals(original,store.getString(key,null))) {
                        group.removeAllViews();
                        var warning=new TextView(JourneyListActivity.this);
                        warning.setTextColor(0xFFB9C5D8);
                        warning.setText("Journey changed. Reopen to review.");
                        group.addView(warning);
                        return;
                    }
                    expected=RailVisits.decision(original,candidate,confirm);
                    store.edit().putString(key,expected).apply();
                    render();
                }
                void add(String label,int colour,Runnable onClick) {
                    var action=new TextView(JourneyListActivity.this);
                    action.setTextColor(colour);
                    action.setMinHeight(dp(48));
                    action.setGravity(Gravity.CENTER_VERTICAL);
                    action.setText(label);
                    action.setOnClickListener(v->onClick.run());
                    group.addView(action);
                }
                void render() {
                    group.removeAllViews();
                    String original=expected;
                    boolean selected=end.stream().anyMatch(c->RailVisits.confirmed(store,c));
                    String role=boarding?"boarding":"alighting";
                    for(var c:end) {
                        String station=c.name()+" ("+c.code()+")";
                        if(RailVisits.confirmed(store,c)) {
                            add((boarding?"Boarded at ":"Alighted at ")+station+" · Exclude",
                                    0xFF67D5CC,()->save(c,false,original));
                            continue;
                        }
                        boolean denied=RailVisits.denied(store,c);
                        String label=(denied?"Excluded · ":"")+(selected?"Change "+role+" to ":"Confirm "+role+" at ");
                        add(label+station,0xFF67D5CC,()->RoadprintsDialog.show(JourneyListActivity.this,
                                "Did you "+(boarding?"board":"get off")+" at "+station+"?",
                                "This replaces any other station for this "+role+". Staying on the train does not count.",
                                null,"Confirm",()->save(c,true,original),"Cancel",null));
                        if(!selected && !denied)
                            add("Exclude "+role+" at "+station,0xFFB9C5D8,()->save(c,false,original));
                    }
                }
            }
            new Controls().render();
        }
    }

    private void showDetails(JSONObject journey, JourneyPreview railPreview) {
        JSONObject geometry = journey.optJSONObject("route_geometry");
        JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
        double metres = journey.optDouble("distance_meters", 0);
        int points = coordinates == null ? 0 : coordinates.length();
        List<JSONArray> matchedSegments = matchedRouteSegmentsForDisplay(journey);
        boolean hasMatchedGeometry = !matchedRouteSegments(
                journey.optJSONObject("processing_result")).isEmpty();
        int side = dp(24);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackground(roundRect(0xFF0B1C50, 0xFF46649E, dp(20)));
        container.setClipToOutline(true);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(side, dp(18), side, dp(12));
        TextView modalTitle = new TextView(this);
        modalTitle.setText("View & refine journey");
        modalTitle.setTextSize(23);
        modalTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        modalTitle.setTextColor(Color.WHITE);
        header.addView(modalTitle, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView close = RoadprintsDialog.closeControl(this,null);
        header.addView(close);
        container.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView previewLabel = new TextView(this);
        previewLabel.setText("ROUTE PREVIEW");
        previewLabel.setTextSize(13);
        previewLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        previewLabel.setLetterSpacing(0.06f);
        previewLabel.setTextColor(0xFFD3DCED);
        previewLabel.setPadding(side, dp(8), side, dp(10));
        body.addView(previewLabel);

        // Unresolved trains retain their point-to-point fallback.
        String journeyMode = journey.optString("mode", "unknown").trim().toLowerCase();
        boolean pointToPoint = isPointToPointMode(journeyMode);
        JourneyPreview route = railPreview == null ? journeyPreview(journey) : railPreview;
        if(!pointToPoint&&hasStoredMatch(journey)&&!route.matches.isEmpty())
            DiscoveryReplayCache.request(getApplicationContext(),java.util.Collections.singleton(journey.optString("journey_id")),null);
        RoutePreviewView preview = new RoutePreviewView(this, route.coordinates, route.matches);
        preview.setTag("journey_route_preview");
        FrameLayout previewFrame = new FrameLayout(this);
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        TextView replayPlay = new TextView(this);
        replayPlay.setText("▶");
        replayPlay.setTag("journey_replay_play");
        replayPlay.setTextSize(22);
        replayPlay.setTextColor(0xFF0B1C50);
        replayPlay.setGravity(Gravity.CENTER);
        replayPlay.setBackground(roundRect(0xFFF7C450, 0xFF0B1C50, dp(24)));
        replayPlay.setContentDescription("Replay journey discoveries on the map");
        replayPlay.setClickable(true);
        replayPlay.setFocusable(true);
        replayPlay.setVisibility(!pointToPoint && hasStoredMatch(journey) && !route.matches.isEmpty() ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams playParams = new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.BOTTOM | Gravity.LEFT);
        playParams.setMargins(dp(12), 0, 0, dp(12));
        previewFrame.addView(replayPlay, playParams);
        body.addView(previewFrame, new LinearLayout.LayoutParams(-1, dp(190)));
        TextView routeLegend = new TextView(this);
        routeLegend.setTag("journey_route_legend");
        routeLegend.setText(route.legend);
        routeLegend.setTextSize(11);
        routeLegend.setTextColor(0xFFD3DCED);
        routeLegend.setPadding(side, dp(6), side, dp(2));
        body.addView(routeLegend);

        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(side, dp(18), side, dp(12));
        fields.addView(detailRow("Start", displayTime(journey.optString("started_at"))));
        fields.addView(detailRow("End", displayTime(journey.optString("ended_at"))));
        fields.addView(detailRow("Duration", journeyDuration(journey)));
        boolean railwayEligible = RailwayTrialWorker.eligible(journeyMode);
        LinearLayout distanceRow = (LinearLayout) detailRow("Distance",
                JourneyCardHeader.distanceLabel(this, journey));
        TextView distanceValue = (TextView) distanceRow.getChildAt(1);
        fields.addView(distanceRow);
        String railLabel = TimelineSourceEvidence.railLabel(journey);
        if (railLabel != null) fields.addView(detailRow("Timeline activity", railLabel));
        java.util.function.Consumer<JSONObject> railwayObserver = saved -> {
            if (saved == null || !listActive) return;
            distanceValue.setText(JourneyCardHeader.distanceLabel(this, saved));
            int request = detailRequest;
            processor.execute(() -> {
                JourneyPreview update = railPreview(journey);
                mainHandler.post(() -> {
                    if (!listActive || request != detailRequest || !preview.isAttachedToWindow()) return;
                    JourneyPreview latest = update == null ? journeyPreview(journey) : update;
                    preview.setRouteData(latest.coordinates, latest.matches);
                    routeLegend.setText(latest.legend);
                });
            });
        };
        if (railwayEligible) stationActions(fields, journey);
        if (!railwayEligible) {
            fields.addView(detailRow("GPS route points", DistanceUnits.formatPointCount(points)));
            if (journey.optJSONArray("raw_capture_samples") != null)
                fields.addView(detailRow("Original GPS samples", DistanceUnits.formatPointCount(JourneySizeGuard.rawCount(journey))));
        }
        fields.addView(detailRow("Transport", displayMode(journey.optString("mode", "unknown"))));
        addPlaceReviewFields(fields,journey);

        fields.addView(fieldLabel("Journey name"));
        EditText titleInput = new EditText(this);
        titleInput.setHint("Name this journey");
        titleInput.setText(journey.optString("title", ""));
        titleInput.setTextSize(16);
        titleInput.setSingleLine(true);
        titleInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        titleInput.setTextColor(Color.WHITE);
        titleInput.setHintTextColor(0xFFB9C5D8);
        titleInput.setBackground(roundRect(0xFF142957, 0xFF7188B8, dp(10)));
        titleInput.setPadding(dp(14), dp(8), dp(14), dp(8));
        titleInput.setMinHeight(dp(52));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inputParams.topMargin = dp(8);
        fields.addView(titleInput, inputParams);

        TextView transportLabel = fieldLabel("Transport type");
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(16);
        fields.addView(transportLabel, labelParams);

        String[] transportModes = {"driving", "walking", "cycling", "bus",
                "train", "plane", "ferry", "running", "unknown"};
        String[] transportLabels = {"Driving", "On foot", "Cycling", "Bus",
                "Train", "Plane", "Ferry", "Running", "Unknown"};
        Spinner transport = new Spinner(this);
        ArrayAdapter<String> transportAdapter = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, transportLabels) {
            @Override
            public View getView(int position, View convertView, android.view.ViewGroup parent) {
                return styleTransportText(super.getView(position, convertView, parent), false);
            }

            @Override
            public View getDropDownView(
                    int position, View convertView, android.view.ViewGroup parent) {
                return styleTransportText(
                        super.getDropDownView(position, convertView, parent), true);
            }

            private View styleTransportText(View view, boolean dropdown) {
                TextView text = (TextView) view;
                text.setTextColor(Color.WHITE);
                text.setTextSize(16);
                if (dropdown) {
                    text.setBackgroundColor(0xFF142957);
                    text.setPadding(dp(16), dp(12), dp(16), dp(12));
                } else {
                    text.setGravity(Gravity.CENTER_VERTICAL);
                    text.setPadding(dp(10), 0, dp(10), 0);
                }
                return text;
            }
        };
        transport.setAdapter(transportAdapter);
        String currentMode = journey.optString("mode", "unknown");
        boolean matchedTransport = false;
        for (int index = 0; index < transportModes.length; index++) {
            if (transportModes[index].equals(currentMode)) {
                transport.setSelection(index);
                matchedTransport = true;
                break;
            }
        }
        if (!matchedTransport && JourneyFilters.isUnknownMode(currentMode)) {
            transport.setSelection(transportModes.length - 1);
        }
        final String[] savedTitle = {titleInput.getText().toString().trim()};
        final String[] savedMode = {transportModes[transport.getSelectedItemPosition()]};
        transport.setBackground(roundRect(0xFF142957, 0xFF7188B8, dp(10)));
        transport.setPopupBackgroundDrawable(roundRect(0xFF142957, 0xFF7188B8, dp(10)));
        transport.setDropDownVerticalOffset(dp(4));
        transport.setPadding(dp(10), 0, dp(10), 0);
        transport.setMinimumHeight(dp(52));
        LinearLayout.LayoutParams transportParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        transportParams.topMargin = dp(8);
        fields.addView(transport, transportParams);

        String processingStatus = journey.optString("processing_status", "pending");
        String mode = journey.optString("mode", "unknown");
        boolean footMode = isFootMode(mode);
        boolean processableMode = footMode || isRoadMode(mode) || MatchingCoordinator.isCycle(mode);
        boolean enoughEvidence = hasEnoughMatchingEvidence(journey);
        TextView status = new TextView(this);
        String statusText;
        int statusColor;
        if ("train".equals(mode)) {
            statusText = "";
            statusColor = 0xFF67D5CC;
        } else if ("unknown".equals(mode)
                && "required".equals(journey.optString("transport_confirmation"))) {
            statusText = "Confirm the transport type before matching this journey";
            statusColor = 0xFFF7C450;
        } else if (!processableMode) {
            statusText = "No route matching required for this transport type";
            statusColor = 0xFFB9C5D8;
        } else if (WalkingMatchOutcome.label(journey)!=null) {
            statusText=WalkingMatchOutcome.label(journey)+". Original trace and distance preserved.";
            statusColor=0xFF67D5CC;
        } else if (!enoughEvidence) {
            statusText = isRoadMode(mode)
                    ? "Insufficient Timeline points for reliable road matching"
                    : "Not enough GPS evidence to match this journey";
            statusColor = 0xFFF7C450;
        } else if (retainedEditedMatch(journey)) {
            statusText = "New match not applied · your edited route is preserved. Review saved section edits before rematching.";
            statusColor = 0xFFF7C450;
        } else if ("complete".equals(processingStatus) && hasMatchedGeometry) {
            boolean partial = isPartialMatchResult(journey.optJSONObject("processing_result"))
                    || journey.optJSONObject("processing_result").optBoolean("timeline_partial_match", false);
            statusText = partial ? (journey.optJSONObject("processing_result").optBoolean("capture_partial_match", false)
                    ? "Partially matched · only validated sections count. Original recording preserved."
                    : journey.optJSONObject("processing_result").optBoolean("timeline_partial_match", false)
                    ? "Partially matched · Timeline data is incomplete or inconsistent. Only matched sections count."
                    : journey.optJSONObject("processing_result").optBoolean("endpoint_partial_match", false)
                    ? "Road portion matched · start/end GPS samples remain unmatched"
                    : "Partial match · some route sections were not matched")
                    : "✓  Processed · matched route available";
            statusColor = partial ? 0xFFF7C450 : 0xFF8BE0B1;
        } else if ("complete".equals(processingStatus)) {
            statusText = "No matched route is available · retry matching from this journey";
            statusColor = 0xFFF7C450;
        } else if ("processing".equals(processingStatus)) {
            statusText = "Matching in progress…";
            statusColor = 0xFFF7C450;
        } else if ("failed".equals(processingStatus)) {
            JSONObject recordingQuality = journey.optJSONObject("recording_quality");
            statusText = recordingQuality != null && !recordingQuality.optBoolean("resolved", true)
                    ? "Recording quality issue · GPS gap or unreliable fixes. Original recording preserved."
                    : "Matching failed · retry from this journey";
            statusColor = 0xFFF7C450;
        } else {
            statusText = "Ready to match from this journey";
            statusColor = 0xFFB9C5D8;
        }
        status.setText(statusText);
        status.setTextSize(14);
        status.setTypeface(null, android.graphics.Typeface.BOLD);
        status.setTextColor(statusColor);
        status.setPadding(0, dp(18), 0, dp(8));
        status.setVisibility(railwayEligible ? View.GONE : View.VISIBLE);
        fields.addView(status);
        body.addView(fields);
        scroll.addView(body);
        container.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        final AlertDialog[] dialogRef = new AlertDialog[1];
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setPadding(side, dp(12), side, dp(8));
        Button saveChanges = styledModalButton("SAVE CHANGES", 0xFFF7C450, 0xFF0B1C50);
        final boolean[] saving = {false};
        Runnable updateSaveState = () -> {
            boolean changed = !saving[0] && (!titleInput.getText().toString().trim().equals(savedTitle[0])
                    || !transportModes[transport.getSelectedItemPosition()].equals(savedMode[0]));
            saveChanges.setEnabled(changed);
            saveChanges.setAlpha(changed ? 1f : 0.48f);
        };
        Consumer<Runnable> saveEdits = afterSave -> {
            if (saving[0]) return;
            String updatedTitle = titleInput.getText().toString().trim();
            String updatedMode = transportModes[transport.getSelectedItemPosition()];
            String changedMode = updatedMode.equals(savedMode[0]) ? null : updatedMode;
            if (JourneySizeGuard.requiresReview(journey) && changedMode != null) {
                status.setText(JourneySizeGuard.message(journey));
                return;
            }
            saving[0] = true;
            titleInput.setEnabled(false);
            transport.setEnabled(false);
            updateSaveState.run();
            String journeyId = journey.optString("journey_id");
            journeyEdits.execute(() -> {
                try {
                    JourneyStore.updateDetails(getApplicationContext(), journeyId, updatedTitle, changedMode);
                } catch (RuntimeException failed) {
                    mainHandler.post(() -> {
                        if (isDestroyed()) return;
                        saving[0] = false;
                        titleInput.setEnabled(true);
                        transport.setEnabled(true);
                        status.setText("Could not save journey changes. Please try again.");
                        updateSaveState.run();
                    });
                    return;
                }
                mainHandler.post(() -> {
                    if (isDestroyed()) return;
                    saving[0] = false;
                    titleInput.setEnabled(true);
                    transport.setEnabled(true);
                    try {
                        journey.put("title", updatedTitle);
                        journey.put("mode", updatedMode);
                    } catch (org.json.JSONException ignored) { }
                    savedTitle[0] = updatedTitle;
                    savedMode[0] = updatedMode;
                    refreshJourneysAsync();
                    updateSaveState.run();
                    Toast.makeText(this, "Journey updated", Toast.LENGTH_SHORT).show();
                    if (afterSave != null && dialogRef[0] != null && dialogRef[0].isShowing()) afterSave.run();
                });
            });
        };
        titleInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateSaveState.run();
            }
            @Override public void afterTextChanged(Editable text) { }
        });
        transport.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(
                    AdapterView<?> parent, View view, int position, long id) {
                updateSaveState.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {
                updateSaveState.run();
            }
        });
        updateSaveState.run();
        saveChanges.setOnClickListener(v -> saveEdits.accept(null));
        replayPlay.setOnClickListener(v -> requestCloseWithUnsavedChanges(
                dialogRef[0], hasUnsavedChanges(titleInput, transport,
                        transportModes, savedTitle[0], savedMode[0]),
                saveEdits, () -> startActivity(JourneyReplayActivity.replayIntent(this, journey))));
        actions.addView(saveChanges, actionLayoutParams());

        LinearLayout.LayoutParams secondaryParams = actionLayoutParams();
        secondaryParams.topMargin = dp(8);
        Button matchJourney = null;
        if(JourneySizeGuard.requiresReview(journey)) {
            Button review=styledModalButton("EXPORT RECORDING FOR SAFE REVIEW",0xFFF7C450,0xFF0B1C50);
            review.setTag("journey_oversized_review");
            review.setOnClickListener(v -> new RoadprintsDialog.Builder(this)
                    .setTitle("Review original recording").setMessage(JourneySizeGuard.message(journey))
                    .setNegativeButton("Close",null).setPositiveButton("Export original",(d,w)->exportJourneyDebug(journey.optString("journey_id"))).show());
            actions.addView(review,secondaryParams);
        }
        if (processableMode && enoughEvidence && !JourneySizeGuard.requiresReview(journey)) {
            boolean matched = "complete".equals(processingStatus) && hasMatchedGeometry;
            boolean matching = "processing".equals(processingStatus);
            String actionText = matched ? "VIEW & EDIT ON MAP"
                    : matching ? "MATCHING…"
                    : "failed".equals(processingStatus) || "complete".equals(processingStatus)
                        ? "RETRY MATCHING" : "MATCH JOURNEY";
            matchJourney = styledModalButton(actionText,
                    matched ? 0xFF233B78 : 0xFFF7C450,
                    matched ? Color.WHITE : 0xFF0B1C50);
            matchJourney.setEnabled(!matching);
            matchJourney.setAlpha(matching ? 0.62f : 1f);
            Button journeyAction = matchJourney;
            if (matched) {
                journeyAction.setOnClickListener(v -> requestCloseWithUnsavedChanges(
                        dialogRef[0], hasUnsavedChanges(titleInput, transport,
                                transportModes, savedTitle[0], savedMode[0]),
                        saveEdits, () -> showMatchedRefinement(journey, dialogRef)));
            } else if (!matching) {
                journeyAction.setOnClickListener(v -> requestCloseWithUnsavedChanges(
                        dialogRef[0], hasUnsavedChanges(titleInput, transport,
                                transportModes, savedTitle[0], savedMode[0]),
                        saveEdits, () -> startSingleJourneyMatch(
                                journey, journeyAction, status, dialogRef,
                                titleInput, transport, transportModes, savedTitle, savedMode, saveEdits)));
            }
            actions.addView(journeyAction, secondaryParams);
            if (matched) {
                Button rematch = styledModalButton("REMATCH JOURNEY", 0xFFF7C450, 0xFF0B1C50);
                LinearLayout.LayoutParams rematchParams = actionLayoutParams();
                rematchParams.topMargin = dp(8);
                rematch.setOnClickListener(v -> requestCloseWithUnsavedChanges(
                        dialogRef[0], hasUnsavedChanges(titleInput, transport,
                                transportModes, savedTitle[0], savedMode[0]),
                        saveEdits, () -> startSingleJourneyMatch(
                                journey, rematch, status, dialogRef,
                                titleInput, transport, transportModes, savedTitle, savedMode,
                                saveEdits, true)));
                actions.addView(rematch, rematchParams);
            }
        }

        if(FerryJourneyEvidence.reviewAvailable(journey)) {
            Button ferryReview=styledModalButton(FerryJourneyEvidence.restorable(journey)?"RESTORE ORIGINAL RECORDING":"REVIEW FERRY SPLIT",0xFFF7C450,0xFF0B1C50);
            ferryReview.setOnClickListener(v->requestCloseWithUnsavedChanges(
                    dialogRef[0],hasUnsavedChanges(titleInput,transport,transportModes,savedTitle[0],savedMode[0]),
                    saveEdits,()->processor.execute(()->{
                try {
                    JSONObject current=JourneyStore.get(this,journey.optString("journey_id"));
                    if(current==null)return;
                    boolean restore=FerryJourneyEvidence.restorable(current);
                    FerryJourneyEvidence.Review review=FerryJourneyEvidence.inspect(current.optJSONArray("capture_route_samples"));
                    String message=restore?"Restore the preserved original recording and remove the derived sections? Any edits to those derived sections will also be removed.":review.reason;
                    if(!restore&&review.canSplit()) {
                        JSONArray samples=current.getJSONArray("capture_route_samples");
                        message+="\n\nFerry section: "+java.time.Instant.ofEpochMilli(samples.getJSONArray(review.start).getLong(3))
                                +" to "+java.time.Instant.ofEpochMilli(samples.getJSONArray(review.end).getLong(3))
                                +" (UTC). These are measured terminal transitions; exact berth times are uncertain. Original evidence is retained. Road sections will need transport confirmation.";
                    }
                    final String text=message;
                    runOnUiThread(()->{
                        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Review ferry evidence").setMessage(text).setNegativeButton("Close",null);
                        if(restore||review.canSplit())builder.setPositiveButton(restore?"Restore":"Split recording",(d,w)->processor.execute(()->{
                            try {
                                if(restore)FerryJourneyRecovery.restore(this,current.getString("journey_id"));
                                else FerryJourneyRecovery.split(this,current.getString("journey_id"),current.optInt("revision"));
                                runOnUiThread(()->{if(dialogRef[0]!=null)dialogRef[0].dismiss();recreate();});
                            }catch(Exception error){runOnUiThread(()->Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show());}
                        }));
                        builder.show();
                    });
                }catch(Exception error){runOnUiThread(()->Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show());}
            })));
            ferryReview.setTag("journey_ferry_review");
            actions.addView(ferryReview,actionLayoutParams());
        }

        TextView delete = new TextView(this);
        delete.setText("Delete Journey");
        delete.setTextSize(14);
        delete.setTextColor(0xFFFF8A8A);
        delete.setGravity(Gravity.CENTER);
        delete.setPadding(dp(12), dp(14), dp(12), dp(8));
        delete.setOnClickListener(v -> confirmDelete(journey));
        LinearLayout supplemental = new LinearLayout(this);
        supplemental.setGravity(Gravity.CENTER);
        TextView debug = new TextView(this);
        debug.setText("Debug Journey");
        debug.setTextSize(14);
        debug.setTextColor(0xFFD3DCED);
        debug.setGravity(Gravity.CENTER);
        debug.setPadding(dp(12), dp(14), dp(12), dp(8));
        debug.setOnClickListener(v -> exportJourneyDebug(journey.optString("journey_id")));
        supplemental.addView(debug);
        actions.addView(supplemental, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        actions.addView(delete,new LinearLayout.LayoutParams(-1,-2));
        container.addView(actions);

        close.setOnClickListener(v -> requestCloseWithUnsavedChanges(
                dialogRef[0], hasUnsavedChanges(titleInput, transport,
                        transportModes, savedTitle[0], savedMode[0]),
                saveEdits, () -> {
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                }));
        AlertDialog dialog = new RoadprintsDialog.Builder(this).setView(container).create();
        dialogRef[0] = dialog;
        detailsDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (detailsDialog == dialog) {
                matchObserver.removeCallbacksAndMessages(null);
                detailsDialog = null;
            }
            if (railwayEligible) RailwayTrialWorker.removeObserver(railwayObserver);
            NavigationTrace back = new NavigationTrace("journey_return");
            back.resume(this);
            back.frame(journeyList, "first_list", "cache=retained");
        });
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnKeyListener((dialogInterface, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    requestCloseWithUnsavedChanges(
                            dialog,
                            hasUnsavedChanges(titleInput, transport, transportModes,
                                    savedTitle[0], savedMode[0]),
                            saveEdits, dialog::dismiss);
                }
                return true;
            }
            return false;
        });
        dialog.setOnShowListener(ignored -> {
            Window dialogWindow = dialog.getWindow();
            if (dialogWindow != null) {
                dialogWindow.setBackgroundDrawableResource(android.R.color.transparent);
                dialogWindow.setStatusBarColor(0xFF071337);
                dialogWindow.setNavigationBarColor(0xFF071337);
                dialogWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                dialogWindow.setLayout(
                        (int) (getResources().getDisplayMetrics().widthPixels * 0.94f),
                        (int) (getResources().getDisplayMetrics().heightPixels * 0.84f));
            }
        });
        dialog.show();
        if (railwayEligible) RailwayTrialWorker.observe(this, journey.optString("journey_id"), railwayObserver,
                message -> {
                    status.setText(message);
                    status.setVisibility(message == null ? View.GONE : View.VISIBLE);
                });
        if (matchJourney != null
                && "processing".equals(journey.optString("processing_status"))) {
            watchSingleJourneyMatch(journey, matchJourney, status, dialogRef,
                    titleInput, transport, transportModes, savedTitle, savedMode, saveEdits, false);
        }
    }

    private void addPlaceReviewFields(LinearLayout fields,JSONObject journey) {
        JSONArray stops=journey.optJSONArray("stops");if(stops==null||stops.length()==0)return;
        boolean headingAdded=false;
        for(int i=0;i<stops.length();i++) {
            JSONObject stop=stops.optJSONObject(i);if(stop==null||stop.optString("id").isEmpty())continue;
            if(!StationPlaceEvidence.reviewable(stop,placeStationCatalog))continue;
            if(!headingAdded){fields.addView(fieldLabel("Journey places"));headingAdded=true;}
            TextView review=new TextView(this);
            review.setTextColor(0xFF67D5CC);review.setTextSize(15);review.setPadding(0,dp(12),0,dp(12));
            review.setTag("review_place_"+stop.optString("role"));
            updatePlaceLabel(review,stop);
            review.setOnClickListener(v->showPlaceReview(journey.optString("journey_id"),stop,review));
            fields.addView(review);
        }
    }
    private void updatePlaceLabel(TextView view,JSONObject stop) {
        String classification=stop.optString("classification","estimated");
        String status="confirmed".equals(classification)?"confirmed": "supported".equals(classification)?"suggested":
                "rejected".equals(classification)?"not a stop":"estimated";
        view.setText(("departure".equals(stop.optString("role"))?"From: ":"To: ")+StationPlaceEvidence.label(stop,placeStationCatalog)
                +" · "+status+"\nTap to confirm or correct");
    }
    private void showPlaceReview(String journeyId,JSONObject stop,TextView label) {
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.addView(fieldLabel("Place name"));
        EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Place name");
        name.setText("estimated".equals(stop.optString("kind"))&&"Estimated stop".equals(stop.optString("name"))
                ?"":StationPlaceEvidence.label(stop,placeStationCatalog));
        name.setTextColor(Color.WHITE);name.setHintTextColor(0xFFB9C5D8);name.setTextSize(16);
        name.setBackground(roundRect(0xFF142957,0xFF7188B8,dp(10)));
        name.setPadding(dp(14),dp(10),dp(14),dp(10));name.setMinHeight(dp(52));
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        form.addView(name);
        TextView note=new TextView(this);
        note.setText("Confirm or correct this "+("departure".equals(stop.optString("role"))?"departure":"arrival")
                +" place, or mark it as not a stop. Your original recording remains saved.");
        note.setTextColor(0xFFB9C5D8);note.setTextSize(15);note.setPadding(0,dp(12),0,0);form.addView(note);
        AlertDialog[] dialogRef=new AlertDialog[1];
        dialogRef[0]=RoadprintsDialog.show(this,"Review journey place",null,form,"CONFIRM PLACE",()->{
            if(name.getText().toString().trim().isEmpty()){name.setError("Enter a place name");return;}
            savePlaceReview(journeyId,stop,name.getText().toString(),true,label,dialogRef[0]);
        },"NOT A STOP",()->savePlaceReview(journeyId,stop,"",false,label,dialogRef[0]),false);
    }
    private void setPlaceReviewActionsEnabled(AlertDialog dialog,boolean enabled) {
        if(dialog.getWindow()==null)return;
        for(String tag:new String[]{"roadprints_dialog_primary","roadprints_dialog_secondary"}) {
            View action=dialog.getWindow().getDecorView().findViewWithTag(tag);
            if(action!=null){action.setEnabled(enabled);action.setAlpha(enabled?1f:.5f);}
        }
    }
    private void savePlaceReview(String journeyId,JSONObject stop,String name,boolean confirmed,TextView label,AlertDialog dialog) {
        setPlaceReviewActionsEnabled(dialog,false);
        new Thread(()->{
            try {
                JourneyStore.reviewStop(getApplicationContext(),journeyId,stop.optString("id"),name,confirmed);
                JSONObject latest=JourneyStore.get(getApplicationContext(),journeyId);
                JSONArray stops=latest==null?null:latest.optJSONArray("stops");JSONObject reviewed=null;
                if(stops!=null)for(int i=0;i<stops.length();i++){JSONObject candidate=stops.optJSONObject(i);
                    if(candidate!=null&&stop.optString("id").equals(candidate.optString("id")))reviewed=candidate;}
                JSONObject result=reviewed;
                runOnUiThread(()->{if(result!=null){updatePlaceLabel(label,result);label.setOnClickListener(v->showPlaceReview(journeyId,result,label));}
                    dialog.dismiss();});
            } catch(Exception failed) {runOnUiThread(()->{setPlaceReviewActionsEnabled(dialog,true);
                Toast.makeText(this,"Could not save the place review. Please try again.",Toast.LENGTH_LONG).show();});}
        },"roadprints-place-review").start();
    }

    private boolean hasUnsavedChanges(
            EditText title, Spinner transport, String[] modes,
            String savedTitle, String savedMode) {
        return !title.getText().toString().trim().equals(savedTitle)
                || !modes[transport.getSelectedItemPosition()].equals(savedMode);
    }

    private void requestCloseWithUnsavedChanges(
            AlertDialog dialog, boolean dirty, Consumer<Runnable> saveAction, Runnable continueAction) {
        if (!dirty) {
            continueAction.run();
            return;
        }
        new RoadprintsDialog.Builder(this)
                .setTitle("Unsaved changes")
                .setMessage("Save your journey changes before closing?")
                .setPositiveButton("Save changes", (prompt, which) -> saveAction.accept(continueAction))
                .setNegativeButton("Continue without saving",
                        (prompt, which) -> continueAction.run())
                .setNeutralButton("Keep editing", null)
                .show();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout.LayoutParams actionLayoutParams() {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        params.topMargin=dp(8);
        return params;
    }

    private TextView fieldLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(14);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setTextColor(0xFF67D5CC);
        return label;
    }

    private View detailRow(String labelText, String valueText) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        TextView label = new TextView(this);
        label.setText(labelText);
        label.setTextSize(14);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setTextColor(0xFF67D5CC);
        row.addView(label, new LinearLayout.LayoutParams(dp(92),
                LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView value = new TextView(this);
        value.setText(valueText);
        value.setTextSize(15);
        value.setTextColor(0xFFE7ECF5);
        row.addView(value, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private Button styledModalButton(String text, int background, int foreground) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(13);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setTextColor(foreground);
        button.setAllCaps(false);
        button.setMinHeight(dp(52));
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(roundRect(background, background, dp(12)));
        return button;
    }

    private void showMatchedRefinement(JSONObject journey, AlertDialog[] dialogRef) {
        String journeyId = journey == null ? "" : journey.optString("journey_id", "");
        if (journeyId.isEmpty()) {
            Toast.makeText(this, "Journey could not be opened", Toast.LENGTH_LONG).show();
            return;
        }
        Intent editor = new Intent(this, JourneyMapEditorActivity.class);
        editor.putExtra("journey_id", journeyId);
        startActivity(editor);
        if (dialogRef[0] != null) dialogRef[0].dismiss();
    }

    private void confirmDelete(JSONObject journey) {
        new RoadprintsDialog.Builder(this)
                .setTitle("Delete journey?")
                .setMessage("This will permanently remove this journey from this device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    JourneyStore.delete(this, journey.optString("journey_id"));
                    Toast.makeText(this, "Journey deleted", Toast.LENGTH_SHORT).show();
                    refreshJourneysAsync();
                })
                .show();
    }

    private void startBatchMatch() {
        MatchingCoordinator.get(this).start();
        startActivity(new Intent(this, GrowingActivity.class));
    }

    private boolean hasStoredMatch(JSONObject journey) {
        if (journey.has("_has_stored_match")) {
            return journey.optBoolean("_has_stored_match", false);
        }
        JSONObject result = journey.optJSONObject("processing_result");
        return result != null && !matchedRouteSegments(result).isEmpty();
    }

    private void startSingleJourneyMatch(
            JSONObject journey, Button action, TextView status, AlertDialog[] dialogRef,
            EditText titleInput, Spinner transport, String[] transportModes,
            String[] savedTitle, String[] savedMode, Consumer<Runnable> saveEdits) {
        startSingleJourneyMatch(journey, action, status, dialogRef, titleInput, transport,
                transportModes, savedTitle, savedMode, saveEdits, false);
    }

    private void startSingleJourneyMatch(
            JSONObject journey, Button action, TextView status, AlertDialog[] dialogRef,
            EditText titleInput, Spinner transport, String[] transportModes,
            String[] savedTitle, String[] savedMode, Consumer<Runnable> saveEdits, boolean forceRematch) {
        if(JourneySizeGuard.requiresReview(journey)) {
            status.setText(JourneySizeGuard.message(journey));
            return;
        }
        if (!canMatchJourney(journey)) {
            status.setText("This journey does not have enough route points to match.");
            return;
        }
        MatchingCoordinator coordinator = MatchingCoordinator.get(this);
        boolean accepted = forceRematch
                ? coordinator.rematch(journey.optString("journey_id"))
                : coordinator.start(journey.optString("journey_id"));
        if (!accepted) {
            status.setText("Another matching run is active. Try this journey again when it finishes.");
            action.setText("MATCH JOURNEY");
            action.setEnabled(true);
            action.setAlpha(1f);
            return;
        }
        action.setText("MATCHING…");
        action.setEnabled(false);
        action.setAlpha(0.62f);
        status.setText("Matching this journey…");
        status.setTextColor(0xFFF7C450);
        watchSingleJourneyMatch(journey, action, status, dialogRef,
                titleInput, transport, transportModes, savedTitle, savedMode, saveEdits, forceRematch);
    }

    static boolean matchObserverActive(boolean finishing, boolean destroyed, ExecutorService executor, boolean showing) {
        return showing && !finishing && !destroyed && !executor.isShutdown();
    }

    private void watchSingleJourneyMatch(
            JSONObject journey, Button action, TextView status, AlertDialog[] dialogRef,
            EditText titleInput, Spinner transport, String[] transportModes,
            String[] savedTitle, String[] savedMode, Consumer<Runnable> saveEdits, boolean forceRematch) {
        AlertDialog dialog = dialogRef[0];
        if (!matchObserverActive(isFinishing(), isDestroyed(), processor, dialog != null && dialog.isShowing())) return;
        MatchingCoordinator.Snapshot snapshot = MatchingCoordinator.get(this).snapshot();
        if (snapshot.state == MatchingCoordinator.State.PREPARING
                || snapshot.state == MatchingCoordinator.State.RUNNING
                || snapshot.state == MatchingCoordinator.State.PAUSING) {
            matchObserver.postDelayed(
                    () -> watchSingleJourneyMatch(journey, action, status, dialogRef,
                            titleInput, transport, transportModes, savedTitle, savedMode, saveEdits, forceRematch), 1000L);
            return;
        }
        String journeyId = journey.optString("journey_id", "");
        processor.execute(() -> {
            JSONObject latest;
            try {
                latest = JourneyStore.get(getApplicationContext(), journeyId);
            } catch (Exception error) {
                latest = null;
            }
            JSONObject saved = latest;
            matchObserver.post(() -> {
                if (!matchObserverActive(isFinishing(), isDestroyed(), processor, dialogRef[0] == dialog && dialog.isShowing())) return;
                if (saved == null) {
                    status.setText("Journey status could not be refreshed. Retry matching.");
                    action.setText("RETRY MATCHING");
                    action.setEnabled(true);
                    action.setAlpha(1f);
                    return;
                }
                try {
                    journey.put("processing_status", saved.optString("processing_status", "pending"));
                    for(String key:new String[]{"journey_corrections","last_match_attempt","error_summary"}) {
                        if(saved.has(key))journey.put(key,saved.opt(key));else journey.remove(key);
                    }
                    if (saved.has("processing_result")) {
                        journey.put("processing_result", saved.optJSONObject("processing_result"));
                    } else {
                        journey.remove("processing_result");
                    }
                } catch (Exception ignored) { }
                boolean matched = "complete".equals(saved.optString("processing_status"))
                        && !matchedRouteSegments(saved.optJSONObject("processing_result")).isEmpty();
                if (matched) {
                    refreshDetailPreview(dialogRef[0], saved);
                    boolean partial = isPartialMatchResult(saved.optJSONObject("processing_result"));
                    boolean retained=retainedEditedMatch(saved);
                    status.setText(retained ? "New match not applied · your edited route is preserved. Review saved section edits before rematching."
                            : partial ? "Partially matched · some source sections could not be matched"
                            : "✓  Processed · matched route available");
                    status.setTextColor(partial||retained ? 0xFFF7C450 : 0xFF8BE0B1);
                    action.setText(forceRematch ? "REMATCH JOURNEY" : "VIEW & EDIT ON MAP");
                    action.setEnabled(true);
                    action.setAlpha(1f);
                    if (!forceRematch) action.setOnClickListener(v -> requestCloseWithUnsavedChanges(
                            dialogRef[0], hasUnsavedChanges(titleInput, transport,
                                    transportModes, savedTitle[0], savedMode[0]),
                            saveEdits,
                            () -> showMatchedRefinement(journey, dialogRef)));
                } else if ("processing".equals(saved.optString("processing_status"))) {
                    matchObserver.postDelayed(
                            () -> watchSingleJourneyMatch(journey, action, status, dialogRef,
                                    titleInput, transport, transportModes, savedTitle, savedMode, saveEdits, forceRematch), 1000L);
                } else {
                    status.setText("Matching failed or returned no route. You can retry here.");
                    status.setTextColor(0xFFF7C450);
                    action.setText("RETRY MATCHING");
                    action.setEnabled(true);
                    action.setAlpha(1f);
                    action.setOnClickListener(v -> startSingleJourneyMatch(
                            journey, action, status, dialogRef,
                            titleInput, transport, transportModes, savedTitle, savedMode, saveEdits));
                }
            });
        });
    }

    private JSONObject postJson(String urlValue, JSONObject payload) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlValue).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(90000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Accept", "application/json");
        try (OutputStream output = connection.getOutputStream()) {
            output.write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }
        int status = connection.getResponseCode();
        java.io.InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
        StringBuilder body = new StringBuilder();
        if (stream != null) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
            }
        }
        if (status < 200 || status >= 300) {
            JSONObject error = new JSONObject(body.length() == 0 ? "{}" : body.toString());
            throw new IllegalStateException("HTTP " + status + ": "
                    + error.optString("detail", "API request failed"));
        }
        return new JSONObject(body.toString());
    }

    static boolean isPointToPointMode(String mode) {
        return "train".equals(mode) || "plane".equals(mode);
    }

    static JSONArray endpointCoordinates(JSONArray coordinates) {
        if (coordinates == null || coordinates.length() < 2) return coordinates;
        JSONArray endpoints = new JSONArray();
        endpoints.put(coordinates.optJSONArray(0));
        endpoints.put(coordinates.optJSONArray(coordinates.length() - 1));
        return endpoints;
    }

    private int pointCount(JSONObject journey) {
        if (journey.has("gps_point_count")) {
            return journey.optInt("gps_point_count", 0);
        }
        if (journey.has("_route_point_count")) {
            return journey.optInt("_route_point_count", 0);
        }
        JSONObject geometry = journey.optJSONObject("route_geometry");
        JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
        return coordinates == null ? 0 : coordinates.length();
    }

    private boolean isFootMode(String mode) {
        return "walking".equals(mode) || "running".equals(mode)
                || "pedestrian".equals(mode);
    }

    private boolean isRoadMode(String mode) {
        return "driving".equals(mode) || "bus".equals(mode);
    }

    private boolean hasEnoughMatchingEvidence(JSONObject journey) {
        if (pointCount(journey) < 2) return false;
        String mode = journey.optString("mode", "unknown");
        if (isRoadMode(mode) || MatchingCoordinator.isCycle(mode)) {
            JSONObject source = journey.optJSONObject("source");
            if (source != null && "timeline_import".equals(source.optString("type", ""))) {
                JSONObject quality = journey.optJSONObject("capture_quality");
                return quality != null && quality.optInt("source_route_points", 0) >= 2;
            }
        }
        return isFootMode(mode) || isRoadMode(mode) || MatchingCoordinator.isCycle(mode);
    }

    private boolean canMatchJourney(JSONObject journey) {
        String mode = journey.optString("mode", "unknown");
        return (isFootMode(mode) || isRoadMode(mode) || MatchingCoordinator.isCycle(mode))
                && hasEnoughMatchingEvidence(journey);
    }

    private String journeyStatusText(JSONObject journey, int points) {
        String walkingLabel=WalkingMatchOutcome.label(journey);
        if(walkingLabel!=null)return walkingLabel;
        String status = journey.optString("processing_status", "pending");
        String mode = journey.optString("mode", "unknown");
        if (RailwayTrialWorker.eligible(mode)) return "";
        if (!isFootMode(mode) && !isRoadMode(mode) && !MatchingCoordinator.isCycle(mode)) return "No route matching required";
        if (!hasEnoughMatchingEvidence(journey)) {
            return isRoadMode(mode)
                    ? "Insufficient Timeline points for reliable road matching"
                    : "Insufficient GPS evidence";
        }
        if ("complete".equals(status)) {
            if (!hasStoredMatch(journey)) return "Processed, but no matched route was saved";
            return journey.optBoolean("partial_route") || isPartialMatchResult(journey.optJSONObject("processing_result"))
                    ? "Partially matched · rematch available" : "Processed by Roadprints";
        }
        if ("processing".equals(status)) return "Processing journey…";
        if ("failed".equals(status)) return "Processing failed — retry available";
        if (MatchingCoordinator.isCycle(mode)) return "Ready for cycling matching";
        if (isFootMode(mode)) return "Ready for on-foot matching";
        return "Ready for road matching";
    }

    private static boolean isPartialMatchResult(JSONObject result) {
        if (result == null) return false;
        if (result.optBoolean("walking_partial_match", false)) return true;
        if (result.optBoolean("capture_partial_match", false)) return true;
        if (result.optBoolean("timeline_partial_match", false)) return true;
        JSONArray failed = result.optJSONArray("failed_sections");
        if (failed != null && failed.length() > 0) return true;
        int input = result.optInt("input_points", -1);
        int matched = result.optInt("matched_tracepoints", -1);
        return input >= 0 && matched >= 0 && matched < input;
    }

    private void shareJourney(JSONObject journey) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("application/json");
        share.putExtra(Intent.EXTRA_SUBJECT, "Roadprints journey");
        share.putExtra(Intent.EXTRA_TEXT, journey.toString());
        startActivity(Intent.createChooser(share, "Share journey data"));
    }


    static String displayMode(String value) {
        if ("driving".equals(value)) return "Driving";
        if (JourneyFilters.isFootMode(value)) return "On foot";
        if ("cycling".equals(value)) return "Cycling";
        if ("bus".equals(value)) return "Bus";
        if ("train".equals(value)) return "Train";
        if ("plane".equals(value)) return "Flight";
        if ("ferry".equals(value)) return "Ferry";
        return "Unknown";
    }

    static String displayTime(String value) {
        try {
            return DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.parse(value));
        } catch (Exception ignored) {
            return value.replace("T", " ").replace("Z", "");
        }
    }

    static String journeyDuration(JSONObject journey) {
        try {
            long seconds = Math.max(0, Duration.between(
                    Instant.parse(journey.optString("started_at")),
                    Instant.parse(journey.optString("ended_at"))).getSeconds());
            long hours = seconds / 3600;
            long minutes = (seconds % 3600) / 60;
            long remaining = seconds % 60;
            if (hours > 0) return String.format("%dh %02dm", hours, minutes);
            if (minutes > 0) return String.format("%dm %02ds", minutes, remaining);
            return String.format("%ds", remaining);
        } catch (Exception ignored) {
            return "Unknown duration";
        }
    }
}
