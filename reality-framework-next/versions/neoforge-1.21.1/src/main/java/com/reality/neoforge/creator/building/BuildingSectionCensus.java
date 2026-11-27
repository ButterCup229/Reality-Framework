package com.reality.neoforge.creator.building;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.function.Consumer;

/** Supplies the multiplicities of an already packed section to the normal block/fluid recount. */
public interface BuildingSectionCensus {
    void reality$recount(Consumer<PalettedContainer.CountConsumer<BlockState>> counts);
}
