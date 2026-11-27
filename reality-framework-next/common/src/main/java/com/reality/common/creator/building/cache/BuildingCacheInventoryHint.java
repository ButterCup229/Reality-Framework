package com.reality.common.creator.building.cache;

import java.util.HexFormat;

/** Approximate disk membership only. Four independent parts of each existing SHA-256
 * select bits. A hit can omit the inline body, never authorize access or skip verification. */
public final class BuildingCacheInventoryHint {
    public static final int BYTES=32*1024, MAX_FILES=32768;
    private final byte[] bits;

    public BuildingCacheInventoryHint(){bits=new byte[BYTES];}
    public BuildingCacheInventoryHint(byte[] bits){
        if(bits.length!=BYTES)throw new IllegalArgumentException("Invalid building inventory size");
        this.bits=bits.clone();
    }
    public byte[] bytes(){return bits.clone();}
    private static int index(String hash,int offset){
        return HexFormat.fromHexDigits(hash,offset,offset+8)&(BYTES*8-1);
    }
    public void add(String hash){
        for(int i=0;i<32;i+=8){int bit=index(hash,i);bits[bit>>>3]|=(byte)(1<<(bit&7));}
    }
    public boolean mightContain(String hash){
        for(int i=0;i<32;i+=8){int bit=index(hash,i);if((bits[bit>>>3]&(1<<(bit&7)))==0)return false;}
        return true;
    }
}
