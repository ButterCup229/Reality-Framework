package com.reality.neoforge.creator.player;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.player.PlayerInputEdges;
import com.reality.core.creator.trigger.CanvasInputKeys;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.core.event.EventType;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.network.creator.PlayerInputBindingsPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Only sender-owned actions enter the existing held-item/global event transaction. */
@EventBusSubscriber(modid="reality")
public final class PlayerInputEvents {
    private record Input(Player player,int key){}
    private static final ThreadLocal<Input> INPUT=new ThreadLocal<>();
    private static final Map<ServerPlayer,State> STATES=new WeakHashMap<>();
    private static long serial;
    private static final class State {
        final com.reality.core.creator.player.PlayerInputEdges edges=new com.reality.core.creator.player.PlayerInputEdges();
        Object dimension;ItemBlueprint held;long revision=Long.MIN_VALUE,jump=-1;
        Set<Integer> keys=Set.of();boolean sneak,sprint;
    }
    public static OptionalDouble currentKey(Player player){var input=INPUT.get();return input!=null&&input.player()==player?OptionalDouble.of(input.key()):OptionalDouble.empty();}
    private static boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isSpectator()&&!p.isRemoved()&&p.getServer()!=null;}
    private static State state(ServerPlayer p){
        var s=STATES.get(p);var dimension=p.level().dimension();
        if(s==null||!dimension.equals(s.dimension)){s=new State();s.dimension=dimension;s.sneak=p.isShiftKeyDown();s.sprint=p.isSprinting();STATES.put(p,s);}
        return s;
    }
    private static void bindings(ServerPlayer p,State s){
        var held=BlueprintItem.definition(p.getMainHandItem(),p.level()).orElse(null);long revision=ExternalRuleService.playerInputRevision();
        if(s.held==held&&s.revision==revision)return;
        s.held=held;s.revision=revision;
        var keys=new TreeSet<>(ExternalRuleService.playerInputKeys(p));if(held!=null)keys.addAll(CanvasInputKeys.of(held.events()));
        var next=Set.copyOf(keys);if(!next.equals(s.keys)){s.keys=next;s.edges.clear();PacketDistributor.sendToPlayer(p,new PlayerInputBindingsPayload(next));}
    }
    public static void key(ServerPlayer p,int code,boolean down){
        if(!eligible(p))return;var s=state(p);long now=p.serverLevel().getGameTime();
        // Apply rate limiting before refreshing definitions or evaluating any rule.
        if(!s.edges.allow(now))return;
        if(code==-1){s.edges.clear();return;}
        if(!CanvasInputKeys.valid(code)||p.containerMenu!=p.inventoryMenu){s.edges.clear();return;}
        bindings(p,s);
        if(!s.keys.contains(code)||!s.edges.edge(code,down))return;
        var previous=INPUT.get();INPUT.set(new Input(p,code));
        try{emit(p,down?EventType.ON_KEY_PRESS:EventType.ON_KEY_RELEASE);}finally{if(previous==null)INPUT.remove();else INPUT.set(previous);}
    }
    /** Called after vanilla accepts an actual ground-to-air movement packet. */
    public static void jumped(ServerPlayer p){
        if(!eligible(p)||!PlayerActions.canJump(p)||p.getAbilities().flying||p.isFallFlying()||p.isInWater()||p.isInLava()||p.onClimbable())return;
        var s=state(p);long now=p.serverLevel().getGameTime();if(s.jump==now)return;s.jump=now;emit(p,EventType.ON_JUMP);
    }
    private static void emit(ServerPlayer p,EventType type){
        var held=p.getMainHandItem();var definition=BlueprintItem.definition(held,p.level()).orElse(null);
        boolean local=definition!=null&&definition.events().stream().anyMatch(e->e.accepts(type));
        if(!local&&!ExternalRuleService.listensTo(type))return;
        String token="player-input:"+p.getUUID()+":"+(++serial);
        if(local&&PlayerActions.canUse(p,held))BlueprintFunctionRuntime.event(p.level(),p,held,type,token);
        else ExternalRuleService.nativePlayerEvent(type,p,token);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        if(!eligible(p)){var old=STATES.remove(p);if(old!=null&&!old.keys.isEmpty())PacketDistributor.sendToPlayer(p,new PlayerInputBindingsPayload(Set.of()));return;}
        var s=state(p);bindings(p,s);
        boolean sneak=p.isShiftKeyDown(),sprint=p.isSprinting();
        boolean sneakChanged=s.sneak!=sneak,sprintChanged=s.sprint!=sprint;s.sneak=sneak;s.sprint=sprint;
        if(sneakChanged)emit(p,sneak?EventType.ON_SNEAK_START:EventType.ON_SNEAK_END);
        if(sprintChanged)emit(p,sprint?EventType.ON_SPRINT_START:EventType.ON_SPRINT_END);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){if(event.getEntity() instanceof ServerPlayer p)STATES.remove(p);}
    public static void reset(){STATES.clear();INPUT.remove();}
    private PlayerInputEvents(){}
}
