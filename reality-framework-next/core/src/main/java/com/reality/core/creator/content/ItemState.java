package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioCondition;

import com.reality.core.rule.model.TargetKey;
import java.util.*;

/** One ordered conditional state. Null fields inherit; food has an explicit three-state policy. */
public record ItemState(UUID id,String name,boolean enabled,StudioCondition condition,
                        String appearance,String displayName,String description,
                        FoodMode foodMode,ItemBlueprint.Food food) {
    public enum FoodMode { INHERIT, DISABLED, OVERRIDE }
    public ItemState {
        Objects.requireNonNull(id);Objects.requireNonNull(name);Objects.requireNonNull(condition);Objects.requireNonNull(foodMode);
        if(name.isBlank()||name.length()>128)throw new IllegalArgumentException("状态名称不能为空，最多 128 字符");
        if(appearance!=null){if(appearance.length()>256)throw new IllegalArgumentException("状态外观过长");TargetKey.parse(appearance);}
        if(displayName!=null&&(displayName.isBlank()||displayName.length()>128))throw new IllegalArgumentException("状态显示名无效");
        if(description!=null&&description.length()>512)throw new IllegalArgumentException("状态说明过长");
        if((foodMode==FoodMode.OVERRIDE)!=(food!=null))throw new IllegalArgumentException("覆盖食用能力需要完整参数；继承或禁用不保存隐含参数");
    }
    public static ItemState create(){return new ItemState(UUID.randomUUID(),"新条件状态",true,StudioCondition.group(StudioCondition.Kind.ALL,List.of()),null,null,null,FoodMode.INHERIT,null);}
}
