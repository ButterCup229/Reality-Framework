package com.reality.neoforge.creator.variables;
import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.core.holder.VariableHolder;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
/** Live editing is explicit, separate from browser preview values. Every request rechecks authority. */
public final class ExternalVariableService {
    public static JsonObject execute(ServerPlayer actor,JsonObject state,JsonObject request){
        if(!actor.hasPermissions(2))throw new IllegalStateException("需要创作权限");
        var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();var registry=manager.getVariableRegistry();var bridge=mod.getHolderBridge();
        String operation=request.has("operation")?request.get("operation").getAsString():"read";
        if(operation.equals("publish")){
            var studio=state.getAsJsonObject("privateContent").getAsJsonObject("studio");
            var defs=com.reality.common.creator.authoring.ExternalVariableDefinitions.parse(studio).values();
            try{manager.publishDefinitions(defs);}catch(Exception e){throw new IllegalStateException("数值库发布失败："+e.getMessage(),e);}
            com.reality.neoforge.network.NeoForgeNetworkHandler.broadcastDefinitions(registry.all());
        }else if(!operation.equals("read")){
            if(!Set.of("grant","set","remove").contains(operation))throw new IllegalArgumentException("未知数值操作");
            var definition=registry.find(VariableId.parse(request.get("variable").getAsString())).orElseThrow(()->new IllegalArgumentException("请先发布数值库"));
            var targets=new ArrayList<VariableHolder>();String target=request.has("player")?request.get("player").getAsString():actor.getStringUUID();
            switch(definition.domain()){
                case PLAYER->{if(target.equals("all")){for(var p:actor.getServer().getPlayerList().getPlayers())targets.add(bridge.ofPlayer(p));}else {var p=actor.getServer().getPlayerList().getPlayer(UUID.fromString(target));if(p==null&&target.equals(actor.getStringUUID()))p=actor;if(p==null)throw new IllegalArgumentException("玩家已离线");targets.add(bridge.ofPlayer(p));}}
                case WORLD->targets.add(bridge.ofLevel(actor.level()));
                case ITEM->{var stack=operation.equals("grant")?BlueprintStacks.prepareHeldIndividual(actor):actor.getMainHandItem();var holder=bridge.ofItemStack(stack);if(holder==null)throw new IllegalArgumentException("请手持独立物品；增减前先给予数值");targets.add(holder);}
                default->throw new IllegalArgumentException("此面板目前操作玩家、世界和手持物品数值");
            }
            double next=operation.equals("set")?request.get("value").getAsDouble():definition.defaultValue();if(!Double.isFinite(next))throw new IllegalArgumentException("数值必须有限");
            for(var holder:targets)if(operation.equals("set")&&!holder.has(definition.id()))throw new IllegalArgumentException("有目标未绑定此数值；本次未修改");
            var writes=new ArrayList<com.reality.common.creator.effect.CanvasEffectEngine.Write>();for(var holder:targets){var raw=holder.getRaw(definition.id());Double before=raw.isPresent()?raw.getAsDouble():null;Double after=operation.equals("remove")?null:operation.equals("grant")&&before!=null?before:definition.set(next);if(!Objects.equals(before,after))writes.add(new com.reality.common.creator.effect.CanvasEffectEngine.Write(holder,definition.id(),before,after));}
            new com.reality.common.creator.effect.CanvasEffectEngine().apply(writes);
            actor.getInventory().setChanged();actor.containerMenu.broadcastChanges();
            try{manager.getPlayerStateService().saveAll();mod.getWorldVariableStorage().save(bridge.ofLevel(actor.level()));}catch(Exception e){throw new IllegalStateException("数值已应用，但保存失败："+e.getMessage(),e);}
        }
        var result=new JsonObject();result.addProperty("message",operation.equals("read")?"已读取游戏数值":operation.equals("publish")?"数值库已发布；未自动给予玩家或世界数值":"已应用游戏数值");
        var definitions=new JsonArray();for(var d:registry.all()){var row=new JsonObject();row.addProperty("id",d.id().toString());row.addProperty("name",d.displayName());row.addProperty("domain",d.domain().name().toLowerCase(Locale.ROOT));row.addProperty("initial",d.defaultValue());row.addProperty("playerVisible",d.playerVisible());definitions.add(row);}result.add("definitions",definitions);
        var players=new JsonArray();for(var p:actor.getServer().getPlayerList().getPlayers()){var row=new JsonObject();row.addProperty("id",p.getStringUUID());row.addProperty("name",p.getScoreboardName());var pv=new JsonObject();var effective=new JsonObject();manager.getPlayerStateService().get(p.getUUID()).ifPresent(holder->{holder.getAllVariables().forEach((key,v)->pv.addProperty(key.toString(),v));holder.effectiveSnapshot().forEach((key,v)->effective.addProperty(key.toString(),v));});row.add("values",pv);row.add("effectiveValues",effective);players.add(row);}result.add("players",players);result.addProperty("self",actor.getStringUUID());
        result.add("world",values(bridge.ofLevel(actor.level())));var effectiveWorld=new JsonObject();bridge.ofLevel(actor.level()).effectiveSnapshot().forEach((id,v)->effectiveWorld.addProperty(id.toString(),v));result.add("effectiveWorld",effectiveWorld);
        var own=new JsonObject();var effectiveItem=new JsonObject();var stack=actor.getMainHandItem();var tag=stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).getUnsafe().getCompound("reality:variables");for(String key:tag.getAllKeys())if(tag.contains(key,net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)){own.addProperty(key,tag.getDouble(key));effectiveItem.addProperty(key,com.reality.neoforge.holder.TemporaryModifierData.value(stack,VariableId.parse(key),tag.getDouble(key),actor.level().getGameTime()));}result.add("item",own);result.add("effectiveItem",effectiveItem);result.addProperty("held",stack.getHoverName().getString());return result;
    }
    private static JsonObject values(VariableHolder holder){var o=new JsonObject();holder.snapshot().forEach((id,v)->o.addProperty(id.toString(),v));return o;}
}
