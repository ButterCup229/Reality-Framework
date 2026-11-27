package com.reality.neoforge.compat.mixin;

import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recheck RF ownership before a native nested/back navigation request. */
@Pseudo @Mixin(targets="net.p3pp3rf1y.sophisticatedbackpacks.network.BackpackOpenPayload",remap=false)
public abstract class SophisticatedInventoryOpenMixin {
    @Inject(method="handlePayload",at=@At("HEAD"),cancellable=true)
    private static void reality$validate(@Coerce Object payload,IPayloadContext context,CallbackInfo ci){
        if(context.player() instanceof ServerPlayer player&&(!BuildingSceneService.enforceMenu(player,true)
                ||!com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat.allowedOpenRequest(player,payload)))ci.cancel();
    }
}
