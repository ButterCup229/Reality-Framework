package com.reality.core.rule.model;

import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.id.RuleId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleSetTest {

    @Test
    void emptyRuleSetHasVersionZero() {
        RuleSet empty = RuleSet.empty();
        assertEquals(0L, empty.version());
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.size());
    }

    @Test
    void ruleSetSortsRulesByPrecedence() {
        RuleDefinition globalRule = new RuleDefinition(
                RuleId.of("reality", "global_rule"), "Global", "Desc",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDefinition instanceRule = new RuleDefinition(
                RuleId.of("reality", "instance_rule"), "Instance", "Desc",
                TargetSelector.instance(TargetKey.of("reality", "boss")), 5, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );

        // Even if passed as [global, instance], instance scope precedence is higher than global
        RuleSet set = new RuleSet(1L, 1000L, "Test", List.of(globalRule, instanceRule));
        assertEquals(2, set.size());
        assertEquals(RuleId.of("reality", "instance_rule"), set.rules().get(0).id());
        assertEquals(RuleId.of("reality", "global_rule"), set.rules().get(1).id());
    }

    @Test
    void ruleDraftSupportsEditingAndCopying() {
        RuleDefinition original = new RuleDefinition(
                RuleId.of("reality", "orig"), "Original", "Desc",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );

        RuleDraft draft = RuleDraft.empty();
        draft.addOrUpdate(original);
        assertEquals(1, draft.size());

        // Copy rule
        RuleId copyId = RuleId.of("reality", "copied");
        RuleDefinition copied = draft.copyRule(original.id(), copyId, "Copied Rule");
        assertEquals(copyId, copied.id());
        assertEquals("Copied Rule", copied.displayName());
        assertEquals(2, draft.size());

        // Toggle enabled
        assertTrue(draft.setRuleEnabled(copyId, false));
        assertFalse(draft.find(copyId).orElseThrow().enabled());

        // Remove
        assertTrue(draft.remove(original.id()));
        assertEquals(1, draft.size());
        assertTrue(draft.find(original.id()).isEmpty());
    }

    @Test
    void canonicalConstructorDefensivelyFreezesAndVerifiesTheIndex() {
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "frozen"), "Frozen", "",
                TargetSelector.global(), 0, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        List<RuleDefinition> sourceRules = new ArrayList<>(List.of(rule));
        Map<RuleId, RuleDefinition> sourceIndex = new LinkedHashMap<>(Map.of(rule.id(), rule));

        RuleSet snapshot = new RuleSet(1L, 0L, "", sourceRules, sourceIndex);
        sourceRules.clear();
        sourceIndex.clear();

        assertEquals(1, snapshot.size());
        assertEquals(rule, snapshot.find(rule.id()).orElseThrow());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.rules().add(rule));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.ruleMap().clear());
        assertThrows(IllegalArgumentException.class,
                () -> new RuleSet(1L, 0L, "", List.of(rule), Map.of()));
    }

    @Test
    void copyingOverAnExistingRuleIsRejectedInsteadOfOverwritingCreatorWork() {
        RuleDefinition source = new RuleDefinition(
                RuleId.of("reality", "source"), "Source", "",
                TargetSelector.global(), 0, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDefinition existing = new RuleDefinition(
                RuleId.of("reality", "existing"), "Existing", "",
                TargetSelector.global(), 0, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDraft draft = RuleDraft.empty();
        draft.addOrUpdate(source);
        draft.addOrUpdate(existing);

        assertThrows(IllegalArgumentException.class,
                () -> draft.copyRule(source.id(), existing.id(), "Would overwrite"));
        assertEquals("Existing", draft.find(existing.id()).orElseThrow().displayName());
    }
}
