package com.reality.core.creator.content;

/** In-game text; deliberately independent of an author's canvas label. */
public record ObjectText(String name,String description) {
    public ObjectText {
        if(name==null||name.isBlank()||name.length()>128)throw new IllegalArgumentException("游戏名称需要 1–128 字符");
        if(description==null||description.length()>512)throw new IllegalArgumentException("游戏描述最多 512 字符");
    }
}
