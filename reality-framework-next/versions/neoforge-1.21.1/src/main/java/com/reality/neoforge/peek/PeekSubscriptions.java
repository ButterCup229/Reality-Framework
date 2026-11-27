package com.reality.neoforge.peek;

import com.reality.common.creator.building.cache.BuildingCacheBudget;
import com.reality.neoforge.network.peek.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Bounded leases. Each projection still reauthorises and resolves rules on the server thread. */
@EventBusSubscriber(modid="reality")
public final class PeekSubscriptions {
    private static final class Ingress {
        final BuildingCacheBudget budget=new BuildingCacheBudget(8,4,System.nanoTime());
        final AtomicInteger queued=new AtomicInteger();
    }
    private static final Map<UUID,Ingress> ingress=new ConcurrentHashMap<>();
    private static BuildingCacheBudget global=new BuildingCacheBudget(256,256,System.nanoTime());
    private static final AtomicInteger queued=new AtomicInteger();
    private static final LinkedHashMap<UUID,Lease> leases=new LinkedHashMap<>();
    private static long ticks;
    private static final class Lease {
        final UUID session;PeekRequestPayload query;PeekProjectionPayload previous;long revision,expires,next;
        Object buildingSignature;long buildingGeneration;
        Lease(UUID session,PeekRequestPayload query){this.session=session;this.query=query;expires=ticks+60;}
    }
    private PeekSubscriptions(){}
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){ingress.put(e.getEntity().getUUID(),new Ingress());}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){ingress.remove(e.getEntity().getUUID());leases.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void stop(ServerStoppedEvent e){ingress.clear();leases.clear();ticks=0;global=new BuildingCacheBudget(256,256,System.nanoTime());}
    public static Runnable admit(ServerPlayer player){
        var gate=ingress.get(player.getUUID());long now=System.nanoTime();
        if(gate==null||!gate.budget.take(1,now)||!global.take(1,now))return null;
        // STOP old source + UPDATE new source may legitimately arrive in the same tick.
        if(gate.queued.incrementAndGet()>2){gate.queued.decrementAndGet();return null;}
        if(queued.incrementAndGet()>64){queued.decrementAndGet();gate.queued.decrementAndGet();return null;}
        var released=new AtomicBoolean();return ()->{if(released.compareAndSet(false,true)){queued.decrementAndGet();gate.queued.decrementAndGet();}};
    }
    public static void receive(ServerPlayer player,PeekSubscriptionPayload packet){
        if(player.hasDisconnected()||!player.connection.hasChannel(PeekDeltaPayload.TYPE))return;
        var key=player.getUUID();var lease=leases.get(key);
        if(packet.action()==PeekSubscriptionPayload.UPDATE){
            if(lease==null||!lease.session.equals(packet.session())){
                if(lease==null&&leases.size()>=1024)return;
                leases.put(key,new Lease(packet.session(),packet.query()));
            }else if(packet.query().token()>lease.query.token()){
                lease.query=packet.query();lease.previous=null;lease.expires=ticks+60;lease.next=0;
            }
            return;
        }
        if(lease==null||!lease.session.equals(packet.session()))return;
        if(packet.action()==PeekSubscriptionPayload.STOP){leases.remove(key);return;}
        lease.expires=ticks+60;
        if(packet.action()==PeekSubscriptionPayload.RESYNC){lease.previous=null;lease.next=0;}
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        ticks++;long start=System.nanoTime();int inspected=0,projected=0,size=leases.size();
        // Rotate, do not scan/sort all subscriptions on every tick. At least one is allowed
        // through the soft time budget; a single rule projection remains indivisible.
        while(!leases.isEmpty()&&inspected++<Math.min(size,32)&&projected<8&&(projected==0||System.nanoTime()-start<2_000_000L)){
            var key=leases.keySet().iterator().next();var lease=leases.remove(key);
            var player=event.getServer().getPlayerList().getPlayer(key);
            if(player==null||player.hasDisconnected()||ticks>lease.expires)continue;
            leases.put(key,lease);if(ticks<lease.next)continue;lease.next=ticks+10;projected++;
            PeekProjectionPayload next;
            try{next=PeekProjectionService.project(player,lease.query);}
            catch(RuntimeException failure){next=new PeekProjectionPayload(lease.query.token(),player.level().dimension().location().toString(),"",null,Map.of(),Map.of());}
            var delta=PeekDeltaPayload.between(lease.session,lease.revision+1,lease.revision,lease.previous,next);
            // Record the baseline only after enqueue succeeds. Empty deltas are a small
            // authorization heartbeat and keep the client's expiry independent of rendering.
            try{PacketDistributor.sendToPlayer(player,delta);lease.revision++;lease.previous=next;
                if(player.connection.hasChannel(PeekBuildingSections.Reply.TYPE))buildingView(player,lease,next.profile());}
            catch(RuntimeException failure){lease.previous=null;leases.remove(key);}
        }
    }
    private static com.reality.neoforge.creator.building.BuildingSceneService.PeekView buildingView(ServerPlayer player,Lease lease,com.reality.core.creator.media.CanvasPeek profile){
        var view=profile==null?null:com.reality.neoforge.creator.building.BuildingSceneService.peekView(player,profile);
        Object signature=view==null?"closed":List.of(player.level().dimension(),profile,view.signature());
        if(!signature.equals(lease.buildingSignature)){
            lease.buildingSignature=signature;lease.buildingGeneration++;
            PacketDistributor.sendToPlayer(player,new PeekBuildingSections.Reply(lease.session,0,lease.buildingGeneration,view!=null&&view.differs(),List.of()));
        }
        return view;
    }
    public static void buildings(ServerPlayer player,PeekBuildingSections.Request request){
        var lease=leases.get(player.getUUID());
        if(lease==null||!lease.session.equals(request.session())||lease.expires<ticks||player.hasDisconnected()||!player.connection.hasChannel(PeekBuildingSections.Reply.TYPE))return;
        var source=PeekProjectionService.source(player,lease.query);var view=buildingView(player,lease,source==null?null:source.profile());
        if(view==null||!view.differs())return;
        var rows=new ArrayList<PeekBuildingSections.Row>();
        for(long key:new LinkedHashSet<>(request.sections())){
            var section=net.minecraft.core.SectionPos.of(key);
            rows.add(new PeekBuildingSections.Row(key,view.difference(section)));
        }
        PacketDistributor.sendToPlayer(player,new PeekBuildingSections.Reply(lease.session,request.sequence(),lease.buildingGeneration,true,rows));
    }
}
