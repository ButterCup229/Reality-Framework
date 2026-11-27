package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.storage.BuildingPreparedPak;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Registry-stable geometry digest, identical for equivalent uniform and dense palettes.
 * The caller owns the per-snapshot uniform cache. */
public final class BuildingBlockLightFingerprint {
    private BuildingBlockLightFingerprint() {}
    public static String uniform(BlockState state,Map<BlockState,String> known){
        return known.computeIfAbsent(state,s->BuildingPreparedPak.hash(BlockStateParser.serialize(s).getBytes(StandardCharsets.UTF_8)));
    }
    public static String of(PalettedContainer<BlockState> states,Map<BlockState,String> known){
        var first=states.get(0,0,0);
        if(!states.maybeHas(s->s!=first))return uniform(first,known);
        var palette=new IdentityHashMap<BlockState,Integer>();var order=new ArrayList<BlockState>();var indices=new short[4096];
        for(int i=0;i<4096;i++){
            var state=states.get(i>>>8,i&15,(i>>>4)&15);var id=palette.get(state);
            if(id==null){id=order.size();order.add(state);palette.put(state,id);}
            indices[i]=id.shortValue();
        }
        if(order.size()==1)return uniform(first,known);
        try{
            var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
            out.writeInt(order.size());for(var s:order)out.writeUTF(BlockStateParser.serialize(s));
            for(short id:indices)out.writeShort(id);return BuildingPreparedPak.hash(bytes.toByteArray());
        }catch(IOException impossible){throw new UncheckedIOException(impossible);}
    }
}
