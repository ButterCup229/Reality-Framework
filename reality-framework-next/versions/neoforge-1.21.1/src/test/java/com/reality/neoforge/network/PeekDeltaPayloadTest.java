package com.reality.neoforge.network;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.media.CanvasPeek;

import com.reality.neoforge.network.peek.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeekDeltaPayloadTest {
    private static final UUID SESSION=UUID.randomUUID();
    private static PeekProjectionPayload payload(int token,Map<Long,Integer> blocks,Map<Long,VisualAssetReference> textures){
        return new PeekProjectionPayload(token,"minecraft:overworld","identity",new CanvasPeek(List.of()),blocks,Map.of(),textures);
    }
    @Test void repeatedViewSendsNoBlockBodyAndLocalChangeSendsOnlyThatCell(){
        var blocks=new HashMap<Long,Integer>();for(long i=0;i<256;i++)blocks.put(i,1);
        var before=payload(1,blocks,Map.of());var same=PeekDeltaPayload.between(SESSION,2,1,before,before);
        assertTrue(same.changes().blocks().isEmpty());assertEquals(before,same.apply(before,1));
        blocks.put(7L,2);var after=payload(1,blocks,Map.of());var delta=PeekDeltaPayload.between(SESSION,3,2,before,after);
        assertEquals(Map.of(7L,2),delta.changes().blocks());assertEquals(after,delta.apply(before,2));
        var full=PeekDeltaPayload.between(SESSION,1,0,null,before);
        assertTrue(size(same)<size(full)/3); // actual wire codec, not an estimated label
    }
    @Test void textureRemovalAndBlockRemovalAreExplicit(){
        var hash="a".repeat(64);var texture=new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE,"reality:external/"+"b".repeat(64)+"/"+hash+".png",hash,16,16);
        var before=payload(1,Map.of(1L,1,2L,2),Map.of(1L,texture));
        var after=payload(1,Map.of(1L,1),Map.of());var delta=PeekDeltaPayload.between(SESSION,2,1,before,after);
        assertEquals(Map.of(1L,1),delta.changes().blocks());assertEquals(Set.of(2L),delta.removedBlocks());
        assertEquals(after,delta.apply(before,1));roundtrip(delta);
    }
    @Test void playerEquipmentAndEntitiesRemovedWithoutLeakingOtherView(){
        var id=UUID.randomUUID();var before=new PeekProjectionPayload(1,"minecraft:overworld","identity",new CanvasPeek(List.of()),Map.of(),Map.of(),Map.of(),Map.of(),
                Map.of(id,new PeekProjectionPayload.PlayerVisual(List.of(),Map.of("head",new PeekProjectionPayload.ItemVisual("minecraft:stone","minecraft:stone",null)))));
        var after=payload(1,Map.of(),Map.of());var delta=PeekDeltaPayload.between(SESSION,2,1,before,after);
        assertEquals(Set.of(id),delta.removedPlayers());assertEquals(after,delta.apply(before,1));
    }
    @Test void revisionGapMustResyncAndNewIdentityMustBeFull(){
        var before=payload(1,Map.of(1L,1),Map.of());var after=payload(1,Map.of(1L,2),Map.of());
        var delta=PeekDeltaPayload.between(SESSION,5,4,before,after);
        assertThrows(IllegalArgumentException.class,()->delta.apply(before,3));
        var revoked=new PeekProjectionPayload(1,"minecraft:overworld","",null,Map.of(),Map.of());
        var reset=PeekDeltaPayload.between(SESSION,6,5,before,revoked);assertEquals(0,reset.base());assertEquals(revoked,reset.apply(null,0));
        assertEquals(0,PeekDeltaPayload.between(SESSION,7,6,before,payload(2,Map.of(),Map.of())).base());
    }
    @Test void malformedEnvelopeRejectedAndMapGrowthBounded(){
        var p=payload(1,Map.of(),Map.of());
        assertThrows(IllegalArgumentException.class,()->new PeekDeltaPayload(SESSION,1,1,p,Set.of(),Set.of(),Set.of(),Set.of()));
        assertThrows(IllegalArgumentException.class,()->new PeekSubscriptionPayload(SESSION,PeekSubscriptionPayload.UPDATE,null));
        assertThrows(IllegalArgumentException.class,()->new PeekSubscriptionPayload(SESSION,PeekSubscriptionPayload.STOP,new PeekRequestPayload(1,0,net.minecraft.core.BlockPos.ZERO,List.of(),List.of())));
        var full=new HashMap<Long,Integer>();for(long i=0;i<257;i++)full.put(i,1);
        var delta=new PeekDeltaPayload(SESSION,2,1,payload(1,Map.of(999L,1),Map.of()),Set.of(),Set.of(),Set.of(),Set.of());
        assertThrows(IllegalArgumentException.class,()->delta.apply(payload(1,full,Map.of()),1));
    }
    @Test void subscriptionCodecAllActions(){
        for(int action=0;action<4;action++){
            var p=new PeekSubscriptionPayload(SESSION,action,action==0?new PeekRequestPayload(1,0,net.minecraft.core.BlockPos.ZERO,List.of(net.minecraft.core.BlockPos.ZERO),List.of()):null);
            var b=new FriendlyByteBuf(Unpooled.buffer());try{PeekSubscriptionPayload.CODEC.encode(b,p);assertEquals(p,PeekSubscriptionPayload.CODEC.decode(b));assertEquals(0,b.readableBytes());}finally{b.release();}
        }
    }
    private static int size(PeekDeltaPayload p){var b=new FriendlyByteBuf(Unpooled.buffer());try{PeekDeltaPayload.CODEC.encode(b,p);return b.readableBytes();}finally{b.release();}}
    private static void roundtrip(PeekDeltaPayload p){var b=new FriendlyByteBuf(Unpooled.buffer());try{PeekDeltaPayload.CODEC.encode(b,p);assertEquals(p,PeekDeltaPayload.CODEC.decode(b));assertEquals(0,b.readableBytes());}finally{b.release();}}
}
