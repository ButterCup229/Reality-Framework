package com.reality.core.target;

import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.TargetSelector;

import java.util.Objects;
import java.util.Set;

/**
 * Explains the resolution match or mismatch outcome between a {@link TargetSelector}
 * and a target descriptor. Provides structured feedback for creators and logs.
 */
public record TargetExplanation(
        boolean matched,
        TargetScope evaluatedScope,
        TargetKey selectorKey,
        String reason
) {

    public TargetExplanation {
        Objects.requireNonNull(evaluatedScope, "evaluatedScope must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
    }

    public static TargetExplanation matchedGlobal() {
        return new TargetExplanation(true, TargetScope.GLOBAL, null, "Matched GLOBAL target selector");
    }

    public static TargetExplanation matchedType(TargetKey key) {
        return new TargetExplanation(true, TargetScope.TYPE, key, "Matched TYPE target: " + key);
    }

    public static TargetExplanation matchedGroupOrTag(TargetKey key) {
        return new TargetExplanation(true, TargetScope.GROUP_OR_TAG, key, "Matched GROUP/TAG target: " + key);
    }

    public static TargetExplanation matchedInstance(TargetKey key) {
        return new TargetExplanation(true, TargetScope.INSTANCE, key, "Matched INSTANCE target: " + key);
    }

    public static TargetExplanation mismatchedType(TargetKey expected, TargetKey actual) {
        return new TargetExplanation(false, TargetScope.TYPE, expected,
                "Expected TYPE '" + expected + "', but target type is '" + actual + "'");
    }

    public static TargetExplanation mismatchedGroupOrTag(TargetKey expected, Set<TargetKey> actualTags) {
        return new TargetExplanation(false, TargetScope.GROUP_OR_TAG, expected,
                "Required tag '" + expected + "' was not found in target tags: " + actualTags);
    }

    public static TargetExplanation mismatchedInstance(TargetKey expected, TargetKey actual) {
        return new TargetExplanation(false, TargetScope.INSTANCE, expected,
                "Expected INSTANCE '" + expected + "', but target instance is '" + actual + "'");
    }

    public static TargetExplanation missingTarget(TargetSelector selector) {
        return new TargetExplanation(false, selector.scope(), selector.key(),
                "Target descriptor is null or missing in world evaluation context");
    }
}