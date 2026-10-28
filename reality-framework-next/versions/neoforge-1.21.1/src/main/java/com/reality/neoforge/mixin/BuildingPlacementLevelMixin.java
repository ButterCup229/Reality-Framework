package com.reality.neoforge.mixin;
import com.reality.neoforge.creator.building.BuildingPlacement;
import net.minecraft.core.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
@Mixin(Level.class)
public abstract class BuildingPlacementLevelMixin {
    private Level reality$level(){return (Level)(Object)this;}
    @Inject(method="setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",at=@At("HEAD"),cancellable=true)
    private void reality$set(BlockPos pos,BlockState state,int flags,int depth,CallbackInfoReturnable<Boolean> cir){
        if(BuildingPlacement.active(reality$level()))cir.setReturnValue(BuildingPlacement.write(reality$level(),pos,state));
    }
    @Inject(method="destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",at=@At("HEAD"),cancellable=true)
    private void reality$destroy(BlockPos pos,boolean drops,Entity entity,int depth,CallbackInfoReturnable<Boolean> cir){
        if(BuildingPlacement.active(reality$level()))cir.setReturnValue(BuildingPlacement.write(reality$level(),pos,Blocks.AIR.defaultBlockState()));
    }
    @Inject(method="getBlockEntity",at=@At("HEAD"),cancellable=true)
    private void reality$entity(BlockPos pos,CallbackInfoReturnable<BlockEntity> cir){
        if(BuildingPlacement.active(reality$level()))cir.setReturnValue(BuildingPlacement.entity(reality$level(),pos));
    }
    @Inject(method="setBlockEntity",at=@At("HEAD"),cancellable=true)
    private void reality$setEntity(BlockEntity entity,CallbackInfo ci){
        if(BuildingPlacement.active(reality$level())){BuildingPlacement.entity(reality$level(),entity.getBlockPos(),entity);ci.cancel();}
    }
    @Inject(method="removeBlockEntity",at=@At("HEAD"),cancellable=true)
    private void reality$removeEntity(BlockPos pos,CallbackInfo ci){
        if(BuildingPlacement.active(reality$level())){BuildingPlacement.entity(reality$level(),pos,null);ci.cancel();}
    }
    @Inject(method="neighborShapeChanged",at=@At("HEAD"),cancellable=true)
    private void reality$shape(Direction direction,BlockState state,BlockPos pos,BlockPos neighbor,int flags,int depth,CallbackInfo ci){
        if(BuildingPlacement.active(reality$level()))ci.cancel(); // transaction settles the complete batch afterwards
    }
}
