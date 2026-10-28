package com.reality.neoforge.mixin.client;

import com.reality.neoforge.compat.sodium.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** No ThreadLocal: copyData runs on whichever worker executes this particular task. */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.world.LevelSlice",remap=false)
public abstract class SodiumPeekSliceMixin implements SodiumPeekSlice {
    @Unique private SodiumPeekSection reality$peek;
    @Override public SodiumPeekSection reality$peekSection() { return reality$peek; }
    @Inject(method="copyData",at=@At("HEAD"),remap=false)
    private void reality$copyPeek(@Coerce Object context, CallbackInfo ci) {
        reality$peek = context instanceof SodiumPeekCarrier carrier ? carrier.reality$peekSection() : null;
    }
    @Inject(method="reset",at=@At("HEAD"),remap=false)
    private void reality$clearPeek(CallbackInfo ci) { reality$peek = null; }
    @Inject(method="getBrightness",at=@At("HEAD"),cancellable=true,remap=false)
    private void reality$light(LightLayer type, BlockPos pos, CallbackInfoReturnable<Integer> ci) {
        if (reality$peek != null) ci.setReturnValue(reality$peek.brightness(type,pos));
    }
    @Inject(method="getRawBrightness",at=@At("HEAD"),cancellable=true,remap=false)
    private void reality$rawLight(BlockPos pos, int darkness, CallbackInfoReturnable<Integer> ci) {
        if (reality$peek != null) ci.setReturnValue(reality$peek.rawBrightness(pos,darkness));
    }
    @Inject(method="getBlockEntity(III)Lnet/minecraft/world/level/block/entity/BlockEntity;",at=@At("HEAD"),cancellable=true,remap=false)
    private void reality$noMainEntity(int x, int y, int z, CallbackInfoReturnable<BlockEntity> ci) {
        if (reality$peek != null) ci.setReturnValue(null);
    }
    @Inject(method={"getBlockEntityRenderData","getBlockEntityRenderAttachment"},at=@At("HEAD"),cancellable=true,remap=false)
    private void reality$noMainAttachment(BlockPos pos, CallbackInfoReturnable<Object> ci) {
        if (reality$peek != null) ci.setReturnValue(null);
    }
    @Inject(method="getPlatformModelData",at=@At("HEAD"),cancellable=true,remap=false)
    private void reality$noMainModelData(BlockPos pos, CallbackInfoReturnable<Object> ci) {
        if (reality$peek != null) ci.setReturnValue(reality$peek.emptyModelData());
    }
}
