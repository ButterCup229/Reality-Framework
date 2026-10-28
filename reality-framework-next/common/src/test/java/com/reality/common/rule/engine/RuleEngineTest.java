package com.reality.common.rule.engine;

import com.reality.core.id.VariableId;
import com.reality.core.rule.action.VariableMutationAction;
import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.rule.observer.ObserverState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RuleEngineTest {

    private final UUID testPlayer = UUID.randomUUID();
    private final RuleEngine engine = new RuleEngine();

    @Test
    void testEvaluationAndCooldown() {
        ObserverState state = new ObserverState(testPlayer);
        VariableReference sanRef = VariableReference.player(VariableId.parse("reality:san"));

        // Rule: check every 20 ticks, cooldown 40 ticks
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "dark_drain"),
                "Dark Drain",
                "Drain",
                10,
                20,
                40,
                true,
                EnvironmentCondition.inDarkness(),
                List.of(VariableMutationAction.subtract(sanRef, 1.0))
        );

        // Tick 20 in darkness: satisfies condition, triggers action
        SimpleEvaluationContext ctxTick20 = SimpleEvaluationContext.builder(testPlayer)
                .withGameTime(20)
                .withLightLevel(2)
                .withVariable(sanRef, 100.0)
                .build();

        List<RuleEngine.RuleExecution> exec1 = engine.evaluate(List.of(rule), ctxTick20, state);
        assertEquals(1, exec1.size());
        assertEquals(rule, exec1.get(0).rule());
        assertEquals(1, exec1.get(0).actions().size());

        // Tick 21: not on interval (21 % 20 != 0) -> no trigger
        SimpleEvaluationContext ctxTick21 = SimpleEvaluationContext.builder(testPlayer)
                .withGameTime(21)
                .withLightLevel(2)
                .withVariable(sanRef, 99.0)
                .build();
        List<RuleEngine.RuleExecution> exec2 = engine.evaluate(List.of(rule), ctxTick21, state);
        assertEquals(0, exec2.size());

        // Tick 40: on interval, BUT cooldown is 40 ticks (last trigger was 20, 40 - 20 = 20 < 40) -> on cooldown!
        SimpleEvaluationContext ctxTick40 = SimpleEvaluationContext.builder(testPlayer)
                .withGameTime(40)
                .withLightLevel(2)
                .withVariable(sanRef, 99.0)
                .build();
        List<RuleEngine.RuleExecution> exec3 = engine.evaluate(List.of(rule), ctxTick40, state);
        assertEquals(0, exec3.size());

        // Tick 60: on interval, 60 - 20 = 40 >= 40 -> cooldown expired, triggers again!
        SimpleEvaluationContext ctxTick60 = SimpleEvaluationContext.builder(testPlayer)
                .withGameTime(60)
                .withLightLevel(2)
                .withVariable(sanRef, 99.0)
                .build();
        List<RuleEngine.RuleExecution> exec4 = engine.evaluate(List.of(rule), ctxTick60, state);
        assertEquals(1, exec4.size());
    }

    @Test
    void testPriorityOrdering() {
        ObserverState state = new ObserverState(testPlayer);

        RuleDefinition lowPriority = new RuleDefinition(
                RuleId.of("reality", "low"), "Low", "", 5, 1, 0, true,
                (ctx) -> true, List.of()
        );
        RuleDefinition highPriority = new RuleDefinition(
                RuleId.of("reality", "high"), "High", "", 100, 1, 0, true,
                (ctx) -> true, List.of()
        );

        SimpleEvaluationContext ctx = SimpleEvaluationContext.builder(testPlayer)
                .withGameTime(1)
                .build();

        List<RuleEngine.RuleExecution> result = engine.evaluate(List.of(lowPriority, highPriority), ctx, state);
        assertEquals(2, result.size());
        assertEquals("reality:high", result.get(0).rule().id().asString());
        assertEquals("reality:low", result.get(1).rule().id().asString());
    }

    @Test
    void testDisabledRuleSkipped() {
        ObserverState state = new ObserverState(testPlayer);
        RuleDefinition disabled = new RuleDefinition(
                RuleId.of("reality", "disabled"), "Disabled", "", 0, 1, 0, false,
                context -> true, List.of()
        );

        SimpleEvaluationContext ctx = SimpleEvaluationContext.builder(testPlayer)
                .withGameTime(20)
                .withLightLevel(0)
                .build();

        List<RuleEngine.RuleExecution> result = engine.evaluate(List.of(disabled), ctx, state);
        assertEquals(0, result.size());
    }
}
