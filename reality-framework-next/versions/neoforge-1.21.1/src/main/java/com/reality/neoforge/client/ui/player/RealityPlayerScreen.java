package com.reality.neoforge.client.ui.player;

import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.client.state.*;
import com.reality.neoforge.client.ui.hud.ClientHudConfig;
import com.reality.neoforge.client.editor.ExternalEditorClient;
import com.reality.neoforge.client.media.ClientMediaSettings;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

/** Player display preferences only. No server mutation, target selector, or creator forms. */
public final class RealityPlayerScreen extends Screen {
    private static final int ROW_HEIGHT=PlayerPanelLayout.ROW_HEIGHT;
    private EditBox search;
    private MediaVolumeSlider mediaVolume;
    private String query="",status="固定的数值会显示在游戏画面左上角";
    private int page,rows,left,top,panelWidth,listY,footer,tabsY,ticks;
    private List<VariableDefinition> visible=List.of();
    private List<BudgetPanelModel.Row> budgets=List.of();
    private List<com.reality.core.creator.effect.CanvasStatusDisplay> statuses=List.of();
    private boolean budgetTab;
    private boolean statusTab;
    private boolean creator,editorOpen;
    public RealityPlayerScreen(){super(Component.literal("Reality · 我的状态"));}
    @Override protected void init() {
        panelWidth=Math.min(640,width-20);left=(width-panelWidth)/2;
        creator=ClientCreatorPermissionState.getInstance().isCreator();
        var layout=PlayerPanelLayout.forHeight(height,creator);top=layout.top();footer=layout.footer();listY=layout.listY();rows=layout.rows();tabsY=layout.tabsY();
        search=new EditBox(font,left+12,layout.searchY(),panelWidth-24,18,Component.literal("搜索我的数值"));
        search.setMaxLength(100);search.setHint(Component.literal("搜索名称、描述或储量来源"));search.setValue(query);
        search.setResponder(v->{query=v;page=0;refreshRows();});addRenderableWidget(search);
        mediaVolume=addRenderableWidget(new MediaVolumeSlider(left+12,layout.mediaY(),panelWidth-24));
        refreshRows();
    }
    private List<VariableDefinition> list(){return PlayerPanelModel.visible(ClientVariableDefinitionCache.getInstance().all(),ClientObserverStateCache.getInstance().getSnapshot(),query);}
    private List<BudgetPanelModel.Row> budgetList(){return BudgetPanelModel.rows(ClientBudgetDisplays.entries(),ClientHudConfig.getInstance().getPinnedBudgets(),query);}
    private List<com.reality.core.creator.effect.CanvasStatusDisplay> statusList(){return PlayerPanelModel.statuses(ClientStatusDisplays.entries(),query);}
    private int count(){return statusTab?statuses.size():budgetTab?budgets.size():visible.size();}
    private void tab(int value){statusTab=value==2;budgetTab=value==1;page=0;refreshRows();}
    private void refreshRows() {
        editorOpen=ExternalEditorClient.isOpen();
        for(var child:List.copyOf(children()))if(child!=search&&child!=mediaVolume)removeWidget(child);
        visible=list();budgets=budgetList();statuses=statusList();
        page=Math.min(page,Math.max(0,(count()-1)/rows));
        var variablesTab=addRenderableWidget(Button.builder(Component.literal("我的数值"),b->tab(0)).bounds(left+12,tabsY,88,20).build());variablesTab.active=budgetTab||statusTab;
        var timersTab=addRenderableWidget(Button.builder(Component.literal("计时储量"),b->tab(1)).bounds(left+106,tabsY,88,20).build());timersTab.active=!budgetTab;
        var effectsTab=addRenderableWidget(Button.builder(Component.literal("BUFF / 行为"),b->tab(2)).bounds(left+200,tabsY,88,20).build());effectsTab.active=!statusTab;
        for(int i=page*rows;i<Math.min(count(),(page+1)*rows);i++) {
            if(statusTab){var row=statuses.get(i);int y=listY+(i-page*rows)*ROW_HEIGHT;
                addRenderableWidget(Button.builder(Component.literal("说明"),b->status=row.description().isBlank()?"此状态未填写描述":row.description()).tooltip(Tooltip.create(Component.literal(row.name()+"\n"+(row.description().isBlank()?"此状态未填写描述":row.description())+"\n此处仅展示，不能解除效果或行为控制"))).bounds(left+panelWidth-66,y+7,54,20).build());continue;}
            var def=budgetTab?null:visible.get(i);var budget=budgetTab?budgets.get(i):null;int y=listY+(i-page*rows)*ROW_HEIGHT;
            boolean pinned=budgetTab?ClientHudConfig.getInstance().isBudgetPinned(budget.key().pin()):ClientHudConfig.getInstance().isPinned(def.id());
            addRenderableWidget(Button.builder(Component.literal(pinned?"取消固定":"固定到左上角"),b->{
                try{if(budget!=null)ClientHudConfig.getInstance().toggleBudgetPinned(budget.key().pin());else ClientHudConfig.getInstance().togglePinned(def.id());status="显示设置已保存；只改变我的显示，不改变实际数值";refreshRows();}
                catch(RuntimeException e){status=e.getMessage();}
            }).tooltip(Tooltip.create(Component.literal(budget==null?def.displayName():budget.sourceName()+" · "+budget.name()+"\n"+(budget.current()==null?"当前不可见；可以在此取消旧固定，不删除实际数据":(budget.shared()?"此来源共用储量":"仅你自己的储量")+"；储量足够不代表其它条件已满足\n原件离手／目标离开指向范围时隐藏，不显示旧余额")))).bounds(left+panelWidth-104,y+7,92,20).build());
        }
        int pager=listY+rows*ROW_HEIGHT+2;
        var prev=addRenderableWidget(Button.builder(Component.literal("上一页"),b->{page--;refreshRows();}).bounds(left+12,pager,58,18).build());prev.active=page>0;
        var next=addRenderableWidget(Button.builder(Component.literal("下一页"),b->{page++;refreshRows();}).bounds(left+76,pager,58,18).build());next.active=(page+1)*rows<count();
        if(creator) {
            addRenderableWidget(Button.builder(Component.literal("打开外部编辑器"),b->ExternalEditorClient.open()).bounds(left+12,footer-30,126,20).build());
            var close=addRenderableWidget(Button.builder(Component.literal("结束编辑连接"),b->{ExternalEditorClient.close();refreshRows();}).bounds(left+144,footer-30,100,20).build());close.active=ExternalEditorClient.isOpen();
        }
        addRenderableWidget(Button.builder(Component.literal("返回游戏"),b->onClose()).bounds(left+panelWidth-94,footer,82,20).build());
        addRenderableWidget(Button.builder(Component.literal("建筑缓存"),b->minecraft.setScreen(new com.reality.neoforge.client.buildingcache.BuildingCacheScreen(this))).bounds(left+12,footer,90,20).build());
    }
    @Override public void tick(){if(++ticks%5==0){
        if(creator!=ClientCreatorPermissionState.getInstance().isCreator()){rebuildWidgets();return;}
        var next=budgetList();boolean layoutChanged=next.size()!=budgets.size()||!visible.equals(list())||!statuses.equals(statusList())||editorOpen!=ExternalEditorClient.isOpen();
        if(!layoutChanged)for(int i=0;i<next.size();i++){
            var a=next.get(i);var b=budgets.get(i);if(!a.key().equals(b.key())||!a.name().equals(b.name())||!a.sourceName().equals(b.sourceName())||a.shared()!=b.shared()){layoutChanged=true;break;}
        }
        if(layoutChanged)refreshRows();else budgets=next; // numeric updates do not rebuild buttons/focus
    }}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta){
        // Screen.render owns the single background pass before rendering its widgets.
        // Drawing this panel in render(), then calling super.render(), blurs/tints it again.
        super.renderBackground(g,mx,my,delta);
        g.fill(left,top,left+panelWidth,height-10,0xF0121822);
        g.drawString(font,title,left+12,top+10,0xFFE7EEF8,false);
        String role=creator?"创作者 · 当前玩家视图":"玩家 · 只读数值";
        g.drawString(font,role,left+panelWidth-12-font.width(role),top+10,0xFF95ABBF,false);
        if(count()==0)g.drawString(font,font.plainSubstrByWidth(query.isEmpty()?(statusTab?"暂无作者允许展示的活动 BUFF 或行为控制":budgetTab?"暂无可见储量：需作者允许展示，并手持物品或指向附近对象":"暂无允许显示的玩家数值"):"没有找到对应条目",panelWidth-24),left+12,listY+8,0xFFA8B6C6,false);
        for(int i=page*rows;i<Math.min(count(),(page+1)*rows);i++){
            int y=listY+(i-page*rows)*ROW_HEIGHT;
            g.fill(left+8,y,left+panelWidth-8,y+33,0xFF1D2734);
            int nameWidth=Math.max(24,(panelWidth-134)/2);
            if(statusTab){
                var row=statuses.get(i);StatusPanelIcons.draw(g,row,left+14,y+9);
                g.drawString(font,font.plainSubstrByWidth(row.name()+(row.level()>1?" "+row.level():""),Math.max(32,panelWidth-170)),left+36,y+5,0xFFE7EEF8,false);
                String remaining=row.expiresAt()<0?(row.kind().equals("behavior")?"随条件":"持续"):Math.max(0,(row.expiresAt()-(minecraft.level==null?0:minecraft.level.getGameTime())+19)/20)+" 秒";
                g.drawString(font,remaining,left+panelWidth-72-font.width(remaining),y+5,0xFF81D4C5,false);
                g.drawString(font,font.plainSubstrByWidth(row.description().isBlank()?"未填写描述":row.description().replace('\n',' '),Math.max(24,panelWidth-112)),left+36,y+20,0xFF95ABBF,false);
            }else if(budgetTab){
                var budget=budgets.get(i);
                g.drawString(font,font.plainSubstrByWidth(budget.name(),nameWidth),left+14,y+5,0xFFE7EEF8,false);
                g.drawString(font,font.plainSubstrByWidth(budget.formatted(),Math.max(20,panelWidth-nameWidth-134)),left+20+nameWidth,y+5,budget.ready()?0xFF81D4C5:0xFFE4BD74,false);
                g.drawString(font,font.plainSubstrByWidth(budget.sourceName()+" · "+budget.detail(),panelWidth-124),left+14,y+20,0xFF95ABBF,false);
            }else{
                var d=visible.get(i);g.drawString(font,font.plainSubstrByWidth(d.displayName(),nameWidth),left+14,y+12,0xFFE7EEF8,false);
                var raw=ClientObserverStateCache.getInstance().getRaw(d.id());String value=raw.isPresent()?d.formatValue(raw.getAsDouble()):"已移除";
                g.drawString(font,font.plainSubstrByWidth(value,Math.max(20,panelWidth-nameWidth-134)),left+20+nameWidth,y+12,0xFF81D4C5,false);
            }
        }
        int omitted=statusTab?ClientStatusDisplays.omitted():budgetTab?ClientBudgetDisplays.omitted():0;
        String count=(page+1)+" / "+Math.max(1,(count()+rows-1)/rows)+" 页 · "+count()+" 项"+(omitted>0?"（容量外 "+omitted+" 项未显示）":"");
        g.drawString(font,font.plainSubstrByWidth(count,panelWidth-160),left+146,listY+rows*ROW_HEIGHT+7,0xFF95ABBF,false);
        String message=creator?ExternalEditorClient.status():status;
        if(creator)g.drawString(font,font.plainSubstrByWidth(message,panelWidth-24),left+12,footer-43,0xFF95ABBF,false);
        // Keep explanatory text between the cache and return buttons, never underneath them.
        g.drawString(font,font.plainSubstrByWidth(status,Math.max(0,panelWidth-214)),left+108,footer+6,0xFF95ABBF,false);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void removed(){saveMediaVolume();super.removed();}
    private void saveMediaVolume(){
        try{ClientMediaSettings.getInstance().save();}
        catch(java.io.IOException error){
            status="视听音量仅本次生效：保存失败，请查看客户端日志";
            com.reality.neoforge.RealityMod.LOGGER.error("Could not save local media volume",error);
        }
    }
    private final class MediaVolumeSlider extends AbstractSliderButton {
        MediaVolumeSlider(int x,int y,int width){
            super(x,y,width,20,Component.empty(),ClientMediaSettings.getInstance().volume());
            active=ClientMediaSettings.getInstance().isWritable();
            setTooltip(Tooltip.create(Component.literal(active
                    ?"Reality 视听音量 · 仅本机\n音频和视频音轨共用，0% 为静音。\n仍受 MC 主音量控制，不受音乐或唱片音量影响。\n拖动立即生效，松开或退出时保存，不重新播放。"
                    :"视听设置文件无法读取，原文件已保留；请查看客户端日志。")));
            updateMessage();
        }
        @Override protected void updateMessage(){setMessage(Component.literal(value==0?"视听音量：静音":"视听音量 "+Math.round(value*100)+"%"));}
        @Override protected void applyValue(){
            try{ClientMediaSettings.getInstance().setVolume(value);status="视听音量只影响我的音频／视频，松开或退出时保存";}
            catch(RuntimeException error){value=ClientMediaSettings.getInstance().volume();status=error.getMessage();}
        }
        @Override public void onRelease(double x,double y){super.onRelease(x,y);saveMediaVolume();}
        @Override public boolean keyPressed(int key,int scan,int modifiers){boolean handled=super.keyPressed(key,scan,modifiers);if(handled)saveMediaVolume();return handled;}
    }
}
