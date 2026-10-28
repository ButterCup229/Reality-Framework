package com.reality.neoforge.mixin;
import com.reality.neoforge.entity.BlueprintEntityEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Final native dead flag, after all cancellation votes and loot settlement. */
@Mixin(LivingEntity.class)
public abstract class BlueprintEntityDeathMixin{
    @Shadow protected boolean dead;
    @Inject(method="die",at=@At("RETURN"))
    private void reality$death(DamageSource source,CallbackInfo ci){if(dead)BlueprintEntityEvents.died((LivingEntity)(Object)this,source);}
}
