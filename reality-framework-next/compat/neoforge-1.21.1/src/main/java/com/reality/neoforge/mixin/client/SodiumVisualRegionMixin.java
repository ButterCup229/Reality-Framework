package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.reality.neoforge.client.render.block.*;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional Sodium adapter. BlockPos and fluid lookups delegate to this same XYZ lookup. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.world.LevelSlice",remap=false)
public abstract class SodiumVisualRegionMixin implements NativeVisualRegion {
    @Unique private final NativeVisualShapes.Cache reality$shapes=new NativeVisualShapes.Cache();
    @Inject(method={"copyData","reset"},at=@At("HEAD"),remap=false)
    private void reality$resetShapes(CallbackInfo ci){reality$shapes.clear();}
    @ModifyReturnValue(method="getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;",at=@At("RETURN"),remap=false)
    private BlockState reality$visualState(BlockState actual,int x,int y,int z){
        // A task-owned alternate view must not be resolved through the main observer again.
        if ((Object)this instanceof com.reality.neoforge.compat.sodium.SodiumPeekSlice slice) {
            var peek = slice.reality$peekSection();
            if (peek != null) {
                var visual = peek.state(x,y,z);
                if (!(visual.getBlock() instanceof net.minecraft.world.level.block.FenceBlock
                        || visual.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock)) return visual;
                return NativeVisualShapes.resolveSnapshot(visual,new net.minecraft.core.BlockPos(x,y,z),
                        (net.minecraft.world.level.BlockGetter)(Object)this,reality$shapes);
            }
        }
        var visual=NativeBlockVisuals.resolve(actual,x,y,z);
        if(!(visual.getBlock() instanceof net.minecraft.world.level.block.FenceBlock||visual.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock))return visual;
        return NativeVisualShapes.resolve(visual,new net.minecraft.core.BlockPos(x,y,z),(net.minecraft.world.level.BlockGetter)(Object)this,reality$shapes);
    }
}
