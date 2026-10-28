package com.reality.common.event.publish;

import com.reality.core.event.PublishedEventRuleSet;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of attempting to publish a draft of event action rules.
 */
public record EventPublishResult(
        boolean success,
        long version,
        List<String> errors,
        PublishedEventRuleSet publishedSet
) {
    public EventPublishResult {
        errors = (errors != null) ? List.copyOf(errors) : List.of();
    }

    public static EventPublishResult success(PublishedEventRuleSet set) {
        Objects.requireNonNull(set, "set must not be null");
        return new EventPublishResult(true, set.version(), Collections.emptyList(), set);
    }

    public static EventPublishResult failure(List<String> errors) {
        Objects.requireNonNull(errors, "errors must not be null");
        return new EventPublishResult(false, 0L, errors, null);
    }

    public static EventPublishResult failure(String singleError) {
        Objects.requireNonNull(singleError, "singleError must not be null");
        return new EventPublishResult(false, 0L, List.of(singleError), null);
    }

    public Optional<PublishedEventRuleSet> getPublishedSet() {
        return Optional.ofNullable(publishedSet);
    }

    public int publishedCount() {
        return publishedSet != null ? publishedSet.rules().size() : 0;
    }
}
