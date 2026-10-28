package com.reality.neoforge.client.peek;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.network.peek.PeekProjectionPayload;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekTextureProjectionTest {
    private static VisualAssetReference texture(char code){
        var hash=String.valueOf(code).repeat(64);
        return new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE,"reality:external/"+"b".repeat(64)+"/"+hash+".png",hash,16,16);
    }
    private static PeekProjectionPayload batch(BlockPos pos,VisualAssetReference texture){
        return new PeekProjectionPayload(1,"minecraft:overworld","stage",null,Map.of(pos.asLong(),1),Map.of(),
                texture==null?Map.of():Map.of(pos.asLong(),texture));
    }
    @Test void sameBlockTextureChangesAreDetectedAndAnUnchangedReplyDoesNotInvalidate(){
        var pos=new BlockPos(1,64,1);var current=new HashMap<BlockPos,VisualAssetReference>();
        assertTrue(PublishedPeek.mergeTextures(current,batch(pos,texture('a'))));
        assertFalse(PublishedPeek.mergeTextures(current,batch(pos,texture('a'))));
        assertTrue(PublishedPeek.mergeTextures(current,batch(pos,texture('c'))));
        assertEquals(texture('c'),current.get(pos));
    }
    @Test void returnToNativeClearsOnlyTheCurrentBatchAndNeverUsesTheOrdinaryView(){
        var pos=new BlockPos(1,64,1);var elsewhere=new BlockPos(400,70,500);
        var current=new HashMap<>(Map.of(pos,texture('a'),elsewhere,texture('c')));
        assertTrue(PublishedPeek.mergeTextures(current,batch(pos,null)));
        assertEquals(Map.of(elsewhere,texture('c')),current);
        assertFalse(PublishedPeek.mergeTextures(current,batch(pos,null)));
    }
    @Test void textureSnapshotReportsOnlyChangedPositionsIncludingRemoval(){
        var pos=new BlockPos(1,64,1);var elsewhere=new BlockPos(400,70,500);
        // Comparing the texture component does not require bootstrapping native block registries.
        var before=new PeekSceneSnapshot(Map.of(),Map.of(),List.of(),Map.of(pos,texture('a'),elsewhere,texture('c')));
        var after=new PeekSceneSnapshot(Map.of(),Map.of(),List.of(),Map.of(pos,texture('d'),elsewhere,texture('c')));
        assertEquals(Set.of(pos),after.changedPositions(before));
        assertTrue(before.changedPositions(before).isEmpty());
        var removed=new PeekSceneSnapshot(Map.of(),Map.of(),List.of(),Map.of(elsewhere,texture('c')));
        assertEquals(Set.of(pos),removed.changedPositions(after));
    }
    @Test void mutableSourceCoordinatesCannotMoveASnapshotTexture(){
        var pos=new BlockPos.MutableBlockPos(1,64,1);var refs=new HashMap<BlockPos,VisualAssetReference>();refs.put(pos,texture('a'));
        var snapshot=new PeekSceneSnapshot(Map.of(),Map.of(),List.of(),refs);refs.clear();pos.set(100,10,100);
        assertEquals(Map.of(new BlockPos(1,64,1),texture('a')),snapshot.textures());
        assertThrows(UnsupportedOperationException.class,()->snapshot.textures().clear());
    }
    @Test void entityReferencesReplaceThePeekSetAndNativeOrHiddenDoNotBorrowTheNormalView(){
        var original=texture('a');var ref=new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE,original.resource(),original.hash(),64,32);
        var id=UUID.randomUUID();var views=new HashMap<UUID,PeekProjectionPayload.Visual>();
        views.put(id,new PeekProjectionPayload.Visual("minecraft:pig",true,null,ref));
        var snapshot=PublishedPeek.entityTextureReferences(views);assertEquals(Set.of(ref),snapshot);
        views.put(id,new PeekProjectionPayload.Visual("minecraft:pig",true,null));
        assertTrue(PublishedPeek.entityTextureReferences(views).isEmpty());assertEquals(Set.of(ref),snapshot);
        views.put(id,new PeekProjectionPayload.Visual("minecraft:pig",false,null,ref));
        assertTrue(PublishedPeek.entityTextureReferences(views).isEmpty());
        assertTrue(PublishedPeek.entityTextureReferences(Map.of()).isEmpty());
        assertThrows(UnsupportedOperationException.class,()->snapshot.clear());
    }
}
