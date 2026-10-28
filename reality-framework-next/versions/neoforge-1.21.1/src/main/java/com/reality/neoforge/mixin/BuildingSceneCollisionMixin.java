package com.reality.neoforge.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockCollisions.class)
public abstract class BuildingSceneCollisionMixin {
    @Shadow @Final private CollisionContext context;
    @WrapOperation(method="computeNext",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/BlockGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState reality$building(BlockGetter getter,BlockPos pos,Operation<BlockState> original){var state=original.call(getter,pos);return context instanceof EntityCollisionContext c&&c.getEntity() instanceof ServerPlayer p?BuildingSceneService.visual(p,pos,state):state;}
}
