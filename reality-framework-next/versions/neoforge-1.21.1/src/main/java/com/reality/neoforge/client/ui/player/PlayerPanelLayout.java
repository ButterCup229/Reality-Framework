package com.reality.neoforge.client.ui.player;

/** Geometry only; compact chrome leaves a complete list row at Minecraft's 240px GUI height. */
final class PlayerPanelLayout {
    static final int ROW_HEIGHT=36;
    record Layout(int top,int searchY,int tabsY,int mediaY,int listY,int footer,int rows) {
        int pagerY(){return listY+rows*ROW_HEIGHT+2;}
        int creatorActionsY(){return footer-30;}
        int creatorStatusY(){return footer-43;}
    }
    static Layout forHeight(int height,boolean creator){
        int footer=height-34,reserved=creator?66:30;
        boolean compact=footer-126-reserved<ROW_HEIGHT;
        int top=compact?6:12,listY=compact?104:126;
        int rows=Math.max(1,(footer-listY-reserved)/ROW_HEIGHT);
        return new Layout(top,compact?32:47,compact?54:76,compact?78:100,listY,footer,rows);
    }
    private PlayerPanelLayout(){}
}
