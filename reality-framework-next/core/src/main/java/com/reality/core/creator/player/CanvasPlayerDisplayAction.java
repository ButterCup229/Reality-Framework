package com.reality.core.creator.player;

import java.util.*;

/** An authored event output, not a side effect of an observer's display query. */
public record CanvasPlayerDisplayAction(UUID rule,String card,CanvasPlayerView.Display display,long duration){
    public CanvasPlayerDisplayAction{
        Objects.requireNonNull(rule);Objects.requireNonNull(display);
        if(card==null||card.isBlank()||card.length()>256||duration<0||duration>9_007_199_254_740_991L)throw new IllegalArgumentException("事件显示需要卡片身份与非负整数持续 tick；0 表示直到被替换或停用规则");
    }
}
