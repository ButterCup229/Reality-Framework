package com.reality.common.creator.schema;

import com.reality.core.creator.content.ItemBlueprint;

/** New physical-item player outputs must not masquerade as older executable catalogs/snapshots. */
public final class ItemPlayerEffectsSchema {
    public static boolean item(ItemBlueprint item) {
        return item.events().stream().flatMap(p -> p.nodes().stream()).anyMatch(n ->
            n.effect() != null && (n.effect().behaviorAction() != null
                || n.effect().displayAction() != null || n.effect().inventoryAction() != null));
    }
    private ItemPlayerEffectsSchema() {}
}
