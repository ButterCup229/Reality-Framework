package com.reality.neoforge.mixin;

import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Owner-thread access to the native column scan, preserving shape/opacity rules. */
@Mixin(ChunkSkyLightSources.class)
public interface BuildingSkySourceAccess {
    @Accessor("heightmap")
    BitStorage reality$packedSources();

    @Invoker("findLowestSourceY")
    int reality$findLowestSourceY(ChunkAccess chunk, int highestSection, int x, int z);

    @Invoker("set")
    void reality$setSource(int index, int y);
}
