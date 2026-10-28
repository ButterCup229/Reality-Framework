package com.reality.common.place;

import com.reality.core.action.ActionDefinition;
import com.reality.core.action.settlement.PlaceSettlementResult;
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
 * Authoritative settlement service for block and Reality Item placement.
 * Resolves allow/deny, real Minecraft block to place, and exact consumption count
 * based on the executor's reality at the exact instant of placement.
 */
public class PlaceSettlementService {

    /**
     * Authoritatively settles the place action.
     *
     * @param rules candidate rules
     * @param target target item or block descriptor
     * @param currentContext executor's reality context at the placement instant
     * @param isCreative whether the executor is in creative mode
     * @param defaultBlock default block placed by this item
     * @return settlement result
     */
    public PlaceSettlementResult settlePlace(
            Collection<RuleDefinition> rules,
            TargetDescriptor target,
            ConditionEvaluationContext currentContext,
            boolean isCreative,
            Optional<String> defaultBlock
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(currentContext, "currentContext must not be null");
        Objects.requireNonNull(defaultBlock, "defaultBlock must not be null");

        boolean allowPlace = true;
        Optional<String> placedBlock = defaultBlock;
        List<ActionDefinition> postPlaceActions = new ArrayList<>();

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

            // Check allow_place override
            if (rule.propertyOverrides().containsKey("allow_place")) {
                RulePropertyValue val = rule.propertyOverrides().get("allow_place");
                if (val instanceof RulePropertyValue.Flag f) {
                    allowPlace = f.value();
                }
            } else if (rule.propertyOverrides().containsKey("can_place")) {
                RulePropertyValue val = rule.propertyOverrides().get("can_place");
                if (val instanceof RulePropertyValue.Flag f) {
                    allowPlace = f.value();
                }
            }

            // Check placed_block override (transforms into a real Minecraft block)
            if (rule.propertyOverrides().containsKey("placed_block")) {
                RulePropertyValue val = rule.propertyOverrides().get("placed_block");
                if (val instanceof RulePropertyValue.Text t && !t.value().isBlank()) {
                    placedBlock = Optional.of(t.value());
                }
            }
        }

        if (!allowPlace) {
            return PlaceSettlementResult.deny();
        }

        // Place consumes exactly once in survival, zero in creative
        int consumeCount = isCreative ? 0 : 1;
        return PlaceSettlementResult.allow(placedBlock, consumeCount, postPlaceActions);
    }
}
