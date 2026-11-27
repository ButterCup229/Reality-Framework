package com.reality.neoforge.network.peek;
import com.reality.core.metadata.RealityVersions;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
@EventBusSubscriber(modid="reality",bus=EventBusSubscriber.Bus.MOD)
public final class PeekNetwork {
    @SubscribeEvent public static void registerBuildings(RegisterPayloadHandlersEvent e){
        var windows=e.registrar("reality").optional().versioned("peek-window-probe-1");
        windows.playToClient(PeekWindowProbe.Reply.TYPE,PeekWindowProbe.Reply.CODEC,
                (p,c)->c.enqueueWork(()->com.reality.neoforge.client.peek.PublishedPeek.windowReply(p)));
        windows.executesOn(net.neoforged.neoforge.network.registration.HandlerThread.NETWORK)
                .playToServer(PeekWindowProbe.TYPE,PeekWindowProbe.CODEC,PeekWindowProbe::handle);
        var r=e.registrar("reality").optional().versioned("peek-buildings-1");
        r.playToClient(PeekBuildingSections.Reply.TYPE,PeekBuildingSections.Reply.CODEC,(p,c)->c.enqueueWork(()->com.reality.neoforge.client.peek.PeekBuildingCache.accept(p)));
        r.executesOn(net.neoforged.neoforge.network.registration.HandlerThread.NETWORK).playToServer(PeekBuildingSections.Request.TYPE,PeekBuildingSections.Request.CODEC,(p,c)->{
            if(c.player() instanceof net.minecraft.server.level.ServerPlayer player){var release=com.reality.neoforge.peek.PeekSubscriptions.admit(player);if(release==null)return;
                try{c.enqueueWork(()->{try{com.reality.neoforge.peek.PeekSubscriptions.buildings(player,p);}finally{release.run();}}).whenComplete((v,f)->release.run());}
                catch(RuntimeException ex){release.run();throw ex;}
            }
        });
    }
    @SubscribeEvent public static void registerDelta(RegisterPayloadHandlersEvent e){
        var r=e.registrar("reality").optional().versioned("peek-delta-1");
        r.playToClient(PeekDeltaPayload.TYPE,PeekDeltaPayload.CODEC,PeekDeltaPayload::handle);
        r.executesOn(net.neoforged.neoforge.network.registration.HandlerThread.NETWORK)
                .playToServer(PeekSubscriptionPayload.TYPE,PeekSubscriptionPayload.CODEC,PeekSubscriptionPayload::handle);
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent e){var r=e.registrar("reality").versioned(String.valueOf(RealityVersions.PROTOCOL_VERSION));r.playToServer(PeekRequestPayload.TYPE,PeekRequestPayload.CODEC,PeekRequestPayload::handle);r.playToClient(PeekProjectionPayload.TYPE,PeekProjectionPayload.CODEC,PeekProjectionPayload::handle);}
}
