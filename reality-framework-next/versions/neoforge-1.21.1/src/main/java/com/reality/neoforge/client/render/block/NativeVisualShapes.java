package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.util.HashMap;
import java.util.Map;

/** Native fence/pane connections use visual neighbors, not the hidden carrier's solid faces.
 * Cache lives on a terrain snapshot and is discarded on Sodium slice reuse, never per frame.
 * Neighbor reads project only base states, preventing cyclic fence-to-fence recursion. */
public final class NativeVisualShapes {
    private static final ThreadLocal<Boolean> READING=ThreadLocal.withInitial(()->false);
    public static final class Cache {
        private Map<BlockPos,BlockState> values;
        public void clear(){if(values!=null)values.clear();}
    }
    public static BlockState resolve(BlockState visual,BlockPos pos,BlockGetter view,Cache cache){
        return resolve(visual,pos,view,cache,false);
    }
    /** Explicit alternate view: its existence cannot depend on the main observer's overrides. */
    public static BlockState resolveSnapshot(BlockState visual,BlockPos pos,BlockGetter view,Cache cache){
        return resolve(visual,pos,view,cache,true);
    }
    private static BlockState resolve(BlockState visual,BlockPos pos,BlockGetter view,Cache cache,boolean isolated){
        if(!(visual.getBlock() instanceof FenceBlock||visual.getBlock() instanceof IronBarsBlock)||READING.get())return visual;
        if(!isolated&&!ClientBlockVisualManager.getInstance().hasAnyOverrides()&&!ClientBlueprintBlocks.hasAnyVisuals())return visual;
        if(cache.values==null)cache.values=new HashMap<>();
        var prior=cache.values.get(pos);if(prior!=null)return prior;
        READING.set(true);
        try{
            var state=visual;
            for(var direction:Direction.Plane.HORIZONTAL){
                var neighborPos=pos.relative(direction);var neighbor=view.getBlockState(neighborPos);
                var opposite=direction.getOpposite();boolean sturdy=neighbor.isFaceSturdy(view,neighborPos,opposite);
                boolean connected=visual.getBlock() instanceof FenceBlock fence?fence.connectsTo(neighbor,sturdy,opposite):((IronBarsBlock)visual.getBlock()).attachsTo(neighbor,sturdy);
                var property=switch(direction){case NORTH->BlockStateProperties.NORTH;case SOUTH->BlockStateProperties.SOUTH;case EAST->BlockStateProperties.EAST;case WEST->BlockStateProperties.WEST;default->throw new AssertionError(direction);};
                state=state.setValue(property,connected);
            }
            // A render region has a bounded footprint; do not retain arbitrarily remote model queries.
            if(cache.values.size()>=8192)cache.values.clear();cache.values.put(pos.immutable(),state);return state;
        }finally{READING.set(false);}
    }
    private NativeVisualShapes(){}
}
