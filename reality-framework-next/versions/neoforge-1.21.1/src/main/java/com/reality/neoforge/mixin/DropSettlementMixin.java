package com.reality.neoforge.mixin;

import com.reality.neoforge.item.blueprint.BlueprintFunctionEvents;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ItemTossEvent is permission, not completion. A canceled join also has no drop output. */
@Mixin(value=CommonHooks.class,remap=false)
public abstract class DropSettlementMixin {
    @Inject(method="onPlayerTossEvent",at=@At("RETURN"))
    private static void reality$committed(Player player,ItemStack stack,boolean includeName,CallbackInfoReturnable<ItemEntity> result){
        BlueprintFunctionEvents.dropped(player,result.getReturnValue());
    }
}
