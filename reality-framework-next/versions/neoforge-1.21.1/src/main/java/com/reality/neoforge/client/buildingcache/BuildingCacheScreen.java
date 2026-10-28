package com.reality.neoforge.client.buildingcache;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Background transfers never force this screen open. */
public final class BuildingCacheScreen extends Screen {
    private final Screen parent;
    public BuildingCacheScreen(Screen parent){super(Component.literal("建筑后台缓存"));this.parent=parent;}
    @Override protected void init(){addRenderableWidget(Button.builder(Component.literal("向服务器申请清理废弃缓存"),b->ClientBuildingCache.clean()).bounds(width/2-120,height/2,240,20).build());addRenderableWidget(Button.builder(Component.literal("返回"),b->onClose()).bounds(width/2-60,height/2+28,120,20).build());}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void render(GuiGraphics g,int x,int y,float delta){super.render(g,x,y,delta);g.drawCenteredString(font,title,width/2,30,0xFFFFFF);g.drawCenteredString(font,font.plainSubstrByWidth(ClientBuildingCache.status(),width-24),width/2,56,0xA8C7D9);g.drawCenteredString(font,"磁盘不限额 · 内存预算 64 MiB · 后台限速下载",width/2,78,0xA8C7D9);g.drawCenteredString(font,"仅清理本服务器确认废弃的缓存，不改存档或模组文件",width/2,98,0xA8C7D9);}
}
