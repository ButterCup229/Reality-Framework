package com.reality.core.creator.player;

import java.util.*;
import java.util.random.RandomGenerator;

/** One observer/target pair. Selection changes on condition entry, never on repeated reads. */
public final class PlayerSkinChoices {
    private CanvasPlayerView.Skin active;
    private String activeSource;
    private UUID selected;
    private UUID last;

    public UUID update(CanvasPlayerView.Skin policy,
            UUID target, java.util.function.Supplier<? extends Collection<UUID>> online, RandomGenerator random) {
        return update("single",policy,target,online,random);
    }
    public UUID update(String source, CanvasPlayerView.Skin policy,
            UUID target, java.util.function.Supplier<? extends Collection<UUID>> online, RandomGenerator random) {
        Objects.requireNonNull(target); Objects.requireNonNull(random);
        if (policy == null) { active = null; activeSource = null; selected = null; return null; }
        Objects.requireNonNull(source);
        if (policy.equals(active) && source.equals(activeSource)) return selected;
        var candidates = new ArrayList<>(new LinkedHashSet<>(online.get()));
        candidates.removeIf(id -> id == null || policy.excludeSelf() && id.equals(target));
        if (policy.avoidRepeat() && candidates.size() > 1) candidates.remove(last);
        selected = candidates.isEmpty() ? (policy.fallback().equals("keep") ? selected : null)
                : candidates.get(random.nextInt(candidates.size()));
        active = policy;activeSource = source;
        if (selected != null) last = selected;
        return selected;
    }
}
