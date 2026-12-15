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
    private int pending,hits,prepared,edited;
    private final long start=android.os.SystemClock.elapsedRealtime();
    R511Map(Context app){this.app=app;}
    boolean accept(String id, File file,String token, LocalRoadCoverage.Prepared coverage){
        try{
            if(ledger==null)ledger=new R511Ledger(new File(app.getCacheDir(),"surface-323-1.db"));
            int state=ledger.displayState(id,token);
            if(state==-2 && !R511Contributions.hasRoadEdits(file)){
                if(!token.equals(JourneyStore.fileToken(file))){pending++;return false;}
                ledger.replace(id,new org.json.JSONObject().put("claims",new org.json.JSONArray()),"327/"+token,false);
                state=0;
            }
            if(state<0){
                long free=Runtime.getRuntime().maxMemory()-Runtime.getRuntime().totalMemory()+Runtime.getRuntime().freeMemory();
                if(android.os.SystemClock.elapsedRealtime()-start>100000 || file.length()>4194304 ||
                    free<16777216L+file.length()*12){pending++;return false;}
                if(engine==null)engine=new R511Surface(app);
                state=R511Contributions.refresh(file,id,token,coverage,engine,ledger);
                prepared++;
            }else hits++;
            if(state>0 && token.equals(JourneyStore.fileToken(file))){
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
            pending++;
        }
        return false;
    }
    void finish(MapActivity.MapRoutes out,LocalRoadCoverage local)throws Exception{
        if(engine!=null){engine.close();engine=null;}
        local.drainSections(s->{
            // Keep the exact 322 physical union for accounting, including repeated
            // intervals. Only its display membership is replaced.
            out.localRoadMillimetres+=s.uniqueMillimetres;
            if(!selected.isEmpty() && s.history.keySet().removeAll(selected)){
                if(s.history.isEmpty())return;
                try{s=new LocalRoadCoverage.Section(s.id,s.label,s.length,s.first,s.last,s.history);}
                catch(Exception e){throw new IllegalStateException(e);}
            }
            out.localRoadSections.add(s);
            out.localRoadSegments.addAll(s.lines);
        });
        if(!selected.isEmpty()){
            ledger.sections(selected,true,s->{
                out.localRoadSections.add(s);out.localRoadSegments.addAll(s.lines);
            });
            for(R511Ledger.Detail kind:R511Ledger.Detail.values())
                ledger.details(selected,kind,s->out.localRoadSegments.addAll(s.lines));
        }
        if(ledger!=null && ledger.degenerate>0)out.footFallbackIncomplete=true;
        out.labSources=selected.size();
        out.labPending=pending;
        out.hasFootLinks|=!selected.isEmpty()||pending>0;
        PerformanceDiagnostics.timing("map_lab_surface",0,"sources="+selected.size()+" prepared="+prepared+
             " cache_hits="+hits+" pending="+pending+" variants="+(ledger==null?0:ledger.variants)
             +" degenerate="+(ledger==null?0:ledger.degenerate)+" extra_credit_mm=0 build="+BuildConfig.VERSION_CODE);
    }
    public void close(){if(engine!=null)engine.close();if(ledger!=null)ledger.close();}
}
