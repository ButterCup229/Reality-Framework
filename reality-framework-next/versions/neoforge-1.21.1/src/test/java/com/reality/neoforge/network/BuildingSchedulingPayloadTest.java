package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.*;
import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSchedulingPayloadTest {
    private static final ResourceLocation DIM=ResourceLocation.parse("minecraft:overworld");
    @Test void optionalMessagesRoundTripWithoutChangingExistingContentProtocol(){
        var entries=new ArrayList<BuildingPriorityPayload.Entry>();
        entries.add(new BuildingPriorityPayload.Entry(Long.MIN_VALUE,-1));entries.add(new BuildingPriorityPayload.Entry(Long.MAX_VALUE,64));
        var message=new BuildingPriorityPayload(DIM,Long.MAX_VALUE,entries);entries.clear();
        var b=new FriendlyByteBuf(Unpooled.buffer());try{
            BuildingPriorityPayload.CODEC.encode(b,message);assertEquals(message,BuildingPriorityPayload.CODEC.decode(b));assertFalse(b.isReadable());
            for(var order:BuildingUpdateOrder.values()){
                var request=new BuildingOrderRequest(order);BuildingOrderRequest.CODEC.encode(b,request);
                assertEquals(request,BuildingOrderRequest.CODEC.decode(b));assertFalse(b.isReadable());
            }
        }finally{b.release();}
    }
    @Test void limitsRejectBeforeAllocatingWork(){
        for(int count:new int[]{-1,1025,Integer.MAX_VALUE}){
            var b=new FriendlyByteBuf(Unpooled.buffer());try{
                b.writeResourceLocation(DIM);b.writeVarLong(1);b.writeVarInt(count);
                assertThrowsExactly(IllegalArgumentException.class,()->BuildingPriorityPayload.CODEC.decode(b));
            }finally{b.release();}
        }
        for(int rank:new int[]{-2,65,Integer.MAX_VALUE})assertThrowsExactly(IllegalArgumentException.class,()->new BuildingPriorityPayload.Entry(0,rank));
        for(long version:new long[]{0,-1})assertThrowsExactly(IllegalArgumentException.class,()->new BuildingPriorityPayload(DIM,version,List.of()));
        assertThrowsExactly(IllegalArgumentException.class,()->new BuildingPriorityPayload(DIM,1,Collections.nCopies(1025,new BuildingPriorityPayload.Entry(0,0))));
    }
    @Test void budgetEstimateCoversLargestValidDimensionAndBatch(){
        var dim=ResourceLocation.parse("a".repeat(200)+":"+"b".repeat(200));
        var p=new BuildingPriorityPayload(dim,Long.MAX_VALUE,Collections.nCopies(1024,new BuildingPriorityPayload.Entry(0,64)));
        var b=new FriendlyByteBuf(Unpooled.buffer());try{
            BuildingPriorityPayload.CODEC.encode(b,p);assertTrue(p.budgetBytes()>=b.readableBytes());
        }finally{b.release();}
    }
}
