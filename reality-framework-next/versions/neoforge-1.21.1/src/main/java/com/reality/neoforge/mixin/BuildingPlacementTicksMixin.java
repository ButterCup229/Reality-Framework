package com.reality.neoforge.mixin;
import com.reality.neoforge.creator.building.BuildingPlacement;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(LevelTicks.class)
public abstract class BuildingPlacementTicksMixin {
    @Inject(method="schedule",at=@At("HEAD"),cancellable=true)
    private void reality$noSpeculativeTicks(CallbackInfo ci){if(BuildingPlacement.active())ci.cancel();}
}
