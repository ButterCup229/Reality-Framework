package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Boats and minecarts use this shared solid-collision predicate. */
@Mixin(Boat.class)
public abstract class PlayerContactBoatMixin {
    @Inject(method="canVehicleCollide",at=@At("HEAD"),cancellable=true)
    private static void reality$vehicle(Entity vehicle,Entity other,CallbackInfoReturnable<Boolean> cir){if(!PlayerContacts.canCollide(vehicle,other))cir.setReturnValue(false);}
}
