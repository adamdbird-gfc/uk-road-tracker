package com.roadprints.capture;

import java.io.*;
import java.util.BitSet;
import java.util.zip.GZIPInputStream;

/** r511 partitions each canonical axis at all alias boundaries. One bit per interval. */
final class RailCorridors {
    static final String SOURCE="cea7233a920bdc90130da19a4c2d5ac82e7e7001d4213c996d171c95abd4f48f";
    final int[] offsets, refs, lengths;
    private final BitSet used=new BitSet();
    private final long gross;
    long total;
    long covered,held;
    private int[] conflicts=new int[0];

    RailCorridors(int[] offsets,int[] refs,int[] lengths) {
        this.offsets=offsets;
        this.refs=refs;
        this.lengths=lengths;
        long sum=0;
        for(int value:lengths) sum+=value;
        gross=total=sum;
    }

    static RailCorridors read(InputStream stream,String digest) throws IOException {
        try(var in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(stream)))) {
            if(!SOURCE.equals(digest) || in.readInt()!=0x52504331 || in.readInt()!=400969
                    || in.readInt()!=749819 || in.readInt()!=1089146) throw new IOException("Unknown corridor catalogue");
            for(int i=0;i<64;i+=2) if(in.readUnsignedByte()!=Integer.parseInt(digest.substring(i,i+2),16))
                throw new IOException("Different track network");
            int[] offsets=new int[400970],refs=new int[1089146],lengths=new int[749819];
            for(int i=1;i<offsets.length;i++) {
                int n=in.readInt();
                if(n<=0 || n>refs.length-offsets[i-1]) throw new IOException("Invalid interval count");
                offsets[i]=offsets[i-1]+n;
            }
            if(offsets[400969]!=refs.length) throw new IOException("Incomplete index");
            int ref=0;
            for(int i=0;i<refs.length;i++) {
                ref+=in.readInt();
                if(ref<0 || ref>=lengths.length) throw new IOException("Invalid interval");
                refs[i]=ref;
            }
            for(int i=0;i<lengths.length;i++) if((lengths[i]=in.readInt())<0) throw new IOException("Invalid distance");
            var ledger=new RailCorridors(offsets,refs,lengths);
            int count=in.readInt();
            if(count<0 || count>3000000) throw new IOException("Invalid conflict index");
            ledger.conflicts=new int[count];
            long fullOverlap=0;
            for(int i=0;i<count;) {
                int id=in.readInt(),mm=in.readInt(),n=in.readInt();
                if(id<0 || id>=lengths.length || mm<=0 || mm>lengths[id] || n<1 || n>count-i-3)
                    throw new IOException("Invalid parallel span");
                fullOverlap+=mm;
                ledger.conflicts[i++]=id;
                ledger.conflicts[i++]=mm;
                ledger.conflicts[i++]=n;
                while(n-->0) {
                    int other=in.readInt();
                    if(other<0 || other>=id) throw new IOException("Invalid parallel alternative");
                    ledger.conflicts[i++]=other;
                }
            }
            // The full network undergoes precisely the same settlement as a trip union.
            ledger.total=ledger.gross-fullOverlap;
            if(in.read()!=-1 || ledger.total!=14959686968L) throw new IOException("Unexpected network length");
            return ledger;
        }
    }

    void credit(int edge) {
        for(int i=offsets[edge];i<offsets[edge+1];i++) {
            int atom=refs[i];
            if(!used.get(atom)) {
                used.set(atom);
                covered+=lengths[atom];
            }
        }
    }

    // A conflict is not a proven alias. Withhold only the intersecting
    // millimetres when both alternatives are present, irrespective of trip order.
    void settle() {
        covered+=held;
        held=0;
        for(int i=0;i<conflicts.length;) {
            int id=conflicts[i++],mm=conflicts[i++],count=conflicts[i++];
            int end=i+count;
            if(used.get(id)) for(int j=i;j<end;j++) if(used.get(conflicts[j])) {
                held+=mm;
                break;
            }
            i=end;
        }
        covered-=held;
    }

    boolean full(int edge) {
        for(int i=offsets[edge];i<offsets[edge+1];i++) if(!used.get(refs[i])) return false;
        return true;
    }
}
