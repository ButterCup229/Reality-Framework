package com.reality.core.creator.effect;

import java.util.*;

/** An authorized, display-only row. It contains no target selector or private variable value. */
public record CanvasStatusDisplay(String key,String kind,String name,String description,String icon,long expiresAt,int level) {
    public static final int MAX_ENTRIES=128;
    // Bound the worst-case JSON escaping as well as the row count.
    public static final int MAX_TEXT_CHARACTERS=32_768;
    public CanvasStatusDisplay {
        if(key==null||key.isBlank()||key.length()>512||!Set.of("buff","status","behavior").contains(kind)||expiresAt< -1||level<0||level>256)
            throw new IllegalArgumentException("状态展示条目无效");
        var text=new CanvasStatusPresentation(true,name,description,icon);name=text.name();description=text.description();icon=text.icon();
        if(name.isBlank())throw new IllegalArgumentException("状态展示缺少名称");
    }
    public boolean expired(long now){return expiresAt>=0&&expiresAt<=now;}
    public int textCharacters(){return key.length()+kind.length()+name.length()+description.length()+icon.length();}
    public static List<CanvasStatusDisplay> validate(List<CanvasStatusDisplay> rows){
        rows=List.copyOf(rows);if(rows.size()>MAX_ENTRIES||rows.stream().map(CanvasStatusDisplay::key).distinct().count()!=rows.size()||rows.stream().mapToInt(CanvasStatusDisplay::textCharacters).sum()>MAX_TEXT_CHARACTERS)throw new IllegalArgumentException("状态展示超量或重复");return rows;
    }
}
