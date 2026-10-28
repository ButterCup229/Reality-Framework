package com.reality.neoforge.creator.player;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.common.creator.player.PlayerBehaviorEventStore;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.nio.file.Path;
import java.io.IOException;
import java.util.*;

/** Timed event outputs join the normal permission resolver; they never overwrite it. */
public final class PlayerBehaviorTimedEvents {
    private static MinecraftServer server;
    private static PlayerBehaviorEventStore store;
    private static Map<UUID,ExternalRule> rules=Map.of();
    private static Set<CanvasPlayerBehavior.Action> actions=Set.of();
    private record Cached(List<PlayerBehaviorEventStore.Entry> source,long expiry,Map<CanvasPlayerBehavior.Action,List<CanvasPlayerBehavior.Output>> outputs){}
    private static final Map<UUID,Cached> cache=new HashMap<>();
    static void start(MinecraftServer current,Path root){
        stop();server=current;
        try{store=new PlayerBehaviorEventStore(root);}
        catch(IOException e){com.reality.neoforge.RealityMod.LOGGER.error("定时行为存储未就绪，保留原文件；相关事件整次拒绝",e);}
    }
    static void stop(){server=null;store=null;rules=Map.of();actions=Set.of();cache.clear();}
    static boolean ready(){return store!=null;}
    static boolean hasRules(){return !actions.isEmpty();}
    static boolean hasRules(CanvasPlayerBehavior.Action action){return actions.contains(action);}
    static void forget(UUID player){cache.remove(player);}
    static void tick(long now){
        if(store!=null&&now%20==0)try{store.discardExpired(now);}
        catch(IOException e){if(now%1200==0)com.reality.neoforge.RealityMod.LOGGER.warn("定时行为过期清理未保存；读取仍排除到期限制",e);}
    }
    static void refresh(Map<UUID,ExternalRule> current){
        rules=current;cache.clear();var selected=EnumSet.noneOf(CanvasPlayerBehavior.Action.class);
        for(var rule:rules.values())if(rule.enabled())for(var p:rule.eventPrograms())for(var n:p.nodes())
            if(n.effect()!=null&&n.effect().behaviorAction()!=null)selected.add(n.effect().behaviorAction().action());
        actions=Set.copyOf(selected);
        if(store!=null)try{store.retain(rules,server.overworld().getGameTime());}
        catch(IOException e){com.reality.neoforge.RealityMod.LOGGER.warn("定时行为旧记录清理失败，读取仍排除失效规则",e);}
    }
    static List<CanvasPlayerBehavior.Output> outputs(ServerPlayer player,CanvasPlayerBehavior.Action action){
        if(store==null||server!=player.getServer()||!actions.contains(action))return List.of();
        long now=server.overworld().getGameTime();var source=store.player(player.getUUID());var old=cache.get(player.getUUID());
        if(old==null||old.source()!=source||now>=old.expiry()){
            var grouped=new EnumMap<CanvasPlayerBehavior.Action,List<CanvasPlayerBehavior.Output>>(CanvasPlayerBehavior.Action.class);long expiry=Long.MAX_VALUE;
            for(var entry:source)if(PlayerBehaviorEventStore.valid(entry,rules,now)&&PlayerIdentityLocks.matches(rules.get(entry.action().rule()),player)){
                grouped.computeIfAbsent(entry.action().action(),k->new ArrayList<>()).add(entry.action().output(entry.priority()));expiry=Math.min(expiry,entry.expiresAt());
            }
            grouped.replaceAll((k,v)->List.copyOf(v));old=new Cached(source,expiry,Map.copyOf(grouped));cache.put(player.getUUID(),old);
        }
        return old.outputs().getOrDefault(action,List.of());
    }
    public static ReversibleChange plan(ServerPlayer target,List<CanvasEventProgram.Effect> effects){
        if(store==null||server!=target.getServer()||server.getPlayerList().getPlayer(target.getUUID())!=target)throw new IllegalStateException("定时行为存储或原玩家未就绪");
        var acceptedStore=store;var acceptedServer=server;var before=store.player(target.getUUID());long now=server.overworld().getGameTime();
        var next=new LinkedHashMap<String,PlayerBehaviorEventStore.Entry>();
        for(var e:before)if(PlayerBehaviorEventStore.valid(e,rules,now))next.put(e.action().rule()+"/"+e.action().card(),e);
        var generations=new HashMap<UUID,Long>();
        for(var effect:effects){
            var a=Objects.requireNonNull(effect.behaviorAction());var rule=rules.get(a.rule());
            if(rule==null||!rule.enabled()||rule.eventPrograms().stream().flatMap(p->p.nodes().stream()).noneMatch(n->n.effect()!=null&&a.equals(n.effect().behaviorAction())))throw new IllegalStateException("定时行为原配置已变化");
            generations.put(rule.id(),rule.generation());next.put(a.rule()+"/"+a.card(),new PlayerBehaviorEventStore.Entry(target.getUUID(),rule.generation(),Math.addExact(now,a.duration()),effect.priority(),a));
        }
        var after=List.copyOf(next.values());if(after.size()>64)throw new IllegalArgumentException("本玩家最多 64 项活动定时行为");
        return new ReversibleChange(){boolean applied;
            public void apply(){
                if(store!=acceptedStore||server!=acceptedServer||generations.entrySet().stream().anyMatch(e->!rules.containsKey(e.getKey())||!rules.get(e.getKey()).enabled()||rules.get(e.getKey()).generation()!=e.getValue()))throw new IllegalStateException("定时行为配置已变化，未提交");
                try{store.replace(target.getUUID(),before,after);applied=true;}catch(IOException e){throw new IllegalStateException("定时行为未保存",e);}
            }
            public void restore(){if(applied)try{acceptedStore.replace(target.getUUID(),after,before);applied=false;}catch(IOException e){throw new IllegalStateException("定时行为回滚失败，禁止重放",e);}}
        };
    }
    static long displayExpiry(ServerPlayer player,CanvasPlayerBehavior.Output output){
        if(store==null||server!=player.getServer())return -1;long now=server.overworld().getGameTime();
        return store.player(player.getUUID()).stream().filter(e->PlayerBehaviorEventStore.valid(e,rules,now)&&PlayerIdentityLocks.matches(rules.get(e.action().rule()),player)&&e.action().output(e.priority()).equals(output)).mapToLong(PlayerBehaviorEventStore.Entry::expiresAt).max().orElse(-1);
    }
    private PlayerBehaviorTimedEvents(){}
}
