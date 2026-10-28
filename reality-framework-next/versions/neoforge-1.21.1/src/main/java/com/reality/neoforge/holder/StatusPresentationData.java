package com.reality.neoforge.holder;

import com.reality.core.creator.effect.CanvasStatusPresentation;
import net.minecraft.nbt.*;

/** Optional metadata in existing source records. Invalid data is never treated as a path. */
public final class StatusPresentationData {
    private StatusPresentationData(){}
    public static CanvasStatusPresentation read(CompoundTag parent){
        if(!parent.contains("presentation"))return null;
        if(!parent.contains("presentation",Tag.TAG_COMPOUND))throw new IllegalArgumentException("状态展示数据损坏");
        var value=parent.getCompound("presentation");
        if(!value.contains("visible",Tag.TAG_BYTE)||!value.contains("name",Tag.TAG_STRING)||!value.contains("description",Tag.TAG_STRING)||!value.contains("icon",Tag.TAG_STRING))throw new IllegalArgumentException("状态展示数据字段损坏");
        return new CanvasStatusPresentation(value.getBoolean("visible"),value.getString("name"),value.getString("description"),value.getString("icon"));
    }
    public static void write(CompoundTag parent,CanvasStatusPresentation presentation){
        if(presentation==null){parent.remove("presentation");return;}
        var value=new CompoundTag();value.putBoolean("visible",presentation.visible());value.putString("name",presentation.name());value.putString("description",presentation.description());value.putString("icon",presentation.icon());parent.put("presentation",value);
    }
}
