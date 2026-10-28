package com.reality.core.event;

import java.util.Collections;
import java.util.List;

/**
 * Immutable published snapshot of EventActionRules with version and timestamp metadata.
 * Analogous to {@code RuleSet} for standard property override rules.
 */
public record PublishedEventRuleSet(
        long version,
        long publishedTimestamp,
        String description,
        List<EventActionRule> rules
) {
    public PublishedEventRuleSet {
        description = description != null ? description : "";
        rules = rules != null ? Collections.unmodifiableList(List.copyOf(rules)) : List.of();
    }
}
