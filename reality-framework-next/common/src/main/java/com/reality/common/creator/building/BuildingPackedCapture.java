package com.reality.common.creator.building;

import java.util.BitSet;

/** Owned snapshot of a vanilla local palette index stream. Words are padded independently
 * and use y/z/x order. No reference to the live chunk, registry or palette escapes the scan. */
final class BuildingPackedCapture {
    private final int bits, perWord, mask;
    private final long[] words;
    BuildingPackedCapture(int bits,long[] source){
        if(bits<1 || bits>12)throw new IllegalArgumentException("Invalid section palette width");
        this.bits=bits;perWord=64/bits;mask=(1<<bits)-1;
        if(source.length!=(4095/perWord)+1)throw new IllegalArgumentException("Invalid packed section length");
        words=source.clone();
    }
    int bytes(){return words.length*Long.BYTES;}
    int at(int x,int y,int z){
        int i=(y<<8)|(z<<4)|x;
        return (int)(words[i/perWord]>>>((i%perWord)*bits))&mask;
    }
    /** Ignore unused palette slots and final-word padding. A repeated word contributes no new kinds. */
    BitSet used(int paletteSize){
        var used=new BitSet(paletteSize);
        long previous=0;
        for(int w=0;w<words.length;w++){
            long value=words[w];
            if(w!=0 && value==previous)continue;
            previous=value;
            int lanes=Math.min(perWord,4096-w*perWord);
            for(int j=0;j<lanes;j++){
                used.set((int)value&mask);
                value>>>=bits;
                if(value==0){
                    if(j+1<lanes)used.set(0);
                    break;
                }
            }
        }
        if(used.length()>paletteSize)throw new IllegalArgumentException("Unknown section palette index");
        return used;
    }
    /** Export directly in the wire x/z/y order, including when the decoded-index cache is disabled. */
    void fillLocalCells(BuildingScene.Cell[] target,BuildingScene.Cell[] palette){
        int i=0;
        for(long word:words){
            int end=Math.min(i+perWord,4096);
            while(i<end){
                target[((i&15)<<8)|(i&240)|(i>>>8)]=palette[(int)word&mask];
                i++;word>>>=bits;
            }
        }
    }
    short[] unpack(){
        var result=new short[4096];
        int i=0;
        for(long word:words){
            int end=Math.min(i+perWord,4096);
            while(i<end){
                result[((i&15)<<8)|((i>>>8)<<4)|((i>>>4)&15)]=(short)((int)word&mask);
                i++;word>>>=bits;
            }
        }
        return result;
    }
}
