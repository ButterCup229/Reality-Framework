package com.reality.neoforge.client.peek;

import com.reality.neoforge.client.render.realityobject.RealityBlockAndTintGetter;
import com.reality.neoforge.client.render.block.RealityVisualBakedModelWrapper;
import com.reality.neoforge.item.blueprint.BlueprintBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.client.resources.model.BakedModel;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.Map;

/** Main-thread read-only fallback view. Never borrows an ordinary observer's projected model data. */
final class PeekBlockView extends RealityBlockAndTintGetter {
    private final BlockAndTintGetter source;
    PeekBlockView(BlockAndTintGetter source,Map<BlockPos,BlockState> states){super(source,states);this.source=source;}
    private boolean unchanged(BlockPos pos){return getBlockState(pos)==source.getBlockState(pos)&&!(source.getBlockEntity(pos) instanceof BlueprintBlockEntity);}
    @Override public FluidState getFluidState(BlockPos pos){return getBlockState(pos).getFluidState();}
    @Override public BlockEntity getBlockEntity(BlockPos pos){return unchanged(pos)?source.getBlockEntity(pos):null;}
    @Override public ModelData getModelData(BlockPos pos){return unchanged(pos)?source.getModelData(pos):ModelData.EMPTY;}
    ModelData modelData(BakedModel model,BlockPos pos,BlockState state){
        if(!unchanged(pos))return ModelData.EMPTY;
        // Resolve the already-selected native model directly, bypassing this Mod's main-observer wrapper.
        var base=model instanceof RealityVisualBakedModelWrapper wrapper?wrapper.peekBaseModel():model;
        return base.getModelData(this,pos,state,getModelData(pos));
    }
}
