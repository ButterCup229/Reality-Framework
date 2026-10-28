package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.variable.VariableDomain;

/** P4 extends read-only profiles; old stores must not quietly accept the new semantics. */
public final class PeekProfileSchema {
    public static boolean has(CanvasPeek peek){return peek!=null&&(peek.surface()!=null||peek.values().stream().anyMatch(v->v.domain()!=VariableDomain.PLAYER&&v.domain()!=VariableDomain.WORLD));}
    public static boolean has(CanvasItemProgram canvas){return canvas!=null&&canvas.nodes().stream().anyMatch(n->has(n.capabilities().peek()));}
    public static boolean has(ItemBlueprint item){return item!=null&&(has(item.capabilities().peek())||has(item.canvas())||has(item.ground())||item.placements().values().stream().anyMatch(PeekProfileSchema::has));}
    public static boolean has(BlockBlueprint block){return block!=null&&has(block.canvas());}
    private PeekProfileSchema(){}
}
