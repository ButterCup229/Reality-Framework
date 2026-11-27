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
        var level=net.minecraft.client.Minecraft.getInstance().level;
        if(level==null)return;
        if(com.reality.neoforge.client.render.block.ClientLightScheduler.enabled()){
            var engine=level.getLightEngine();
            var sections=com.reality.neoforge.client.render.block.LightPacketSections.withHalo(engine.getLightSectionCount(),
                    data.getSkyYMask(),data.getBlockYMask(),data.getEmptySkyYMask(),data.getEmptyBlockYMask());
            com.reality.neoforge.client.render.block.ClientBuildingScenes.relight(x,z,engine.getMinLightSection(),sections);
        }else com.reality.neoforge.client.render.block.ClientBuildingScenes.relight(x,z);
        ClientBlueprintBlocks.relightChunk(x,z);
        com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().relightChunk(x,z);
        com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().relightPositions(x,z);
    }
}
