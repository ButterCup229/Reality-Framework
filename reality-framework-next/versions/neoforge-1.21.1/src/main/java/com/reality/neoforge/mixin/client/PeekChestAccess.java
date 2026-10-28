package com.reality.neoforge.mixin.client;
import net.minecraft.world.level.block.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin({ChestBlockEntity.class,EnderChestBlockEntity.class})
public interface PeekChestAccess {
    @Accessor("chestLidController") ChestLidController reality$lid();
}
