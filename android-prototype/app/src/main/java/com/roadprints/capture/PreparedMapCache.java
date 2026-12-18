package com.roadprints.capture;

import com.roadprints.capture.MapActivity.MapRoutes;
import com.roadprints.capture.MapActivity.RoadCoverageSegment;
import org.json.JSONArray;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Disposable, revision-bound copy of a settled large all-journeys view.
 * Geometry streams directly between the existing display objects and disk.
 * Never changes the in-process retention threshold or a mileage ledger. */
final class PreparedMapCache {
    private static final int MAGIC=0x52503335;
    private static final long MAX=64L<<20;
    private static final String NAME="prepared-map-335.bin";

    static boolean eligible(MapRoutes m){
        return m.snapshotPoints()>360000 && m.localReferenceAvailable && !m.localCoverageResourceDegraded
                && !m.internationalCoverageIncomplete && !m.footFallbackIncomplete
                && m.labPending==0 && m.footMajorPending==0
                && m.extraCovered.held==0 && m.extraRemaining.held==0
                && MatchedCorridorAccumulator.coherent(m.sections,m.corridorContributorIds,m.footResidualIndices);
    }
    private static void guard()throws IOException{
        Runtime r=Runtime.getRuntime();
        if(Thread.currentThread().isInterrupted() || r.maxMemory()-r.totalMemory()+r.freeMemory() < (16L<<20))
            throw new IOException();
    }
    static boolean write(File dir,long revision,MapRoutes m){
        long start=android.os.SystemClock.elapsedRealtime();
        File tmp=null;
        try{
            guard();
            if(!eligible(m))return false;
            tmp=File.createTempFile("map335",".tmp",dir);
            CRC32 sum=new CRC32();
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(
                    new CheckedOutputStream(new FileOutputStream(tmp),sum),65536))){
                out.writeInt(MAGIC);
                out.writeLong(revision);
                out.writeLong(m.snapshotPoints());
                new PreparedMapCache(null,out).transfer(m);
                out.flush();
                if(out.size()>MAX-8)throw new IOException();
                out.writeLong(sum.getValue());
            }
            if(!tmp.renameTo(new File(dir,NAME)))return false;
            PerformanceDiagnostics.timing("map_binary_write",android.os.SystemClock.elapsedRealtime()-start,
                    "points="+m.snapshotPoints()+" bytes="+new File(dir,NAME).length());
            return true;
        }catch(Exception ignored){return false;}
        finally{if(tmp!=null)tmp.delete();}
    }
    static MapRoutes read(File dir,long revision){
        File file=new File(dir,NAME);
        if(!file.isFile())return null;
        long start=android.os.SystemClock.elapsedRealtime();
        try(FileInputStream raw=new FileInputStream(file)){
            guard();
            long length=raw.getChannel().size();
            if(length<28 || length>MAX)return null;
            // Validate before trusting any counts. Keep the same descriptor across rename.
            CRC32 sum=new CRC32();
            byte[] block=new byte[65536];
            for(long left=length-8;left>0;){
                int n=raw.read(block,0,(int)Math.min(left,block.length));
                if(n<=0)return null;
                sum.update(block,0,n);
                left-=n;
            }
            if(new DataInputStream(raw).readLong()!=sum.getValue())return null;
            raw.getChannel().position(0);
            DataInputStream in=new DataInputStream(new BufferedInputStream(raw,65536));
            if(in.readInt()!=MAGIC || in.readLong()!=revision)return null;
            long points=in.readLong();
            MapRoutes m=new MapRoutes();
            new PreparedMapCache(in,null).transfer(m);
            if(in.readLong()!=sum.getValue() || in.read()!=-1 || points!=m.snapshotPoints() || !eligible(m))return null;
            guard();
            PerformanceDiagnostics.timing("map_binary_read",android.os.SystemClock.elapsedRealtime()-start,"points="+points);
            return m;
        }catch(Exception malformed){return null;}
    }

    private final DataInputStream in;
    private final DataOutputStream out;
    private final boolean reading;
    private PreparedMapCache(DataInputStream in,DataOutputStream out){
        this.in=in;this.out=out;reading=in!=null;
    }
    private int number(int v)throws IOException{if(reading)return in.readInt();out.writeInt(v);return v;}
    private int count(int v)throws IOException{
        int n=number(v);
        if(n<0 || n>2_000_000 || (!reading && out.size()>MAX))throw new IOException();
        return n;
    }
    private boolean flag(boolean v)throws IOException{if(reading)return in.readBoolean();out.writeBoolean(v);return v;}
    private void strings(Set<String> ids)throws IOException{
        if(reading){for(int i=count(0);i>0;i--)ids.add(in.readUTF());}
        else{count(ids.size());for(String id:ids)out.writeUTF(id);}
    }
    private JSONArray point(JSONArray p)throws Exception{
        if(reading)return new JSONArray().put(in.readDouble()).put(in.readDouble());
        if(p.length()!=2)throw new IOException();
        out.writeDouble(p.getDouble(0));out.writeDouble(p.getDouble(1));return p;
    }
    private JSONArray line(JSONArray line)throws Exception{
        int n=count(reading?0:line.length());
        if(reading)line=new JSONArray();
        for(int i=0;i<n;i++){
            if((i&4095)==0 && i>0)guard();
            if(reading)line.put(point(null));else point(line.getJSONArray(i));
        }
        return line;
    }
    private void lines(List<JSONArray> list)throws Exception{
        int n=count(list.size());
        for(int i=0;i<n;i++){
            if((i&255)==0)guard();
            if(reading)list.add(line(null));else line(list.get(i));
        }
    }
    private void local(MapRoutes m)throws Exception{
        // A section may own multiple disjoint lines. Display-only detail and
        // foot links have no membership in the credited section list.
        int size=count(m.localRoadSegments.size()),member=0;
        Map<String,String> ids=new HashMap<>();
        for(int i=0;i<size;){
            if((i&255)==0)guard();
            LocalRoadCoverage.Section s=reading?null:m.localRoadSegments.get(i).section();
            boolean included=flag(!reading && member<m.localRoadSections.size() && m.localRoadSections.get(member)==s);
            if(reading){
                String id=in.readUTF(),label=in.readUTF();
                int length=in.readInt();
                JSONArray first=point(null),last=point(null);
                Map<String,int[]> history=new LinkedHashMap<>(2);
                for(int j=count(0);j>0;j--){
                    String key=ids.computeIfAbsent(in.readUTF(),k->k);
                    int[] pairs=new int[count(0)];
                    if(pairs.length%2!=0)throw new IOException();
                    for(int k=0;k<pairs.length;k++)pairs[k]=in.readInt();
                    history.put(key,pairs);
                }
                s=new LocalRoadCoverage.Section(id,label,length,first,last,history);
                if(included)m.localRoadSections.add(s);
                m.localRoadSegments.addAll(s.lines);
            }else{
                out.writeUTF(s.id);out.writeUTF(s.label);out.writeInt(s.length);
                point(s.first);point(s.last);
                count(s.history.size());
                for(var item:s.history.entrySet()){
                    out.writeUTF(item.getKey());
                    count(item.getValue().length);
                    for(int x:item.getValue())out.writeInt(x);
                }
                for(int j=0;j<s.lines.size();j++)if(s.lines.get(j)!=m.localRoadSegments.get(i+j))throw new IOException();
            }
            if(included)member++;
            if(s.lines.isEmpty())throw new IOException();
            i+=s.lines.size();
        }
        if(member!=m.localRoadSections.size() || size!=m.localRoadSegments.size())throw new IOException();
    }
    private void transfer(MapRoutes m)throws Exception{
        m.localCoverageDegraded=flag(m.localCoverageDegraded);
        m.hasFootLinks=flag(m.hasFootLinks);
        m.simplified=flag(m.simplified);
        m.matchedJourneys=number(m.matchedJourneys);
        m.labSources=number(m.labSources);
        m.retainedPoints=count(m.retainedPoints);
        m.ferryPoints=count(m.ferryPoints);
        m.motorwayRetainedPoints=count(m.motorwayRetainedPoints);
        m.incompleteMotorwayPoints=count(m.incompleteMotorwayPoints);
        m.coveredMotorwayPoints=count(m.coveredMotorwayPoints);
        m.incompleteARoadPoints=count(m.incompleteARoadPoints);
        m.coveredARoadPoints=count(m.coveredARoadPoints);
        if(reading)m.localRoadMillimetres=in.readLong();else out.writeLong(m.localRoadMillimetres);
        lines(m.sections);lines(m.ferrySections);lines(m.motorwaySections);
        lines(m.incompleteMotorwaySections);lines(m.coveredMotorwaySections);
        lines(m.incompleteARoadSections);lines(m.coveredARoadSections);
        local(m);
        if(reading){
            m.extraCovered.restore(in);m.extraRemaining.restore(in);
            for(int i=count(0);i>0;i--){
                var part=OverseasContinuation.restore(in,OverseasContinuation.TOTAL-m.continuationEdges);
                m.continuations.add(part);m.continuationEdges+=part.size();
            }
            for(int i=count(0);i>0;i--)m.footResidualIndices.add(in.readInt());
            for(int i=count(0);i>0;i--){
                Set<String> ids=new LinkedHashSet<>();strings(ids);m.corridorContributorIds.add(ids);
            }
            byte[] bytes=new byte[count(0)];in.readFully(bytes);
            m.serviceStations=new JSONArray(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
            for(int i=count(0);i>0;i--)m.roadPercentages.put(in.readUTF(),in.readDouble());
            for(int i=count(0);i>0;i--){
                guard();
                var segment=new RoadCoverageSegment(in.readUTF(),line(null),in.readDouble(),in.readDouble(),in.readInt());
                segment.distanceMetres=in.readDouble();m.incompleteRoadSegments.add(segment);
            }
        }else{
            m.extraCovered.writeTo(out);m.extraRemaining.writeTo(out);
            count(m.continuations.size());for(var part:m.continuations)part.writeTo(out);
            count(m.footResidualIndices.size());for(int i:m.footResidualIndices)out.writeInt(i);
            count(m.corridorContributorIds.size());for(var ids:m.corridorContributorIds)strings(ids);
            byte[] bytes=m.serviceStations.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            count(bytes.length);out.write(bytes);
            count(m.roadPercentages.size());
            for(var e:m.roadPercentages.entrySet()){out.writeUTF(e.getKey());out.writeDouble(e.getValue());}
            count(m.incompleteRoadSegments.size());
            for(var s:m.incompleteRoadSegments){
                out.writeUTF(s.label);count(s.points.length/2);
                for(double v:s.points)out.writeDouble(v);
                out.writeDouble(s.completedPercent);out.writeDouble(s.travelledMetres);
                out.writeInt(s.journeyCount);out.writeDouble(s.distanceMetres);
            }
        }
        strings(m.visitedServiceStationIds);
    }
}
