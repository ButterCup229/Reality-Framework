package com.reality.common.compat;

import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.model.TargetDescriptor;

/** Inspection is not a gameplay event or a condition evaluation. Protect the candidate set,
 * including its inactive branches, so a raw-data query cannot reveal hidden alternatives. */
public final class InspectionProtection {
    public static boolean protectedByRules(RuleSet rules, TargetDescriptor target) {
        return rules.rules().stream().anyMatch(rule -> rule.enabled()
                && !rule.propertyOverrides().isEmpty() && rule.target().matches(target));
    }
    private InspectionProtection() {}
}
