package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Entity.class)
public abstract class PlayerActionMoveMixin {
    @ModifyVariable(method="move",at=@At("HEAD"),argsOnly=true)
    private Vec3 reality$horizontalLock(Vec3 movement,MoverType type){
        if(type!=MoverType.SELF||!((Object)this instanceof Player))return movement;
        var player=(Player)(Object)this;
        if(player.isPassenger()||PlayerActions.canMove(player))return movement;
        // Preserve gravity/vertical motion; never freeze pistons, vehicles or server teleportation.
        var velocity=player.getDeltaMovement();player.setDeltaMovement(0,velocity.y,0);
        return new Vec3(0,movement.y,0);
    }
}
