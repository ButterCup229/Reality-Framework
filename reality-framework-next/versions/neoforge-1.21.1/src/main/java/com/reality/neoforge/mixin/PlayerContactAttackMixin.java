package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(Player.class)
public abstract class PlayerContactAttackMixin {
    @Inject(method="attack",at=@At("HEAD"),cancellable=true)
    private void reality$beforeAttack(Entity target,CallbackInfo ci){if(!PlayerContacts.canAttack((Player)(Object)this,target))ci.cancel();}
    @WrapOperation(method="attack",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<LivingEntity> reality$sweepTargets(Level level,Class<LivingEntity> type,AABB bounds,Operation<List<LivingEntity>> original){
        var targets=original.call(level,type,bounds);
        return PlayerContacts.filtersAttack((Player)(Object)this)?targets.stream().filter(target->PlayerContacts.canAttack((Player)(Object)this,target)).toList():targets;
    }
}
