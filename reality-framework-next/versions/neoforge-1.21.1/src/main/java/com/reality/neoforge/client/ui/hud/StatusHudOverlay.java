package com.reality.neoforge.client.ui.hud;

import com.reality.core.creator.effect.CanvasStatusDisplay;
import com.reality.neoforge.client.state.ClientStatusDisplays;
import com.reality.neoforge.client.ui.player.StatusPanelIcons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import java.util.ArrayList;
import java.util.List;

/** Display-only, vanilla-sized HUD badges. Never replaces vanilla effects or captures player input. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class StatusHudOverlay {
    private static final ResourceLocation BACKGROUND=ResourceLocation.withDefaultNamespace("hud/effect_background");
    private static List<StatusHudLayout.Slot> cached=List.of();
    private static int width=-1,leftEdge,height,top,rowLimit,count,omitted;
    private StatusHudOverlay(){}
    public static List<StatusHudLayout.Slot> layout(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.options.hideGui)return List.of();
        int y=mc.isDemo()?16:1,limit=2,bottom=mc.getWindow().getGuiScaledHeight();
        int left=0,right=mc.getWindow().getGuiScaledWidth();
        boolean vanillaHidden=mc.screen instanceof EffectRenderingInventoryScreen<?> screen&&screen.canSeeEffects();
        if(!vanillaHidden){int base=y;for(var effect:mc.player.getActiveEffects())if(effect.showIcon())
            y=Math.max(y,base+(effect.getEffect().value().isBeneficial()?26:52));}
        if(mc.screen instanceof AbstractContainerScreen<?> container){
            // Reserve the whole container and native potion sidebar, including recipe-book shifts.
            // Creative tabs and NeoForge page controls extend above the nominal container.
            bottom=Math.min(bottom,container.getGuiTop()-(container instanceof CreativeModeInventoryScreen?50:2));
            // JEI and similar item browsers use the screen edges, including their top pagination bar.
            left=Math.max(0,container.getGuiLeft());
            right=Math.min(right,container.getGuiLeft()+container.getXSize());
            limit=1;
        }else if(mc.screen!=null&&!(mc.screen instanceof ChatScreen))return List.of();
        int w=right-left,n=ClientStatusDisplays.entries().size(),extra=ClientStatusDisplays.omitted();
        if(w!=width||left!=leftEdge||bottom!=height||y!=top||limit!=rowLimit||n!=count||extra!=omitted){
            width=w;leftEdge=left;height=bottom;top=y;rowLimit=limit;count=n;omitted=extra;
            cached=StatusHudLayout.layoutInBounds(left,y,right,bottom,limit,n,extra);
        }
        return cached;
    }
    public static void render(GuiGraphics graphics){
        if(Minecraft.getInstance().screen==null)draw(graphics,-1,-1,false);
    }
    @SubscribeEvent public static void screen(ScreenEvent.Render.Post event){
        var mc=Minecraft.getInstance();if(mc.screen!=event.getScreen())return;
        if(mc.screen instanceof AbstractContainerScreen<?>||mc.screen instanceof ChatScreen)
            draw(event.getGuiGraphics(),event.getMouseX(),event.getMouseY(),true);
    }
    private static void draw(GuiGraphics g,int mouseX,int mouseY,boolean tooltips){
        var mc=Minecraft.getInstance();var slots=layout();if(slots.isEmpty())return;
        var entries=ClientStatusDisplays.entries();List<Component> hovered=null;
        g.flush();
        for(var slot:slots){
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            try{g.blitSprite(BACKGROUND,slot.x(),slot.y(),24,24);}finally{com.mojang.blaze3d.systems.RenderSystem.disableBlend();}
            if(slot.index()<0){
                String label=slot.omitted()>99?"99+":"+"+slot.omitted();g.drawString(mc.font,label,slot.x()+12-mc.font.width(label)/2,slot.y()+8,0xFFFFFF,true);
                if(tooltips&&slot.contains(mouseX,mouseY))hovered=List.of(Component.literal("另有 "+slot.omitted()+" 项状态"),Component.literal("按 O → BUFF / 行为 查看完整列表"));
                continue;
            }
            var row=entries.get(slot.index());StatusPanelIcons.draw(g,row,slot.x()+4,slot.y()+3);
            String time=shortTime(row,mc.level.getGameTime());
            g.pose().pushPose();g.pose().translate(slot.x()+12,slot.y()+18,0);g.pose().scale(.5f,.5f,1);
            g.drawString(mc.font,time,-mc.font.width(time)/2,0,0xFFFFFF,true);g.pose().popPose();
            if(tooltips&&slot.contains(mouseX,mouseY)){
                hovered=new ArrayList<>();hovered.add(Component.literal(row.name()+(row.level()>1?" "+row.level():"")));
                hovered.add(Component.literal(row.expiresAt()<0?(row.kind().equals("behavior")?"随条件持续":"持续生效"):"剩余 "+Math.max(0,(row.expiresAt()-mc.level.getGameTime()+19)/20)+" 秒"));
                if(!row.description().isBlank())hovered.add(Component.literal(row.description()));
            }
        }
        if(hovered!=null){
            // A valid long custom description must not create a screen-height tooltip.
            // Keep the source intact: the O panel remains the full-detail view.
            int maxWidth=Math.min(240,Math.max(40,g.guiWidth()-24)),maxLines=Math.min(10,Math.max(3,(g.guiHeight()-24)/10));
            var lines=new ArrayList<net.minecraft.util.FormattedCharSequence>();
            for(var paragraph:hovered){lines.addAll(mc.font.split(paragraph,maxWidth));if(lines.size()>maxLines)break;}
            if(lines.size()>maxLines){lines=new ArrayList<>(lines.subList(0,maxLines-1));lines.add(Component.literal("… 按 O 查看完整说明").getVisualOrderText());}
            g.renderTooltip(mc.font,lines,mouseX,mouseY);
        }
    }
    private static String shortTime(CanvasStatusDisplay row,long now){
        if(row.expiresAt()<0)return "∞";
        long seconds=Math.max(0,(row.expiresAt()-now+19)/20);
        if(seconds<60)return seconds+"s";
        if(seconds<3600)return seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
        return seconds/3600+"h";
    }
}
