package com.roadprints.capture;

import android.content.Context;
import android.util.JsonReader;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.time.*;
import java.util.*;

/** Presentation only. A Timeline place visit earns credit independently of any activity. */
final class ServiceStationLinks {
    record Link(String label, Instant when, String id) {}
    record Visit(Instant start, Instant end) {}

    static List<Link> load(Context app,String station) throws Exception {
        List<Link> links=new ArrayList<>();
        VenueVisitStore.serviceJourneys(app,station).forEach((id,date)->
                links.add(new Link("Journey",time(date),id)));
        if(VenueVisitStore.hasStationTimelineProof(app,station)){
            JSONArray sites=ServiceStationStore.stations(app);
            JSONArray visits=TimelineVisitStore.all(app);
            List<Visit> matches=visits(station,sites,visits);
            if(matches.isEmpty())links.add(new Link("Imported Timeline visit",null,""));
            else append(links,app,station,sites,matches,JourneyStore.allSummaries(app));
        }
        links.sort(Comparator.comparing(Link::when,Comparator.nullsLast(Comparator.reverseOrder())));
        return links;
    }

    private static Instant time(String value){
        try{return Instant.parse(value);}catch(DateTimeException invalid){return null;}
    }

    private static boolean at(String id,JSONArray sites,double lat,double lng){
        if(!Double.isFinite(lat)||!Double.isFinite(lng))return false;
        JSONObject match=ServiceStationEvidence.nearest(sites,lat,lng,350);
        return match!=null && id.equals(match.optString("id"));
    }

    static List<Visit> visits(String id,JSONArray sites,JSONArray ledger){
        JSONArray target=new JSONArray();
        for(int i=0;i<sites.length();i++){
            JSONObject site=sites.optJSONObject(i);
            if(site!=null && id.equals(site.optString("id")))target.put(site);
        }
        List<Visit> result=new ArrayList<>();
        if(target.length()==0)return result;
        for(int i=0;i<ledger.length();i++){
            JSONObject v=ledger.optJSONObject(i);
            if(v==null)continue;
            double lat=v.optDouble("lat"),lng=v.optDouble("lng");
            if(at(id,target,lat,lng)&&at(id,sites,lat,lng))
                result.add(new Visit(time(v.optString("start")),time(v.optString("end"))));
        }
        return result;
    }

    // A different export can have a different URI. Require both a shared activity
    // boundary and a matching original endpoint. Never guess from the closest trip.
    static void append(List<Link> out,Context app,String station,JSONArray sites,
                               List<Visit> matches,List<JSONObject> summaries){
        Map<Instant,List<String>> arrivals=new HashMap<>(),departures=new HashMap<>();
        for(JSONObject row:summaries){
            JSONObject source=row.optJSONObject("source");
            if(source==null || !"timeline_import".equals(source.optString("type")))continue;
            String id=row.optString("journey_id","");
            if(id.isEmpty()||id.contains("/")||id.contains("\\"))continue;
            Instant a=time(row.optString("started_at")),b=time(row.optString("ended_at"));
            if(a==null||b==null||!b.isAfter(a))continue;
            arrivals.computeIfAbsent(b,k->new ArrayList<>()).add(id);
            departures.computeIfAbsent(a,k->new ArrayList<>()).add(id);
        }
        for(Visit visit:matches){
            boolean valid=visit.start!=null && visit.end!=null && visit.end.isAfter(visit.start);
            String in=valid?unique(app,station,sites,arrivals.get(visit.start),false):"";
            String away=valid?unique(app,station,sites,departures.get(visit.end),true):"";
            if(!in.isEmpty())out.add(new Link("Timeline · Arrived",visit.start,in));
            if(!away.isEmpty())out.add(new Link("Timeline · Departed",visit.end,away));
            if(in.isEmpty()&&away.isEmpty())out.add(new Link("Timeline visit",visit.start,""));
        }
    }

    private static String unique(Context app,String station,JSONArray sites,List<String> ids,boolean first){
        if(ids==null)return "";
        String found="";
        for(String id:ids){
            if(!endpoint(JourneyStore.archiveFile(app,id),first,station,sites))continue;
            if(!found.isEmpty())return "";
            found=id;
        }
        return found;
    }

    // Stream just the time-matched files. Large matched geometry stays off the heap.
    private static boolean endpoint(File file,boolean first,String station,JSONArray sites){
        try(JsonReader reader=new JsonReader(new InputStreamReader(new FileInputStream(file),"UTF-8"))){
            reader.beginObject();
            while(reader.hasNext()){
                if(!"route_geometry".equals(reader.nextName())){reader.skipValue();continue;}
                reader.beginObject();
                while(reader.hasNext()){
                    if(!"coordinates".equals(reader.nextName())){reader.skipValue();continue;}
                    reader.beginArray();
                    double lat=Double.NaN,lng=Double.NaN;
                    while(reader.hasNext()){
                        reader.beginArray();
                        lng=reader.nextDouble();lat=reader.nextDouble();
                        while(reader.hasNext())reader.skipValue();
                        reader.endArray();
                        if(first)break;
                    }
                    return at(station,sites,lat,lng);
                }
                return false;
            }
        }catch(IOException|RuntimeException invalid){return false;}
        return false;
    }
}
