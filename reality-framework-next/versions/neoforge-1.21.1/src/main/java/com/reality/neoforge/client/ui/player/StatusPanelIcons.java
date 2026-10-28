package com.reality.neoforge.client.ui.player;

import com.reality.core.creator.effect.CanvasStatusDisplay;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Only registry items and resource-pack PNGs; no disk paths or network requests. */
public final class StatusPanelIcons {
    private static final Map<String,ItemStack> items=new LinkedHashMap<>(){
        @Override protected boolean removeEldestEntry(Map.Entry<String,ItemStack> eldest){return size()>128;}
    };
    private StatusPanelIcons(){}
    public static void draw(GuiGraphics graphics,CanvasStatusDisplay row,int x,int y){
        String icon=row.icon();
        if(icon.startsWith("texture:")){
            // Raw GUI texture blits do not enable blending themselves. In particular
            // vanilla's effect layer leaves it disabled before the custom HUD runs.
            graphics.flush();com.mojang.blaze3d.systems.RenderSystem.enableBlend();com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            try{graphics.blit(ResourceLocation.parse(icon.substring(8)),x,y,16,16,0,0,16,16,16,16);}
            finally{com.mojang.blaze3d.systems.RenderSystem.disableBlend();}return;
        }
        String id=icon.startsWith("item:")?icon.substring(5):row.kind().equals("behavior")?"minecraft:barrier":row.kind().equals("buff")?"minecraft:redstone":"minecraft:potion";
        var stack=items.computeIfAbsent(id,key->{var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse(key));return new ItemStack(item);});
        if(!stack.isEmpty())graphics.renderItem(stack,x,y);
    }
}
