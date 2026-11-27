package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.block.SpatialBuildingLight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the client world's engine belongs to the renderer. Integrated-server,
 * detached worker and preview-world engines continue independently. */
@Mixin(LevelLightEngine.class)
public abstract class BuildingLightRegionMixin {
    @Shadow @Final protected LevelHeightAccessor levelHeightAccessor;
    @Inject(method="checkBlock",at=@At("HEAD"),cancellable=true)
    private void reality$regionCheck(BlockPos p,CallbackInfo ci){
        if(levelHeightAccessor instanceof ClientLevel level && (Object)this==level.getLightEngine() && Minecraft.getInstance().isSameThread()
                && SpatialBuildingLight.check(level,p))ci.cancel();
    }
    @Unique private void reality$regionChanged(int x,int z){
        if(levelHeightAccessor instanceof ClientLevel level && (Object)this==level.getLightEngine() && Minecraft.getInstance().isSameThread())
            SpatialBuildingLight.changed(level,x,z);
    }
    @Inject(method="updateSectionStatus",at=@At("HEAD"))
    private void reality$topology(SectionPos at,boolean empty,CallbackInfo ci){
        reality$regionChanged(at.x(),at.z());
    }
    @Inject(method="setLightEnabled",at=@At("HEAD"))
    private void reality$enabled(ChunkPos at,boolean enabled,CallbackInfo ci){reality$regionChanged(at.x,at.z);}
    @Inject(method="propagateLightSources",at=@At("HEAD"))
    private void reality$sources(ChunkPos at,CallbackInfo ci){reality$regionChanged(at.x,at.z);}
    @Inject(method="queueSectionData",at=@At("HEAD"))
    private void reality$lightPacket(LightLayer layer,SectionPos at,DataLayer data,CallbackInfo ci){reality$regionChanged(at.x(),at.z());}
}
