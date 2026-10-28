package com.reality.neoforge.client.render.block;

import com.reality.neoforge.item.blueprint.BlueprintBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** One cheap state projection before vanilla/Sodium chooses models, tint, layers, occlusion,
 * block entities and shader material IDs. No rule evaluation, overlay pass, or per-frame mesh. */
public final class NativeBlockVisuals {
    private static final ThreadLocal<BlockPos.MutableBlockPos> QUERY=ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private NativeBlockVisuals(){}
    public static BlockState resolve(BlockState actual,BlockPos pos){
        var manager=ClientBlockVisualManager.getInstance();
        if(!(actual.getBlock() instanceof BlueprintBlock)&&!manager.hasAnyOverrides())return actual;
        return manager.getVisualBlockState(pos,actual);
    }
    public static BlockState resolve(BlockState actual,int x,int y,int z){
        var manager=ClientBlockVisualManager.getInstance();
        if(!(actual.getBlock() instanceof BlueprintBlock)&&!manager.hasAnyOverrides())return actual;
        return manager.getVisualBlockState(QUERY.get().set(x,y,z),actual);
    }
}
