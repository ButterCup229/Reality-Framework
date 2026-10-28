package com.reality.neoforge.client.state;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemBudgetView;
import com.reality.core.creator.trigger.CanvasBudgetView;

import com.reality.neoforge.item.blueprint.BlueprintItemOverrides;
import com.reality.neoforge.network.creator.ItemBudgetViewsPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.*;

/** Client-thread only. Raw credit and other players' private inputs never arrive here. */
public final class ClientItemBudgetViews {
    private static final int LIMIT=4096;
    private static String dimension;
    private static final Map<ItemBudgetView.Key,ItemBudgetView> views=new LinkedHashMap<>();
    private static final Map<ItemBudgetView.Key,ItemBlueprint.Resolved> resolved=new HashMap<>();
    private ClientItemBudgetViews(){}
    public static void clear(){dimension=null;views.clear();resolved.clear();}
    private static void world(String value){if(!Objects.equals(dimension,value)){clear();dimension=value;}}
    public static void accept(ItemBudgetViewsPayload payload){
        var level=Minecraft.getInstance().level;
        if(level==null||!level.dimension().location().toString().equals(payload.dimension()))return;
        world(payload.dimension());
        for(var view:payload.views()){
            var key=view.key();resolved.remove(key);
            if(view.remove()){views.remove(key);continue;}
            var item=key.configuration().isEmpty()?ClientItemBlueprintCache.find(key.template()):ClientItemBlueprintCache.snapshot(key.configuration());
            String version=key.configuration().isEmpty()?ClientItemBlueprintCache.revision(key.template()):key.configuration();
            if(item.isEmpty()||!Objects.equals(version,key.revision())||!key.template().equals(item.get().id())||!CanvasBudgetView.serverSelected(CanvasBudgetView.canvas(item.get(),key.form())))continue;
            views.put(key,view);if(views.size()>LIMIT){var oldest=views.keySet().iterator().next();views.remove(oldest);resolved.remove(oldest);}
        }
    }
    public static ItemBlueprint.Resolved resolve(ItemStack stack,ItemBlueprint item,ItemBlueprint.Form form,String currentDimension){
        world(currentDimension);var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        String ref=BlueprintItemOverrides.reference(stack),revision=ref.isEmpty()?ClientItemBlueprintCache.revision(item.id()):ref;
        if(stack.getCount()!=1||!tag.hasUUID("reality:holder_id")||!ItemBudgetView.validHash(revision))return CanvasBudgetView.pending(item.name(),item.description());
        var key=new ItemBudgetView.Key(tag.getUUID("reality:holder_id"),item.id(),ref,revision,form);
        var view=views.get(key);if(view==null)return CanvasBudgetView.pending(item.name(),item.description());
        return resolved.computeIfAbsent(key,k->view.resolve(item));
    }
}
