package com.reality.neoforge.mixin;

import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Version-local access to native height storage; callers supply a verified first-free Y. */
@Mixin(Heightmap.class)
public interface BuildingHeightmapAccess {
    @Invoker("setHeight") void reality$setHeight(int x, int z, int firstAvailable);
}
