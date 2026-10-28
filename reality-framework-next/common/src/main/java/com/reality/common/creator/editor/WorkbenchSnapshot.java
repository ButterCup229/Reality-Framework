package com.reality.common.creator.editor;

import com.reality.core.variable.VariableDefinition;
import java.util.*;

/** Creator-only snapshot; no Minecraft types and no global client cache. */
public record WorkbenchSnapshot(CreatorWorkspaceStore.Catalog catalog, List<VariableDefinition> definitions,
                                List<PlayerChoice> players, UUID selectedPlayer,
                                Map<String,Double> playerValues, Map<String,Double> worldValues,
                                Map<String,Double> itemValues, String heldItem, boolean itemEligible,
                                List<String> recentEvents, List<com.reality.core.creator.content.ItemBlueprint> items) {
    public WorkbenchSnapshot { items=List.copyOf(items); }
    public record PlayerChoice(UUID id,String name) {}
}
