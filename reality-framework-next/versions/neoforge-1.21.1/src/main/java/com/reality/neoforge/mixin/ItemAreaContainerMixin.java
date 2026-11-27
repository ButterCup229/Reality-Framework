package com.reality.neoforge.mixin;

import com.reality.neoforge.item.blueprint.ItemAreaRuntime;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory changes enqueue bounded discovery; this hook never reads slots or runs effects. */
@Mixin(BlockEntity.class)
public abstract class ItemAreaContainerMixin {
    @Inject(method="setChanged()V",at=@At("HEAD"))
    private void reality$areaInventoryChanged(CallbackInfo callback){ItemAreaRuntime.containerChanged((BlockEntity)(Object)this);}
}
