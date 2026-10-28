package com.reality.neoforge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class BuildingSceneSupportMixin {
    @WrapMethod(method="noBlocksAround")
    private boolean reality$building(Entity entity,Operation<Boolean> original){return entity instanceof ServerPlayer p?BuildingSceneService.reading(p,()->original.call(entity)):original.call(entity);}
}
