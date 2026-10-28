package com.reality.neoforge.mixin.client;
import com.reality.neoforge.client.render.item.BlueprintVisualProjection;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
/** Only scoped native model-property queries see the visual stack. Gameplay always sees reality. */
@Mixin(LivingEntity.class)
public abstract class BlueprintUsePropertyMixin {
    @Inject(method="getUseItem",at=@At("RETURN"),cancellable=true)
    private void reality$visualUse(CallbackInfoReturnable<ItemStack> cir){var actual=cir.getReturnValue();var visual=BlueprintVisualProjection.useProperty(actual);if(visual!=actual)cir.setReturnValue(visual);}
}
