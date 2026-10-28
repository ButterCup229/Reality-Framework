package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.building.BuildingSceneService;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recheck at the action packet, not just on the periodic visual refresh. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class BuildingSceneMenuMixin {
    @Inject(method={"handleContainerClick","handleContainerButtonClick"},at=@At("HEAD"),cancellable=true)
    private void reality$buildingMenu(CallbackInfo ci){var player=((ServerGamePacketListenerImpl)(Object)this).player;if(player.getServer().isSameThread()&&!BuildingSceneService.enforceMenu(player,true))ci.cancel();}
}
