package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

public final class PlayerRecipientsSchema {
    public static boolean program(CanvasEventProgram program){return program.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().recipients()!=null);}
    public static boolean item(ItemBlueprint item){return item.events().stream().anyMatch(PlayerRecipientsSchema::program)||item.placements().values().stream().anyMatch(b->b.events().stream().anyMatch(e->program(e.program())));}
    public static boolean block(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->program(e.program()));}
    public static boolean entity(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->program(e.program()));}
    private PlayerRecipientsSchema(){}
}
