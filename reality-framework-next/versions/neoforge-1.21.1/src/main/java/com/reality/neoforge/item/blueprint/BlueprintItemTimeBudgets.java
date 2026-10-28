package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.neoforge.creator.trigger.BlueprintTimeBudgets;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import java.io.*;
import java.nio.file.Path;
import java.util.*;

/** Item credit lives in world private data, never in client-visible ItemStack components.
 * Only physical server observations initialize a clock. No waiting-click polling exists. */
public final class BlueprintItemTimeBudgets {
    private record Recipe(UUID program,UUID owner,CanvasTimeBudgetBinding binding,String generation,CanvasEventCombination actions){}
    private static MinecraftServer server;
    private static CanvasTimeBudgetStore store;
    private static final Map<CanvasTimeBudgetStore.Key,CanvasTimeBudgetRuntime> clocks=new LinkedHashMap<>(32,.75f,true);
    private static final Map<DefinitionIdentity<ItemBlueprint>,List<Recipe>> plans=new LinkedHashMap<>(16,.75f,true);
    private record Observed(ItemBlueprint definition,UUID identity){}
    private static final Map<ItemStack,Observed> observed=new WeakHashMap<>();
    private static final ItemResolutionCache displaySelections=new ItemResolutionCache(64,64);
    private BlueprintItemTimeBudgets(){}
    public static void start(MinecraftServer current,Path data)throws IOException {stop();var loaded=new CanvasTimeBudgetStore(data,CanvasTimeBudgetStore.Kind.ITEM);server=current;store=loaded;}
    public static void stop(){server=null;store=null;clocks.clear();plans.clear();observed.clear();displaySelections.clear();}
    /** Holder-only presentation. Calling this cannot prepare a stack or activate a clock. */
    public static List<CanvasBudgetDisplay> displays(ItemStack stack,net.minecraft.server.level.ServerPlayer viewer,String hand){
        if(stack.isEmpty()||stack.getCount()!=1||server!=viewer.getServer()||store==null)return List.of();
        var item=BlueprintItem.definition(stack,viewer.level()).orElse(null);
        if(item==null||item.budgets().values().stream().noneMatch(CanvasTimeBudgetBinding::playerVisible))return List.of();
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();if(!tag.hasUUID("reality:holder_id"))return List.of();
        var context=new BlueprintContext(stack,viewer.level(),viewer,displaySelections.references(item,ItemBlueprint.Form.HELD));
        var selected=displaySelections.resolve(item,context,ItemBlueprint.Form.HELD);if(selected.stateId()==null)return List.of();
        UUID physical=tag.getUUID("reality:holder_id");var result=new ArrayList<CanvasBudgetDisplay>();
        for(var recipe:plan(item)){
            var b=recipe.binding();if(!b.playerVisible()||!recipe.owner().equals(selected.stateId()))continue;
                var runtime=clock(physical,viewer.level(),recipe,false);
                if(runtime!=null)result.add(CanvasBudgetDisplay.of("item",physical,hand+" · "+item.name(),b,runtime.balance(viewer.getUUID(),server.overworld().getGameTime())));
        }
        return List.copyOf(result);
    }
    /** Pure lookup: never gives an identity, starts a clock, grants a player counter or writes disk. */
    public static OptionalDouble read(ItemStack source,Level level,ItemBlueprint item,UUID viewer,String id){
        if(level==null||level.isClientSide()||server!=level.getServer()||store==null||source.getCount()!=1)return OptionalDouble.empty();
        var tag=source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(!tag.hasUUID("reality:holder_id"))return OptionalDouble.empty();
        for(var recipe:plan(item))if(recipe.binding().id().equals(id)){
            if(recipe.binding().value().scope().equals("player")&&viewer==null)return OptionalDouble.empty();
            var runtime=clock(tag.getUUID("reality:holder_id"),level,recipe,false);
            return runtime==null?OptionalDouble.empty():OptionalDouble.of(runtime.balance(viewer,server.overworld().getGameTime()).balance().doubleValue());
        }
        return OptionalDouble.empty();
    }
    /** Resolve only an already activated original credit source. Deferred output must never
     * grant initial credit by finding a different item, creating an ID or activating a clock. */
    static CanvasBudgetTarget target(ItemStack source,Level level,StudioDataInput.Subject subject,com.reality.core.id.VariableId id,UUID actor){
        if(source.isEmpty()||source.getCount()!=1||level==null||level.isClientSide()||server!=level.getServer()||store==null)return null;
        var item=BlueprintItem.definition(source,level).orElse(null);if(item==null)return null;
        var tag=source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();if(!tag.hasUUID("reality:holder_id"))return null;
        for(var recipe:plan(item))if(recipe.binding().id().equals(id.toString())){
            boolean personal=recipe.binding().value().scope().equals("player");
            if(personal?(actor==null||subject.domain()!=com.reality.core.variable.VariableDomain.PLAYER||!Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(subject.role()))
                    :subject.domain()!=com.reality.core.variable.VariableDomain.ITEM||subject.role()!=StudioDataInput.Role.DEFAULT)return null;
            var runtime=clock(tag.getUUID("reality:holder_id"),level,recipe,false);return runtime==null?null:runtime.target(personal?actor:null,server.overworld().getGameTime());
        }
        return null;
    }
    private static List<Recipe> plan(ItemBlueprint item){
        var identity=new DefinitionIdentity<>(item);var found=plans.get(identity);if(found!=null)return found;
        var result=new ArrayList<Recipe>();
        for(var entry:CanvasBudgetSources.entries(item.events(),item.budgets()).values()){
            var p=entry.program();var b=entry.binding();
            var actions=p.combination()==null?new CanvasEventCombination("any",List.of(p.event()),0):p.combination();
            result.add(new Recipe(p.id(),p.owner(),b,BlueprintTimeBudgets.signature(new BlueprintTimeBudgets.Entry(p,b,"held-immediate")),actions));
        }
        found=List.copyOf(result);plans.put(identity,found);if(plans.size()>128)plans.remove(plans.keySet().iterator().next());return found;
    }
    public static void observe(ItemStack stack,Level level,ItemBlueprint item){
        if(item.budgets().isEmpty()||stack.isEmpty())return;
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();UUID identity=tag.hasUUID("reality:holder_id")?tag.getUUID("reality:holder_id"):null;
        var old=observed.get(stack);if(old!=null&&old.definition()==item&&Objects.equals(old.identity(),identity))return;
        runtimes(stack,level,item);
        if(observed.size()>=2048)observed.clear(); // bounded hints only; all authoritative data remains on disk
        observed.put(stack,new Observed(item,identity));
    }
    static Map<UUID,CanvasTimeBudgetRuntime> runtimes(ItemStack source,Level level,ItemBlueprint item){
        if(item.budgets().isEmpty())return Map.of();
        if(level==null||level.isClientSide()||server!=level.getServer()||store==null)throw new IllegalStateException("物品计时储量尚未就绪，未借用客户端记录");
        var tag=source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(source.getCount()!=1||!tag.hasUUID("reality:holder_id"))throw new IllegalStateException("物品计时需要真实单件身份，未分配整叠或替代物品");
        UUID physical=tag.getUUID("reality:holder_id");var result=new LinkedHashMap<UUID,CanvasTimeBudgetRuntime>();
        for(var recipe:plan(item)){
            result.put(recipe.program(),clock(physical,level,recipe,true));
        }
        return Map.copyOf(result);
    }
    private static CanvasTimeBudgetRuntime clock(UUID physical,Level level,Recipe recipe,boolean activate){
        var key=new CanvasTimeBudgetStore.Key(physical,recipe.generation());var runtime=clocks.get(key);
        if(runtime!=null)return runtime;
        var currentStore=store;var restored=currentStore.find(physical,recipe.generation());
        if(restored==null&&!activate)return null;
        if(restored!=null&&(!restored.pending().isEmpty()||restored.progress().stream().anyMatch(p->p.participant()==null||p.target()!=null)))throw new IllegalStateException("物品储量含未知等待或参与者记录，已保留且未重放");
        runtime=new CanvasTimeBudgetRuntime(physical,recipe.generation(),recipe.binding().value(),recipe.actions(),server.overworld().getGameTime(),restored,next->{
            if(store!=currentStore||server!=level.getServer())throw new IllegalStateException("旧世界计时回调已失效");
            try{currentStore.save(next);}catch(IOException error){throw new UncheckedIOException(error);}
        });
        if(activate)runtime.checkpoint();
        clocks.put(key,runtime);if(clocks.size()>512)clocks.remove(clocks.keySet().iterator().next());return runtime;
    }
}
