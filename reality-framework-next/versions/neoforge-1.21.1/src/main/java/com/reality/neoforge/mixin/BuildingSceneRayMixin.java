package com.reality.neoforge.mixin;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ClipContext.class)
public abstract class BuildingSceneRayMixin {
    @Shadow @Final private CollisionContext collisionContext;
    @ModifyVariable(method="getBlockShape",at=@At("HEAD"),argsOnly=true)
    private BlockState reality$building(BlockState state,BlockState original,BlockGetter getter,BlockPos pos){return collisionContext instanceof EntityCollisionContext c&&c.getEntity() instanceof ServerPlayer p?BuildingSceneService.visual(p,pos,state):state;}
}
