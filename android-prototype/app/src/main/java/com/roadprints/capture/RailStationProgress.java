package com.roadprints.capture;

import android.app.Activity;
import android.content.Context;
import android.os.SystemClock;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One station calculation for Progress, Achievements and the directory. No journey writes. */
final class RailStationProgress {
    static final String ID="rail", TITLE="Rail Explorer";
    static boolean installed(Context app) {
        return app.getSharedPreferences("rail-explorer",0).getBoolean("enabled",
                MapLayerPreferences.visible(app,MapLayerPreferences.Layer.RAIL));
    }

    record Summary(int total,int visited,int passed,int checks,int capitals,int termini,
                   String frequent,String recent,String routes,long coveredMm,long networkMm,int recovered,int automatic,
                   List<RailChallenges.Award> challenges,int reviewStations,List<RailServiceHistory.Share> operators) {
        Summary(int total,int visited,int passed,int checks,int capitals,int termini,String frequent,
                String recent,String routes,long coveredMm,long networkMm,int recovered,int automatic) {
            this(total,visited,passed,checks,capitals,termini,frequent,recent,routes,coveredMm,networkMm,
                    recovered,automatic,Collections.emptyList(),0,Collections.emptyList());
        }
        Summary(int total,int visited,int passed,int checks,int capitals,int termini,String frequent,String recent,String routes) {
            this(total,visited,passed,checks,capitals,termini,frequent,recent,routes,0,0,0,0);
        }

        Summary withCoverage(RailExplorer data) {
            var c=data.corridors;
            var awards=RailChallenges.stations(data.directory);
            if(data.challenges!=null) awards.addAll(data.challenges.routes());
            List<RailServiceHistory.Share> shares=Collections.emptyList();
            if(data.challenges!=null && data.challenges.services!=null) {
                var services=data.challenges.services;
                shares=services.shares();
                awards.add(services.award(shares));
            }
            int pending=0;
            for(var entry:data.directory.values()) if(!entry.suggestions.isEmpty()) pending++;
            return new Summary(total,visited,passed,checks,capitals,termini,frequent,recent,routes,
                    c==null?0:c.covered,c==null?0:c.total,data.recovered,data.automatic,awards,pending,shares);
        }
        int remaining() { return total-visited-passed; }

        List<AchievementStore.Progress> awards() {
            List<AchievementStore.Progress> rows=new ArrayList<>();
            rows.add(goal("first","All Aboard",visited,1,"Visit your first station"));
            rows.add(goal("collector","Station Collector",visited,25,"Visit 25 different stations"));
            rows.add(goal("century","Century Express",visited,100,"Visit 100 different stations"));
            rows.add(goal("capital","Capital Connections",capitals,RailExplorer.CAPITAL.size(),
                    "Visit the London termini · "+String.join(", ",RailExplorer.CAPITAL)));
            rows.add(goal("terminal","End of the Line",termini,1,"Visit a station with a mapped track end"));
            if(networkMm>0) rows.add(goal("miles","Thousand Miler",(int)(coveredMm/1609344L),1000,
                    "Explore 1,000 miles of distinct railway routes"));
            for(var award:challenges) rows.add(award.card());
            return rows;
        }
    }

    // Keep mileage outside the totals if the matching index is unavailable.
    static AchievementStore.Progress heldMileage() {
        var row=goal("miles","Thousand Miler",0,1000,"Explore 1,000 miles of railway");
        row.display="1,000 miles of distinct railway routes · Mileage verification pending";
        return row;
    }

    static AchievementStore.Progress goal(String id,String title,int count,int target,String description) {
        var definition=new AchievementStore.Definition("rail-"+id,"",title,description,"",
                "rail-stations",target,null,0,0,0);
        definition.collectionId=ID;
        int done=Math.min(count,target);
        var row=new AchievementStore.Progress(definition,count,done,target,done==target,
                description+" · "+done+" / "+target,null);
        row.level=row.unlocked?1:0;
        return row;
    }

    static Summary summarise(Collection<RailExplorer.Entry> entries,String routes) {
        int visits=0,passed=0,checks=0,capitals=0,termini=0;
        RailExplorer.Entry frequent=null;
        List<RailExplorer.Entry> discoveries=new ArrayList<>();
        for(var e:entries) {
            checks+=e.suggestions.size();
            if(e.status()==RailExplorer.Status.PASSED) passed++;
            if(e.status()!=RailExplorer.Status.VISITED) continue;
            visits++;
            if(RailExplorer.CAPITAL.contains(e.station.code)) capitals++;
            if(e.terminus) termini++;
            if(frequent==null || frequent.visits.size()<e.visits.size()) frequent=e;
            discoveries.add(e);
        }
        discoveries.sort(Comparator.comparing((RailExplorer.Entry e)->
                e.visits.get(e.visits.size()-1).when()).reversed());
        List<String> recent=new ArrayList<>();
        for(var e:discoveries.subList(0,Math.min(5,visits))) recent.add(e.station.name);
        return new Summary(entries.size(),visits,passed,checks,capitals,termini,
                frequent==null?"":frequent.station.name+" · "+frequent.visits.size()+" visits",
                String.join(", ",recent),routes);
    }

    private record Key(long archive,long assessments,Map<String,?> decisions) {}
    private record Cache(Key key, Summary summary, WeakReference<Snapshot> details) {}
    record Snapshot(RailExplorer explorer,long revision,Summary summary) {}
    private static volatile Cache cache;
    private static Key key(Context app) {
        return new Key(JourneyStore.dataRevision(app),RailwayTrialWorker.assessmentRevision(),
                RailVisits.store(app).getAll());
    }

    // All I/O and graph work is serialised off the UI thread. The large graph can be reclaimed.
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor(
            r->new Thread(r,"rail-station-progress"));
    private static Snapshot read(Context app,Key key) throws Exception {
        Cache prior=cache;
        Snapshot existing=prior!=null && prior.key.equals(key)?prior.details.get():null;
        if(existing!=null) return existing;
        long started=SystemClock.elapsedRealtime();
        RailStationCatalog catalog;
        try(var in=new InputStreamReader(app.getAssets().open("rail-stations/stations.csv"),StandardCharsets.UTF_8)) {
            catalog=RailStationCatalog.read(in);
        }
        var data=new RailExplorer(catalog,NationalRailwayCatalogue.displayGraph(app));
        try(var db=NationalRailwayCatalogue.open(app,Thread.currentThread()::isInterrupted)) {
            db.linkPlatforms(data);
            try(var in=app.getAssets().open("railway/corridors-v1.gzip")) {
                data.corridors=RailCorridors.read(in,db.sha256);
            } catch(java.io.IOException unavailable) {
                PerformanceDiagnostics.timing("rail_corridors_unavailable",0,"index=v1");
            }
        }
        if(data.corridors!=null) {
            try(var in=app.getAssets().open("railway/collection-v1.txt")) {
                data.challenges=RailChallenges.read(in,data.corridors);
            } catch(java.io.IOException | NumberFormatException unavailable) {
                PerformanceDiagnostics.timing("rail_challenges_unavailable",0,"index=v1");
            }
        }
        var routes=RailCollection.load(app,null,data);
        data.travelled=data.graph.travelled(data.explored);
        data.finish();
        var summary=summarise(data.directory.values(),routes.status()).withCoverage(data);
        var result=new Snapshot(data,key.archive,summary);
        if(!Thread.currentThread().isInterrupted()) cache=new Cache(key,summary,new WeakReference<>(result));
        PerformanceDiagnostics.timing("rail_station_progress",SystemClock.elapsedRealtime()-started,
                "trains="+routes.trains+" inferred="+routes.mapped+" partial="+routes.partial+" passed="+summary.passed+" recovered="+data.recovered+" automatic="+data.automatic+" unique_mm="+summary.coveredMm+" network_mm="+summary.networkMm+" held_parallel_mm="+(data.corridors==null?0:data.corridors.held));
        // The map needs only explored bits. Release the national interval arrays.
        data.challenges=null;
        data.corridors=null;
        return result;
    }

    private int generation;
    private Future<?> task;
    void stop() {
        generation++;
        if(task!=null) task.cancel(true);
        task=null;
    }
    void summary(Activity owner,Consumer<Summary> callback) {
        request(owner,app->{
            Key current=key(app);
            var prior=cache;
            if(prior!=null && prior.key.equals(current)) return prior.summary;
            return read(app,current).summary;
        },callback);
    }
    void details(Activity owner,Consumer<Snapshot> callback) {
        request(owner,app->read(app,key(app)),callback);
    }
    private interface Read<T> { T load(Context app) throws Exception; }
    private <T> void request(Activity owner,Read<T> read,Consumer<T> callback) {
        stop();
        if(!installed(owner)) return;
        int ticket=generation;
        Context app=owner.getApplicationContext();
        task=WORK.submit(()->{
            T value;
            try { value=read.load(app); }
            catch(Exception failure) { value=null; }
            T result=value;
            owner.runOnUiThread(()->{
                if(ticket!=generation || owner.isDestroyed() || owner.isFinishing() || !installed(owner)) return;
                task=null;
                callback.accept(result);
            });
        });
    }
}
