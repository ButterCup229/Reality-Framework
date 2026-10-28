package com.reality.neoforge.network.entity;

import com.reality.core.creator.appearance.VisualAssetReference;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlayerSkinAssetPayloadTest {
    @Test void customAndOnlineSkinsRoundTripWithoutAuthoredSource(){
        var ref=new VisualAssetReference(VisualAssetReference.PLAYER_SKIN,"reality:external/"+"a".repeat(64)+"/"+"b".repeat(64)+".png","b".repeat(64),64,64);
        var custom=new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,null,ref,"slim");
        var online=new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,UUID.randomUUID());
        for(var entry:List.of(custom,online)){
            var packet=new ClientboundPlayerViewPayload(ResourceLocation.parse("minecraft:overworld"),UUID.randomUUID(),false,List.of(entry));
            var bytes=new FriendlyByteBuf(Unpooled.buffer());
            try{ClientboundPlayerViewPayload.STREAM_CODEC.encode(bytes,packet);assertTrue(bytes.readableBytes()<1200);assertEquals(packet,ClientboundPlayerViewPayload.STREAM_CODEC.decode(bytes));assertEquals(0,bytes.readableBytes());}finally{bytes.release();}
        }
        assertThrows(IllegalArgumentException.class,()->new ClientboundPlayerViewPayload.Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,UUID.randomUUID(),ref,"wide"));
    }
}
