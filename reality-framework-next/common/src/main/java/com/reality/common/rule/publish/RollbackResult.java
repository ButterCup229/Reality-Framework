package com.reality.common.rule.publish;

import com.reality.core.rule.model.RuleSet;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of attempting to rollback the active published ruleset to a historical snapshot.
 */
public record RollbackResult(
        boolean success,
        long targetVersion,
        long newVersion,
        List<String> errors,
        RuleSet publishedSet
) {

    public RollbackResult {
        errors = (errors != null) ? List.copyOf(errors) : List.of();
    }

    public static RollbackResult success(long targetVersion, RuleSet newPublishedSet) {
        Objects.requireNonNull(newPublishedSet, "newPublishedSet must not be null");
        return new RollbackResult(true, targetVersion, newPublishedSet.version(), Collections.emptyList(), newPublishedSet);
    }

    public static RollbackResult failure(long targetVersion, List<String> errors) {
        Objects.requireNonNull(errors, "errors must not be null");
        return new RollbackResult(false, targetVersion, 0L, errors, null);
    }

    public static RollbackResult failure(long targetVersion, String singleError) {
        Objects.requireNonNull(singleError, "singleError must not be null");
        return new RollbackResult(false, targetVersion, 0L, List.of(singleError), null);
    }

    public Optional<RuleSet> getPublishedSet() {
        return Optional.ofNullable(publishedSet);
    }
}