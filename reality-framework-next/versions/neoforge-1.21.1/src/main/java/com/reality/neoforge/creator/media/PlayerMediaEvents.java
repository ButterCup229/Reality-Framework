package com.reality.neoforge.creator.media;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.neoforge.compat.voice.VoiceControlRuntime;
import com.reality.neoforge.compat.sceneentry.SceneEntryMediaRuntime;
import com.reality.core.holder.RuleEffectSource;
import com.reality.neoforge.network.creator.MediaPlaybackPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;

/** Transactional outbox: emit only at tick end; rollback removes commands before clients see them. */
@EventBusSubscriber(modid="reality")
public final class PlayerMediaEvents {
    private record Pending(UUID id,ServerPlayer player,List<CanvasEventProgram.Effect> effects,RuleEffectSource source){}
    private static final Map<UUID,Pending> pending=new LinkedHashMap<>();
    private static Map<UUID,ExternalRule> rules=Map.of();
    private static final Map<UUID,Set<ServerPlayer>> recipients=new HashMap<>();
    private static final Map<UUID,RuleEffectSource> sources=new HashMap<>();
    public static void retainSources(){
        pending.values().removeIf(p->!ExternalRuleService.statusSourceActive(p.source()));
        for(var entry:new ArrayList<>(sources.entrySet()))if(!ExternalRuleService.statusSourceActive(entry.getValue())){stopSource(entry.getKey().toString());var targets=recipients.remove(entry.getKey());if(targets!=null)for(var player:targets)send(player,new MediaPlaybackPayload(UUID.randomUUID(),entry.getKey().toString(),"stop_source",null));sources.remove(entry.getKey());}
    }
    public static ReversibleChange plan(ServerPlayer player,List<CanvasEventProgram.Effect> effects,RuleEffectSource source){
        if(player.getServer()==null||player.getServer().getPlayerList().getPlayer(player.getUUID())!=player)throw new IllegalArgumentException("媒体目标玩家不在线");
        if(effects.stream().anyMatch(e->e.mediaAction().voice()!=null)&&!VoiceControlRuntime.available())throw new IllegalArgumentException("语音控制需要服务器安装并启动 Simple Voice Chat");
        for(var effect:effects)if(effect.mediaAction().scene()!=null)SceneEntryMediaRuntime.validate(player,effect.mediaAction());
        if(effects.size()>32||pending.size()>=256)throw new IllegalArgumentException("本次媒体请求过多");
        var value=new Pending(UUID.randomUUID(),player,List.copyOf(effects),source);
        return new ReversibleChange(){public void apply(){if(pending.size()>=256)throw new IllegalArgumentException("媒体请求繁忙");pending.put(value.id(),value);}public void restore(){pending.remove(value.id());}};
    }
    public static void refresh(Map<UUID,ExternalRule> current){
        for(var old:rules.values()){var next=current.get(old.id());if(next==null||!next.enabled()||next.generation()!=old.generation()){
            stopSource(old.id().toString());var targets=recipients.remove(old.id());if(targets!=null)for(var p:targets)send(p,new MediaPlaybackPayload(UUID.randomUUID(),old.id().toString(),"stop_source",null));}}
        rules=current;
    }
    public static void stop(){VoiceControlRuntime.stop();SceneEntryMediaRuntime.clear();pending.clear();for(var entry:recipients.entrySet())for(var p:entry.getValue())send(p,new MediaPlaybackPayload(UUID.randomUUID(),entry.getKey().toString(),"stop_source",null));recipients.clear();sources.clear();rules=Map.of();MediaPublication.clear();}
    @SubscribeEvent public static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event){VoiceControlRuntime.logout(event.getEntity().getUUID());SceneEntryMediaRuntime.logout(event.getEntity().getUUID());pending.values().removeIf(p->p.player()==event.getEntity());recipients.values().forEach(s->s.remove(event.getEntity()));recipients.values().removeIf(Set::isEmpty);}
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var batch=new ArrayList<>(pending.values());pending.clear();
        for(var p:batch){if(p.player().getServer()!=event.getServer()||event.getServer().getPlayerList().getPlayer(p.player().getUUID())!=p.player()||!ExternalRuleService.statusSourceActive(p.source()))continue;
            String source=p.source()==null?"objects":p.source().rule().toString();
            var actions=new ArrayList<CanvasMediaAction>();
            for(var effect:p.effects())if(effect.mediaAction().voice()!=null)VoiceControlRuntime.apply(p.player(),source,effect);else if(effect.mediaAction().scene()!=null)SceneEntryMediaRuntime.apply(p.player(),source,effect.mediaAction());else actions.add(effect.mediaAction().gameSoundPriority(effect.priority()));
            if(!actions.isEmpty())send(p.player(),new com.reality.neoforge.network.creator.MediaPlaybackBatchPayload(p.id(),source,actions));
            if(p.source()!=null){sources.put(p.source().rule(),p.source());recipients.computeIfAbsent(p.source().rule(),k->new HashSet<>()).add(p.player());}}
        VoiceControlRuntime.tick(event.getServer());
    }
    private static void stopSource(String source){VoiceControlRuntime.stopSource(source);SceneEntryMediaRuntime.stopSource(source);}
    private static void send(ServerPlayer player,net.minecraft.network.protocol.common.custom.CustomPacketPayload command){if(player.getServer()!=null&&player.getServer().getPlayerList().getPlayer(player.getUUID())==player)try{PacketDistributor.sendToPlayer(player,command);}catch(RuntimeException error){com.reality.neoforge.RealityMod.LOGGER.warn("媒体命令发送失败：{}",error.toString());}}
    private PlayerMediaEvents(){}
}
