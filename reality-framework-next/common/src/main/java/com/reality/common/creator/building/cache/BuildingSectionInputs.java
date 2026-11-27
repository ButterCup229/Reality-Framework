package com.reality.common.creator.building.cache;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Portable inputs for one authorized section. The producer omits hidden positions;
 * the client compiles the destination palette and distinguishes owned air from native air. */
public final class BuildingSectionInputs {
    private static final int MAGIC = 0x52464931; // RFI1
    private static final int CELLS = BuildingCacheBlob.CELLS;
    private static final int RECTANGLE = 0, GROUPS = 1;

    private BuildingSectionInputs() {}
    public static boolean matches(byte[] bytes) {
        return bytes.length >= 4 && ByteBuffer.wrap(bytes).getInt() == MAGIC;
    }
    public static byte[] rectangle(String state,int bounds,String outside) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)){
            out.writeInt(MAGIC);out.writeByte(RECTANGLE);out.writeInt(bounds);writeState(out,state);
            if(bounds!=-1&&bounds!=4095)writeState(out,outside);
        }
        return bytes.toByteArray();
    }
    /** A group belongs to one authorized source. The optional native fill is applied after all groups. */
    public record Group(String state,BitSet cells,boolean managed) {}
    public static byte[] groups(List<Group> groups,String nativeFill) throws IOException {
        if(groups.size()>CELLS)throw new IOException("Too many building source groups");
        var bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)){
            out.writeInt(MAGIC);out.writeByte(GROUPS);out.writeShort(groups.size());
            out.writeBoolean(nativeFill!=null);if(nativeFill!=null)writeState(out,nativeFill);
            for(var g:groups){
                var mask=g.cells();
                if(mask.isEmpty()||mask.length()>CELLS)throw new IOException("Invalid source coverage");
                out.writeBoolean(g.managed());writeState(out,g.state());
                writeMask(out,mask);
                if(bytes.size()>BuildingCacheBlob.MAX_COMPRESSED)throw new IOException("Building source file exceeds limit");
            }
        }
        return bytes.toByteArray();
    }
    private static void writeState(DataOutputStream out,String state)throws IOException{
        if(state==null||state.isBlank())throw new IOException("Missing source state");
        var bytes=state.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>512)throw new IOException("Source state exceeds limit");
        out.writeShort(bytes.length);out.write(bytes);
    }
    private static String readState(DataInputStream in)throws IOException{
        int n=in.readUnsignedShort();if(n==0||n>512)throw new IOException("Invalid source state length");
        var bytes=new byte[n];in.readFully(bytes);var state=new String(bytes,StandardCharsets.UTF_8);
        if(state.isBlank()||!Arrays.equals(bytes,state.getBytes(StandardCharsets.UTF_8)))throw new IOException("Invalid source state");
        return state;
    }
    private static void writeMask(DataOutputStream out,BitSet mask)throws IOException{
        int bytes=(mask.length()+7)/8, runs=0;
        for(int i=mask.nextSetBit(0);i>=0&&runs*4<bytes;i=mask.nextSetBit(mask.nextClearBit(i)))runs++;
        if(runs*4>=bytes){out.writeShort(-bytes);out.write(mask.toByteArray());return;}
        out.writeShort(runs);
        for(int i=mask.nextSetBit(0);i>=0;){
            int end=mask.nextClearBit(i);out.writeShort(i);out.writeShort(end);i=mask.nextSetBit(end);
        }
    }
    private static BitSet readMask(DataInputStream in)throws IOException{
        int size=in.readShort();
        if(size<0&&size>=-512){var b=new byte[-size];in.readFully(b);return BitSet.valueOf(b);}
        if(size<=0||size>128)throw new IOException("Invalid source run count");
        var bits=new BitSet(CELLS);int previous=-1;
        for(int i=0;i<size;i++){
            int begin=in.readUnsignedShort(),end=in.readUnsignedShort();
            if(begin<=previous||begin>=end||end>CELLS)throw new IOException("Invalid source run");
            bits.set(begin,end);previous=end;
        }
        return bits;
    }
    static BuildingCacheBlob compile(byte[] bytes)throws IOException{
        if(bytes.length>BuildingCacheBlob.MAX_COMPRESSED)throw new IOException("Oversized building source file");
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(in.readInt()!=MAGIC)throw new IOException("Unknown building source");
            int kind=in.readUnsignedByte();
            var names=new String[CELLS];var managed=new BitSet(CELLS);
            if(kind==RECTANGLE){
                int bounds=in.readInt();String state=readState(in);
                if(bounds==-1||bounds==4095){
                    Arrays.fill(names,state);if(bounds==4095)managed.set(0,CELLS);
                }else{
                    if(bounds<0||bounds>0xffffff)throw new IOException("Invalid source bounds");
                    int a=bounds>>>12,b=bounds&4095;
                    int x=a>>>8,z=a>>>4&15,y=a&15,endX=b>>>8,endZ=b>>>4&15,endY=b&15;
                    if(x>endX||z>endZ||y>endY)throw new IOException("Inverted source bounds");
                    Arrays.fill(names,readState(in));
                    for(int bx=x;bx<=endX;bx++)for(int bz=z;bz<=endZ;bz++){
                        int row=(bx<<8)|(bz<<4);Arrays.fill(names,row+y,row+endY+1,state);managed.set(row+y,row+endY+1);
                    }
                }
            }else if(kind==GROUPS){
                int count=in.readUnsignedShort();if(count>CELLS)throw new IOException("Too many source groups");
                String fill=in.readBoolean()?readState(in):null;
                var occupied=new BitSet(CELLS);
                for(int g=0;g<count;g++){
                    boolean owned=in.readBoolean();String state=readState(in);var cells=readMask(in);
                    if(cells.isEmpty()||occupied.intersects(cells))throw new IOException("Invalid overlapping source ownership");
                    occupied.or(cells);if(owned)managed.or(cells);
                    for(int i=cells.nextSetBit(0);i>=0;i=cells.nextSetBit(i+1))names[i]=state;
                }
                if(fill==null&&occupied.cardinality()!=CELLS)throw new IOException("Incomplete native source");
                if(fill!=null)for(int i=occupied.nextClearBit(0);i<CELLS;i=occupied.nextClearBit(i+1))names[i]=fill;
            }else throw new IOException("Unknown building source kind");
            if(in.available()!=0)throw new IOException("Trailing building source data");
            return new BuildingCacheBlob(names,managed);
        }
    }
}
