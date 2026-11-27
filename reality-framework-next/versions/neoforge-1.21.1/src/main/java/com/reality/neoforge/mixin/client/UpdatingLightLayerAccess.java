package com.reality.neoforge.mixin.client;

import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LayerLightSectionStorage.class)
public interface UpdatingLightLayerAccess {
    @Invoker("getDataLayerToWrite")
    DataLayer reality$writable(long section);
    @Invoker("setLightEnabled")
    void reality$enableColumn(long column,boolean enabled);
    @Invoker("getDataLayer")
    DataLayer reality$getLayer(long section, boolean updating);
}
