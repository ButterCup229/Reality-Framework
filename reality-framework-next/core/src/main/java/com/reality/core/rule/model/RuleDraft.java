package com.reality.core.rule.model;

import com.reality.core.rule.id.RuleId;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Working draft of rules maintained by creators.
 * Modifications here never mutate the active published RuleSet.
 */
public class RuleDraft {

    private long baseVersion;
    private long modifiedTimestamp;
    private String description;
    private final Map<RuleId, RuleDefinition> rules = new LinkedHashMap<>();

    public RuleDraft(long baseVersion, long modifiedTimestamp, String description, Collection<RuleDefinition> initialRules) {
        this.baseVersion = Math.max(0, baseVersion);
        this.modifiedTimestamp = modifiedTimestamp;
        this.description = Objects.requireNonNullElse(description, "");
        if (initialRules != null) {
            for (RuleDefinition rule : initialRules) {
                Objects.requireNonNull(rule, "initial rule must not be null");
                rules.put(rule.id(), rule);
            }
        }
    }

    public static RuleDraft of(RuleSet ruleSet) {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        return new RuleDraft(ruleSet.version(), System.currentTimeMillis(), "Draft from v" + ruleSet.version(), ruleSet.rules());
    }

    public static RuleDraft empty() {
        return new RuleDraft(0L, System.currentTimeMillis(), "Initial draft", List.of());
    }

    public synchronized void addOrUpdate(RuleDefinition rule) {
        Objects.requireNonNull(rule, "rule must not be null");
        rules.put(rule.id(), rule);
        this.modifiedTimestamp = System.currentTimeMillis();
    }

    public synchronized boolean remove(RuleId id) {
        Objects.requireNonNull(id, "id must not be null");
        boolean removed = rules.remove(id) != null;
        if (removed) {
            this.modifiedTimestamp = System.currentTimeMillis();
        }
        return removed;
    }

    public synchronized Optional<RuleDefinition> find(RuleId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(rules.get(id));
    }

    public synchronized boolean setRuleEnabled(RuleId id, boolean enabled) {
        Objects.requireNonNull(id, "id must not be null");
        RuleDefinition existing = rules.get(id);
        if (existing == null) {
            return false;
        }
        if (existing.enabled() != enabled) {
            rules.put(id, existing.withEnabled(enabled));
            this.modifiedTimestamp = System.currentTimeMillis();
        }
        return true;
    }

    public synchronized RuleDefinition copyRule(RuleId sourceId, RuleId targetId, String newDisplayName) {
        Objects.requireNonNull(sourceId, "sourceId must not be null");
        Objects.requireNonNull(targetId, "targetId must not be null");
        RuleDefinition source = rules.get(sourceId);
        if (source == null) {
            throw new IllegalArgumentException("Source rule not found in draft: " + sourceId);
        }
        if (rules.containsKey(targetId)) {
            throw new IllegalArgumentException("Copy target rule ID already exists in draft: " + targetId);
        }
        String name = (newDisplayName != null && !newDisplayName.isBlank()) ? newDisplayName : source.displayName() + " (Copy)";
        RuleDefinition copy = new RuleDefinition(
                targetId,
                name,
                source.description(),
                source.target(),
                source.priority(),
                source.order(),
                source.checkIntervalTicks(),
                source.cooldownTicks(),
                source.enabled(),
                source.condition(),
                source.propertyOverrides(),
                source.actions()
        );
        rules.put(targetId, copy);
        this.modifiedTimestamp = System.currentTimeMillis();
        return copy;
    }

    public synchronized List<RuleDefinition> rules() {
        return rules.values().stream()
                .sorted(RuleDefinition.PRECEDENCE)
                .toList();
    }

    public synchronized int size() {
        return rules.size();
    }

    public synchronized void clear() {
        rules.clear();
        this.modifiedTimestamp = System.currentTimeMillis();
    }

    public synchronized RuleDraft copy() {
        return new RuleDraft(baseVersion, modifiedTimestamp, description, rules.values());
    }

    public synchronized void resetFrom(RuleSet ruleSet) {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        rules.clear();
        for (RuleDefinition rule : ruleSet.rules()) {
            rules.put(rule.id(), rule);
        }
        this.baseVersion = ruleSet.version();
        this.description = "Reset from published v" + ruleSet.version();
        this.modifiedTimestamp = System.currentTimeMillis();
    }

    public synchronized long getBaseVersion() {
        return baseVersion;
    }

    public synchronized void setBaseVersion(long baseVersion) {
        this.baseVersion = Math.max(0, baseVersion);
    }

    public synchronized long getModifiedTimestamp() {
        return modifiedTimestamp;
    }

    public synchronized void setModifiedTimestamp(long modifiedTimestamp) {
        this.modifiedTimestamp = modifiedTimestamp;
    }

    public synchronized String getDescription() {
        return description;
    }

    public synchronized void setDescription(String description) {
        this.description = Objects.requireNonNullElse(description, "");
    }
}
