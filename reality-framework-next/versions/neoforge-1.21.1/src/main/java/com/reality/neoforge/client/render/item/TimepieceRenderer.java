package com.reality.neoforge.client.render.item;

import com.reality.neoforge.item.animation.TimepieceItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedItemGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.reality.neoforge.client.peek.PeekRenderer;
import com.reality.neoforge.client.peek.PeekShaders;
import com.reality.neoforge.client.peek.PeekSession;
import com.reality.neoforge.client.peek.TimepieceAperture;
import com.mojang.blaze3d.systems.RenderSystem;
import software.bernie.geckolib.util.RenderUtil;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import java.util.ArrayList;
import java.util.List;

public final class TimepieceRenderer extends GeoItemRenderer<TimepieceItem> {
    private record Mirror(PoseStack pose, GeoCube cube) {}
    private final List<Mirror> mirrors = new ArrayList<>();
    private boolean peek, mirrorBone;
    public TimepieceRenderer() {
        super(new DefaultedItemGeoModel<>(ResourceLocation.fromNamespaceAndPath("reality", "timepiece")));
    }

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay) {
        mirrors.clear();
        peek = context.firstPerson() && TimepieceItem.isOpen(stack)
                && PeekShaders.timepiece != null && PeekSession.timepieceVisible();
        try { super.renderByItem(stack, context, pose, buffers, light, overlay); }
        finally { mirrors.clear(); peek=false; mirrorBone=false; }
    }

    @Override public void renderCubesOfBone(PoseStack pose, GeoBone bone, VertexConsumer buffer,
            int light, int overlay, int color) {
        mirrorBone = bone.getName().startsWith("mirror_");
        try { super.renderCubesOfBone(pose, bone, buffer, light, overlay, color); }
        finally { mirrorBone=false; }
    }

    @Override public void renderCube(PoseStack pose, GeoCube cube, VertexConsumer buffer,
            int light, int overlay, int color) {
        // Only the three broad, paper-thin panes; never their individual metal border segments.
        if (peek && mirrorBone && cube.size().z > 0 && cube.size().x > cube.size().z * 100
                && cube.size().y > cube.size().x * 2) {
            var saved = new PoseStack();
            saved.last().pose().set(pose.last().pose());
            saved.last().normal().set(pose.last().normal());
            mirrors.add(new Mirror(saved, cube));
        } else super.renderCube(pose, cube, buffer, light, overlay, color);
    }

    @Override public void renderFinal(PoseStack pose, TimepieceItem item, BakedGeoModel model,
            MultiBufferSource buffers, VertexConsumer buffer, float partialTick, int light, int overlay, int color) {
        if (mirrors.isEmpty()) return;
        var aperture=new TimepieceAperture();
        for(var mirror:mirrors) {
            var saved=mirror.pose();var cube=mirror.cube();saved.pushPose();
            RenderUtil.translateToPivotPoint(saved,cube);RenderUtil.rotateMatrixAroundCube(saved,cube);
            RenderUtil.translateAwayFromPivotPoint(saved,cube);
            var transform=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(saved.last().pose());
            for(var quad:cube.quads())if(quad!=null)for(var vertex:quad.vertices()) {
                var p=vertex.position();aperture.add(transform,p.x,p.y,p.z);
            }
            saved.popPose();
        }
        // Finish queued housing geometry before drawing the independent scene into its FBO.
        if(buffers instanceof MultiBufferSource.BufferSource source)source.endBatch();
        var main=net.minecraft.client.Minecraft.getInstance().getMainRenderTarget();
        var rect=aperture.pixels(main.width,main.height);
        var captured=List.copyOf(mirrors);
        if(com.reality.neoforge.client.peek.PeekHandOverlay.defer(rect,out->{
            var glass=out.getBuffer(TimepiecePeekRenderType.MIRROR);
            for(var mirror:captured)super.renderCube(mirror.pose(),mirror.cube(),glass,light,overlay,color);
            out.endBatch(TimepiecePeekRenderType.MIRROR);
        }))return;
        boolean ready=PeekRenderer.prepareTimepiece(rect);
        // Delay switching buffers until all normal geometry is submitted, avoiding stale consumers.
        var type=ready?TimepiecePeekRenderType.MIRROR:net.minecraft.client.renderer.RenderType.entityTranslucent(getTextureLocation(item));
        var glass = buffers.getBuffer(type);
        for (var mirror : mirrors) super.renderCube(mirror.pose(), mirror.cube(), glass, light, overlay, color);
        if(buffers instanceof MultiBufferSource.BufferSource source)source.endBatch(type);
    }

    @Override
    public net.minecraft.client.renderer.RenderType getRenderType(TimepieceItem item, ResourceLocation texture,
            net.minecraft.client.renderer.MultiBufferSource buffers, float partialTick) {
        return net.minecraft.client.renderer.RenderType.entityTranslucent(texture);
    }
}
