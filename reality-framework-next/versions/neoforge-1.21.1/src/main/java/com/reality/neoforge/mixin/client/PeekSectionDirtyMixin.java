package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.peek.PeekRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Share dirty notifications, never the normal world's section geometry. */
@Mixin(LevelRenderer.class)
public abstract class PeekSectionDirtyMixin {
    @Unique private static final boolean reality$sodium=net.neoforged.fml.ModList.get().isLoaded("sodium");
    // Sodium replaces the area/block helpers and bypasses vanilla's setSectionDirty loop.
    // Intercept both block entry points as well, but only inside our scoped cache application.
    @Inject(method="setBlockDirty(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V", at=@At("HEAD"), cancellable=true)
    private void reality$cachedBlock(net.minecraft.core.BlockPos pos,net.minecraft.world.level.block.state.BlockState before,net.minecraft.world.level.block.state.BlockState after,CallbackInfo ci) {
        if(com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().captureBuildingBlock(pos))ci.cancel();
    }
    @Inject(method="setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V", at=@At("HEAD"), cancellable=true)
    private void reality$cachedBlockUpdate(net.minecraft.core.BlockPos pos,boolean immediate,CallbackInfo ci) {
        if(com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().captureBuildingBlock(pos)){ci.cancel();return;}
        if(reality$sodium)reality$peekArea(pos.getX(),pos.getY(),pos.getZ(),pos.getX(),pos.getY(),pos.getZ());
    }
    @Inject(method="setBlocksDirty(IIIIII)V",at=@At("HEAD"))
    private void reality$peekAreaChanged(int x1,int y1,int z1,int x2,int y2,int z2,CallbackInfo ci){
        if(reality$sodium)reality$peekArea(x1,y1,z1,x2,y2,z2);
    }
    @Inject(method="setSectionDirtyWithNeighbors(III)V",at=@At("HEAD"),cancellable=true)
    private void reality$peekLightChanged(int x,int y,int z,CallbackInfo ci){
        if(reality$sodium&&PeekRenderer.tracksTerrain())for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)PeekRenderer.sectionDirty(x+dx,y+dy,z+dz);
        if(com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().captureBuildingLight(x,y,z))ci.cancel();
    }
    @Unique private static void reality$peekArea(int x1,int y1,int z1,int x2,int y2,int z2){
        if(!PeekRenderer.tracksTerrain())return;
        for(int x=(x1-1)>>4;x<=(x2+1)>>4;x++)for(int y=(y1-1)>>4;y<=(y2+1)>>4;y++)for(int z=(z1-1)>>4;z<=(z2+1)>>4;z++)PeekRenderer.sectionDirty(x,y,z);
    }
    @Inject(method="setSectionDirty(IIIZ)V", at=@At("HEAD"), cancellable=true)
    private void reality$peekDirty(int x,int y,int z,boolean immediate,CallbackInfo ci) {
        if(com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().captureBuildingDirty(x,y,z)) {
            ci.cancel(); return;
        }
        PeekRenderer.sectionDirty(x,y,z);
    }
}
