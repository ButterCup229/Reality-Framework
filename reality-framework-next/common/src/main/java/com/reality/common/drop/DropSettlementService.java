package com.reality.common.drop;

import com.reality.core.action.drop.DropEditAction;
import com.reality.core.action.drop.DropEntry;
import com.reality.core.action.drop.DropListEditor;
import com.reality.core.rule.action.RuleAction;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetDescriptor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Service responsible for resolving drop modifications against active rules
 * and the breaker's authoritative reality context at the completion instant.
 */
public class DropSettlementService {

    /**
     * Settles the drop list by applying drop edit actions from matched rules.
     *
     * @param rules candidate rules
     * @param target broken block target descriptor
     * @param currentContext breaker's reality context at the completion moment
     * @param initialDrops initial drops produced by the block
     * @return final edited list of drop entries
     */
    public List<DropEntry> settleDrops(
            Collection<RuleDefinition> rules,
            TargetDescriptor target,
            ConditionEvaluationContext currentContext,
            List<DropEntry> initialDrops
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(currentContext, "currentContext must not be null");
        Objects.requireNonNull(initialDrops, "initialDrops must not be null");

        List<DropEditAction> edits = new ArrayList<>();

        // Process rules in defined precedence order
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

            // 1. Collect direct DropEditAction instances from rule actions
            for (RuleAction action : rule.actions()) {
                if (action instanceof DropEditAction dropEdit) {
                    edits.add(dropEdit);
                }
            }

            // 2. Parse drop edits from propertyOverrides if present
            edits.addAll(extractEditsFromProperties(rule));
        }

        if (edits.isEmpty()) {
            return List.copyOf(initialDrops);
        }

        return DropListEditor.applyEdits(initialDrops, edits);
    }

    private List<DropEditAction> extractEditsFromProperties(RuleDefinition rule) {
        List<DropEditAction> propertyEdits = new ArrayList<>();

        // Handle drop_clear
        if (rule.propertyOverrides().containsKey("drop_clear")) {
            RulePropertyValue val = rule.propertyOverrides().get("drop_clear");
            if (val instanceof RulePropertyValue.Flag f && f.value()) {
                propertyEdits.add(DropEditAction.clear());
            }
        }

        // Handle drop_remove
        if (rule.propertyOverrides().containsKey("drop_remove")) {
            RulePropertyValue val = rule.propertyOverrides().get("drop_remove");
            if (val instanceof RulePropertyValue.Text t && !t.value().isBlank()) {
                for (String part : t.value().split(",")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        propertyEdits.add(DropEditAction.remove(trimmed));
                    }
                }
            }
        }

        // Handle drop_add: format "item:id" or "item:id:count" or comma separated
        if (rule.propertyOverrides().containsKey("drop_add")) {
            RulePropertyValue val = rule.propertyOverrides().get("drop_add");
            if (val instanceof RulePropertyValue.Text t && !t.value().isBlank()) {
                for (String part : t.value().split(",")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        propertyEdits.add(parseAdd(trimmed));
                    }
                }
            }
        }

        // Handle drop_modify: format "target_id:count" or "target_id:new_id:count"
        if (rule.propertyOverrides().containsKey("drop_modify")) {
            RulePropertyValue val = rule.propertyOverrides().get("drop_modify");
            if (val instanceof RulePropertyValue.Text t && !t.value().isBlank()) {
                for (String part : t.value().split(",")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        propertyEdits.add(parseModify(trimmed));
                    }
                }
            }
        }

        return propertyEdits;
    }

    private DropEditAction parseAdd(String spec) {
        int lastColon = spec.lastIndexOf(':');
        // Check if ends with a number (count)
        if (lastColon > 0) {
            String suffix = spec.substring(lastColon + 1);
            try {
                int count = Integer.parseInt(suffix);
                String itemId = spec.substring(0, lastColon);
                return DropEditAction.add(itemId, count);
            } catch (NumberFormatException ignored) {
                // Suffix was not a number, entire spec is item id (e.g. minecraft:diamond)
            }
        }
        return DropEditAction.add(spec, 1);
    }

    private DropEditAction parseModify(String spec) {
        // format: "target_id:count" or "target_id:new_id:count"
        String[] parts = spec.split(":");
        if (parts.length >= 3) {
            try {
                int count = Integer.parseInt(parts[parts.length - 1]);
                String targetId = parts[0] + ":" + parts[1];
                return DropEditAction.modify(targetId, count);
            } catch (NumberFormatException ignored) {}
        }
        return DropEditAction.modify(spec, 1);
    }
}
