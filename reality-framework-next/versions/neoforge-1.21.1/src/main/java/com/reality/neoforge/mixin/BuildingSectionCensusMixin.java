package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.creator.building.BuildingSectionCensus;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(LevelChunkSection.class)
abstract class BuildingSectionCensusMixin implements BuildingSectionCensus {
    @Unique private Consumer<PalettedContainer.CountConsumer<BlockState>> reality$preparedCounts;
    @Shadow public abstract void recalcBlockCounts();

    @Override public void reality$recount(Consumer<PalettedContainer.CountConsumer<BlockState>> counts) {
        reality$preparedCounts = counts;
        try {
            recalcBlockCounts();
        } finally {
            reality$preparedCounts = null;
        }
    }

    // The native counter and any section-level hooks still run. A replaced recount
    // implementation with no vanilla count() call keeps its own traversal.
    @WrapOperation(method = "recalcBlockCounts", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/PalettedContainer;count(Lnet/minecraft/world/level/chunk/PalettedContainer$CountConsumer;)V"))
    private void reality$countWrittenStates(PalettedContainer<BlockState> states,
            PalettedContainer.CountConsumer<BlockState> counter, Operation<Void> original) {
        var counts = reality$preparedCounts;
        if (counts == null) {
            original.call(states, counter);
            return;
        }
        reality$preparedCounts = null;
        counts.accept(counter);
    }
}
