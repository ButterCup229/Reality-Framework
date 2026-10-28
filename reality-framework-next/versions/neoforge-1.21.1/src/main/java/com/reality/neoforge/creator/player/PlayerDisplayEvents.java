package com.reality.neoforge.creator.player;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.common.creator.player.PlayerDisplayEventStore;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.nio.file.Path;
import java.io.IOException;
import java.util.*;

/** Event writes and observer queries use separate paths. Native effect transactions
 * own changes; projection only reads the committed outputs and current target values. */
public final class PlayerDisplayEvents {
    private static MinecraftServer server;private static PlayerDisplayEventStore store;private static Map<UUID,ExternalRule> rules=Map.of();
    static void start(MinecraftServer current,Path root){stop();server=current;try{store=new PlayerDisplayEventStore(root);}catch(IOException e){com.reality.neoforge.RealityMod.LOGGER.error("事件显示存储未就绪，保留原文件；相关混合输出整次拒绝，其余规则可继续",e);}}
    static void stop(){server=null;store=null;rules=Map.of();}
    static boolean ready(){return store!=null;}
    static void tick(long now){if(store!=null&&now%20==0)try{store.discardExpired(now);}catch(IOException e){if(now%1200==0)com.reality.neoforge.RealityMod.LOGGER.warn("事件显示过期清理未写入；读取已排除过期输出，保留文件供检查",e);}}
    static void refresh(Map<UUID,ExternalRule> current){rules=current;if(store!=null)try{store.retain(rules,server.overworld().getGameTime());}catch(IOException e){com.reality.neoforge.RealityMod.LOGGER.warn("事件显示过期记录清理失败，原文件保留；读取仍排除失效配置",e);}}
    public static List<CanvasPlayerView.Output> outputs(ServerPlayer target){
        if(store==null||server!=target.getServer())return List.of();long now=server.overworld().getGameTime();
        return store.player(target.getUUID()).stream().filter(e->{var r=rules.get(e.rule());return e.active(now)&&r!=null&&r.enabled()&&PlayerIdentityLocks.matches(r,target)&&r.generation()==e.generation();}).map(PlayerDisplayEventStore.Entry::output).toList();
    }
    public static ReversibleChange plan(ServerPlayer target,List<CanvasEventProgram.Effect> effects){
        if(store==null||server!=target.getServer()||server.getPlayerList().getPlayer(target.getUUID())!=target)throw new IllegalStateException("事件显示存储或原玩家未就绪");
        var acceptedStore=store;var acceptedServer=server;var before=store.player(target.getUUID());long now=server.overworld().getGameTime();var next=new LinkedHashMap<String,PlayerDisplayEventStore.Entry>();
        for(var e:before){var r=rules.get(e.rule());if(e.active(now)&&r!=null&&r.enabled()&&r.generation()==e.generation())next.put(e.rule()+"/"+e.card(),e);}
        var generations=new HashMap<UUID,Long>();for(var effect:effects){var a=Objects.requireNonNull(effect.displayAction());var rule=rules.get(a.rule());
            if(rule==null||!rule.enabled()||rule.eventPrograms().stream().flatMap(p->p.nodes().stream()).noneMatch(n->n.effect()!=null&&a.equals(n.effect().displayAction())))throw new IllegalStateException("事件显示原配置已变化");
            generations.put(rule.id(),rule.generation());next.put(a.rule()+"/"+a.card(),new PlayerDisplayEventStore.Entry(target.getUUID(),a.rule(),rule.generation(),a.card(),UUID.randomUUID(),a.duration()==0?0:Math.addExact(now,a.duration()),effect.priority(),a.display()));
        }
        var after=List.copyOf(next.values());if(after.size()>64)throw new IllegalArgumentException("本玩家最多 64 项活动事件显示");
        return new ReversibleChange(){boolean applied;
            public void apply(){if(store!=acceptedStore||server!=acceptedServer||generations.entrySet().stream().anyMatch(e->!rules.containsKey(e.getKey())||!rules.get(e.getKey()).enabled()||rules.get(e.getKey()).generation()!=e.getValue()))throw new IllegalStateException("事件显示配置已变化，未提交");try{store.replace(target.getUUID(),before,after);applied=true;}catch(IOException e){throw new IllegalStateException("事件显示未保存",e);}}
            public void restore(){if(applied)try{acceptedStore.replace(target.getUUID(),after,before);applied=false;}catch(IOException e){throw new IllegalStateException("事件显示回滚失败，禁止重放",e);}}
        };
    }
    private PlayerDisplayEvents(){}
}
