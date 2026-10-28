package com.reality.neoforge.network;

import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.network.peek.PeekProjectionPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekProjectionPayloadTest {
    @Test void playerDropsAndEquipmentContainOnlyBoundedPublicVisuals(){
        var item=new PeekProjectionPayload.ItemVisual("minecraft:apple","minecraft:stick",texture(VisualAssetReference.ITEM_TEXTURE));
        var player=new PeekProjectionPayload.PlayerVisual(List.of(),Map.of("offhand",item));
        var payload=new PeekProjectionPayload(8,"minecraft:overworld","stage",null,Map.of(),Map.of(),Map.of(),Map.of(UUID.randomUUID(),item),Map.of(UUID.randomUUID(),player));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{PeekProjectionPayload.CODEC.encode(buffer,payload);assertEquals(payload,PeekProjectionPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}finally{buffer.release();}
        assertEquals(com.reality.core.creator.content.ItemBlueprint.Capabilities.empty(),item.resolved().capabilities());
        assertThrows(IllegalArgumentException.class,()->new PeekProjectionPayload.PlayerVisual(List.of(),Map.of("inventory",item)));
        var drops=new HashMap<UUID,PeekProjectionPayload.ItemVisual>();for(int i=0;i<64;i++)drops.put(UUID.randomUUID(),item);
        assertThrows(IllegalArgumentException.class,()->new PeekProjectionPayload(8,"minecraft:overworld","stage",null,Map.of(),Map.of(),Map.of(),drops,Map.of(UUID.randomUUID(),player)));
        var old=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(packet(Map.of(),Map.of())).getAsJsonObject();old.remove("items");old.remove("players");
        assertTrue(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(old,PeekProjectionPayload.class).players().isEmpty());
    }
    private static VisualAssetReference texture(String category){
        var hash="a".repeat(64);
        return new VisualAssetReference(category,"reality:external/"+"b".repeat(64)+"/"+hash+".png",hash,16,16);
    }
    private static PeekProjectionPayload packet(Map<Long,Integer> blocks,Map<Long,VisualAssetReference> textures){
        return new PeekProjectionPayload(1,"minecraft:overworld","stage",new CanvasPeek(List.of()),blocks,Map.of(),textures);
    }
    @Test void alternateTextureRoundTripsAlongsideItsBlockWithoutPrivateInputs(){
        var payload=packet(Map.of(17L,1),Map.of(17L,texture(VisualAssetReference.BLOCK_TEXTURE)));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try {
            PeekProjectionPayload.CODEC.encode(buffer,payload);
            assertEquals(payload,PeekProjectionPayload.CODEC.decode(buffer));
            assertEquals(0,buffer.readableBytes());
        } finally {buffer.release();}
    }
    @Test void onlyBlockTexturesForPositionsInThisBatchAreAccepted(){
        assertThrows(IllegalArgumentException.class,()->packet(Map.of(17L,1),Map.of(18L,texture(VisualAssetReference.BLOCK_TEXTURE))));
        assertThrows(IllegalArgumentException.class,()->packet(Map.of(17L,1),Map.of(17L,texture(VisualAssetReference.ITEM_TEXTURE))));
        var blocks=new LinkedHashMap<Long,Integer>();var textures=new LinkedHashMap<Long,VisualAssetReference>();
        for(long i=0;i<258;i++){blocks.put(i,1);textures.put(i,texture(VisualAssetReference.BLOCK_TEXTURE));}
        assertThrows(IllegalArgumentException.class,()->packet(blocks,textures));
        blocks.remove(257L);textures.remove(257L);
        assertEquals(257,packet(blocks,textures).textures().size());
    }
    @Test void referencesAreImmutableAndTextureFreeOlderProjectionsRemainReadable(){
        var refs=new HashMap<Long,VisualAssetReference>();refs.put(17L,texture(VisualAssetReference.BLOCK_TEXTURE));
        var payload=packet(Map.of(17L,1),refs);refs.clear();
        assertEquals(1,payload.textures().size());
        assertThrows(UnsupportedOperationException.class,()->payload.textures().clear());
        var old=new PeekProjectionPayload(1,"minecraft:overworld","stage",null,Map.of(17L,1),Map.of());
        assertTrue(old.textures().isEmpty());
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(old).getAsJsonObject();json.remove("textures");
        assertEquals(old,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,PeekProjectionPayload.class));
    }
    @Test void entityTextureIsIndependentFromBlockTexturesAndSurvivesBoundedCodec(){
        var id=UUID.randomUUID();var visual=new PeekProjectionPayload.Visual("minecraft:pig",true,null,texture(VisualAssetReference.ENTITY_TEXTURE));
        var payload=new PeekProjectionPayload(1,"minecraft:overworld","stage",null,Map.of(17L,1),Map.of(id,visual),Map.of(17L,texture(VisualAssetReference.BLOCK_TEXTURE)));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{PeekProjectionPayload.CODEC.encode(buffer,payload);assertEquals(payload,PeekProjectionPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}
        finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new PeekProjectionPayload.Visual("minecraft:pig",true,null,texture(VisualAssetReference.BLOCK_TEXTURE)));
        assertThrows(IllegalArgumentException.class,()->new PeekProjectionPayload.Visual("minecraft:pig",true,null,texture(VisualAssetReference.ITEM_TEXTURE)));
        assertNull(new PeekProjectionPayload.Visual("minecraft:pig",false,null,texture(VisualAssetReference.ENTITY_TEXTURE)).visualAsset());
    }
    @Test void olderEntityProjectionWithNoReferenceStillExplicitlyMeansNative(){
        var old=new PeekProjectionPayload.Visual("minecraft:pig",true,null);
        assertEquals(old,com.reality.common.creator.schema.CreatorJson.JSON.fromJson("{\"appearance\":\"minecraft:pig\",\"visible\":true}",PeekProjectionPayload.Visual.class));
        assertNull(old.visualAsset());
    }
}
