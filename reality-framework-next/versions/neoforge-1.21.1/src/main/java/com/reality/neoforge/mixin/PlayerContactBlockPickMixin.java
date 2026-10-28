package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Selection only. Collider/visibility rays and movement shapes remain untouched. */
@Mixin(ClipContext.class)
public abstract class PlayerContactBlockPickMixin {
    @Shadow @Final private ClipContext.Block block;
    @Shadow @Final private CollisionContext collisionContext;
    @Unique private boolean reality$ignore(BlockGetter level,BlockPos pos){
        return block==ClipContext.Block.OUTLINE&&collisionContext instanceof EntityCollisionContext context
                &&context.getEntity() instanceof Player player&&!PlayerContacts.canUseBlock(player,level,pos,false);
    }
    @Inject(method="getBlockShape",at=@At("HEAD"),cancellable=true)
    private void reality$block(BlockState state,BlockGetter level,BlockPos pos,CallbackInfoReturnable<VoxelShape> cir){if(reality$ignore(level,pos))cir.setReturnValue(Shapes.empty());}
    @Inject(method="getFluidShape",at=@At("HEAD"),cancellable=true)
    private void reality$fluid(FluidState state,BlockGetter level,BlockPos pos,CallbackInfoReturnable<VoxelShape> cir){if(reality$ignore(level,pos))cir.setReturnValue(Shapes.empty());}
}
