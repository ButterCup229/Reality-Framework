package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.block.ClientBlueprintBlocks;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class NativeVisualLightPacketMixin {
    @Inject(method="applyLightData",at=@At("TAIL"))
    private void reality$refreshObserverLight(int x,int z,ClientboundLightUpdatePacketData data,CallbackInfo ci){
        com.reality.neoforge.client.render.block.ClientBuildingScenes.relight(x,z);
        ClientBlueprintBlocks.relightChunk(x,z);
        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().relightChunk(x,z);
        com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().relightPositions(x,z);
    }
}
