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
    private int[] program=new int[0];
    private int rows;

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
            if(!SOURCE.equals(digest) || in.readInt()!=0x52504332 || in.readInt()!=400969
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
            ledger.readProgram(in);
            ledger.total=ledger.gross-ledger.loss(true);
            if(in.read()!=-1 || ledger.total!=14965555473L) throw new IOException("Unexpected network length");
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

    // Each table removes one interval from a connected set of parallel
    // alternatives. A row compares omitting that interval with retaining it
    // and paying its shared length. Child tables have already been evaluated.
    // Absent intervals can always be omitted for free. Adding an observation
    // therefore increases the minimum loss by at most the observed length.
    long measure(BitSet selection) {
        long sum=0;
        for(int i=selection.nextSetBit(0);i>=0;i=selection.nextSetBit(i+1)) sum+=lengths[i];
        return sum-loss(false,selection);
    }

    private long loss(boolean entireNetwork) { return loss(entireNetwork,used); }

    private long loss(boolean entireNetwork,BitSet selection) {
        int[] scores=new int[rows];
        int cursor=0,row=0;
        long loss=0;
        while(cursor<program.length) {
            int id=program[cursor++],count=program[cursor++];
            int omit=entireNetwork || selection.get(id)?lengths[id]:0;
            for(int i=0;i<count;i++) {
                int without=omit+program[cursor++],children=program[cursor++];
                while(children-->0) without+=scores[program[cursor++]];
                int with=program[cursor++];
                children=program[cursor++];
                while(children-->0) with+=scores[program[cursor++]];
                int best=Math.min(without,with);
                scores[row++]=best;
                if(count==1) loss+=best;
            }
        }
        return loss;
    }

    private void readProgram(DataInputStream in) throws IOException {
        int size=in.readInt();
        rows=in.readInt();
        if(size!=558589 || rows!=88106) throw new IOException("Unexpected settlement program");
        program=new int[size-1];
        int row=0,p=0;
        while(p<program.length) {
            int id=in.readInt(),count=in.readInt();
            if(id<0 || id>=lengths.length || count<=0 || count>rows-row || count>1024
                    || (count&(count-1))!=0 || program.length-p<2+count*4)
                throw new IOException("Invalid interval table");
            program[p++]=id;
            program[p++]=count;
            for(int i=0;i<count*2;i++) {
                int fee=in.readInt(),n=in.readInt();
                if(fee<0 || n<0 || n>program.length-p-2) throw new IOException("Invalid interval cost");
                program[p++]=fee;
                program[p++]=n;
                while(n-->0) {
                    int child=in.readInt();
                    if(child<0 || child>=row) throw new IOException("Invalid interval dependency");
                    program[p++]=child;
                }
            }
            row+=count;
        }
        if(row!=rows) throw new IOException("Incomplete interval tables");
    }

    void settle() {
        covered+=held;
        held=loss(false);
        covered-=held;
    }

    boolean full(int edge) {
        for(int i=offsets[edge];i<offsets[edge+1];i++) if(!used.get(refs[i])) return false;
        return true;
    }
}
