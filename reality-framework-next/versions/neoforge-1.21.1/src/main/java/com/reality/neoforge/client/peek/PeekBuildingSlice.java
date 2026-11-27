package com.reality.neoforge.client.peek;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.Arrays;

/** Session-local synchronized block-state IDs. Typical optical slices contain ordinary terrain and a few states. */
final class PeekBuildingSlice {
    private final int[] states;
    private final byte[] indices;
    private PeekBuildingSlice(int[] states,byte[] indices){this.states=states;this.indices=indices;}
    static PeekBuildingSlice pack(int[] input){
        if(input.length!=4096)throw new IllegalArgumentException("Expected a full optical section");
        int first=input[0],i=1;
        while(i<input.length&&input[i]==first)i++;
        if(i==input.length)return new PeekBuildingSlice(new int[]{first},null);
        var indexes=new Int2IntOpenHashMap();indexes.defaultReturnValue(-1);indexes.put(first,0);
        int[] palette=new int[256];palette[0]=first;byte[] cells=new byte[input.length];
        for(;i<input.length;i++){
            int value=input[i],index=indexes.get(value);
            if(index<0){
                index=indexes.size();
                if(index==256)return new PeekBuildingSlice(input.clone(),null);
                indexes.put(value,index);palette[index]=value;
            }
            cells[i]=(byte)index;
        }
        return new PeekBuildingSlice(Arrays.copyOf(palette,indexes.size()),cells);
    }
    int at(int index){return indices!=null?states[Byte.toUnsignedInt(indices[index])]:states.length==1?states[0]:states[index];}
    boolean matches(int[] other){
        if(other.length!=4096)return false;
        for(int i=0;i<other.length;i++)if(at(i)!=other[i])return false;
        return true;
    }
}
