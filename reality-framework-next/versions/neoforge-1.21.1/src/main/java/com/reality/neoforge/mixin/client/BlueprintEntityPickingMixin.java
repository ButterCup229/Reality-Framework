package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client picking follows the local projection; the server independently enforces interaction. */
@Mixin(LivingEntity.class)
public abstract class BlueprintEntityPickingMixin {
    @Inject(method="isPickable",at=@At("HEAD"),cancellable=true)
    private void reality$pickable(CallbackInfoReturnable<Boolean> callback){
        var entity=(LivingEntity)(Object)this;if(!entity.level().isClientSide())return;
        var view=ClientEntityProjectionCache.get(entity);if(view!=null&&!view.interactable())callback.setReturnValue(false);
    }
}
