package com.reality.neoforge.network;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class EntityTextureProjectionPayloadTest {
    @Test void allAnimatedLayersAndPairwiseCollisionRoundTripWithinBoundedPacket(){
        var animation=new com.reality.core.creator.appearance.TextureAnimation(16,16,java.util.Collections.nCopies(120,1000));
        var ref=new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE,"reality:external/"+"b".repeat(64)+"/"+"a".repeat(64)+".png","a".repeat(64),16*12,16*10,animation);
        var layers=new java.util.HashMap<String,VisualAssetReference>();com.reality.core.creator.appearance.NativeEntityLayers.KEYS.forEach(k->layers.put(k,ref));
        var visual=new EntityBlueprint.Visual("adult","minecraft:plains","minecraft:none",1,1,java.util.Map.of(),layers);
        assertTrue(com.reality.common.creator.schema.CreatorJson.JSON.toJson(visual).length()>4096,"valid definitions exceed the old network limit");
        var p=new ClientboundEntityProjectionPayload(ResourceLocation.parse("minecraft:overworld"),UUID.randomUUID(),false,"minecraft:pig","",false,(byte)0,10,20,true,visual,true,true,EntityBlueprint.SharedBody.inherit(),ref,true);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{ClientboundEntityProjectionPayload.STREAM_CODEC.encode(buffer,p);assertEquals(p,ClientboundEntityProjectionPayload.STREAM_CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());assertTrue(buffer.writerIndex()<32768);}
        finally{buffer.release();}
    }
    private static VisualAssetReference texture(String category,char hash){
        return new VisualAssetReference(category,"reality:external/"+"b".repeat(64)+"/"+String.valueOf(hash).repeat(64)+".png",String.valueOf(hash).repeat(64),64,32);
    }
    private static ClientboundEntityProjectionPayload packet(VisualAssetReference texture,boolean visible,boolean removed){
        return new ClientboundEntityProjectionPayload(ResourceLocation.parse("minecraft:overworld"),UUID.fromString("00000000-0000-0000-0000-000000000001"),
                removed,"minecraft:pig","",false,(byte)0,10,20,true,EntityBlueprint.Visual.defaults(),visible,true,EntityBlueprint.SharedBody.inherit(),texture);
    }
    @Test void selectedTextureAndNativeFallbackRoundTripWithoutSendingConditions(){
        for(var p:new ClientboundEntityProjectionPayload[]{packet(texture(VisualAssetReference.ENTITY_TEXTURE,'a'),true,false),packet(null,true,false)}){
            var buffer=new FriendlyByteBuf(Unpooled.buffer());
            try{ClientboundEntityProjectionPayload.STREAM_CODEC.encode(buffer,p);assertEquals(p,ClientboundEntityProjectionPayload.STREAM_CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}
            finally{buffer.release();}
        }
        assertNotEquals(packet(texture(VisualAssetReference.ENTITY_TEXTURE,'a'),true,false),packet(texture(VisualAssetReference.ENTITY_TEXTURE,'c'),true,false),"a texture-only update must be transmitted");
    }
    @Test void removedOrHiddenEntityCannotRetainTextureAndOtherCategoriesAreRejected(){
        var ref=texture(VisualAssetReference.ENTITY_TEXTURE,'a');
        assertNull(packet(ref,false,false).visualAsset());assertNull(packet(ref,true,true).visualAsset());
        for(var category:new String[]{VisualAssetReference.ITEM_TEXTURE,VisualAssetReference.BLOCK_TEXTURE})
            assertThrows(IllegalArgumentException.class,()->packet(texture(category,'a'),true,false));
    }
    @Test void existingConstructorStillMeansNativeTexture(){
        var p=packet(null,true,false);
        assertEquals(p,new ClientboundEntityProjectionPayload(p.dimension(),p.entityId(),p.removed(),p.disguise(),p.name(),p.hasName(),p.glow(),p.health(),p.maxHealth(),p.showHealth(),p.visual(),p.visible(),p.interactable(),p.sharedBody()));
    }
}
