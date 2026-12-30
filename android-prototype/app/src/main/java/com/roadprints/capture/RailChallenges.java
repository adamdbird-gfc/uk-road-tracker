package com.roadprints.capture;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.roadprints.capture.RailExplorer.*;
import static com.roadprints.capture.RailStationProgress.goal;

/** Recompute from the same evidence as Progress so corrections revoke dependent awards. */
final class RailChallenges {
    static final String[] ICONS={"STP","KGX","YRK","WMS","BRI","EDB","NCL","HUD","GMV","DNO","MCV","CDF"};
    private static final String[] CROSSINGS={"The Forth Dimension","Twenty-Four Arches","A Touch of Magic","Brunel’s Masterpiece"};
    private static final String[] STRUCTURES={"Forth Bridge","Ribblehead Viaduct","Glenfinnan Viaduct","Royal Albert Bridge"};
    private static final String[] SCENIC={"Cornish Coastline","Across the Dales","To the Edge of the Highlands","Highland Wanderer"};
    private static final String[] ROUTES={"St Erth – St Ives","Settle – Carlisle","Inverness – Kyle of Lochalsh",
            "Glasgow Queen Street – Fort William – Mallaig (excluding Oban)"};
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("d MMM uuuu",Locale.UK).withZone(ZoneId.of("Europe/London"));
    private static final Comparator<Event> ORDER=Comparator.comparing(Event::when).thenComparing(Event::journey);
    private static Event earlier(Event a,Event b) { return ORDER.compare(a,b)<=0?a:b; }

    static String group(String id) {
        if(id.startsWith("rail-icon-") || id.equals("rail-architects")) return "Architectural Icons";
        if(id.startsWith("rail-journey-")) return "Historic Journeys";
        if(id.startsWith("rail-bridge-") || id.equals("rail-engineering")) return "Engineering Marvels";
        if(id.startsWith("rail-scenic-")) return "Scenic Railways";
        return "Stations and mileage";
    }

    record Award(String key,String title,String requirement,int done,int target,Event proof,List<String> details) {
        AchievementStore.Progress card() {
            var row=goal(key,title,done,target,requirement);
            row.contributions=details;
            if(proof!=null && row.unlocked) row.milestones=Collections.singletonList(
                    DATE.format(proof.when())+" · "+proof.kind());
            return row;
        }
    }

    static List<Award> stations(Map<String,Entry> entries) {
        var results=new ArrayList<Award>();
        var icons=new ArrayList<String>();
        Event last=null;
        for(String code:ICONS) {
            var e=entries.get(code);
            if(e==null) continue;
            Event first=e.visits.isEmpty()?null:Collections.min(e.visits,ORDER);
            if(first!=null) {
                icons.add(e.title()+" · "+DATE.format(first.when()));
                if(last==null || ORDER.compare(first,last)>0) last=first;
            }
            results.add(new Award("icon-"+code,e.station.name,"Board or alight at "+e.title(),
                    first==null?0:1,1,first,Collections.emptyList()));
        }
        results.add(new Award("architects","The Great Railway Architects","Visit all architectural icons",
                icons.size(),ICONS.length,icons.size()==ICONS.length?last:null,icons));
        Map<String,Entry> origins=new HashMap<>();
        Map<String,Event> times=new HashMap<>();
        for(var e:entries.values()) for(var v:e.visits) if(v.kind().startsWith("Boarded")) {
            origins.put(v.journey(),e);
            times.put(v.journey(),v);
        }
        Event[] wins=new Event[4];
        for(var e:entries.values()) for(var v:e.visits) {
            var from=origins.get(v.journey());
            if(from==null || from==e || !v.kind().startsWith("Alighted") ||
                    !times.get(v.journey()).when().isBefore(v.when())) continue;
            String a=from.station.code,b=e.station.code;
            boolean scotland="scotland".equals(e.station.country);
            boolean[] qualifies={
                a.equals("PAD")&&b.equals("BRI") || a.equals("BRI")&&b.equals("PAD"),
                liverpool(a)&&manchester(b) || manchester(a)&&liverpool(b),
                a.equals("KGX")&&scotland,scotland&&"scotland".equals(from.station.country)};
            for(int i=0;i<wins.length;i++) if(qualifies[i]) {
                var proof=new Event(v.journey(),v.when(),from.title()+" → "+e.title());
                wins[i]=wins[i]==null?proof:earlier(wins[i],proof);
            }
        }
        String[] titles={"Isambard, We Thank You!","The Rainhill Trials","King’s Cross to Scotland","The Flying Scotsman"};
        String[] descriptions={"Travel between London Paddington and Bristol Temple Meads",
                "Travel between Liverpool and Manchester","Board at King’s Cross and alight in Scotland",
                "Travel between two different Scottish stations"};
        for(int i=0;i<wins.length;i++) results.add(new Award("journey-"+i,titles[i],descriptions[i],
                wins[i]==null?0:1,1,wins[i],Collections.emptyList()));
        return results;
    }
    private static boolean liverpool(String code) { return Arrays.asList("LIV","LVC","LPY","MRF","LVJ").contains(code); }
    private static boolean manchester(String code) { return Arrays.asList("MAN","MCV","MCO","MIA","DGT","MUF").contains(code); }

    // The order of each span is significant. A reversal, a missing edge or a
    // journey boundary resets the match. Parallel Forth spans are alternatives.
    // No dated passenger-service association is bundled in v1.
    RailServiceHistory services;
    private final int[][] paths;
    private final RailCorridors ledger;
    private final Event[] crossings=new Event[4];
    private final BitSet scenicAtoms=new BitSet();
    private final Map<Integer,Event> observed=new HashMap<>();
    private final int[] steps=new int[5];
    private Event trip;

    RailChallenges(RailCorridors ledger,int[][] paths) {
        this.paths=paths;
        this.ledger=ledger;
        for(int i=5;i<9;i++) for(int edge:paths[i])
            for(int j=ledger.offsets[edge];j<ledger.offsets[edge+1];j++) scenicAtoms.set(ledger.refs[j]);
    }

    static RailChallenges read(InputStream stream,RailCorridors ledger) throws IOException {
        java.security.MessageDigest hash;
        try { hash=java.security.MessageDigest.getInstance("SHA-256"); }
        catch(java.security.NoSuchAlgorithmException ex) { throw new IOException(ex); }
        var reader=new BufferedReader(new InputStreamReader(
                new java.security.DigestInputStream(stream,hash),StandardCharsets.US_ASCII));
        if(!RailCorridors.SOURCE.equals(reader.readLine())) throw new IOException("Unknown rail network");
        int[][] paths=new int[9][];
        for(int i=0;i<paths.length;i++) {
            String line=reader.readLine();
            if(line==null) throw new IOException("Missing rail route");
            var ids=line.split(" ");
            if(ids.length<2) throw new IOException("Incomplete rail route");
            paths[i]=new int[ids.length];
            for(int j=0;j<ids.length;j++) {
                int edge=Integer.parseInt(ids[j])-1;
                if(edge<0 || edge>=ledger.offsets.length-1) throw new IOException("Unknown rail section");
                paths[i][j]=edge;
            }
        }
        if(reader.readLine()!=null) throw new IOException("Unexpected route");
        String expected="3ac73ea6cc9dfebb49634ad7295534ccfc27cbf76a89032e0ba8f2db46053c1b";
        byte[] actual=hash.digest();
        for(int i=0;i<actual.length;i++)
            if((actual[i]&255)!=Integer.parseInt(expected.substring(i*2,i*2+2),16))
                throw new IOException("Rail route catalogue changed");
        return new RailChallenges(ledger,paths);
    }

    void begin(String id,Instant when) {
        trip=new Event(id,when,"Rail journey");
        Arrays.fill(steps,0);
    }
    void section(int edge,boolean connected) {
        if(!connected) Arrays.fill(steps,0);
        if(edge<0) return;
        for(int i=0;i<5;i++) {
            int[] path=paths[i];
            int n=steps[i];
            if(n>0 && edge==path[n]) n++;
            else if(n<0 && edge==path[path.length+n-1]) n--;
            else n=edge==path[0]?1:edge==path[path.length-1]?-1:0;
            if(Math.abs(n)==path.length) {
                int k=Math.max(0,i-1);
                crossings[k]=crossings[k]==null?trip:earlier(crossings[k],trip);
                n=0;
            }
            steps[i]=n;
        }
    }
    void credited(int edge) {
        for(int i=ledger.offsets[edge];i<ledger.offsets[edge+1];i++) {
            int atom=ledger.refs[i];
            if(services!=null) services.credit(atom,trip);
            if(scenicAtoms.get(atom)) observed.merge(atom,trip,RailChallenges::earlier);
        }
    }

    List<Award> routes() {
        var result=new ArrayList<Award>();
        var completed=new ArrayList<String>();
        Event last=null;
        for(int i=0;i<4;i++) {
            var proof=crossings[i];
            if(proof!=null) {
                completed.add(STRUCTURES[i]+" · "+DATE.format(proof.when()));
                if(last==null || ORDER.compare(last,proof)<0) last=proof;
            }
            result.add(new Award("bridge-"+i,CROSSINGS[i],"Cross "+STRUCTURES[i]+" by train",
                    proof==null?0:1,1,proof,Collections.emptyList()));
        }
        result.add(new Award("engineering","Masters of Engineering","Cross all four railway structures",
                completed.size(),4,completed.size()==4?last:null,completed));
        for(int i=0;i<4;i++) {
            BitSet seen=new BitSet();
            BitSet travelled=new BitSet();
            Event latest=null;
            int gaps=0;
            boolean gap=false;
            for(int edge:paths[i+5]) {
                boolean missing=!ledger.full(edge);
                if(missing && !gap) gaps++;
                gap=missing;
                for(int j=ledger.offsets[edge];j<ledger.offsets[edge+1];j++) {
                    int atom=ledger.refs[j];
                    if(seen.get(atom)) continue;
                    seen.set(atom);
                    Event proof=observed.get(atom);
                    if(proof==null) continue;
                    travelled.set(atom);
                    if(latest==null || ORDER.compare(latest,proof)<0) latest=proof;
                }
            }
            long covered=ledger.measure(travelled),total=ledger.measure(seen);
            boolean complete=gaps==0 && covered==total && total>0;
            int percent=complete?100:(int)Math.min(99,covered*100/Math.max(1,total));
            String detail=String.format(Locale.UK,"%.1f of %.1f mi · %d gaps",covered/1609344.0,total/1609344.0,gaps);
            result.add(new Award("scenic-"+i,SCENIC[i],ROUTES[i]+" · "+detail,percent,100,
                    complete?latest:null,Collections.emptyList()));
        }
        return result;
    }
}
