package com.reality.neoforge.client.ui.hud;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import com.reality.neoforge.client.state.ClientVariableDefinitionCache;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.ArrayList;
import java.util.List;

/**
 * In-game HUD overlay dynamically displaying the player's pinned variables.
 * Bounds and values reflect authoritative definitions in {@link ClientVariableDefinitionCache}
 * and values in {@link ClientObserverStateCache}.
 */
public class RealityHudOverlay {

    public static final ResourceLocation LAYER_ID = ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "hud_overlay");

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.PLAYER_HEALTH, LAYER_ID, RealityHudOverlay::render);
        event.registerAbove(VanillaGuiLayers.EFFECTS,ResourceLocation.fromNamespaceAndPath("reality","status_badges"),(g,d)->StatusHudOverlay.render(g));
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath("reality","media_overlay"),(g,d)->com.reality.neoforge.client.media.ClientMediaPlayback.render(g));
        RealityMod.LOGGER.info("[RealityFramework] Registered Reality HUD overlay layer");
    }

    private record HudLine(String text, int color) {}

    public static void render(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        if (mc.player == null || mc.options.hideGui || mc.gui.getDebugOverlay().showDebugScreen()) {
            return;
        }

        List<VariableId> pinnedIds = ClientHudConfig.getInstance().getPinnedVariables();
        var hudConfig=ClientHudConfig.getInstance();
        if (pinnedIds.isEmpty()&&hudConfig.getPinnedBudgets().isEmpty()) {
            return;
        }

        ClientObserverStateCache cache = ClientObserverStateCache.getInstance();
        ClientVariableDefinitionCache defCache = ClientVariableDefinitionCache.getInstance();

        List<HudLine> lines = new ArrayList<>();
        Font font = mc.font;
        int maxTextWidth = 0;

        for (VariableId id : pinnedIds) {
            VariableDefinition def = defCache.find(id).orElse(null);
            if (!com.reality.neoforge.client.ui.player.PlayerPanelModel.canDisplay(def)) continue;
            if (cache.getRaw(id).isEmpty()) continue;
            double value = cache.getRaw(id).orElse(def.defaultValue());
            String text = HudVariableLabel.format(def, value);
            int color = 0x55FFFF;

            maxTextWidth = Math.max(maxTextWidth, font.width(text));
            lines.add(new HudLine(text, color));
        }

        for(var budget:com.reality.neoforge.client.state.ClientBudgetDisplays.entries())if(hudConfig.isBudgetPinned(budget.key().pin())){
            String label=budget.name()+" ["+budget.sourceName()+"]: "+budget.formatted();
            lines.add(new HudLine(label,budget.ready()?0x81D4C5:0xE4BD74));
        }
        if(lines.isEmpty())return;
        // Keep large labels and many pins inside the viewport; no overlap with player controls.
        int limit=Math.max(1,(guiGraphics.guiHeight()-28)/(font.lineHeight+2));
        if(lines.size()>limit){int omitted=lines.size()-limit+1;lines=new ArrayList<>(lines.subList(0,Math.max(0,limit-1)));lines.add(new HudLine("另有 "+omitted+" 项固定显示，可在我的状态中管理",0x95ABBF));}
        int textLimit=Math.max(20,guiGraphics.guiWidth()-28);var bounded=new ArrayList<HudLine>();maxTextWidth=0;
        for(var line:lines){String text=font.plainSubstrByWidth(line.text(),textLimit);bounded.add(new HudLine(text,line.color()));maxTextWidth=Math.max(maxTextWidth,font.width(text));}lines=bounded;
        int x = 10;
        int y = 10;
        int padding = 4;
        int lineHeight = font.lineHeight + 2;

        int boxWidth = maxTextWidth + padding * 2;
        int boxHeight = lineHeight * lines.size() + padding * 2;

        // Semi-transparent dark background
        guiGraphics.fill(x - padding, y - padding, x + boxWidth, y + boxHeight, 0x80000000);

        // Render each line
        int currentY = y;
        for (HudLine line : lines) {
            guiGraphics.drawString(font, Component.literal(line.text()), x, currentY, line.color(), true);
            currentY += lineHeight;
        }
    }
}
