package com.roadprints.capture;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;

/** Disposable derived data. Replace per-source intervals atomically, union only for display. */
final class R511Ledger implements AutoCloseable {
    private final SQLiteDatabase db;
    R511Ledger(java.io.File cache) {
        db=SQLiteDatabase.openOrCreateDatabase(cache,null);
        db.execSQL("CREATE TABLE IF NOT EXISTS claims(source TEXT,axis TEXT,x REAL,y REAL,u REAL,v REAL,l REAL,h REAL,visual INTEGER)");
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
                db.execSQL("INSERT INTO claims VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{id,axis.getString("key"),
                        a.getDouble(0),a.getDouble(1),b.getDouble(0),b.getDouble(1),Math.min(l,h),Math.max(l,h),c.optBoolean("displayOnly")?1:0});
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    interface Draw {void line(String key,double x,double y,double u,double v,double start,double end);}
    void stream(Draw output){ stream(output,true); }
    void stream(Draw output,boolean includeDisplayOnly){
        try(Cursor c=db.rawQuery("SELECT axis,x,y,u,v,l,h FROM claims "+(includeDisplayOnly?"":"WHERE visual=0 ")+"ORDER BY axis,l,h",null)){
            String key=null;double x=0,y=0,u=0,v=0,l=0,h=0;
            while(c.moveToNext()){
                String next=c.getString(0);
                if(next.equals(key)&&(x!=c.getDouble(1)||y!=c.getDouble(2)||u!=c.getDouble(3)||v!=c.getDouble(4)))
                    throw new IllegalStateException("reference identity collision");
                if(next.equals(key)&&c.getDouble(5)<=h){h=Math.max(h,c.getDouble(6));continue;}
                if(key!=null)output.line(key,x,y,u,v,l,h);
                key=next;x=c.getDouble(1);y=c.getDouble(2);u=c.getDouble(3);v=c.getDouble(4);l=c.getDouble(5);h=c.getDouble(6);
            }
            if(key!=null)output.line(key,x,y,u,v,l,h);
        }
    }
    public void close(){db.close();}
}
