package com.reality.core.realityitem;

import com.reality.core.rule.model.TargetKey;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Visual representation of a Reality Item from an observer's perspective.
 */
public record RealityItemVisual(
        String displayName,
        List<String> lore,
        Optional<TargetKey> displayCarrier
) {
    public RealityItemVisual {
        Objects.requireNonNull(displayName, "displayName must not be null");
        Objects.requireNonNull(lore, "lore must not be null");
        Objects.requireNonNull(displayCarrier, "displayCarrier must not be null");
        if (displayName.length() > 256 || lore.size() > 64 || lore.stream().anyMatch(s -> s.length() > 1024)) throw new IllegalArgumentException("Item visual text exceeds limits");
        lore = Collections.unmodifiableList(List.copyOf(lore));
    }

    public static RealityItemVisual of(String displayName, List<String> lore, TargetKey displayCarrier) {
        return new RealityItemVisual(displayName, lore, Optional.ofNullable(displayCarrier));
    }

    public static RealityItemVisual of(String displayName, List<String> lore) {
        return new RealityItemVisual(displayName, lore, Optional.empty());
    }
}
