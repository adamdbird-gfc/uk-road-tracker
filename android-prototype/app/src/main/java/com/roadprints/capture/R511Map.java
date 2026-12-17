package com.roadprints.capture;

import android.content.Context;
import java.io.File;
import java.util.*;
import java.util.concurrent.CancellationException;

/** The current scan is the only authority for membership. Cache rows for edited,
 * deleted or filtered sources never authorise their own display. */
final class R511Map implements AutoCloseable {
    final Context app;
    private R511Ledger ledger;
    private R511Surface engine;
    private final Set<String> selected=new HashSet<>();
    private final Map<String,Integer> reasons=new TreeMap<>();
    private boolean defer(String reason){
        pending++;
        reasons.merge(reason,1,Integer::sum);
        return false;
    }
    private int pending,hits,prepared,edited;
    private final long start=android.os.SystemClock.elapsedRealtime();
    R511Map(Context app){this.app=app;}
    boolean accept(String id, File file,String token, LocalRoadCoverage.Prepared coverage){
        try{
            if(ledger==null)ledger=new R511Ledger(new File(app.getCacheDir(),"surface-323-1.db"));
            int state=ledger.displayState(id,token);
            if(state==-2 && !R511Contributions.hasRoadEdits(file)){
                if(!token.equals(JourneyStore.fileToken(file)))return defer("source_changed");
                ledger.replace(id,new org.json.JSONObject().put("claims",new org.json.JSONArray()),"327/"+token,false);
                state=0;
            }
            if(state<0){
                long free=Runtime.getRuntime().maxMemory()-Runtime.getRuntime().totalMemory()+Runtime.getRuntime().freeMemory();
                if(file.length()>4194304)return defer("file_size");
                if(android.os.SystemClock.elapsedRealtime()-start>100000)return defer("time_budget");
                if(free<16777216L+file.length()*12)return defer("heap_headroom");
                if(engine==null)engine=new R511Surface(app);
                state=R511Contributions.refresh(file,id,token,coverage,engine,ledger);
                prepared++;
            }else hits++;
            if(!token.equals(JourneyStore.fileToken(file)))return defer("source_changed");
            if(state>0){
                selected.add(id);
                // Edited local intervals participate in the LAB union, while
                // the existing residual and major-road owners keep their scope.
                if(state==2)edited++;
                return state==1;
            }
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new CancellationException();}
        catch(CancellationException ex){throw ex;}
        catch(Exception ex){
            if(engine!=null){engine.close();engine=null;}
            return defer(ex.getClass().getSimpleName());
        }
        return false;
    }
    // Form display sections while contributor intervals are still available.
    // Public and native IDs can describe the same ordered or reversed OSM edge.
    static String physical(String id){
        if(id.startsWith("osm:") || id.startsWith("public:road:") || id.startsWith("public:footway:")){
            int i=id.lastIndexOf(':');
            return id.substring(id.lastIndexOf(':',i-1)+1);
        }
        return id;
    }
    private static boolean same(org.json.JSONArray p,org.json.JSONArray q){
        return Math.round(p.optDouble(0)*1e7)==Math.round(q.optDouble(0)*1e7)
            && Math.round(p.optDouble(1)*1e7)==Math.round(q.optDouble(1)*1e7);
    }
    static LocalRoadCoverage.Section combine(LocalRoadCoverage.Section axis,LocalRoadCoverage.Section other){
        if(axis==null || !physical(axis.id).equals(physical(other.id)))return null;
        boolean reverse=same(axis.first,other.last)&&same(axis.last,other.first);
        if(!reverse && !(same(axis.first,other.first)&&same(axis.last,other.last)))return null;
        Map<String,int[]> history=new LinkedHashMap<>(axis.history);
        for(Map.Entry<String,int[]> entry:other.history.entrySet()){
            int[] input=entry.getValue(),spans=new int[input.length];
            for(int i=0;i<input.length;i++){
                int v=reverse?other.length-input[input.length-1-i]:input[i];
                spans[i]=(int)Math.round(v*(double)axis.length/other.length);
                if((i&1)!=0 && spans[i]<=spans[i-1])return null;
            }
            // Preserve distinct provenance when both rows belong to the same journey.
            if(history.put(entry.getKey(),spans)!=null)return null;
        }
        try{return new LocalRoadCoverage.Section(axis.id,axis.label,axis.length,axis.first,axis.last,history);}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    void releaseEngine(){if(engine!=null){engine.close();engine=null;}}
    void finish(MapActivity.MapRoutes out,LocalRoadCoverage local)throws Exception{
        finish(out,local,null);
    }
    void finish(MapActivity.MapRoutes out,LocalRoadCoverage local,ARoadProgressCalculator major)throws Exception{
        releaseEngine();
        ClassifiedIntervals catalogue=null;
        if(major!=null)try{catalogue=new ClassifiedIntervals(app.getAssets(),major);}
        catch(java.io.IOException absent){PerformanceDiagnostics.timing("map_classified_unavailable",0,"fallback=physical");}
        final ClassifiedIntervals classified=catalogue;
        Map<String,LocalRoadCoverage.Section> axes=new LinkedHashMap<>();
        int[] merged={0};
        if(!selected.isEmpty())ledger.sections(selected,true,s->{
            String key=physical(s.id);
            LocalRoadCoverage.Section previous=axes.putIfAbsent(key,s);
            if(previous==null)return;
            LocalRoadCoverage.Section union=combine(previous,s);
            if(union!=null){axes.put(key,union);merged[0]++;}
            else{if(classified==null || !classified.accept(s)){out.localRoadSections.add(s);out.localRoadSegments.addAll(s.lines);}}
        });
        local.drainSections(s->{
            // Keep the exact 322 physical union for accounting, including repeated
            // intervals. Only its display membership is replaced.
            out.localRoadMillimetres+=s.uniqueMillimetres;
            if(!selected.isEmpty() && s.history.keySet().removeAll(selected)){
                if(s.history.isEmpty())return;
                try{s=new LocalRoadCoverage.Section(s.id,s.label,s.length,s.first,s.last,s.history);}
                catch(Exception e){throw new IllegalStateException(e);}
            }
            if(!axes.isEmpty()){
                String key=physical(s.id);
                LocalRoadCoverage.Section union=combine(axes.get(key),s);
                if(union!=null){axes.put(key,union);merged[0]++;return;}
            }
            if(classified==null || !classified.accept(s)){out.localRoadSections.add(s);out.localRoadSegments.addAll(s.lines);}
        });
        if(!selected.isEmpty()){
            for(LocalRoadCoverage.Section s:axes.values()){
                if(classified==null || !classified.accept(s)){out.localRoadSections.add(s);out.localRoadSegments.addAll(s.lines);}
            }
            axes.clear();
            for(R511Ledger.Detail kind:R511Ledger.Detail.values())
                ledger.details(selected,kind,s->out.localRoadSegments.addAll(s.lines));
        }
        if(ledger!=null && ledger.degenerate>0)out.footFallbackIncomplete=true;
        if(classified!=null)PerformanceDiagnostics.timing("map_classified_union",0,
                "axes="+classified.direct+" aliases="+classified.projected);
        out.labSources=selected.size();
        out.labPending=pending;
        out.hasFootLinks|=!selected.isEmpty()||pending>0;
        PerformanceDiagnostics.timing("map_lab_surface",0,"sources="+selected.size()+" prepared="+prepared+
             " cache_hits="+hits+" pending="+pending+" shared_edges="+merged[0]+" reasons="+reasons+" variants="+(ledger==null?0:ledger.variants)
             +" degenerate="+(ledger==null?0:ledger.degenerate)+" extra_credit_mm=0 build="+BuildConfig.VERSION_CODE);
    }
    public void close(){if(engine!=null)engine.close();if(ledger!=null)ledger.close();}
}
