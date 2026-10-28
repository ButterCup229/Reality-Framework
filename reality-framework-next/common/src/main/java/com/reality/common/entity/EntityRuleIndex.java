package com.reality.common.entity;

import com.reality.core.rule.model.*;
import java.util.*;

/** Immutable candidate index rebuilt only on rule publication, not per entity/frame. */
public final class EntityRuleIndex {
    private final Map<TargetSelector, List<RuleDefinition>> buckets;
    public EntityRuleIndex(Collection<RuleDefinition> rules) {
        Map<TargetSelector, List<RuleDefinition>> next = new HashMap<>();
        for (RuleDefinition r : rules) if (r.enabled()
                && r.propertyOverrides().keySet().stream().anyMatch(EntityRuleResolver.PROPERTIES::contains)) {
            next.computeIfAbsent(r.target(), key -> new ArrayList<>()).add(r);
        }
        next.replaceAll((key, value) -> List.copyOf(value));
        buckets = Map.copyOf(next);
    }
    public List<RuleDefinition> candidates(TargetDescriptor target) {
        List<RuleDefinition> result = new ArrayList<>();
        result.addAll(buckets.getOrDefault(TargetSelector.global(), List.of()));
        result.addAll(buckets.getOrDefault(TargetSelector.type(target.typeKey()), List.of()));
        result.addAll(buckets.getOrDefault(TargetSelector.instance(target.instanceKey()), List.of()));
        for (TargetKey tag : target.groupOrTagKeys()) {
            result.addAll(buckets.getOrDefault(new TargetSelector(TargetScope.GROUP_OR_TAG, tag), List.of()));
        }
        return result;
    }
}
