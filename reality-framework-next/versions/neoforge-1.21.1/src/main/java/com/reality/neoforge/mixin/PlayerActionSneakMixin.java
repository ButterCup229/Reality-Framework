package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Entity.class)
public abstract class PlayerActionSneakMixin {
    @ModifyVariable(method="setShiftKeyDown",at=@At("HEAD"),argsOnly=true)
    private boolean reality$sneak(boolean requested){
        return requested&&(!((Object)this instanceof Player player)||PlayerActions.canSneak(player));
    }
}
