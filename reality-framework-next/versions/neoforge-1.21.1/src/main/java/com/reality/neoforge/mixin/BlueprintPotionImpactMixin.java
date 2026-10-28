package com.reality.neoforge.mixin;

import com.reality.neoforge.item.blueprint.BlueprintPotionRuntime;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs after the native projectile collision/protection decision accepted this impact. */
@Mixin(ThrownPotion.class)
public abstract class BlueprintPotionImpactMixin {
    @Inject(method="onHit",at=@At("HEAD"),cancellable=true)
    private void reality$potionImpact(HitResult hit,CallbackInfo ci){if(BlueprintPotionRuntime.impact((ThrownPotion)(Object)this,hit))ci.cancel();}
}
