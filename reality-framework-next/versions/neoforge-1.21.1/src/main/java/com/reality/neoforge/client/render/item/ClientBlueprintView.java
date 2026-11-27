package com.reality.neoforge.client.render.item;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import java.util.Optional;

/** Every render surface, including dropped items and another player's hand, uses the local observer. */
public final class ClientBlueprintView {
    private static final com.reality.core.creator.content.ItemResolutionCache CACHE=new com.reality.core.creator.content.ItemResolutionCache(128,64);
    public static void clear(){CACHE.clear();BlueprintVisualProjection.clear();}
    private ClientBlueprintView() {}
    public static Optional<com.reality.core.creator.content.ObjectText> text(ItemStack stack) {
        return resolve(stack).map(v -> new com.reality.core.creator.content.ObjectText(v.name(), v.description()))
                .or(() -> BlueprintItem.id(stack).flatMap(id -> com.reality.neoforge.client.state.ClientItemBlueprintCache.baseText(id, BlueprintItemOverrides.reference(stack))));
    }
    public static Optional<ItemBlueprint.Resolved> resolve(ItemStack stack){
        return resolve(stack,com.reality.core.creator.content.ItemBlueprint.Form.HELD);
    }
    public static Optional<ItemBlueprint.Resolved> resolve(ItemStack stack,ItemBlueprint.Form form){
        var peek=com.reality.neoforge.client.peek.PeekItemScope.get(stack);if(peek!=null)return Optional.of(peek);
        var mc=Minecraft.getInstance();
        return BlueprintItem.definition(stack,mc.level)
                .map(d->com.reality.core.creator.trigger.CanvasBudgetView.serverSelected(com.reality.core.creator.trigger.CanvasBudgetView.canvas(d,form))
                        ?mc.level==null?com.reality.core.creator.trigger.CanvasBudgetView.pending(d.name(),d.description()):com.reality.neoforge.client.state.ClientItemBudgetViews.resolve(stack,d,form,mc.level.dimension().location().toString())
                        :CACHE.resolve(d,new BlueprintContext(stack,mc.level,mc.player,CACHE.references(d,form)),form));
    }
}
