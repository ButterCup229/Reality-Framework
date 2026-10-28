package com.reality.neoforge.client.render.realityobject;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.raycast.ClientRealityRaycastService;
import com.reality.neoforge.client.realityobject.ClientRealityObjectCache;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders active Reality Objects (such as Reality Walls) in the 3D world.
 * Only rendered for players whose current reality state activates the object.
 *
 * <p>Uses {@link RealityBlockAndTintGetter}, {@link RenderTypeHelper#getEntityRenderType}, and
 * {@code tesselateBlock} with {@code checkSides = true} to guarantee:
 * <ul>
 *   <li>100% color & lighting parity with vanilla blocks (Ambient Occlusion & Directional Diffuse Shading).</li>
 *   <li>Zero dark edge seams or gaps via bidirectional face culling and sub-millimeter quad dilation.</li>
 *   <li>100% rock-solid rendering visibility via entity block sheet render types and batch flushing.</li>
 * </ul>
 */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class ClientRealityObjectRenderer {

    private ClientRealityObjectRenderer() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }

        List<RealityObjectDefinition> activeObjects = ClientRealityObjectCache.getInstance().getActiveObjects();
        if (activeObjects.isEmpty()) {
            return;
        }

        // Build virtual states overlay map for face culling and Ambient Occlusion calculation
        Map<BlockPos, BlockState> virtualStates = new HashMap<>();
        for (RealityObjectDefinition obj : activeObjects) {
            BlockState blockState = resolveBlockState(obj.renderDefinitionRef());
            SpatialBounds bounds = obj.getWorldBounds();
            int minX = (int) Math.floor(bounds.minX());
            int maxX = Math.max(minX, (int) Math.floor(bounds.maxX() - 1e-5));
            int minY = (int) Math.floor(bounds.minY());
            int maxY = Math.max(minY, (int) Math.floor(bounds.maxY() - 1e-5));
            int minZ = (int) Math.floor(bounds.minZ());
            int maxZ = Math.max(minZ, (int) Math.floor(bounds.maxZ() - 1e-5));

            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        virtualStates.put(new BlockPos(x, y, z), blockState);
                    }
                }
            }
        }
        RealityBlockAndTintGetter wrapper = new RealityBlockAndTintGetter(mc.level, virtualStates);

        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        // Pass 1: Render active Reality Objects with authentic Ambient Occlusion, Directional Diffuse, and Face Culling
        for (RealityObjectDefinition obj : activeObjects) {
            BlockState blockState = resolveBlockState(obj.renderDefinitionRef());
            var model = mc.getBlockRenderer().getBlockModel(blockState);
            SpatialBounds bounds = obj.getWorldBounds();
            int minX = (int) Math.floor(bounds.minX());
            int maxX = Math.max(minX, (int) Math.floor(bounds.maxX() - 1e-5));
            int minY = (int) Math.floor(bounds.minY());
            int maxY = Math.max(minY, (int) Math.floor(bounds.maxY() - 1e-5));
            int minZ = (int) Math.floor(bounds.minZ());
            int maxZ = Math.max(minZ, (int) Math.floor(bounds.maxZ() - 1e-5));

            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        BlockPos blockPos = new BlockPos(x, y, z);
                        poseStack.pushPose();
                        poseStack.translate(x - camPos.x, y - camPos.y, z - camPos.z);

                        // Sub-millimeter dilation (0.2 mm) centered at (0.5, 0.5, 0.5) to bridge floating-point rasterization crack
                        poseStack.translate(0.5, 0.5, 0.5);
                        poseStack.scale(1.0004f, 1.0004f, 1.0004f);
                        poseStack.translate(-0.5, -0.5, -0.5);

                        long seed = blockState.getSeed(blockPos);
                        var renderTypes = model.getRenderTypes(blockState, RandomSource.create(seed), ModelData.EMPTY);
                        for (RenderType chunkRenderType : renderTypes) {
                            RenderType entityRenderType = RenderTypeHelper.getEntityRenderType(chunkRenderType, true);
                            VertexConsumer vertexConsumer = bufferSource.getBuffer(entityRenderType);
                            mc.getBlockRenderer().getModelRenderer().tesselateBlock(
                                    wrapper,
                                    model,
                                    blockState,
                                    blockPos,
                                    poseStack,
                                    vertexConsumer,
                                    true, // checkSides = true for bidirectional face culling
                                    RandomSource.create(),
                                    seed,
                                    OverlayTexture.NO_OVERLAY,
                                    ModelData.EMPTY,
                                    chunkRenderType
                            );
                        }
                        poseStack.popPose();
                    }
                }
            }
        }

        bufferSource.endBatch(Sheets.cutoutBlockSheet());
        bufferSource.endBatch(Sheets.translucentCullBlockSheet());
        bufferSource.endBatch();

        // Pass 2: Render crumbling cracking animation overlay for objects currently being mined
        for (RealityObjectDefinition obj : activeObjects) {
            int crackStage = com.reality.neoforge.client.raycast.ClientRealityMiningManager.getCurrentCrackStage(obj.id());
            if (crackStage < 0 || crackStage > 9) {
                continue;
            }

            BlockState blockState = resolveBlockState(obj.renderDefinitionRef());
            SpatialBounds bounds = obj.getWorldBounds();

            int minX = (int) Math.floor(bounds.minX());
            int maxX = Math.max(minX, (int) Math.floor(bounds.maxX() - 1e-5));
            int minY = (int) Math.floor(bounds.minY());
            int maxY = Math.max(minY, (int) Math.floor(bounds.maxY() - 1e-5));
            int minZ = (int) Math.floor(bounds.minZ());
            int maxZ = Math.max(minZ, (int) Math.floor(bounds.maxZ() - 1e-5));

            var crumblingBuffers = mc.renderBuffers().crumblingBufferSource();
            var breakBuffer = crumblingBuffers.getBuffer(net.minecraft.client.resources.model.ModelBakery.DESTROY_TYPES.get(crackStage));

            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        BlockPos blockPos = new BlockPos(x, y, z);
                        poseStack.pushPose();
                        poseStack.translate(x - camPos.x, y - camPos.y, z - camPos.z);
                        poseStack.translate(0.5, 0.5, 0.5);
                        poseStack.scale(1.0004f, 1.0004f, 1.0004f);
                        poseStack.translate(-0.5, -0.5, -0.5);

                        var decalConsumer = new com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator(
                                breakBuffer, poseStack.last(), 1.0f
                        );
                        mc.getBlockRenderer().renderBreakingTexture(blockState, blockPos, wrapper, poseStack, decalConsumer);
                        poseStack.popPose();
                    }
                }
            }
            crumblingBuffers.endBatch();
        }

        // Pass 3: Render outline box only in creative mode to preserve survival horror immersion
        var hoveredOpt = ClientRealityRaycastService.getInstance().getCurrentHoveredObject();
        for (RealityObjectDefinition obj : activeObjects) {
            if (mc.player.isCreative() && hoveredOpt.isPresent() && hoveredOpt.get().target().id().equals(obj.id())) {
                SpatialBounds bounds = obj.getWorldBounds();
                AABB outlineAabb = new AABB(
                        bounds.minX() - camPos.x, bounds.minY() - camPos.y, bounds.minZ() - camPos.z,
                        bounds.maxX() - camPos.x, bounds.maxY() - camPos.y, bounds.maxZ() - camPos.z
                );
                LevelRenderer.renderLineBox(
                        poseStack,
                        bufferSource.getBuffer(RenderType.lines()),
                        outlineAabb,
                        1.0f, 0.2f, 0.2f, 0.8f
                );
            }
        }
        bufferSource.endBatch(RenderType.lines());
    }

    private static BlockState resolveBlockState(String renderDefinitionRef) {
        if (renderDefinitionRef == null || renderDefinitionRef.isBlank() || renderDefinitionRef.equals("reality:default")) {
            return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        }
        try {
            ResourceLocation loc = ResourceLocation.parse(renderDefinitionRef);
            Block block = BuiltInRegistries.BLOCK.get(loc);
            if (block != null && block != Blocks.AIR) {
                return block.defaultBlockState();
            }
        } catch (Exception ignored) {}
        return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    }
}
