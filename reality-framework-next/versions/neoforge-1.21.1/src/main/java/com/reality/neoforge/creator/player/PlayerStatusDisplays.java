package com.reality.neoforge.creator.player;

import com.reality.core.creator.effect.CanvasStatusDisplay;
import com.reality.core.creator.effect.CanvasStatusPresentation;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.NativeRuleStatuses;
import com.reality.neoforge.network.creator.StatusDisplaysPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Own-player snapshot, computed only while interested and sent only when changed. */
@EventBusSubscriber(modid="reality")
public final class PlayerStatusDisplays {
    private static final Set<UUID> subscribed=new HashSet<>();
    private static final Map<UUID,StatusDisplaysPayload> sent=new HashMap<>();
    private static final Map<UUID,Long> warned=new HashMap<>();
    private PlayerStatusDisplays(){}
    public static void subscribe(ServerPlayer player,boolean enabled){if(enabled)subscribed.add(player.getUUID());else{subscribed.remove(player.getUUID());sent.remove(player.getUUID());}}
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){
        if(!(event.getEntity() instanceof ServerPlayer player)||player.tickCount%5!=0||!subscribed.contains(player.getUUID()))return;
        var next=snapshot(player);if(!next.equals(sent.get(player.getUUID()))){PacketDistributor.sendToPlayer(player,next);sent.put(player.getUUID(),next);}
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){UUID id=event.getEntity().getUUID();subscribed.remove(id);sent.remove(id);warned.remove(id);}
    @SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event){subscribed.clear();sent.clear();warned.clear();}
    public static StatusDisplaysPayload snapshot(ServerPlayer player){
        var result=new LinkedHashMap<String,CanvasStatusDisplay>();long now=player.level().getGameTime();
        if(player.isAlive()){
            collect(player,result,()->{
                var rows=new ArrayList<CanvasStatusDisplay>();var bridge=RealityMod.getInstance().getHolderBridge();if(bridge==null)return rows;
                for(var modifier:bridge.ofPlayer(player).modifiers()){var p=modifier.presentation();if(modifier.expiresAt()<=now||!ExternalRuleService.statusSourceActive(modifier.source())||!CanvasStatusPresentation.shown(p))continue;
                    rows.add(new CanvasStatusDisplay("buff:"+modifier.id(),"buff",p.displayName("数值状态"),p.description(),p.icon(),modifier.expiresAt(),0));}
                return rows;
            });
            collect(player,result,()->NativeRuleStatuses.displays(player).stream().map(d->new CanvasStatusDisplay(d.key(),"status",d.presentation().displayName(d.fallback()),d.presentation().description(),d.presentation().icon(),d.remaining()<0?-1:Math.addExact(now,d.remaining()),d.level())).toList());
            collect(player,result,()->PlayerBehaviorEvents.statusDisplays(player));
        }
        var values=new ArrayList<>(result.values());values.sort(Comparator.comparing(CanvasStatusDisplay::kind).thenComparing(CanvasStatusDisplay::name).thenComparing(CanvasStatusDisplay::key));
        var bounded=new ArrayList<CanvasStatusDisplay>();int characters=0;
        for(var row:values){if(bounded.size()>=CanvasStatusDisplay.MAX_ENTRIES||characters+row.textCharacters()>CanvasStatusDisplay.MAX_TEXT_CHARACTERS)continue;bounded.add(row);characters+=row.textCharacters();}
        return new StatusDisplaysPayload(player.level().dimension().location().toString(),bounded,values.size()-bounded.size());
    }
    private static void collect(ServerPlayer player,Map<String,CanvasStatusDisplay> into,java.util.function.Supplier<List<CanvasStatusDisplay>> source){
        try{for(var row:source.get())into.putIfAbsent(row.key(),row);}
        catch(RuntimeException error){long now=player.level().getGameTime();if(now>=warned.getOrDefault(player.getUUID(),Long.MIN_VALUE)){warned.put(player.getUUID(),now+200);RealityMod.LOGGER.warn("Status display withheld; underlying effects unchanged",error);}}
    }
}
