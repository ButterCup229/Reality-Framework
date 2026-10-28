package com.reality.neoforge.client.ui.tooltip;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import com.reality.neoforge.client.render.item.ClientRealityItemVisualService;

public final class RealityItemTooltipHandler {

    private RealityItemTooltipHandler() {}

    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;

        com.reality.neoforge.client.render.item.ClientBlueprintView.resolve(stack).ifPresent(view->{
            // Only replace our stored description, preserving enchantments and other mods' tooltip lines.
            var lore=stack.get(DataComponents.LORE);
            if(lore!=null)for(var line:lore.lines())event.getToolTip().removeIf(c->c.getString().equals(line.getString()));
            if(!view.description().isBlank())view.description().lines().map(Component::literal).forEach(event.getToolTip()::add);
        });

        if (com.reality.neoforge.item.reality.RealityItemData.hasRealityItemId(stack)) {
            var visualOpt = ClientRealityItemVisualService.resolveVisual(stack);
            if (visualOpt.isPresent()) {
                var visual = visualOpt.get();
                Component displayName = Component.literal("§5§l" + visual.displayName());
                if (event.getToolTip().isEmpty()) {
                    event.getToolTip().add(displayName);
                } else {
                    event.getToolTip().set(0, displayName);
                }
                for (String line : visual.lore()) {
                    event.getToolTip().add(Component.literal(line));
                }
            }
        }

        CustomData customData = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (customData.isEmpty()) return;

        CompoundTag tag = customData.copyTag();
        if (!tag.contains("reality:variables")) return;

        CompoundTag vars = tag.getCompound("reality:variables");
        if (vars.isEmpty()) return;

        event.getToolTip().add(Component.literal("§8[Reality 物品变量]"));
        for (String key : vars.getAllKeys()) {
            double val = vars.getDouble(key);
            String formatted = (val == (long) val) ? String.format("%d", (long) val) : String.format("%.1f", val);
            event.getToolTip().add(Component.literal("  §7" + key + ": §a" + formatted));
        }
    }
}
