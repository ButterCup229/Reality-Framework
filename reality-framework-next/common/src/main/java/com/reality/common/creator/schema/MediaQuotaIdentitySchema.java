package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTriggerQuota;

/** New runtime capabilities must not be serialized under a pre-capability catalog version. */
public final class MediaQuotaIdentitySchema {
    private static boolean input(StudioDataInput ref){return PlayerIdentity.input(ref)||CanvasTriggerQuota.input(ref);}
    private static boolean program(CanvasEventProgram p){return p.references().stream().anyMatch(MediaQuotaIdentitySchema::input)||p.nodes().stream().anyMatch(n->n.effect()!=null&&(n.effect().mediaAction()!=null||n.effect().quotaAction()));}
    public static boolean has(ItemBlueprint item){return item.visualReferences().stream().anyMatch(MediaQuotaIdentitySchema::input)||item.events().stream().anyMatch(MediaQuotaIdentitySchema::program)||item.placements().values().stream().anyMatch(MediaQuotaIdentitySchema::has);}
    public static boolean has(BlockBlueprint block){return block.canvas().references().stream().anyMatch(MediaQuotaIdentitySchema::input)||block.events().stream().anyMatch(e->program(e.program()));}
    public static boolean has(EntityBlueprint entity){return entity.canvas().references().stream().anyMatch(MediaQuotaIdentitySchema::input)||entity.events().stream().anyMatch(e->program(e.program()));}
    private MediaQuotaIdentitySchema(){}
}
