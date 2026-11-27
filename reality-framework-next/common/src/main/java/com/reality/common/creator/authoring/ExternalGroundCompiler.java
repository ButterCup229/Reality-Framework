package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.ItemBlueprint;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Both forms belong to one physical item. Publishing never gives or resets a second instance. */
final class ExternalGroundCompiler {
    static ExternalContentCompiler.Product attach(JsonObject document,String boardId,ExternalContentCompiler.Product held){
        return attach(document,boardId,held,Map.of());
    }
    static ExternalContentCompiler.Product attach(JsonObject document,String boardId,ExternalContentCompiler.Product held,Map<AssetBundle.Reference,VisualAssetReference> assets){
        var boards=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
        JsonObject source=null;for(var raw:boards)if(boardId.equals(text(raw.getAsJsonObject(),"id","")))source=raw.getAsJsonObject();
        String owner=text(source,"ownerId","");if(owner.isEmpty())return held;
        JsonObject ground=null;for(var raw:boards){var b=raw.getAsJsonObject();if(owner.equals(text(b,"ownerId",""))&&text(b,"form","").equals("ground")){
            if(ground!=null)throw new IllegalArgumentException("同一物品存在多个丢出流程");ground=b;
        }}
        if(ground==null)return held;
        String inherited=text(ground,"inheritBoardId","");
        if(!inherited.isEmpty()){
            if(!boardId.equals(inherited))throw new IllegalArgumentException("丢出流程必须沿用本物品的手持入口");
            return held;
        }
        if(held.item()==null)throw new IllegalArgumentException("只有物品可以配置独立丢出形式");
        if(!ground.has("nodes")||!ground.has("edges"))throw new IllegalArgumentException("独立丢出流程缺少卡片或连线");
        if(!flag(ground,"enabled",true))throw new IllegalArgumentException("独立丢出流程已停用，请启用或改为沿用手持外观后发布");
        for(var raw:ground.getAsJsonArray("nodes")){
            var n=raw.getAsJsonObject();
            if(text(n,"type","").equals("function"))throw new IllegalArgumentException("地面物品没有食用、装备或放置能力；请用触发卡配置定时和范围效果");
        }
        var copy=document.deepCopy();JsonObject target=null;
        for(var raw:copy.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"))
            if(text(ground,"id","").equals(text(raw.getAsJsonObject(),"id","")))target=raw.getAsJsonObject();
        target.remove("ownerId");target.remove("inheritBoardId");target.addProperty("form","held");
        // cOwnerBoard in the editor already makes the held board authoritative for both tabs.
        // Preserve stale legacy tab-local seeds in the draft; never apply them to the real item.
        target.add("values",source.has("values")?source.get("values").deepCopy():new JsonObject());
        // Read-only references to the same physical item's held trigger clocks. These
        // synthetic type declarations exist only in the compilation copy, never the DB.
        var privateStudio=copy.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var budgetIds=new HashSet<String>();
        for(var binding:held.item().budgets().values()){
            budgetIds.add(binding.id());ExternalTimeBudgetCompiler.addSourceDefinition(privateStudio,binding);
        }
        ExternalTimeBudgetCompiler.validateUses(target,budgetIds);
        var compiled=ExternalCanvasCompiler.compile(copy,target,assets);var dropped=compiled.item();var item=held.item();
        for(var event:dropped.events()){
            if(!(event.combination()==null?List.of(event.event()):event.combination().events()).stream().allMatch(e->Set.of(EventType.INTERVAL,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE,EventType.VARIABLE_CHANGED,EventType.CONDITION_SUSTAINED).contains(e)))
                throw new IllegalArgumentException("地面流程接受独立定时、数值改变、持续状态或进入／离开范围事件；丢出和拾取动作请在手持流程配置");
        }
        if(!dropped.areas().isEmpty())throw new IllegalArgumentException("物品影响范围请配置在物品主流程，地面状态沿用同一物品来源");
        if(!dropped.budgets().isEmpty())throw new IllegalArgumentException("地面没有实际持有人，计时动作请配置在手持流程");
        var events=new ArrayList<>(item.events());events.addAll(dropped.events());
        var defs=new LinkedHashMap<VariableId,VariableDefinition>();held.definitions().forEach(d->defs.put(d.id(),d));compiled.definitions().forEach(d->defs.put(d.id(),d));
        var combined=new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),item.states(),item.initialValues(),item.layout(),item.canvas(),events,item.placements(),dropped.canvas(),item.budgets(),item.areas());
        return new ExternalContentCompiler.Product(held.id(),held.name(),held.kind(),held.appearance(),combined,List.copyOf(defs.values()));
    }
    private ExternalGroundCompiler(){}
}
