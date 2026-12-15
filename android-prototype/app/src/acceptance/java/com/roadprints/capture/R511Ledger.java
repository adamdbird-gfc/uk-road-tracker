package com.roadprints.capture;

import java.util.*;
import java.io.IOException;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;

/** Disposable derived data. Replace per-source intervals atomically, union only for display. */
final class R511Ledger implements AutoCloseable {
    private final SQLiteDatabase db;
    R511Ledger(java.io.File cache) {
        db=SQLiteDatabase.openOrCreateDatabase(cache,null);
        db.execSQL("CREATE TABLE IF NOT EXISTS claims(source TEXT,axis TEXT,x REAL,y REAL,u REAL,v REAL,l REAL,h REAL,visual INTEGER,label TEXT)");
        db.execSQL("CREATE INDEX IF NOT EXISTS coverage ON claims(axis,l,h)");
        db.execSQL("CREATE INDEX IF NOT EXISTS contributor ON claims(source)");
    }
    void replace(String id,JSONObject prepared)throws Exception{
        JSONArray rows=prepared.getJSONArray("claims");
        db.beginTransaction();
        try{
            db.delete("claims","source=?",new String[]{id});
            for(int i=0;i<rows.length();i++){
                JSONObject c=rows.getJSONObject(i),axis=c.getJSONObject("axis");
                JSONArray a=axis.getJSONArray("a"),b=axis.getJSONArray("b");
                double l=c.getDouble("from"),h=c.getDouble("to");
                if(!(l>=0&&l<=1&&h>=0&&h<=1))throw new JSONException("invalid interval");
                if(l==h)continue;
                db.execSQL("INSERT INTO claims VALUES(?,?,?,?,?,?,?,?,?,?)",new Object[]{id,axis.getString("key"),
                        a.getDouble(0),a.getDouble(1),b.getDouble(0),b.getDouble(1),Math.min(l,h),Math.max(l,h),c.optBoolean("displayOnly")?1:0,axis.optString("label","")});
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    // Feed the existing native renderer one physical or canonical section at a time.
    // Reuse the native interval union and contributor hit testing, including filters.
    // Display-only intervals must never enter the progress calculation.
    void sections(java.util.Set<String> selected, boolean includeDisplayOnly,
                  java.util.function.Consumer<LocalRoadCoverage.Section> sink) throws Exception {
        try(Cursor c=db.rawQuery("SELECT axis,x,y,u,v,l,h,source,label FROM claims "+
                (includeDisplayOnly?"":"WHERE visual=0 ")+"ORDER BY axis,source,l,h",null)){
            boolean row=c.moveToFirst();
            while(row){
                String axis=c.getString(0),label=c.getString(8);
                double x=c.getDouble(1),y=c.getDouble(2),u=c.getDouble(3),v=c.getDouble(4);
                int mm=Math.toIntExact(Math.round(111320000.0*Math.hypot((u-x)*Math.cos(Math.toRadians((y+v)/2)),v-y)));
                if(mm<=0)throw new IOException("invalid surface axis");
                Map<String,int[]> history=new LinkedHashMap<>();
                do {
                    String id=c.getString(7);
                    boolean retain=selected==null||selected.contains(id);
                    int[] spans=new int[4];
                    int n=0;
                    do {
                        if(x!=c.getDouble(1)||y!=c.getDouble(2)||u!=c.getDouble(3)||v!=c.getDouble(4))
                            throw new IOException("conflicting axis identity");
                        if(retain){
                            int a=(int)Math.round(c.getDouble(5)*mm),b=(int)Math.round(c.getDouble(6)*mm);
                            if(b>a){
                                if(n>0&&a<=spans[n-1])spans[n-1]=Math.max(spans[n-1],b);
                                else{
                                    if(n==spans.length)spans=Arrays.copyOf(spans,n*2);
                                    spans[n++]=a;spans[n++]=b;
                                }
                            }
                        }
                        row=c.moveToNext();
                    }while(row&&axis.equals(c.getString(0))&&id.equals(c.getString(7)));
                    if(n>0)history.put(id,Arrays.copyOf(spans,n));
                }while(row&&axis.equals(c.getString(0)));
                if(!history.isEmpty())sink.accept(new LocalRoadCoverage.Section(axis,label,mm,
                        new JSONArray().put(x).put(y),new JSONArray().put(u).put(v),history));
            }
        }
    }
    public void close(){db.close();}
}
