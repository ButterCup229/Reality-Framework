package com.reality.neoforge.client.ui;
import com.reality.core.creator.content.BookContent;
import com.reality.neoforge.network.creator.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Plain-text page editor. Saving requires a server acknowledgement; Escape never sends edits. */
public final class BlueprintBookScreen extends Screen {
    private final UUID token;private final List<String> pages;private int page;private MultiLineEditBox editor;
    private boolean pending;private long sentAt;private String status="修改仅保存到这件书籍";
    private BlueprintBookScreen(BookOpenPayload p){super(Component.literal(p.title()));token=p.token();pages=new ArrayList<>(p.content().pages());}
    public static void open(BookOpenPayload p){Minecraft.getInstance().setScreen(p.content().editable()?new BlueprintBookScreen(p):new BookViewScreen(new BookViewScreen.BookAccess(p.content().pages().stream().map(Component::literal).map(c->(Component)c).toList())));}
    public static void saved(BookSavedPayload p){if(Minecraft.getInstance().screen instanceof BlueprintBookScreen screen&&screen.token.equals(p.token())){screen.pending=false;if(p.ok())screen.onClose();else {screen.status=p.message();screen.rebuildWidgets();}}}
    @Override protected void init(){
        int w=Math.min(360,width-24),left=(width-w)/2,top=40,bottom=height-88;
        editor=addRenderableWidget(new MultiLineEditBox(font,left,top,w,Math.max(40,bottom-top),Component.empty(),Component.literal("书籍正文")));
        editor.setCharacterLimit(BookContent.MAX_PAGE_LENGTH);editor.setValue(pages.get(page));editor.setValueListener(v->pages.set(page,v));editor.active=!pending;
        button("上一页",left,bottom+7,62,()->{page--;rebuildWidgets();},page>0);
        button("下一页",left+66,bottom+7,62,()->{page++;rebuildWidgets();},page+1<pages.size());
        button("加页",left+132,bottom+7,48,()->{pages.add(++page,"");rebuildWidgets();},pages.size()<BookContent.MAX_PAGES);
        button("删页",left+184,bottom+7,48,()->{pages.remove(page);page=Math.min(page,pages.size()-1);rebuildWidgets();},pages.size()>1);
        button(pending?"保存中":"保存",left+w-116,bottom+32,56,()->{
            try{new BookContent(pages,true);}catch(IllegalArgumentException error){status=error.getMessage();rebuildWidgets();return;}
            pending=true;sentAt=System.currentTimeMillis();PacketDistributor.sendToServer(new BookSavePayload(token,pages));rebuildWidgets();
        },true);
        button("取消",left+w-56,bottom+32,56,this::onClose,true);
    }
    private void button(String label,int x,int y,int w,Runnable action,boolean enabled){var b=addRenderableWidget(Button.builder(Component.literal(label),ignored->action.run()).bounds(x,y,w,20).build());b.active=enabled&&!pending;}
    @Override public void tick(){if(pending&&System.currentTimeMillis()-sentAt>15000){pending=false;status="保存回执超时，正文仍在；请检查连接后重试";rebuildWidgets();}}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float tick){g.fill(0,0,width,height,0xF0222428);}
    @Override public void render(GuiGraphics g,int x,int y,float tick){super.render(g,x,y,tick);g.drawCenteredString(font,title,width/2,12,0xFFFFFF);g.drawCenteredString(font,"第 "+(page+1)+" / "+pages.size()+" 页",width/2,27,0xDDDDDD);g.drawCenteredString(font,status,width/2,height-24,0xD4C6A8);}
    @Override public boolean isPauseScreen(){return false;}
}
