package com.reality.neoforge.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Reuse native labels/leashes after substituting only the body mesh. */
@Mixin(EntityRenderer.class)
public interface EntityRendererAccess {
    @Invoker("shouldShowName") boolean reality$shouldShowName(Entity entity);
    @Invoker("renderNameTag") void reality$name(Entity entity,Component label,PoseStack poses,MultiBufferSource buffers,int light,float partial);
    @Invoker("renderLeash") void reality$leash(Entity entity,float partial,PoseStack poses,MultiBufferSource buffers,Entity holder);
}
