package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;

/** Version gates for newly supported public geometry references. */
public final class ModelAssetSchema {
    public static boolean has(CanvasItemProgram canvas){return canvas!=null&&canvas.nodes().stream().flatMap(n->n.assets().stream()).anyMatch(a->a.model()||a.animation()!=null);}
    public static boolean has(ItemBlueprint item){return item!=null&&(has(item.canvas())||has(item.ground())||item.placements().values().stream().anyMatch(ModelAssetSchema::has));}
    public static boolean has(BlockBlueprint block){return block!=null&&has(block.canvas());}
    public static boolean has(EntityBlueprint entity){return entity!=null&&(has(entity.canvas())||entity.properties().values().stream().anyMatch(p->!p.visual().layerTextures().isEmpty()));}
    private ModelAssetSchema(){}
}
