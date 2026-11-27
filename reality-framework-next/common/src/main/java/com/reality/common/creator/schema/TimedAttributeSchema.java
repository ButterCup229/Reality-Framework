package com.reality.common.creator.schema;

import com.reality.core.creator.content.*;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.rule.ExternalRule;

/** Detect executable timed attributes in catalogs, instance snapshots and author sources.
 * Older readers must reject the new format instead of silently applying a permanent value. */
public final class TimedAttributeSchema {
    public static boolean program(CanvasEventProgram p){return p!=null&&p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().attributeDuration()!=null);}
    public static boolean block(BlockBlueprint b){return b!=null&&b.events().stream().anyMatch(e->program(e.program()));}
    public static boolean item(ItemBlueprint i){return i!=null&&(i.events().stream().anyMatch(TimedAttributeSchema::program)||i.placements().values().stream().anyMatch(TimedAttributeSchema::block));}
    public static boolean entity(EntityBlueprint e){return e!=null&&e.events().stream().anyMatch(n->program(n.program()));}
    public static boolean rule(ExternalRule r){return r!=null&&(item(r.program())||r.eventPrograms().stream().anyMatch(TimedAttributeSchema::program));}
    private TimedAttributeSchema(){}
}
