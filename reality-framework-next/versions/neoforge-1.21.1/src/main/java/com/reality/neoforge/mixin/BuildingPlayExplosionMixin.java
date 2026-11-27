package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.creator.building.BuildingPlayExplosions;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;

@Mixin(Explosion.class)
public abstract class BuildingPlayExplosionMixin {
    @Shadow @Final private Level level;
    @WrapMethod(method="explode")
    private void reality$readProjection(Operation<Void> original) {
        BuildingPlayExplosions.read(level,(Explosion)(Object)this,()->original.call());
    }
    @WrapMethod(method="finalizeExplosion")
    private void reality$applyProjection(boolean particles,Operation<Void> original) {
        BuildingPlayExplosions.apply(level,(Explosion)(Object)this);
        original.call(particles);
    }
}
