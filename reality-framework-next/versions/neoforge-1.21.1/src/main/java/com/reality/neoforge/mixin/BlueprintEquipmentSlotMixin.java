package com.reality.neoforge.mixin;

import com.reality.neoforge.item.blueprint.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.wrapoperation.*;

/** Native inventory placement and shift-click use the real wearer, not the viewing player. */
@Mixin(LivingEntity.class)
public abstract class BlueprintEquipmentSlotMixin {
    @Inject(method="getEquipmentSlotForItem",at=@At("HEAD"),cancellable=true)
    private void reality$slot(ItemStack stack,CallbackInfoReturnable<EquipmentSlot> cir){if(stack.getItem() instanceof BlueprintItem)cir.setReturnValue(BlueprintEquipmentRuntime.slot(stack,(LivingEntity)(Object)this));}
    @WrapOperation(method="hurt",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/common/damagesource/DamageContainer;setBlockedDamage(Lnet/neoforged/neoforge/event/entity/living/LivingShieldBlockEvent;)V"))
    private void reality$settledBlock(net.neoforged.neoforge.common.damagesource.DamageContainer container,net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent event,Operation<Void> original){original.call(container,event);BlueprintEquipmentRuntime.settledBlock(event);}
}
