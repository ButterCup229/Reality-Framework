package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.client.render.block.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Block packets may arrive AFTER a rule's initial section scan. Re-queue the exact changed
 * position after vanilla updates its opaque height source; never touch integrated server light. */
@Mixin(LevelChunk.class)
public abstract class NativeVisualBlockChangeMixin {
    @Shadow @Final private Level level;
    @Inject(method="setBlockState",at=@At("RETURN"))
    private void reality$changed(BlockPos pos,BlockState next,boolean moving,CallbackInfoReturnable<BlockState> result){
        var before=result.getReturnValue();
        if(!(level instanceof ClientLevel)||before==null)return;
        if(before!=next){
            SpatialBuildingLight.changed((ClientLevel)level,pos.getX()>>4,pos.getZ()>>4);
            com.reality.neoforge.client.buildingcache.ClientBuildingCache.nativeChanged(pos,next);
        }
        BlockVisualRefreshService.getInstance().onBlockChanged(pos,before,next);
        if(NativeBlockVisuals.resolve(next,pos)!=next||NativeBlockVisuals.resolve(before,pos)!=before) {
            NativeVisualLighting.enqueue(pos);
            // The real model may be unchanged even when the projected model/occlusion changes.
            BlockVisualRefreshService.getInstance().enqueueBlockChange(pos);
        }
    }
}
