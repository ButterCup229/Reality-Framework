package com.reality.neoforge.client.render.entity;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import com.reality.neoforge.client.state.ClientEntityEditorReplies;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class ClientEntityLifecycle {
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        ClientEntityProjectionCache.clear();
        ClientEntityEditorReplies.clear();
        ClientEntityVisualManager.getInstance().clearAll();
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        ClientEntityProjectionCache.remove(event.getEntity().getUUID());
        ClientEntityVisualManager.getInstance().remove(event.getEntity().getUUID());
    }
}
