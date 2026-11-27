package com.reality.neoforge.creator.player;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import java.util.*;

/** O(dependencies) reads; graph traversal only when a dependency, location or publication changes. */
@EventBusSubscriber(modid="reality")
public final class PlayerInventoryRules {
    private record Plan(List<CanvasPlayerInventory> rules,List<StudioDataInput> refs,boolean spatial) {}
    private record Memo(Plan plan,List<OptionalDouble> values,CanvasRegion.Position position,CanvasPlayerInventory.Decision decision) {}
    private static Plan plan=new Plan(List.of(),List.of(),false);
    private static final Map<UUID,Memo> memos=new HashMap<>();
    private record Applied(ServerPlayer player,CanvasPlayerInventory.Selection selection) {}
    private static final Map<UUID,Applied> applied=new HashMap<>();
    private static final Map<UUID,Long> warnings=new HashMap<>();
    static void refresh(List<CanvasPlayerInventory> rules){
        var enabled=rules.stream().filter(CanvasPlayerInventory::enabled).toList();
        plan=new Plan(enabled,enabled.stream().flatMap(r->r.references().stream()).distinct().toList(),enabled.stream().flatMap(r->r.nodes().stream()).anyMatch(n->n.region()!=null));memos.clear();warnings.clear();applied.clear();
    }
    static void clear(){refresh(List.of());}
    @SubscribeEvent public static void stop(ServerStoppedEvent event){clear();}
    static void invalidate(ServerPlayer player){memos.remove(player.getUUID());applied.remove(player.getUUID());}
    public static void update(ServerPlayer player){
        if(!player.isAlive()||player.isRemoved()||!ExternalRuleService.behaviorServiceActive(player.getServer()))return;
        try{
            var event=PlayerInventoryEventSelection.decision(player);
            if(plan.rules().isEmpty()&&event==null&&!PlayerInventoryBanks.managed(player))return;
            var input=new BlueprintContext(ItemStack.EMPTY,player.level(),player,plan.refs());
            var values=plan.refs().stream().map(r->r.read(input)).toList();var position=plan.spatial()?input.position("actor"):null;
            var memo=memos.get(player.getUUID());
            if(memo==null||memo.plan()!=plan||!memo.values().equals(values)||!Objects.equals(memo.position(),position)){
                CanvasPlayerInventory.Decision result=null;for(var rule:plan.rules()){if(!rule.matchesPlayer(player.getUUID(),player.getGameProfile().getName()))continue;var d=rule.evaluate(input);if(d.isPresent())result=result==null?d.get():result.merge(d.get());}
                memo=new Memo(plan,values,position,result);memos.put(player.getUUID(),memo);
            }
            var decision=memo.decision();if(event!=null)decision=decision==null?event:decision.merge(event);
            if(decision!=null&&decision.conflict()){notice(player,"背包规则同级冲突，保留当前方案；请调整检查卡优先级",null);return;}
            var selection=decision==null?CanvasPlayerInventory.Selection.BASE:decision.selection();
            var last=applied.get(player.getUUID());if(last!=null&&last.player()==player&&last.selection().equals(selection))return;
            if(!PlayerInventoryBanks.select(player,selection))notice(player,"背包切换等待：请关闭容器、放下鼠标物品并清空合成格",null);
            else applied.put(player.getUUID(),new Applied(player,selection));
        }catch(RuntimeException error){notice(player,"背包切换已暂停，现有物品保留；请查看服务器日志",error);}
    }
    private static void notice(ServerPlayer player,String message,RuntimeException error){
        long now=player.serverLevel().getGameTime();var previous=warnings.get(player.getUUID());if(previous!=null&&now>=previous&&now-previous<200)return;
        warnings.put(player.getUUID(),now);player.displayClientMessage(Component.literal(message),true);
        if(error!=null)RealityMod.LOGGER.error("Inventory bank operation for {} failed; data retained",player.getUUID(),error);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){if(event.getEntity() instanceof ServerPlayer player)update(player);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){memos.remove(event.getEntity().getUUID());warnings.remove(event.getEntity().getUUID());applied.remove(event.getEntity().getUUID());}
    @SubscribeEvent public static void clone(PlayerEvent.Clone event){PlayerInventoryBanks.clone(event.getOriginal(),event.getEntity());PlayerInventoryEventSelection.clone(event.getOriginal(),event.getEntity());memos.remove(event.getEntity().getUUID());applied.remove(event.getEntity().getUUID());}
    private PlayerInventoryRules(){}
}
