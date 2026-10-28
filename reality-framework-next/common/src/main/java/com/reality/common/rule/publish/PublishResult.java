package com.reality.common.rule.publish;

import com.reality.core.rule.model.RuleSet;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of attempting to publish a rule draft.
 */
public record PublishResult(
        boolean success,
        long version,
        List<String> errors,
        RuleSet publishedSet
) {

    public PublishResult {
        errors = (errors != null) ? List.copyOf(errors) : List.of();
    }

    public static PublishResult success(RuleSet publishedSet) {
        Objects.requireNonNull(publishedSet, "publishedSet must not be null");
        return new PublishResult(true, publishedSet.version(), Collections.emptyList(), publishedSet);
    }

    public static PublishResult failure(List<String> errors) {
        Objects.requireNonNull(errors, "errors must not be null");
        return new PublishResult(false, 0L, errors, null);
    }

    public static PublishResult failure(String singleError) {
        Objects.requireNonNull(singleError, "singleError must not be null");
        return new PublishResult(false, 0L, List.of(singleError), null);
    }

    public Optional<RuleSet> getPublishedSet() {
        return Optional.ofNullable(publishedSet);
    }
}