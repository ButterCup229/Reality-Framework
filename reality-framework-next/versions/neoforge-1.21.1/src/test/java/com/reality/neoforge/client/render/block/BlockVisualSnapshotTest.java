package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BlockVisualSnapshotTest {
    private static final ResourceLocation DIRT = ResourceLocation.parse("minecraft:dirt");

    @Test void rebuildingDoesNotClearOrMutateAWorkersPreviousSnapshot() {
        var types = new HashMap<ResourceLocation,String>();
        var positions = new HashMap<BlockPos,String>();
        types.put(DIRT,"glass"); positions.put(BlockPos.ZERO,"stone");
        var before = new BlockVisualSnapshot<>(types,positions);
        types.clear(); types.put(DIRT,"glowstone"); positions.clear();
        var after = new BlockVisualSnapshot<>(types,positions);
        assertEquals("glass",before.types().get(DIRT));
        assertEquals("stone",before.positions().get(BlockPos.ZERO));
        assertEquals("glowstone",after.types().get(DIRT));
        assertTrue(after.positions().isEmpty());
        assertThrows(UnsupportedOperationException.class,() -> before.types().clear());
        assertThrows(UnsupportedOperationException.class,() -> before.positions().clear());
    }

    @Test void mutablePacketCoordinatesCannotMoveAPublishedOverride() {
        var pos = new BlockPos.MutableBlockPos(-17,70,16);
        var snapshot = new BlockVisualSnapshot<>(Map.of(),Map.of(pos,"glass"));
        pos.set(500,5,500);
        assertEquals("glass",snapshot.positions().get(new BlockPos(-17,70,16)));
        assertFalse(snapshot.positions().containsKey(pos));
    }

    @Test void lightPacketOnlyVisitsItsNineChunkNeighborhoodIncludingNegativeCoordinates() {
        var positions = new HashMap<BlockPos,String>();
        var expected = new HashSet<BlockPos>();
        for(int x=-2;x<=0;x++)for(int z=-2;z<=0;z++) {
            var pos = new BlockPos(x*16,64,z*16);
            positions.put(pos,"glass"); expected.add(pos);
        }
        for(int i=10;i<1010;i++)positions.put(new BlockPos(i*16,70,0),"stone");
        var snapshot = new BlockVisualSnapshot<>(Map.of(DIRT,"glass"),positions);
        var seen = new HashSet<BlockPos>();
        snapshot.forEachNearChunk(-1,-1, pos -> assertTrue(seen.add(pos)));
        assertEquals(expected,seen);
        assertEquals(1009,snapshot.positions().size());
    }

    @Test void emptyOrTypeOnlySnapshotDoesNotProducePositionWork() {
        var empty = new BlockVisualSnapshot<String>(Map.of(),Map.of());
        assertTrue(empty.isEmpty());
        empty.forEachNearChunk(0,0,pos -> fail("empty snapshot queued light"));
        var typeOnly = new BlockVisualSnapshot<>(Map.of(DIRT,"glass"),Map.of());
        assertFalse(typeOnly.isEmpty());
        assertEquals(Set.of(DIRT),typeOnly.types().keySet());
        typeOnly.forEachNearChunk(0,0,pos -> fail("type rule became position override"));
    }
}
