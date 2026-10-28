package com.reality.neoforge.client.ui.player;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.holder.HolderType;
import java.util.*;

public final class PlayerPanelModel {
    private PlayerPanelModel() {}
    /** Shared by the panel and HUD; never used to filter synchronized or evaluated values. */
    public static boolean canDisplay(VariableDefinition definition) {
        return definition != null && definition.playerVisible() && definition.domain().accepts(HolderType.PLAYER);
    }
    public static List<VariableDefinition> visible(Collection<VariableDefinition> definitions, Map<VariableId,Double> owned, String search) {
        String needle=search.strip().toLowerCase(Locale.ROOT);
        return definitions.stream().filter(d->canDisplay(d)&&owned.containsKey(d.id()))
                .filter(d->d.displayName().toLowerCase(Locale.ROOT).contains(needle)||d.id().toString().contains(needle))
                .sorted(Comparator.comparing(VariableDefinition::displayName).thenComparing(d->d.id().toString())).toList();
    }
    public static List<com.reality.core.creator.effect.CanvasStatusDisplay> statuses(Collection<com.reality.core.creator.effect.CanvasStatusDisplay> entries,String search){
        String needle=search.strip().toLowerCase(Locale.ROOT);
        return entries.stream().filter(e->e.name().toLowerCase(Locale.ROOT).contains(needle)||e.description().toLowerCase(Locale.ROOT).contains(needle)).toList();
    }
}
