package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

public final class VoiceControlSchema {
    public static boolean program(CanvasEventProgram p){return p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().mediaAction()!=null&&n.effect().mediaAction().voice()!=null);}
    public static boolean has(ItemBlueprint i){return i.events().stream().anyMatch(VoiceControlSchema::program)||i.placements().values().stream().anyMatch(VoiceControlSchema::has);}
    public static boolean has(BlockBlueprint b){return b.events().stream().anyMatch(e->program(e.program()));}
    public static boolean has(EntityBlueprint e){return e.events().stream().anyMatch(v->program(v.program()));}
    private VoiceControlSchema(){}
}
