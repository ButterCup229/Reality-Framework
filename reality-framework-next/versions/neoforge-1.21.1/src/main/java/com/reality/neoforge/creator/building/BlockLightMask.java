package com.reality.neoforge.creator.building;

import java.io.*;
import java.util.BitSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.DataLayer;

/** Immutable BLOCK ownership in one native light array. Minecraft stores X, then Z, then Y. */
public final class BlockLightMask {
    public static final BlockLightMask NONE=new BlockLightMask(new BitSet(),0);
    public static final BlockLightMask ALL=new BlockLightMask(null,4096);
    private final long[] words;
    private final int count;
    private BlockLightMask(BitSet bits,int count){this.words=bits==null?null:bits.toLongArray();this.count=count;}

    public int count(){return count;}
    public boolean includes(int index){return this==ALL||((index>>>6)<words.length&&(words[index>>>6]&(1L<<index))!=0);}
    private static BlockLightMask of(BitSet bits){
        int n=bits.cardinality();
        return n==0?NONE:n==4096?ALL:new BlockLightMask(bits,n);
    }
    public static BlockLightMask box(SectionPos section,int x0,int y0,int z0,int x1,int y1,int z1){
        int x=Math.max(x0,section.minBlockX())-section.minBlockX(),ex=Math.min(x1,section.maxBlockX())-section.minBlockX();
        int y=Math.max(y0,section.minBlockY())-section.minBlockY(),ey=Math.min(y1,section.maxBlockY())-section.minBlockY();
        int z=Math.max(z0,section.minBlockZ())-section.minBlockZ(),ez=Math.min(z1,section.maxBlockZ())-section.minBlockZ();
        if(x>ex||y>ey||z>ez)return NONE;
        if(x==0&&y==0&&z==0&&ex==15&&ey==15&&ez==15)return ALL;
        var bits=new BitSet(4096);
        for(int iy=y;iy<=ey;iy++)for(int iz=z;iz<=ez;iz++){
            int row=(iy<<8)|(iz<<4);bits.set(row+x,row+ex+1);
        }
        return of(bits);
    }
    /** One full light-tile band around uncertain geometry. */
    public static BlockLightMask influence(SectionPos at,SectionPos changed){
        return box(at,changed.minBlockX()-16,changed.minBlockY()-16,changed.minBlockZ()-16,
                changed.maxBlockX()+16,changed.maxBlockY()+16,changed.maxBlockZ()+16);
    }
    public BlockLightMask minus(BlockLightMask other){
        if(this==NONE||other==ALL||this==other)return NONE;
        if(other==NONE)return this;
        var next=this==ALL?new BitSet(4096):BitSet.valueOf(words);
        if(this==ALL)next.set(0,4096);
        next.andNot(BitSet.valueOf(other.words));
        return of(next);
    }
    public BlockLightMask union(BlockLightMask other){
        if(this==ALL||other==NONE||this==other)return this;
        if(other==ALL||this==NONE)return other;
        var next=BitSet.valueOf(words);next.or(BitSet.valueOf(other.words));return of(next);
    }
    /** Use prepared light only where proved. Retain the other nibble even in a shared byte. */
    public DataLayer apply(DataLayer live,DataLayer prepared){
        if(this==ALL)return prepared;
        if(this==NONE||live==prepared)return live;
        if(live.isDefinitelyHomogenous()&&prepared.isDefinitelyHomogenous()&&live.get(0,0,0)==prepared.get(0,0,0))return live;
        var next=live.copy();
        byte[] out=next.getData();
        boolean single=prepared.isDefinitelyHomogenous();
        byte uniform=single?(byte)(17*prepared.get(0,0,0)):0;
        byte[] source=single?null:prepared.getData();
        for(int start=next(0,true);start<4096;){
            int end=next(start,false),first=(start+1)>>1,last=end>>1;
            if((start&1)!=0){
                int p=start>>1;out[p]=(byte)((out[p]&15)|((single?uniform:source[p])&240));
            }
            if(first<last){
                if(single)java.util.Arrays.fill(out,first,last,uniform);
                else System.arraycopy(source,first,out,first,last-first);
            }
            if((end&1)!=0){
                int p=end>>1;out[p]=(byte)((out[p]&240)|((single?uniform:source[p])&15));
            }
            start=next(end,true);
        }
        return next;
    }
    private int next(int start,boolean set){
        if(start>=4096)return 4096;
        int i=start>>>6;
        long w=(i<words.length?words[i]:0);
        w=(set?w:~w)&(-1L<<start);
        while(w==0&&++i<64){w=i<words.length?words[i]:0;if(!set)w=~w;}
        return i==64?4096:(i<<6)+Long.numberOfTrailingZeros(w);
    }
    /** X positions needing emitter checks in this native row. */
    public int liveX(int y,int z){return this==ALL?0:this==NONE?65535:65535^wordRow(words,(y<<8)|(z<<4));}
    @FunctionalInterface interface InterfaceVisitor { void from(int index,net.minecraft.core.Direction direction); }
    /** Visit the static side of each interface using sixteen X positions at once.
     * At a native boundary the caller also checks the adjoining slot's ownership. */
    void interfaces(InterfaceVisitor each){
        if(this==NONE||this==ALL)throw new IllegalStateException("Expected a mixed BLOCK slot");
        for(int y=0;y<16;y++)for(int z=0;z<16;z++){
            int base=(y<<8)|(z<<4),row=wordRow(words,base);
            if(row==0)continue;
            emit(base,row&~(row<<1),net.minecraft.core.Direction.WEST,each);
            emit(base,row&~(row>>>1),net.minecraft.core.Direction.EAST,each);
            emit(base,row&~(y==0?0:wordRow(words,base-256)),net.minecraft.core.Direction.DOWN,each);
            emit(base,row&~(y==15?0:wordRow(words,base+256)),net.minecraft.core.Direction.UP,each);
            emit(base,row&~(z==0?0:wordRow(words,base-16)),net.minecraft.core.Direction.NORTH,each);
            emit(base,row&~(z==15?0:wordRow(words,base+16)),net.minecraft.core.Direction.SOUTH,each);
        }
    }
    private static int wordRow(long[] words,int offset){
        int i=offset>>>6;return i<words.length?(int)(words[i]>>>(offset&63))&65535:0;
    }
    private static void emit(int base,int row,net.minecraft.core.Direction direction,InterfaceVisitor each){
        while(row!=0){
            int x=Integer.numberOfTrailingZeros(row);each.from(base+x,direction);row&=row-1;
        }
    }
    void write(DataOutput out)throws IOException{
        if(this==ALL){out.writeByte(0);return;}
        if(this==NONE)throw new IOException("Empty static mask");
        out.writeByte(words.length);for(long word:words)out.writeLong(word);
    }
    static BlockLightMask read(DataInput in)throws IOException{
        int n=in.readUnsignedByte();if(n==0)return ALL;
        if(n>64)throw new IOException("Invalid light mask");
        long[] words=new long[n];for(int i=0;i<n;i++)words[i]=in.readLong();
        var mask=of(BitSet.valueOf(words));if(mask==NONE)throw new IOException("Empty static mask");return mask;
    }
}
