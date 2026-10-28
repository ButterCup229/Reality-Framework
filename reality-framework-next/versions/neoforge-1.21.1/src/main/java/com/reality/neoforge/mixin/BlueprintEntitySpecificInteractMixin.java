package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.reality.neoforge.entity.BlueprintEntityEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 1.21.1 packet dispatcher: after range checks, final cancellation vote and native result.
 * A precise PASS falls back to generic interaction and must not bypass its cancellation. */
@Mixin(targets="net.minecraft.server.network.ServerGamePacketListenerImpl$1")
public abstract class BlueprintEntitySpecificInteractMixin {
    @WrapOperation(method="lambda$onInteraction$0",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;interactAt(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult reality$precise(Entity target,Player player,Vec3 hit,InteractionHand hand,Operation<InteractionResult> original){
        var result=original.call(target,player,hit,hand);
        if(result.consumesAction()&&player instanceof ServerPlayer actor){
            com.reality.neoforge.event.NeoForgeEventBridge.settledEntityInteract(actor,target,hand);
            if(target instanceof LivingEntity living)BlueprintEntityEvents.interact(living,actor);
        }
        return result;
    }
}
