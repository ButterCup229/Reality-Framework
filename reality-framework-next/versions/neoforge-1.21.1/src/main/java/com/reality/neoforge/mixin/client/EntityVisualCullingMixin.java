package com.reality.neoforge.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityVisualCullingMixin {
    @Inject(method="shouldRender",at=@At("RETURN"),cancellable=true)
    private void reality$visualBounds(Entity entity,Frustum frustum,double x,double y,double z,CallbackInfoReturnable<Boolean> result){
        if(result.getReturnValueZ())return;
        var bounds=com.reality.neoforge.client.render.entity.EntityVisualBounds.ordinary(entity);
        if(bounds!=null&&entity.shouldRender(x,y,z)&&frustum.isVisible(bounds.inflate(.5)))result.setReturnValue(true);
    }
}
