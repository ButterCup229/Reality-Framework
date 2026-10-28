package com.reality.neoforge.mixin;
import com.reality.neoforge.entity.BlueprintEntityEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
/** Observes the final vote, not a LOWEST listener which another mod can still cancel. */
@Mixin(CommonHooks.class)
public abstract class BlueprintEntityInteractMixin{
    @Inject(method="onInteractEntity",at=@At("RETURN"))
    private static void reality$interact(Player player,Entity target,InteractionHand hand,CallbackInfoReturnable<InteractionResult> ci){
        if(ci.getReturnValue()==null&&player instanceof ServerPlayer actor){
            com.reality.neoforge.event.NeoForgeEventBridge.settledEntityInteract(actor,target,hand);
            if(target instanceof LivingEntity entity)BlueprintEntityEvents.interact(entity,actor);
        }
    }
}
