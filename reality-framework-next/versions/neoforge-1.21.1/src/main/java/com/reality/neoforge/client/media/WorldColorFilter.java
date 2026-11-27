package com.reality.neoforge.client.media;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EffectInstance;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;

import java.io.IOException;

/** Grades the finished world frame once, before GUI setup. All state belongs to the render thread. */
public final class WorldColorFilter {
    private static final Transform transform = new Transform();
    private static PostChain chain;
    private static EffectInstance grade;
    private static RenderTarget owner;
    private static int width, height;
    private static boolean failed;

    static final class Transform {
        final Matrix3f matrix = new Matrix3f();
        private final Matrix3f next = new Matrix3f();

        void reset() { matrix.identity(); }

        boolean append(int tint, double saturation, double opacity) {
            if (opacity <= 0 || (saturation == 1 && tint == 0xffffff)) return false;
            float a = (float) opacity, s = (float) saturation;
            float r = a * (tint >> 16) / 255f, g = a * (tint >> 8 & 255) / 255f, b = a * (tint & 255) / 255f;
            float wr = .299f * (1 - s), wg = .587f * (1 - s), wb = .114f * (1 - s);
            // mix(input, tint * mix(luminance, input, saturation), opacity).
            // JOML takes columns. Pre-multiply so later cards act on the previous result.
            next.set(1-a+r*(wr+s), g*wr, b*wr,
                     r*wg, 1-a+g*(wg+s), b*wg,
                     r*wb, g*wb, 1-a+b*(wb+s));
            next.mul(matrix, matrix);
            return true;
        }
    }

    public static void render(float partialTick) {
        if (failed || !ClientScreenEffects.collectFilters(transform)) return;
        var mc = Minecraft.getInstance();
        var target = mc.getMainRenderTarget();
        try {
            if (chain == null || owner != target) {
                clear();
                chain = new PostChain(mc.getTextureManager(), mc.getResourceManager(), target,
                        ResourceLocation.fromNamespaceAndPath("reality", "shaders/post/world_filter.json"));
                var temp = chain.getTempTarget("filtered");
                grade = chain.addPass("color_convolve", target, temp, false).getEffect();
                chain.addPass("blit", temp, target, false);
                grade.safeGetUniform("Saturation").set(1f);
                owner = target;
            }
            if (width != target.width || height != target.height) {
                chain.resize(target.width, target.height);
                width = target.width;
                height = target.height;
            }
            var m = transform.matrix;
            grade.safeGetUniform("RedMatrix").set(m.m00(), m.m10(), m.m20());
            grade.safeGetUniform("GreenMatrix").set(m.m01(), m.m11(), m.m21());
            grade.safeGetUniform("BlueMatrix").set(m.m02(), m.m12(), m.m22());
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            chain.process(partialTick);
        } catch (IOException | RuntimeException error) {
            clear();
            failed = true;
            ClientMediaPlayback.warn("滤镜加载失败：" + error.getMessage());
        } finally {
            target.bindWrite(true);
        }
    }

    public static void clear() {
        if (chain != null) chain.close();
        chain = null;
        grade = null;
        owner = null;
        width = height = 0;
        failed = false;
    }
    private WorldColorFilter() {}
}
