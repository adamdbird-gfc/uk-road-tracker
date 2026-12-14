package com.roadprints.capture;

import java.util.Arrays;
import java.util.BitSet;
import java.io.*;

/** Bounded display-only experiment. No edit to the source sections or ledger.
 * The catalogue supplies candidate identities. A whole target edge must already
 * be covered in the active filter. No transfer of exploration between journeys.
 */
final class CanonicalDisplay {
    interface Lines {
        int size();
        String id(int i);
        double x(int i,boolean end);
        double y(int i,boolean end);
        boolean whole(int i);
    }
    record Plan(BitSet redundant,BitSet hidden) {}
    private static final int SHIFT=18, LIMIT=1<<SHIFT;
    private static long node(String id,boolean high) {
        if(!id.startsWith("osm:"))return -1;
        int k=id.lastIndexOf(':');
        int j=id.lastIndexOf(':',k-1);
        if(j<=3)return -1;
        long n=0;
        for(int i=high?k+1:j+1;i<(high?id.length():k);i++){
            int c=id.charAt(i)-48;
            if(c<0||c>9||n>Long.MAX_VALUE/10)return -1;
            n=n*10+c;
        }
        return n>0 && n<=(Long.MAX_VALUE>>>SHIFT)?n:-1;
    }
    private static int lower(long[] keys,long n){
        int pos=Arrays.binarySearch(keys,n<<SHIFT);
        return pos<0?-pos-1:pos;
    }
    private static int index(long key){return (int)(key&(LIMIT-1));}
    private static boolean matches(Lines lines,int i,boolean end,int x,int y){
        return Math.round(lines.x(i,end)*1e7)==x && Math.round(lines.y(i,end)*1e7)==y;
    }
    private static int lookup(DataInputStream data,Lines lines,long[] keys)throws IOException {
        long a=data.readLong(),b=data.readLong();
        int x=data.readInt(),y=data.readInt(),u=data.readInt(),v=data.readInt();
        int found=-1;
        for(int p=lower(keys,a);p<keys.length && keys[p]>>>SHIFT==a;p++){
            int i=index(keys[p]);
            if(!lines.whole(i)||node(lines.id(i),true)!=b)continue;
            if((matches(lines,i,false,x,y)&&matches(lines,i,true,u,v))||
                    (matches(lines,i,true,x,y)&&matches(lines,i,false,u,v))){
                if(found>=0)return -1;
                found=i;
            }
        }
        return found;
    }
    static Plan plan(Lines lines,InputStream input)throws IOException {
        int n=lines.size();
        if(n>=LIMIT)throw new IOException("display index limit");
        long[] keys=new long[2*n];
        for(int i=0;i<n;i++){
            long a=node(lines.id(i),false),b=node(lines.id(i),true);
            if(a<0||b<=a)throw new IOException("unknown physical identity");
            keys[2*i]=(a<<SHIFT)|i;
            keys[2*i+1]=(b<<SHIFT)|i;
        }
        Arrays.sort(keys);
        DataInputStream data=new DataInputStream(new BufferedInputStream(input));
        if(data.readInt()!=0x52504331)throw new IOException("incompatible catalogue");
        int rows=data.readInt();
        if(rows<0||rows>65000)throw new IOException("catalogue size");
        BitSet redundant=new BitSet(n);
        for(int row=0;row<rows;row++){
            int source=lookup(data,lines,keys),count=data.readUnsignedByte();
            boolean covered=count>0;
            for(int k=0;k<count;k++){
                int target=lookup(data,lines,keys);
                if(target<0||target==source)covered=false;
            }
            if(source>=0&&covered)redundant.set(source);
        }
        if(data.read()!=-1)throw new IOException("unexpected trailing data");
        // Reject an entire connected proposal if any endpoint has a retained
        // neighbour. Partial spans also veto removal. Avoid order-dependent
        // decisions and never create a junction from geometric proximity.
        BitSet hidden=(BitSet)redundant.clone();
        int[] queue=new int[hidden.cardinality()];
        int tail=0;
        for(int p=0;p<keys.length;){
            int start=p;
            boolean boundary=false;
            long node=keys[p]>>>SHIFT;
            while(p<keys.length && keys[p]>>>SHIFT==node)
                if(!redundant.get(index(keys[p++])))boundary=true;
            if(boundary)for(int k=start;k<p;k++){
                int i=index(keys[k]);
                if(hidden.get(i)){hidden.clear(i);queue[tail++]=i;}
            }
        }
        for(int q=0;q<tail;q++){
            String id=lines.id(queue[q]);
            for(int e=0;e<2;e++){
                long a=node(id,e==1);
                for(int p=lower(keys,a);p<keys.length && keys[p]>>>SHIFT==a;p++){
                    int i=index(keys[p]);
                    if(hidden.get(i)){hidden.clear(i);queue[tail++]=i;}
                }
            }
        }
        return new Plan(redundant,hidden);
    }
}
