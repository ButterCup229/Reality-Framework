package com.reality.neoforge.client.peek;

import com.reality.core.realityobject.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekAppearanceChangesTest {
    @Test void additionsRemovalsAndReplacementsDoNotInvalidateUnchangedTypes(){
        assertEquals(Set.of("removed","added","changed"),PeekAppearanceChanges.changedKeys(Map.of("same","stone","removed","air","changed","glass"),Map.of("same","stone","added","air","changed","gold")));
        assertTrue(PeekAppearanceChanges.changedKeys(Map.of("stone","glass"),Map.of("stone","glass")).isEmpty());
    }
    private static RealityObjectDefinition object(String id,double x){return RealityObjectDefinition.builder(RealityObjectId.parse(id),"minecraft:overworld",new Vector3d(x,0,0)).renderDefinitionRef("minecraft:stone").build();}
    @Test void movedOrRemovedObjectsInvalidateBothOldAndNewBounds(){
        var old=object("test:moved",0);var moved=object("test:moved",64);var same=object("test:same",128);var removed=object("test:removed",256);
        assertEquals(Set.of(old.getWorldBounds(),moved.getWorldBounds(),removed.getWorldBounds()),new HashSet<>(PeekAppearanceChanges.changedObjects(List.of(old,same,removed),List.of(moved,same))));
        assertTrue(PeekAppearanceChanges.changedObjects(List.of(same),List.of(object("test:same",128))).isEmpty());
    }
    @Test void boundaryNeighborsIncludingNegativeCoordinatesInvalidateWithoutTouchingDistantMeshes(){
        assertTrue(PeekAppearanceChanges.touchesHalo(0,0,0,SpatialBounds.blockAt(16,4,4)));
        assertTrue(PeekAppearanceChanges.touchesHalo(0,0,0,SpatialBounds.blockAt(-1,4,4)));
        assertFalse(PeekAppearanceChanges.touchesHalo(0,0,0,SpatialBounds.blockAt(17,4,4)));
        assertFalse(PeekAppearanceChanges.touchesHalo(0,0,0,SpatialBounds.blockAt(-2,4,4)));
        assertTrue(PeekAppearanceChanges.touchesHalo(-16,-16,-16,SpatialBounds.blockAt(0,-2,-2)));
        assertFalse(PeekAppearanceChanges.touchesHalo(0,0,0,SpatialBounds.blockAt(5,50,5)));
    }
}
