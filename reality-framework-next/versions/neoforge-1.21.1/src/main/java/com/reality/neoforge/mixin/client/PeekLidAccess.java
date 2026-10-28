package com.reality.neoforge.mixin.client;
import net.minecraft.world.level.block.entity.ChestLidController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(ChestLidController.class)
public interface PeekLidAccess {
    @Accessor("openness") void reality$openness(float value);
    @Accessor("oOpenness") void reality$oldOpenness(float value);
}
