package com.roadprints.capture;

import java.time.Instant;
import java.util.*;
import static com.roadprints.capture.RailExplorer.Event;

/** Optional, reviewed service history. No inference of the operator ridden.
 * Each period is half-open. Edge indices are zero-based in the pinned graph.
 * Denominators union the operator's documented service history. */
final class RailServiceHistory {
    record Period(String operator,Instant from,Instant until,int[] edges) {}
    record Share(String operator,long explored,long eligible,Event first) {}
    private static final class Network {
        final BitSet eligible=new BitSet(), seen=new BitSet();
        Event first;
    }
    private record Window(Network network,Instant from,Instant until,BitSet atoms) {}
    private final Map<String,Network> networks=new TreeMap<>();
    private final List<Window> periods=new ArrayList<>();
    private final RailCorridors ledger;
    private final String version;

    RailServiceHistory(RailCorridors ledger,String digest,String version,Set<String> operators,List<Period> entries) {
        if(!RailCorridors.SOURCE.equals(digest) || version.trim().isEmpty() || operators.isEmpty())
            throw new IllegalArgumentException("Unverified timetable");
        this.ledger=ledger;
        this.version=version;
        for(var p:entries) {
            if(p.operator.trim().isEmpty() || !operators.contains(p.operator) ||
                    !p.from.isBefore(p.until) || p.edges.length==0) throw new IllegalArgumentException("Invalid period");
            var network=networks.computeIfAbsent(p.operator,k->new Network());
            var atoms=new BitSet();
            for(int edge:p.edges) {
                if(edge<0 || edge>=ledger.offsets.length-1) throw new IllegalArgumentException("Unknown section");
                for(int i=ledger.offsets[edge];i<ledger.offsets[edge+1];i++) atoms.set(ledger.refs[i]);
            }
            network.eligible.or(atoms);
            periods.add(new Window(network,p.from,p.until,atoms));
        }
        if(!operators.equals(networks.keySet())) throw new IllegalArgumentException("Incomplete timetable");
    }

    void credit(int atom,Event event) {
        if(ledger.lengths[atom]<=0) return;
        for(var p:periods) {
            if(!p.atoms.get(atom) || event.when().isBefore(p.from) || !event.when().isBefore(p.until)) continue;
            var n=p.network;
            n.seen.set(atom);
            if(n.first==null || event.when().isBefore(n.first.when())) n.first=event;
        }
    }
    List<Share> shares() {
        var results=new ArrayList<Share>();
        networks.forEach((name,n)->results.add(new Share(name,ledger.measure(n.seen),ledger.measure(n.eligible),n.first)));
        return results;
    }
    RailChallenges.Award award(List<Share> shares) {
        int done=0;
        Event last=null;
        var dates=new ArrayList<String>();
        for(var share:shares) {
            if(share.explored<=0 || share.first==null) continue;
            done++;
            if(last==null || last.when().isBefore(share.first.when())) last=share.first;
            dates.add(share.operator+" · "+share.first.when().atZone(java.time.ZoneId.of("Europe/London")).toLocalDate());
        }
        return new RailChallenges.Award("trainspotter","Trainspotter",
                "Explore part of each operator’s network · "+version,done,networks.size(),
                done==networks.size()?last:null,dates);
    }
}
