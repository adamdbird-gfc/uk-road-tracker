package com.roadprints.capture;

import java.util.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;

/** Disposable derived data. Replace per-source intervals atomically, union only for display. */
final class R511Ledger implements AutoCloseable {
    private final SQLiteDatabase db;
    R511Ledger(java.io.File cache) {
        db=SQLiteDatabase.openOrCreateDatabase(cache,null);
        db.execSQL("CREATE TABLE IF NOT EXISTS revisions(source TEXT PRIMARY KEY, stamp TEXT, usable INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS claims(source TEXT,axis TEXT,x REAL,y REAL,u REAL,v REAL,l REAL,h REAL,visual INTEGER,label TEXT)");
        db.execSQL("CREATE INDEX IF NOT EXISTS coverage ON claims(axis,l,h)");
        db.execSQL("CREATE INDEX IF NOT EXISTS contributor ON claims(source)");
    }
    int cached(String id,String stamp){
        try(Cursor c=db.rawQuery("SELECT usable FROM revisions WHERE source=? AND stamp=?",new String[]{id,stamp})){
            return c.moveToFirst()?c.getInt(0):-1;
        }
    }
    // Preserve valid 325 contributions. Legacy negative rows require one
    // recheck for owner exclusions. The prefixed stamp isolates rollback.
    int displayState(String id,String stamp){
        int old=cached(id,stamp);
        if(old==1)return old;
        int updated=cached(id,"327/"+stamp);
        return updated>=0?updated:(old==0?-2:-1);
    }
    void replace(String id,JSONObject prepared)throws Exception{replace(id,prepared,"",true);}
    void replace(String id,JSONObject prepared,String stamp,boolean usable)throws Exception{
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
            JSONArray evidence=prepared.optJSONArray("evidence");
            for(int i=0;evidence!=null&&i<evidence.length();i++){
                JSONObject e=evidence.getJSONObject(i);
                int kind=switch(e.getString("coverageState")){
                    case "provisional" -> 3;
                    case "ambiguous" -> 4;
                    default -> throw new JSONException("unknown evidence");
                };
                detail(id,e.getJSONArray("a"),e.getJSONArray("b"),kind);
            }
            JSONArray links=prepared.optJSONArray("accessLinks");
            for(int i=0;links!=null&&i<links.length();i++){
                JSONArray path=links.getJSONArray(i);
                for(int j=1;j<path.length();j++)detail(id,path.getJSONArray(j-1),path.getJSONArray(j),2);
            }
            db.execSQL("INSERT OR REPLACE INTO revisions VALUES(?,?,?)",new Object[]{id,stamp,usable?(prepared.optBoolean("edited")?2:1):0});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    // Only consecutive vertices supplied by r511. Never bridge two paths.
    private void detail(String source,JSONArray a,JSONArray b,int type)throws Exception{
        double x=a.getDouble(0),y=a.getDouble(1),u=b.getDouble(0),v=b.getDouble(1);
        if(x>u||(x==u&&y>v)){JSONArray swap=a;a=b;b=swap;
            x=a.getDouble(0);y=a.getDouble(1);u=b.getDouble(0);v=b.getDouble(1);}
        if(Math.round(111320000.0*Math.hypot((u-x)*Math.cos(Math.toRadians((y+v)/2)),v-y))==0)return;
        String axis="detail:"+type+":"+x+":"+y+":"+u+":"+v;
        db.execSQL("INSERT INTO claims VALUES(?,?,?,?,?,?,?,?,?,?)",
            new Object[]{source,axis,x,y,u,v,0,1,type,""});
    }
    // Feed the existing native renderer one physical or canonical section at a time.
    // Reuse the native interval union and contributor hit testing, including filters.
    // Display-only intervals must never enter the progress calculation.
    void sections(java.util.Set<String> selected, boolean includeDisplayOnly,
                  java.util.function.Consumer<LocalRoadCoverage.Section> sink) throws Exception {
        stream(selected,includeDisplayOnly?"visual IN (0,1)":"visual=0",sink);
    }
    enum Detail { ACCESS, PROVISIONAL, AMBIGUOUS }
    void details(Set<String> selected,Detail type,java.util.function.Consumer<LocalRoadCoverage.Section> sink)throws Exception{
        stream(selected,"visual="+(2+type.ordinal()),sink);
    }
    // OSM source points have seven decimal places. Twelve retain substantially
    // more precision while removing native projection round-trip noise. Group
    // only identical ordered endpoints on the same axis, including old cache rows.
    // Different geometries must never share fractions or abort unrelated axes.
    private static boolean same(Cursor c,String axis,double x,double y,double u,double v){
        return axis.equals(c.getString(0)) && x==c.getDouble(1) && y==c.getDouble(2)
                && u==c.getDouble(3) && v==c.getDouble(4);
    }
    int variants,degenerate;
    private void stream(Set<String> selected,String predicate,java.util.function.Consumer<LocalRoadCoverage.Section> sink)throws Exception{
        try(Cursor c=db.rawQuery("SELECT axis,round(x,12),round(y,12),round(u,12),round(v,12),l,h,source,label FROM claims "+
                "WHERE "+predicate+" "+"ORDER BY 1,2,3,4,5,8,6,7",null)){
            String previous=null;
            boolean row=c.moveToFirst();
            while(row){
                String axis=c.getString(0),label=c.getString(8);
                double x=c.getDouble(1),y=c.getDouble(2),u=c.getDouble(3),v=c.getDouble(4);
                int mm=Math.toIntExact(Math.round(111320000.0*Math.hypot((u-x)*Math.cos(Math.toRadians((y+v)/2)),v-y)));
                if(mm<=0){
                    if(selected==null||selected.contains(c.getString(7)))degenerate++;
                    row=c.moveToNext();
                    continue;
                }
                Map<String,int[]> history=new LinkedHashMap<>();
                do {
                    String id=c.getString(7);
                    boolean retain=selected==null||selected.contains(id);
                    int[] spans=new int[4];
                    int n=0;
                    do {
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
                    }while(row&&same(c,axis,x,y,u,v)&&id.equals(c.getString(7)));
                    if(n>0)history.put(id,Arrays.copyOf(spans,n));
                }while(row&&same(c,axis,x,y,u,v));
                if(history.isEmpty())continue;
                String id=axis;
                if(axis.equals(previous)){
                    variants++;
                    id=axis+"@"+x+","+y+","+u+","+v;
                }
                previous=axis;
                sink.accept(new LocalRoadCoverage.Section(id,label,mm,
                        new JSONArray().put(x).put(y),new JSONArray().put(u).put(v),history));
            }
        }
    }
    public void close(){db.close();}
}
