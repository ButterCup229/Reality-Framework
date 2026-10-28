package com.reality.neoforge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Entity.class)
public abstract class BuildingSceneEntityMixin {
    @WrapMethod(method="isInWall")
    private boolean reality$building(Operation<Boolean> original){return (Object)this instanceof ServerPlayer p?BuildingSceneService.reading(p,original::call):original.call();}
}
