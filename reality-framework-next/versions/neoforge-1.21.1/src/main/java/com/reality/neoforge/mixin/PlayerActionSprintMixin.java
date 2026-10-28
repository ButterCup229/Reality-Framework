package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Change the requested state before vanilla also applies its sprint speed modifier. */
@Mixin(LivingEntity.class)
public abstract class PlayerActionSprintMixin {
    @ModifyVariable(method="setSprinting",at=@At("HEAD"),argsOnly=true)
    private boolean reality$sprint(boolean requested){
        return requested&&(!((Object)this instanceof Player player)||PlayerActions.canSprint(player));
    }
}
