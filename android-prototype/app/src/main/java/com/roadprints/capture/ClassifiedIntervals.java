package com.roadprints.capture;

import android.content.res.AssetManager;
import java.io.*;
import java.nio.ByteBuffer;
import org.json.JSONArray;

/** Exact r511 axes and verified OSM aliases. No nearest-road fallback. */
final class ClassifiedIntervals {
    private static final int AXIS=28, ALIAS=76;
    private final ByteBuffer data;
    private final int axes,aliases,offset;
    private final ARoadProgressCalculator calculator;
    int direct,projected;
    ClassifiedIntervals(AssetManager assets,ARoadProgressCalculator calculator)throws IOException {
        this.calculator=calculator;
        try(android.content.res.AssetFileDescriptor fd=assets.openFd("lab511/classified.bin");
            FileInputStream in=fd.createInputStream()){
            ByteBuffer mapped=in.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_ONLY,fd.getStartOffset(),fd.getLength());
            axes=mapped.getInt();aliases=mapped.getInt();
            if(axes<1||axes>65000||aliases<1||aliases>1000000)throw new IOException("Invalid r511 index");
            offset=axes*AXIS;
            if(mapped.remaining()!=offset+aliases*ALIAS)throw new IOException("Invalid classified length");
            data=mapped.slice();
        }
    }
    private boolean same(int i,JSONArray p){
        return data.getInt(i)==Math.round(p.optDouble(0)*1e7)
            && data.getInt(i+4)==Math.round(p.optDouble(1)*1e7);
    }
    private int direction(int i,LocalRoadCoverage.Section s){
        if(same(i,s.first)&&same(i+8,s.last))return 1;
        if(same(i,s.last)&&same(i+8,s.first))return -1;
        return 0;
    }
    private int find(int ref,int path,int edge){
        int l=0,h=axes;
        while(l<h){
            int m=(l+h)>>>1,i=m*AXIS;
            int c=Integer.compare(data.getInt(i),ref);
            if(c==0)c=Integer.compare(data.getInt(i+4),path);
            if(c==0)c=Integer.compare(data.getInt(i+8),edge);
            if(c==0)return i;
            if(c<0)l=m+1;else h=m;
        }
        return -1;
    }
    // Preflight the complete union before transfer. A gap or changed
    // geometry keeps the section with its existing owner.
    boolean accept(LocalRoadCoverage.Section s){
        if(s.length<=0 || s.lines.isEmpty())return false;
        try{
            if(s.id.startsWith("road:os:GB:A")){
                String[] fields=s.id.split(":");
                if(fields.length!=6)return false;
                int ref=Integer.parseInt(fields[3].substring(1)),path=Integer.parseInt(fields[4]),edge=Integer.parseInt(fields[5]);
                int at=find(ref,path,edge);
                if(at<0)return false;
                int dir=direction(at+12,s);
                if(dir==0 || !calculator.hasClassified(ref))return false;
                for(LocalRoadCoverage.Line line:s.lines){
                    double a=line.interval().start()/(double)s.length,b=line.interval().end()/(double)s.length;
                    calculator.addClassified(ref,path,edge,dir==1?a:1-b,dir==1?b:1-a,s.history.keySet());
                }
                direct++;
                return true;
            }

            String key=R511Map.physical(s.id);
            int split=key.indexOf(':');
            if(split<=0 || split!=key.lastIndexOf(':'))return false;
            long x=Long.parseLong(key.substring(0,split)),y=Long.parseLong(key.substring(split+1));
            int l=0,h=aliases;
            while(l<h){
                int m=(l+h)>>>1,i=offset+m*ALIAS;
                long a=data.getLong(i),b=data.getLong(i+8);
                if(a<x || (a==x && b<y))l=m+1;else h=m;
            }
            if(l==aliases)return false;
            int first=offset+l*ALIAS;
            if(data.getLong(first)!=x || data.getLong(first+8)!=y)return false;
            int dir=direction(first+16,s);
            if(dir==0)return false;
            for(int pass=0;pass<2;pass++)for(LocalRoadCoverage.Line line:s.lines){
                double lo=line.interval().start()/(double)s.length,hi=line.interval().end()/(double)s.length;
                double cursor=dir==1?lo:1-hi,end=dir==1?hi:1-lo;
                for(int i=first;i<data.capacity() && data.getLong(i)==x && data.getLong(i+8)==y && cursor<end;i+=ALIAS){
                    double a=data.getDouble(i+32),b=data.getDouble(i+40);
                    if(b<=cursor)continue;
                    if(a>cursor || direction(i+16,s)!=dir)return false;
                    int ref=data.getInt(i+48);
                    if(!calculator.hasClassified(ref))return false;
                    double stop=Math.min(b,end);
                    if(pass==1){
                        double u=data.getDouble(i+60),v=data.getDouble(i+68);
                        double p=cursor==a?u:u+(v-u)*(cursor-a)/(b-a);
                        double q=stop==b?v:u+(v-u)*(stop-a)/(b-a);
                        calculator.addClassified(ref,data.getInt(i+52),data.getInt(i+56),Math.min(p,q),Math.max(p,q),s.history.keySet());
                    }
                    cursor=stop;
                }
                if(cursor<end)return false;
            }
            projected++;
            return true;
        }catch(NumberFormatException invalid){return false;}
    }
}
