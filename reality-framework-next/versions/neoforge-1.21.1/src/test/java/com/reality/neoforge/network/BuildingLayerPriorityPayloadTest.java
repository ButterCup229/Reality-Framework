package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLayerPriorityPayloadTest {
    @Test void allCardRanksRoundTripAndLegacyHintsStayMonotone(){
        var entries=new ArrayList<BuildingLayerPriorityPayload.Entry>();for(int rank:new int[]{-1,0,63,64,127,128,2111,2112})entries.add(new BuildingLayerPriorityPayload.Entry(rank,rank));
        var msg=new BuildingLayerPriorityPayload(ResourceLocation.parse("minecraft:overworld"),1,entries);entries.clear();
        var bytes=new FriendlyByteBuf(Unpooled.buffer());try{BuildingLayerPriorityPayload.CODEC.encode(bytes,msg);assertTrue(bytes.readableBytes()<=msg.budgetBytes());assertEquals(msg,BuildingLayerPriorityPayload.CODEC.decode(bytes));assertFalse(bytes.isReadable());}finally{bytes.release();}
        assertEquals(List.of(-1,0,63,63,63,63,63,64),msg.legacy().entries().stream().map(BuildingPriorityPayload.Entry::rank).toList());
    }
    @Test void malformedBatchesStayBounded(){
        for(int rank:new int[]{-2,2113,Integer.MAX_VALUE})assertThrowsExactly(IllegalArgumentException.class,()->new BuildingLayerPriorityPayload.Entry(0,rank));
        for(int count:new int[]{-1,1025,Integer.MAX_VALUE}){var bytes=new FriendlyByteBuf(Unpooled.buffer());try{bytes.writeResourceLocation(ResourceLocation.parse("minecraft:overworld"));bytes.writeVarLong(1);bytes.writeVarInt(count);assertThrowsExactly(IllegalArgumentException.class,()->BuildingLayerPriorityPayload.CODEC.decode(bytes));}finally{bytes.release();}}
    }
}
