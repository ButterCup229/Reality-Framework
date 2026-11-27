package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StructureFirstLightTest {
    @Test void groupedKeepsWholeVerticalColumnsAndFirstArrivalOrderAcrossZero() {
        var layer = new StructureFirstLight.Layer(true);
        var west = new BlockPos(-64, -32, 63);
        var east = new BlockPos(0, 0, 63);
        var aboveWest = new BlockPos(-1, 230, 62);
        var first = layer.forPosition(west);
        assertTrue(first.add(west));
        var second = layer.forPosition(east);
        assertTrue(second.add(east));
        assertSame(first, layer.forPosition(aboveWest));
        assertTrue(first.add(aboveWest));
        assertFalse(first.add(west));
        assertEquals(2, first.positions.size());
        assertEquals(2, first.checks.sectionCount());
        assertSame(first, layer.take());
        assertSame(second, layer.take());
        assertTrue(layer.isEmpty());
    }

    @Test void entireBuildingTransfersEachNativeLayerIndependently() {
        var block = new StructureFirstLight.Layer(false);
        var sky = new StructureFirstLight.Layer(false);
        for (var pos : new BlockPos[]{new BlockPos(-120, -40, 13),new BlockPos(300, 240, -200)}) {
            assertTrue(block.forPosition(pos).add(pos));
            assertTrue(sky.forPosition(pos).add(pos));
        }
        var nodes = block.take().positions;
        assertEquals(2, nodes.size());
        nodes.clear();
        assertEquals(2, sky.take().positions.size());
        assertTrue(block.isEmpty());
        assertTrue(sky.isEmpty());
    }
}
