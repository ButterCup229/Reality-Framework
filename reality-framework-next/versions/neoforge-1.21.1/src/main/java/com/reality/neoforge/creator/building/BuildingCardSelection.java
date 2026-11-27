package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import java.util.List;
import java.util.Objects;

/** One resolved player view. Cache identity includes the immutable recording and its exclusions. */
final class BuildingCardSelection {
    final BuildingScene.Recording data;
    final String phase;
    final boolean personalOverride, cardOnly;
    final List<String> excluded;
    final int priority, entryPriority;
    final java.util.function.Function<BuildingScene.Pos, BuildingScene.Cell> lookup, own;

    BuildingCardSelection(BuildingScene.Recording data, String phase, boolean personal) {
        this(data, phase, personal, false, List.of());
    }

    BuildingCardSelection(BuildingScene.Recording data, String phase, boolean personal, boolean cardOnly) {
        this(data, phase, personal, cardOnly, List.of());
    }

    BuildingCardSelection(BuildingScene.Recording data, String phase, boolean personal, boolean cardOnly, List<String> excluded) {
        this.data = data;
        this.phase = phase;
        this.personalOverride = personal;
        this.cardOnly = cardOnly;
        this.excluded = List.copyOf(excluded);
        var config = data.config();
        String entry = config.entryCard();
        priority = config.priorityFor(phase);
        entryPriority = entry.isEmpty() ? priority : config.priorityFor(entry);
        own = data.cardLookup(phase);
        var raw = cardOnly ? own : data.selectionLookup(phase);
        var guards = excluded.stream().map(data::cardLookup).toList();
        lookup = guards.isEmpty() ? raw : pos -> {
            for (var guard : guards) if (guard.apply(pos) != null) return null;
            return raw.apply(pos);
        };
    }

    int priorityAt(BuildingScene.Pos pos) {
        return cardOnly || priority == entryPriority || own.apply(pos) != null ? priority : entryPriority;
    }

    @Override public boolean equals(Object other) {
        return other instanceof BuildingCardSelection selection && data == selection.data && phase.equals(selection.phase)
                && personalOverride == selection.personalOverride && cardOnly == selection.cardOnly && excluded.equals(selection.excluded);
    }

    @Override public int hashCode() {
        return Objects.hash(System.identityHashCode(data), phase, personalOverride, cardOnly, excluded);
    }
}
