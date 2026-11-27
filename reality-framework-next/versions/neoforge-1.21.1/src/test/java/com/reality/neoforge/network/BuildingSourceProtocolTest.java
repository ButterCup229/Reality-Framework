package com.reality.neoforge.network;

import com.reality.common.creator.building.cache.BuildingCacheInventoryHint;
import com.reality.neoforge.network.creator.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSourceProtocolTest {
    @Test void negotiatedReceiverReservesAnIndependentWindowForEachKind(){
        assertTrue(BuildingCacheRequest.canAdmitNextWindow(BuildingCacheRequest.STRUCTURE_WINDOW,BuildingCacheRequest.AIR_WINDOW));
        assertFalse(BuildingCacheRequest.canAdmitNextWindow(BuildingCacheRequest.STRUCTURE_WINDOW+1,0));
        assertFalse(BuildingCacheRequest.canAdmitNextWindow(0,BuildingCacheRequest.AIR_WINDOW+1));
        for(String mode:new String[]{BuildingCacheRequest.PREPARED_SOURCE,BuildingCacheRequest.PIPELINED_SOURCE}){
            var request=new BuildingCacheRequest(BuildingCacheRequest.READY,UUID.randomUUID(),0,BuildingCacheRequest.BULK_WINDOW,mode);
            var buffer=new FriendlyByteBuf(Unpooled.buffer());
            try{BuildingCacheRequest.CODEC.encode(buffer,request);assertEquals(request,BuildingCacheRequest.CODEC.decode(buffer));}
            finally{buffer.release();}
        }
    }
    @Test void useBudgetCoversActualPayloadAndHintRoundTrips() {
        UUID session=UUID.randomUUID();var dim=ResourceLocation.parse("ad_astra:earth_orbit");
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            for(String owner:new String[]{"","建筑🌌".repeat(40),session+"@21174"}){
                byte[] body=new byte[8192];
                var p=new BuildingCachePayload(BuildingCachePayload.USE,session,"f".repeat(64),11,dim,-1,"0".repeat(64),owner,body);
                BuildingCachePayload.CODEC.encode(buffer,p);
                assertTrue(BuildingCachePayload.useBudgetBytes(dim,owner,body.length)>=buffer.readableBytes());
                buffer.clear();
            }
            String hash="0123456789abcdef".repeat(4);var hint=new BuildingCacheInventoryHint();hint.add(hash);
            BuildingCacheInventoryHintPayload.CODEC.encode(buffer,new BuildingCacheInventoryHintPayload(session,hint));
            var copy=BuildingCacheInventoryHintPayload.CODEC.decode(buffer);
            assertEquals(session,copy.session());assertTrue(copy.hint().mightContain(hash));assertFalse(buffer.isReadable());
            var receipt=new BuildingAdmissionPayload(session,913);
            BuildingAdmissionPayload.CODEC.encode(buffer,receipt);
            assertEquals(receipt,BuildingAdmissionPayload.CODEC.decode(buffer));assertFalse(buffer.isReadable());
        }finally{buffer.release();}
    }
}
