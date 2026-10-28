package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;

@Mixin(LivingEntity.class)
public abstract class PlayerContactSpinMixin {
    @WrapOperation(method="checkAutoSpinAttack",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> reality$spinTargets(Level level,Entity source,AABB bounds,Operation<List<Entity>> original){
        var targets=original.call(level,source,bounds);
        return PlayerContacts.filtersAttack(source)?targets.stream().filter(target->PlayerContacts.canAttack(source,target)).toList():targets;
    }
}
