package com.reality.neoforge.client.render.block;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * BakedModel wrapper that dynamically replaces block quads and render types
 * with those of the visual target block when an observer visual override is active.
 */
public class RealityVisualBakedModelWrapper extends BakedModelWrapper<BakedModel> {

    public static final ModelProperty<BlockState> OVERRIDDEN_STATE = new ModelProperty<>();
    private static final ThreadLocal<Boolean> IN_VISUAL_RENDER = ThreadLocal.withInitial(() -> false);
    private static final boolean QA=Boolean.getBoolean("reality.externalCanvasSmoke");
    private static final ThreadLocal<BlockPos> QA_POSITION=new ThreadLocal<>();
    private static final BlockPos QA_PROBE=new BlockPos(500,64,496);
    private static volatile String qaSprite,qaData;
    public static String qaSprite(BlockPos pos){return QA_PROBE.equals(pos)?qaSprite:null;}
    public static String qaData(BlockPos pos){return QA_PROBE.equals(pos)?qaData:null;}

    private final ResourceLocation blockLocation;

    public RealityVisualBakedModelWrapper(BakedModel originalModel, ResourceLocation blockLocation) {
        super(originalModel);
        this.blockLocation = blockLocation;
    }

    public ResourceLocation getBlockLocation() {
        return blockLocation;
    }

    /** Only this known wrapper is admitted by the experimental independent terrain path. */
    public boolean hasSimplePeekBase() {
        return originalModel.getClass()==net.minecraft.client.resources.model.SimpleBakedModel.class;
    }

    /** Read-only admission inspection by the exact-version independent-view adapter. */
    public BakedModel peekBaseModel() { return originalModel; }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
        if(level instanceof com.reality.neoforge.compat.sodium.SodiumPeekSlice slice && slice.reality$peekSection()!=null) {
            // The snapshot already chose this observer's state. Do not reintroduce main-player
            // OVERRIDDEN_STATE, textures, or instance model data via NativeVisualRegion below.
            return ModelData.EMPTY;
        }
        if(level instanceof NativeVisualRegion){
            if(QA){if(QA_PROBE.equals(pos))QA_POSITION.set(QA_PROBE);else QA_POSITION.remove();}
            if(QA&&QA_PROBE.equals(pos)&&!Minecraft.getInstance().isSameThread())qaData=Thread.currentThread().getName()+":native:"+state;
            return PublishedBlockTextures.withTexture(originalModel.getModelData(level,pos,state,modelData),ClientBlueprintBlocks.texture(pos,state));
        }
        if (IN_VISUAL_RENDER.get()) {
            return originalModel.getModelData(level, pos, state, modelData);
        }

        try {
            IN_VISUAL_RENDER.set(true);
            if(QA){if(QA_PROBE.equals(pos))QA_POSITION.set(QA_PROBE);else QA_POSITION.remove();}
            BlockState visualState = ClientBlockVisualManager.getInstance().getVisualBlockState(pos, state);
            if(QA&&QA_PROBE.equals(pos)&&!Minecraft.getInstance().isSameThread())qaData=Thread.currentThread().getName()+":"+state+"->"+visualState;
            if (visualState != null && visualState != state) {
                BakedModel visualModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(visualState);
                ModelData targetData = visualModel.getModelData(level, pos, visualState, modelData);
                return PublishedBlockTextures.withTexture(targetData.derive().with(OVERRIDDEN_STATE, visualState).build(),ClientBlueprintBlocks.texture(pos,visualState));
            }
            return PublishedBlockTextures.withTexture(originalModel.getModelData(level, pos, state, modelData),ClientBlueprintBlocks.texture(pos,state));
        } finally {
            IN_VISUAL_RENDER.set(false);
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData extraData, @Nullable RenderType renderType) {
        var model=extraData.get(PublishedBlockTextures.MODEL);if(model!=null)return model.getQuads(state,side,rand,extraData,renderType);
        if (!IN_VISUAL_RENDER.get() && extraData.has(OVERRIDDEN_STATE)) {
            BlockState targetState = extraData.get(OVERRIDDEN_STATE);
            if (targetState != null) {
                try {
                    IN_VISUAL_RENDER.set(true);
                    BakedModel targetModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(targetState);
                    var quads=PublishedBlockTextures.quads(targetModel.getQuads(targetState, side, rand, extraData, renderType),extraData);
                    if(QA&&side==Direction.NORTH&&QA_POSITION.get()!=null&&!Minecraft.getInstance().isSameThread()&&!quads.isEmpty())qaSprite=quads.getFirst().getSprite().contents().name().toString();
                    return quads;
                } finally {
                    IN_VISUAL_RENDER.set(false);
                }
            }
        }
        var quads=PublishedBlockTextures.quads(originalModel.getQuads(state, side, rand, extraData, renderType),extraData);
        if(QA&&side==Direction.NORTH&&QA_POSITION.get()!=null&&!Minecraft.getInstance().isSameThread()&&!quads.isEmpty())qaSprite=quads.getFirst().getSprite().contents().name().toString();
        return quads;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
        if (!IN_VISUAL_RENDER.get()) {
            BlockState visualState = state != null ? ClientBlockVisualManager.getInstance().getVisualBlockState(state) : null;
            if (visualState != null && visualState != state) {
                try {
                    IN_VISUAL_RENDER.set(true);
                    BakedModel targetModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(visualState);
                    return targetModel.getQuads(visualState, side, rand);
                } finally {
                    IN_VISUAL_RENDER.set(false);
                }
            }
        }
        return originalModel.getQuads(state, side, rand);
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
        var model=data.get(PublishedBlockTextures.MODEL);if(model!=null)return model.getRenderTypes(state,rand,data);
        if (!IN_VISUAL_RENDER.get() && data.has(OVERRIDDEN_STATE)) {
            BlockState targetState = data.get(OVERRIDDEN_STATE);
            if (targetState != null) {
                try {
                    IN_VISUAL_RENDER.set(true);
                    BakedModel targetModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(targetState);
                    return targetModel.getRenderTypes(targetState, rand, data);
                } finally {
                    IN_VISUAL_RENDER.set(false);
                }
            }
        }
        return originalModel.getRenderTypes(state, rand, data);
    }

    @Override
    public TextureAtlasSprite getParticleIcon(ModelData data) {
        var model=data.get(PublishedBlockTextures.MODEL);if(model!=null)return model.getParticleIcon(data);
        var custom=data.get(PublishedBlockTextures.TEXTURE);if(custom!=null)return custom;
        if (!IN_VISUAL_RENDER.get() && data.has(OVERRIDDEN_STATE)) {
            BlockState targetState = data.get(OVERRIDDEN_STATE);
            if (targetState != null) {
                try {
                    IN_VISUAL_RENDER.set(true);
                    BakedModel targetModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(targetState);
                    return targetModel.getParticleIcon(data);
                } finally {
                    IN_VISUAL_RENDER.set(false);
                }
            }
        }
        return originalModel.getParticleIcon(data);
    }

    @Override
    public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType renderType) {
        var model=data.get(PublishedBlockTextures.MODEL);if(model!=null)return model.useAmbientOcclusion(state,data,renderType);
        if (!IN_VISUAL_RENDER.get() && data.has(OVERRIDDEN_STATE)) {
            BlockState targetState = data.get(OVERRIDDEN_STATE);
            if (targetState != null) {
                try {
                    IN_VISUAL_RENDER.set(true);
                    BakedModel targetModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(targetState);
                    return targetModel.useAmbientOcclusion(targetState, data, renderType);
                } finally {
                    IN_VISUAL_RENDER.set(false);
                }
            }
        }
        return originalModel.useAmbientOcclusion(state, data, renderType);
    }
}
