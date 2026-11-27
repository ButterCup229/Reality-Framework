package com.reality.neoforge.creator.player;

import com.reality.common.creator.effect.ReversibleChange;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.player.CanvasPlayerInventoryAction;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.holder.RuleEffectSource;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import java.util.*;

/** A single desired event bank in the same native player save as bank contents. This never
 * swaps slots during finishUsingItem: vanilla must first consume/return its original stack. */
public final class PlayerInventoryEventSelection {
    private static final String KEY="reality:inventory_event_selection";
    private record Entry(int format,RuleEffectSource source,int priority,CanvasPlayerInventoryAction action){
        Entry{if(format!=1||source==null||action==null||!source.rule().equals(action.source()))throw new IllegalArgumentException("背包事件记录无效");}
    }
    static CanvasPlayerInventory.Decision decision(ServerPlayer player){
        if(!player.getPersistentData().contains(KEY))return null;
        if(!player.getPersistentData().contains(KEY,Tag.TAG_STRING))throw new IllegalStateException("背包事件数据损坏，保留现有库存");
        String text=player.getPersistentData().getString(KEY);if(text.length()>16384)throw new IllegalStateException("背包事件记录超出容量");
        var entry=Objects.requireNonNull(CreatorJson.JSON.fromJson(text,Entry.class));
        if(!Boolean.TRUE.equals(CreatorWorkbenchService.contentSourceActive(entry.source()))){player.getPersistentData().remove(KEY);return null;}
        return new CanvasPlayerInventory.Decision(entry.action().selection(),entry.priority(),false);
    }
    public static ReversibleChange plan(ServerPlayer player,List<CanvasEventProgram.Effect> effects,RuleEffectSource source){
        var server=player.getServer();
        if(server==null||server.getPlayerList().getPlayer(player.getUUID())!=player||source==null||!Boolean.TRUE.equals(CreatorWorkbenchService.contentSourceActive(source)))throw new IllegalStateException("背包事件缺少在线玩家或已应用来源");
        int priority=effects.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();
        var top=effects.stream().filter(e->e.priority()==priority).toList();var chosen=Objects.requireNonNull(top.getFirst().inventoryAction());
        for(var effect:effects)if(effect.inventoryAction()==null||!effect.inventoryAction().source().equals(source.rule()))throw new IllegalStateException("背包事件来源不一致");
        if(top.stream().anyMatch(e->!e.inventoryAction().selection().equals(chosen.selection())))throw new IllegalArgumentException("同优先级背包切换冲突，整组效果未执行");
        PlayerInventoryBanks.validateSelection(player,chosen.selection());
        var data=player.getPersistentData();var before=data.get(KEY)==null?null:data.get(KEY).copy();
        var after=StringTag.valueOf(CreatorJson.JSON.toJson(new Entry(1,source,priority,chosen)));
        return new ReversibleChange(){boolean applied;
            public void apply(){
                if(server.getPlayerList().getPlayer(player.getUUID())!=player||!Boolean.TRUE.equals(CreatorWorkbenchService.contentSourceActive(source))||!Objects.equals(data.get(KEY),before))throw new IllegalStateException("背包切换来源或记录已变化，未提交");
                data.put(KEY,after);applied=true;PlayerInventoryRules.invalidate(player);
            }
            public void restore(){if(applied){if(!Objects.equals(data.get(KEY),after))throw new IllegalStateException("背包事件已变化，拒绝覆盖新记录");if(before==null)data.remove(KEY);else data.put(KEY,before);applied=false;PlayerInventoryRules.invalidate(player);}}
        };
    }
    static void clone(Player oldPlayer,Player newPlayer){var value=oldPlayer.getPersistentData().get(KEY);if(value!=null)newPlayer.getPersistentData().put(KEY,value.copy());}
    private PlayerInventoryEventSelection(){}
}
