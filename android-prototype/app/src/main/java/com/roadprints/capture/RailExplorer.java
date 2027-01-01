package com.roadprints.capture;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.json.JSONObject;

/** Rebuilt on demand from current assessments and current traveller decisions. */
final class RailExplorer {
    enum Status {
        VISITED("Visited"), PASSED("Passed through"), NEW("Undiscovered");
        final String label;
        Status(String label) { this.label=label; }
    }
    record Event(String journey, Instant when, String kind) {}
    static final class Entry {
        final RailStationCatalog.Station station;
        final List<Event> visits=new ArrayList<>(), passes=new ArrayList<>(), suggestions=new ArrayList<>();
        boolean terminus;
        Entry(RailStationCatalog.Station station) { this.station=station; }
        Status status() { return !visits.isEmpty()?Status.VISITED:passes.isEmpty()?Status.NEW:Status.PASSED; }
        String title() { return station.name+" ("+station.code+")"; }
    }
    static final List<String> CAPITAL=Arrays.asList("CST","CHX","EUS","FST","KGX","LST","MYB","PAD","STP","VIC","WAT");
    final Map<String,String> reviewedValues=new HashMap<>();
    final Map<Event,RailVisits.Candidate> creditedDecisions=new IdentityHashMap<>();
    final Map<Event,RailVisits.Candidate> pendingDecisions=new IdentityHashMap<>();
    final Map<String,Entry> directory=new LinkedHashMap<>();
    private final Map<String,List<Entry>> names=new HashMap<>();
    private final Map<Long,String> platforms=new HashMap<>();
    private final Map<Integer,String> stationNodes=new HashMap<>();
    RailGeometry.Layer travelled;
    final BitSet explored=new BitSet();
    final NationalRailSections graph;
    final double total;
    double metres;
    int skipped, recovered, automatic;
    RailCorridors corridors;
    RailChallenges challenges;
    private String current;
    private record Boundary(int edge,long point) {}
    private Boundary firstPlatform,lastPlatform;

    boolean supported(String id,RailVisits.Candidate candidate) {
        if(!id.equals(current)) return false;
        var boundary=candidate.boarding()?firstPlatform:lastPlatform;
        var entry=directory.get(candidate.code());
        if(boundary==null || entry==null) return false;
        var station=entry.station;
        var fix=projected(boundary.point);
        var centre=RailwayProjection.fix(station.longitude,station.latitude,0,0);
        if(Math.hypot(fix.x()-centre.x(),fix.y()-centre.y())>station.radius) return false;
        return candidate.code().equals(graph.endpointStation(boundary.edge,fix,stationNodes,station.radius));
    }

    void decide(String id,Instant time,RailVisits.Candidate candidate,boolean confirmed,boolean denied) {
        if(denied) return;
        if(!confirmed && supported(id,candidate)) {
            Entry entry=directory.get(candidate.code());
            entry.passes.removeIf(event->event.journey.equals(id));
            var visit=new Event(id,time,(candidate.boarding()?"Boarded":"Alighted")+" · automatic");
            entry.visits.add(visit);
            creditedDecisions.put(visit,candidate);
            automatic++;
        } else endpoint(id,time,candidate,confirmed);
    }
    private static String normal(String name) {
        return name.toLowerCase(Locale.UK).replaceFirst("^london ","").replaceFirst(" international$","").replaceAll("[^a-z0-9]","");
    }
    RailExplorer(RailStationCatalog catalog,NationalRailSections graph) {
        this.graph=graph;
        total=graph.trackMetres();
        for(var station:catalog.stations) {
            if(!station.code.matches("[A-Z]{3}") || directory.containsKey(station.code)) continue;
            Entry entry=new Entry(station);
            directory.put(station.code,entry);
            names.computeIfAbsent(normal(station.name),k->new ArrayList<>()).add(entry);
            // Some directory labels append a local landmark to the railway name.
            int dash=station.name.indexOf(" - ");
            if(dash>0) names.computeIfAbsent(normal(station.name.substring(0,dash)),k->new ArrayList<>()).add(entry);
        }
    }

    void attach(String name,double sx,double sy,double x,double y,boolean deadEnd) {
        Entry match=null;
        for(Entry entry:names.getOrDefault(normal(name),Collections.emptyList())) {
            var s=entry.station;
            var p=RailwayProjection.fix(s.longitude,s.latitude,0,0);
            if(Math.hypot(p.x()-sx,p.y()-sy)>s.radius || Math.hypot(p.x()-x,p.y()-y)>s.radius) continue;
            if(match!=null) return;
            match=entry;
        }
        if(match==null) return;
        int node=graph.platformNode(x,y);
        if(node<0) return;
        stationNodes.merge(node,match.station.code,(a,b)->a.equals(b)?a:"");
        platforms.merge(RailGeometry.pointKey(x,y),match.station.code,(a,b)->a.equals(b)?a:"");
        if(deadEnd) match.terminus=true;
    }

    void endpoint(String id,Instant time,RailVisits.Candidate candidate,boolean confirmed) {
        Entry e=directory.get(candidate.code());
        if(e==null) return;
        if(confirmed) {
            e.passes.removeIf(event->event.journey.equals(id));
            var visit=new Event(id,time,candidate.boarding()?"Boarded":"Alighted");
            e.visits.add(visit);
            creditedDecisions.put(visit,candidate);
        } else {
            Event event=new Event(id,time,candidate.boarding()?"Check boarding":"Check alighting");
            e.suggestions.add(event);
            pendingDecisions.put(event,candidate);
        }
    }

    private static RailwayMatcher.Fix projected(long key) {
        return RailwayProjection.fix((key>>32)/1e6,(int)key/1e6,0,0);
    }

    void track(String id,Instant when,JSONObject receipt) {
        if(receipt==null || !RailwayMileage.qualifies(receipt)) return;
        process(id,when,receipt,false);
    }

    // Only the current projection cache may supply these sections. Do not promote
    // them to complete journey mileage or join gaps between disconnected runs.
    void sections(String id,Instant when,JSONObject projection) {
        process(id,when,projection,true);
    }

    private void credit(int p) {
        if(p<0) return;
        metres+=graph.credit(explored,p);
        if(corridors!=null) corridors.credit(p>>1);
        if(challenges!=null) challenges.credited(p>>1);
    }

    private void process(String id,Instant when,JSONObject receipt,boolean partial) {
        current=id;
        firstPlatform=lastPlatform=null;
        String encoded=receipt.optString("track_e6");
        if(encoded.isEmpty() || encoded.length()>RailGeometry.MAX_EDGES*16*4/3+4) { skipped++; return; }
        ByteBuffer data;
        try { data=ByteBuffer.wrap(Base64.getDecoder().decode(encoded)); }
        catch(IllegalArgumentException bad) { skipped++; return; }
        if(data.remaining()==0 || data.remaining()%16!=0 || data.remaining()>RailGeometry.MAX_EDGES*16) { skipped++; return; }
        while(data.hasRemaining()) if(!RailGeometry.Layer.valid(data.getLong())) { skipped++; return; }
        data.rewind();
        if(challenges!=null) challenges.begin(id,when);
        Set<String> passed=new HashSet<>(),excluded=new HashSet<>();
        for(String end:receipt.optString("inferred_endpoints").split(" → ")) excluded.add(normal(end));
        long last=0,previous=0;
        int prior=-1;
        boolean incomplete=false, connectedRun=false;
        while(data.hasRemaining()) {
            if(Thread.currentThread().isInterrupted()) throw new CancellationException();
            long a=data.getLong(),b=data.getLong();
            int p=a==b?-1:graph.identify(projected(a),projected(b));
            if(p<0) incomplete=true;
            if(!partial) credit(p);
            boolean linked=a==last && b!=previous && graph.connected(prior,p,projected(a));
            if(challenges!=null) challenges.section(p>>1,linked);
            if(!linked) {
                exclude(excluded,a);
                exclude(excluded,last);
            } else {
                if(partial) {
                    credit(prior);
                    credit(p);
                    connectedRun=true;
                }
                // Only the outer ends of supported runs at the actual start/end
                // of the projection qualify. An intermediate platform is a pass.
                if(data.position()==32) firstPlatform=new Boundary(prior,previous);
                if(!data.hasRemaining()) lastPlatform=new Boundary(p,b);
                String code=platforms.get(a);
                if(code!=null && !code.isEmpty()) passed.add(code);
            }
            previous=a;
            last=b;
            prior=p;
        }
        exclude(excluded,last);
        if(incomplete) {
            skipped++;
            firstPlatform=lastPlatform=null;
        }
        if(connectedRun) recovered++;
        for(String code:passed) {
            var e=directory.get(code);
            if(!excluded.contains(normal(e.station.name))) e.passes.add(new Event(id,when,"Passed through · inferred"));
        }
    }

    private void exclude(Set<String> excluded,long key) {
        Entry e=directory.get(platforms.get(key));
        if(e!=null) excluded.add(normal(e.station.name));
    }

    void finish() {
        if(corridors!=null) corridors.settle();
        if(corridors!=null) for(int i=0;i<corridors.offsets.length-1;i++)
            if(corridors.full(i)) explored.set(i*2);
        Comparator<Event> latest=Comparator.comparing(Event::when).reversed().thenComparing(Event::journey);
        for(var e:directory.values()) {
            e.visits.sort(latest);
            e.passes.sort(latest);
            e.suggestions.sort(latest);
        }
    }
}
