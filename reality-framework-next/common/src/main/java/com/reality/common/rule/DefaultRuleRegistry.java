package com.reality.common.rule;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Standard thread-safe implementation of {@link RuleRegistry}.
 */
public class DefaultRuleRegistry implements RuleRegistry {

    private final Map<RuleId, RuleDefinition> rules = new ConcurrentHashMap<>();

    @Override
    public void register(RuleDefinition rule) {
        Objects.requireNonNull(rule, "rule must not be null");
        rules.put(rule.id(), rule);
    }

    @Override
    public Optional<RuleDefinition> find(RuleId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(rules.get(id));
    }

    @Override
    public Collection<RuleDefinition> all() {
        List<RuleDefinition> ordered = rules.values().stream()
                .sorted(java.util.Comparator.comparing(RuleDefinition::id))
                .toList();
        return Collections.unmodifiableList(ordered);
    }

    @Override
    public boolean unregister(RuleId id) {
        Objects.requireNonNull(id, "id must not be null");
        return rules.remove(id) != null;
    }

    @Override
    public void clear() {
        rules.clear();
    }
}
