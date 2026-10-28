package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.Predicate;

/** Exclude both directions from native push/cramming candidate counts. */
@Mixin(EntitySelector.class)
public abstract class PlayerContactPushMixin {
    @Inject(method="pushableBy",at=@At("RETURN"),cancellable=true)
    private static void reality$pushable(Entity source,CallbackInfoReturnable<Predicate<Entity>> cir){
        cir.setReturnValue(cir.getReturnValue().and(target->PlayerContacts.canCollide(source,target)));
    }
}
