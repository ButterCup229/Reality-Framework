package com.reality.neoforge.compat.mixin;

import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native settings/sorting packets bypass vanilla container-click validation. */
@Pseudo @Mixin(targets="net.p3pp3rf1y.sophisticatedcore.network.SyncContainerClientDataPayload",remap=false)
public abstract class SophisticatedInventoryMessageMixin {
    @Inject(method="handlePayload",at=@At("HEAD"),cancellable=true)
    private static void reality$validate(@Coerce Object payload,IPayloadContext context,CallbackInfo ci){
        if(context.player() instanceof ServerPlayer player&&!BuildingSceneService.enforceMenu(player,true))ci.cancel();
    }
}
