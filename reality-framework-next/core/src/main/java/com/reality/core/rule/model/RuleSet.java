package com.reality.core.rule.model;

import com.reality.core.rule.id.RuleId;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable, versioned snapshot of published rules.
 * Rules are sorted by deterministic precedence order upon instantiation.
 */
public record RuleSet(
        long version,
        long publishedTimestamp,
        String description,
        List<RuleDefinition> rules,
        Map<RuleId, RuleDefinition> ruleMap
) {

    /**
     * Defensively freezes every component, including callers that use the record-shaped
     * constructor rather than the collection convenience constructor.
     */
    public RuleSet {
        version = validateVersion(version);
        description = Objects.requireNonNullElse(description, "");
        rules = sortRules(rules);
        Map<RuleId, RuleDefinition> expectedIndex = indexRules(rules);
        Objects.requireNonNull(ruleMap, "ruleMap must not be null");
        if (!expectedIndex.equals(ruleMap)) {
            throw new IllegalArgumentException("ruleMap must exactly index the supplied rules");
        }
        ruleMap = expectedIndex;
    }

    public RuleSet(long version, long publishedTimestamp, String description, Collection<RuleDefinition> rules) {
        this(
                validateVersion(version),
                publishedTimestamp,
                Objects.requireNonNullElse(description, ""),
                sortRules(rules),
                indexRules(rules)
        );
    }

    private static long validateVersion(long version) {
        if (version < 0) {
            throw new IllegalArgumentException("RuleSet version must be non-negative: " + version);
        }
        return version;
    }

    private static List<RuleDefinition> sortRules(Collection<RuleDefinition> rules) {
        Objects.requireNonNull(rules, "rules must not be null");
        return rules.stream()
                .peek(rule -> Objects.requireNonNull(rule, "rule element must not be null"))
                .sorted(RuleDefinition.PRECEDENCE)
                .toList();
    }

    private static Map<RuleId, RuleDefinition> indexRules(Collection<RuleDefinition> rules) {
        Objects.requireNonNull(rules, "rules must not be null");
        Map<RuleId, RuleDefinition> map = new LinkedHashMap<>();
        for (RuleDefinition rule : rules) {
            Objects.requireNonNull(rule, "rule element must not be null");
            if (map.put(rule.id(), rule) != null) {
                throw new IllegalArgumentException("Duplicate rule ID in RuleSet: " + rule.id());
            }
        }
        return Collections.unmodifiableMap(map);
    }

    public static RuleSet empty() {
        return new RuleSet(0L, 0L, "Initial empty RuleSet", List.of());
    }

    public Optional<RuleDefinition> find(RuleId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(ruleMap.get(id));
    }

    public int size() {
        return rules.size();
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }
}
