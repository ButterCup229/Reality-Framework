package com.reality.common.blockbreak;

import com.reality.common.drop.DropSettlementService;
import com.reality.core.action.ActionDefinition;
import com.reality.core.action.drop.DropEntry;
import com.reality.core.action.settlement.BreakSettlementResult;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetDescriptor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative settlement service for block break completion.
 * Resolves allow/deny, post-break state, and drop list modifications
 * based on the executor's reality at the exact instant of break completion.
 */
public class BreakSettlementService {

    private final DropSettlementService dropSettlementService;

    public BreakSettlementService() {
        this(new DropSettlementService());
    }

    public BreakSettlementService(DropSettlementService dropSettlementService) {
        this.dropSettlementService = Objects.requireNonNull(dropSettlementService, "dropSettlementService must not be null");
    }

    /**
     * Authoritatively settles the break action.
     *
     * @param rules candidate rules
     * @param target target block descriptor
     * @param currentContext executor's reality context at the completion instant
     * @param initialDrops vanilla drops produced
     * @return settlement result
     */
    public BreakSettlementResult settleBreak(
            Collection<RuleDefinition> rules,
            TargetDescriptor target,
            ConditionEvaluationContext currentContext,
            List<DropEntry> initialDrops
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(currentContext, "currentContext must not be null");
        Objects.requireNonNull(initialDrops, "initialDrops must not be null");

        boolean allowBreak = true;
        Optional<String> postBreakState = Optional.empty();
        List<ActionDefinition> postBreakActions = new ArrayList<>();

        List<RuleDefinition> sorted = rules.stream()
                .filter(RuleDefinition::enabled)
                .sorted(RuleDefinition.PRECEDENCE)
                .toList();

        for (RuleDefinition rule : sorted) {
            if (!rule.target().matches(target)) {
                continue;
            }
            if (!rule.condition().evaluate(currentContext)) {
                continue;
            }

            // Check allow_break override
            if (rule.propertyOverrides().containsKey("allow_break")) {
                RulePropertyValue val = rule.propertyOverrides().get("allow_break");
                if (val instanceof RulePropertyValue.Flag f) {
                    allowBreak = f.value();
                }
            } else if (rule.propertyOverrides().containsKey("can_break")) {
                RulePropertyValue val = rule.propertyOverrides().get("can_break");
                if (val instanceof RulePropertyValue.Flag f) {
                    allowBreak = f.value();
                }
            }

            // Check post_break_state
            if (postBreakState.isEmpty()) {
                if (rule.propertyOverrides().containsKey("post_break_state")) {
                    RulePropertyValue val = rule.propertyOverrides().get("post_break_state");
                    if (val instanceof RulePropertyValue.Text t && !t.value().isBlank()) {
                        postBreakState = Optional.of(t.value());
                    }
                } else if (rule.propertyOverrides().containsKey("replace_block")) {
                    RulePropertyValue val = rule.propertyOverrides().get("replace_block");
                    if (val instanceof RulePropertyValue.Text t && !t.value().isBlank()) {
                        postBreakState = Optional.of(t.value());
                    }
                }
            }
        }

        if (!allowBreak) {
            return BreakSettlementResult.deny();
        }

        List<DropEntry> finalDrops = dropSettlementService.settleDrops(rules, target, currentContext, initialDrops);
        return BreakSettlementResult.allow(finalDrops, postBreakState, postBreakActions);
    }
}
