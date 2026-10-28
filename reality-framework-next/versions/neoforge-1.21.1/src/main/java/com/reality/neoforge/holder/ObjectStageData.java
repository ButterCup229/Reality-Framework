package com.reality.neoforge.holder;

import com.reality.core.creator.content.CanvasObjectStage;
import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** Small per-instance metadata, saved and synchronized with its existing native holder. */
public final class ObjectStageData {
    public static final String KEY="reality:object_stages";
    private ObjectStageData(){}
    public static UUID get(CompoundTag data,UUID flow){var stages=data.getCompound(KEY);return stages.hasUUID(flow.toString())?stages.getUUID(flow.toString()):null;}
    public static OptionalDouble read(CompoundTag data,String key){var stage=CanvasObjectStage.parse(key);return stage.read(get(data,stage.flow()));}
    public static void put(CompoundTag data,UUID flow,UUID node){
        var stages=data.getCompound(KEY).copy();if(node==null)stages.remove(flow.toString());else stages.putUUID(flow.toString(),node);
        if(stages.isEmpty())data.remove(KEY);else data.put(KEY,stages);
    }
}
