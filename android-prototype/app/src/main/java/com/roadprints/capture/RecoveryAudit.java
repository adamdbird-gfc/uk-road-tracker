package com.roadprints.capture;

import android.content.Context;
import java.io.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONObject;

/** Optional private evidence, available only with an explicit full journey export.
 * No journey identifiers, coordinates or edge IDs in logcat or timing reports. */
final class RecoveryAudit implements AutoCloseable {
    private static final String PREFIX="intervals-335-";
    private File target,tmp;
    private BufferedWriter writer;
    private long remaining=16L<<20;

    RecoveryAudit(Context context){
        try{
            File dir=context.getCacheDir();
            target=new File(dir,PREFIX+JourneyStore.mapRevision(context)+".jsonl");
            tmp=File.createTempFile(PREFIX,".tmp",dir);
            writer=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp),java.nio.charset.StandardCharsets.UTF_8));
        }catch(Exception unavailable){close();}
    }
    void row(String id,String kind,String edge,int start,int end){
        if(writer==null)return;
        try{
            String line=new JSONObject().put("journey_id",id).put("kind",kind).put("edge",edge)
                    .put("start_mm",start).put("end_mm",end).toString();
            remaining-=line.length()+1;
            if(remaining<0){close();return;}
            writer.write(line);
            writer.newLine();
        }catch(Exception error){close();}
    }
    void finish(){
        try{
            if(writer==null)return;
            writer.close();
            writer=null;
            if(tmp.length()>0 && tmp.renameTo(target)){
                File[] old=target.getParentFile().listFiles((dir,name)->name.startsWith(PREFIX)&&name.endsWith(".jsonl"));
                if(old!=null)for(File f:old)if(!f.equals(target))f.delete();
            }
        }catch(Exception ignored){}finally{close();}
    }
    @Override public void close(){
        try{if(writer!=null)writer.close();}catch(IOException ignored){}
        writer=null;
        if(tmp!=null)tmp.delete();
    }
    static void export(Context c,long revision,ZipOutputStream out)throws IOException{
        if(c==null || revision!=JourneyStore.mapRevision(c))return;
        File source=new File(c.getCacheDir(),PREFIX+revision+".jsonl");
        if(!source.isFile())return;
        FileInputStream input;
        try{input=new FileInputStream(source);}catch(FileNotFoundException evicted){return;}
        try(input){
            out.putNextEntry(new ZipEntry("local-road-recovery.jsonl"));
            byte[] buffer=new byte[16384];
            for(int n;(n=input.read(buffer))!=-1;)out.write(buffer,0,n);
            out.closeEntry();
        }
    }
}
