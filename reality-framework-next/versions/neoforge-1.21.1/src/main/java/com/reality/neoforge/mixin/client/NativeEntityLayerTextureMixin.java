package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.entity.ClientEntityTextureOverride;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Replacement is scoped to a native proxy and an explicitly selected UV layer. */
@Mixin(RenderType.class)
public abstract class NativeEntityLayerTextureMixin {
    @ModifyVariable(method={"armorCutoutNoCull","entityCutout","entityCutoutNoCull","entityCutoutNoCullZOffset","entityTranslucent","entityTranslucentCull","eyes"},at=@At("HEAD"),argsOnly=true,ordinal=0)
    private static ResourceLocation reality$layer(ResourceLocation original){return ClientEntityTextureOverride.layer(original);}
}
