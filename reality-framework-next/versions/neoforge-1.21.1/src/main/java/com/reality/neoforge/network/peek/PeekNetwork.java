package com.reality.neoforge.network.peek;
import com.reality.core.metadata.RealityVersions;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
@EventBusSubscriber(modid="reality",bus=EventBusSubscriber.Bus.MOD)
public final class PeekNetwork {
    @SubscribeEvent public static void registerDelta(RegisterPayloadHandlersEvent e){
        var r=e.registrar("reality").optional().versioned("peek-delta-1");
        r.playToClient(PeekDeltaPayload.TYPE,PeekDeltaPayload.CODEC,PeekDeltaPayload::handle);
        r.executesOn(net.neoforged.neoforge.network.registration.HandlerThread.NETWORK)
                .playToServer(PeekSubscriptionPayload.TYPE,PeekSubscriptionPayload.CODEC,PeekSubscriptionPayload::handle);
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent e){var r=e.registrar("reality").versioned(String.valueOf(RealityVersions.PROTOCOL_VERSION));r.playToServer(PeekRequestPayload.TYPE,PeekRequestPayload.CODEC,PeekRequestPayload::handle);r.playToClient(PeekProjectionPayload.TYPE,PeekProjectionPayload.CODEC,PeekProjectionPayload::handle);}
}
