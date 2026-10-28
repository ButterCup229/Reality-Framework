package com.reality.neoforge.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventOrigins;

import net.minecraft.nbt.*;

/** One checked native encoding for item, block and entity event provenance. */
public final class CanvasProgressNbt {
    private static final String KEY="change_origins";
    public static CanvasEventCombination.State read(CompoundTag row,CanvasEventCombination.State state){
        if(!row.contains(KEY))return state;
        if(!row.contains(KEY,Tag.TAG_STRING))throw new IllegalArgumentException("事件来源记录损坏，原进度保留");
        String json=row.getString(KEY);if(json.length()>3*1024*1024)throw new IllegalArgumentException("事件来源记录过大");
        var origins=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,CanvasEventOrigins.class);
        if(origins==null)throw new IllegalArgumentException("事件来源记录为空，不能当作新事件");
        return state.withOrigins(origins);
    }
    public static void write(CompoundTag row,CanvasEventCombination.State state){
        if(state.origins()!=null)row.putString(KEY,com.reality.common.creator.schema.CreatorJson.JSON.toJson(state.origins()));
        else row.remove(KEY);
    }
    private CanvasProgressNbt(){}
}
