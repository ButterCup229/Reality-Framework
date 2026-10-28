package com.reality.core.rule.condition;

import com.reality.core.id.VariableId;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConditionEvaluationTest {

    private final UUID testPlayer = UUID.randomUUID();
    private final VariableReference sanRef = VariableReference.player(VariableId.parse("reality:san"));
    private final VariableReference fearRef = VariableReference.player(VariableId.parse("reality:fear"));

    @Test
    void testComparisonCondition() {
        ComparisonCondition condLessThan = new ComparisonCondition(sanRef, ComparisonOperator.LESS_THAN, 50.0);

        SimpleEvaluationContext contextLow = SimpleEvaluationContext.builder(testPlayer)
                .withVariable(sanRef, 30.0)
                .build();
        assertTrue(condLessThan.evaluate(contextLow));

        SimpleEvaluationContext contextHigh = SimpleEvaluationContext.builder(testPlayer)
                .withVariable(sanRef, 80.0)
                .build();
        assertFalse(condLessThan.evaluate(contextHigh));

        SimpleEvaluationContext contextMissing = SimpleEvaluationContext.builder(testPlayer).build();
        assertFalse(condLessThan.evaluate(contextMissing));
    }

    @Test
    void testEnvironmentCondition() {
        EnvironmentCondition condDarkness = EnvironmentCondition.inDarkness();

        SimpleEvaluationContext darkContext = SimpleEvaluationContext.builder(testPlayer)
                .withLightLevel(2)
                .build();
        assertTrue(condDarkness.evaluate(darkContext));

        SimpleEvaluationContext brightContext = SimpleEvaluationContext.builder(testPlayer)
                .withLightLevel(12)
                .build();
        assertFalse(condDarkness.evaluate(brightContext));
    }

    @Test
    void testCompositeConditions() {
        Condition lowSan = new ComparisonCondition(sanRef, ComparisonOperator.LESS_THAN_OR_EQUAL, 25.0);
        Condition highFear = new ComparisonCondition(fearRef, ComparisonOperator.GREATER_THAN_OR_EQUAL, 75.0);

        Condition andCond = lowSan.and(highFear);
        Condition orCond = lowSan.or(highFear);
        Condition notCond = lowSan.negate();

        SimpleEvaluationContext matchingBoth = SimpleEvaluationContext.builder(testPlayer)
                .withVariable(sanRef, 20.0)
                .withVariable(fearRef, 80.0)
                .build();

        assertTrue(andCond.evaluate(matchingBoth));
        assertTrue(orCond.evaluate(matchingBoth));
        assertFalse(notCond.evaluate(matchingBoth));

        SimpleEvaluationContext matchingOnlySan = SimpleEvaluationContext.builder(testPlayer)
                .withVariable(sanRef, 20.0)
                .withVariable(fearRef, 30.0)
                .build();

        assertFalse(andCond.evaluate(matchingOnlySan));
        assertTrue(orCond.evaluate(matchingOnlySan));
        assertFalse(notCond.evaluate(matchingOnlySan));

        SimpleEvaluationContext matchingNeither = SimpleEvaluationContext.builder(testPlayer)
                .withVariable(sanRef, 90.0)
                .withVariable(fearRef, 10.0)
                .build();

        assertFalse(andCond.evaluate(matchingNeither));
        assertFalse(orCond.evaluate(matchingNeither));
        assertTrue(notCond.evaluate(matchingNeither));
    }

    @Test
    void testHasAndNotHasVariableConditions() {
        HasVariableCondition hasSan = new HasVariableCondition(sanRef);
        NotHasVariableCondition notHasSan = new NotHasVariableCondition(sanRef);

        SimpleEvaluationContext contextPresent = SimpleEvaluationContext.builder(testPlayer)
                .withVariable(sanRef, 0.0) // even 0.0 means variable is present
                .build();
        assertTrue(hasSan.evaluate(contextPresent));
        assertFalse(notHasSan.evaluate(contextPresent));

        SimpleEvaluationContext contextAbsent = SimpleEvaluationContext.builder(testPlayer).build();
        assertFalse(hasSan.evaluate(contextAbsent));
        assertTrue(notHasSan.evaluate(contextAbsent));
    }

    @Test
    void testPlayerIdentityCondition() {
        UUID steve = UUID.randomUUID();
        UUID alex = UUID.randomUUID();

        PlayerIdentityCondition isSteve = PlayerIdentityCondition.isPlayer(steve);
        PlayerIdentityCondition isNotSteve = PlayerIdentityCondition.isNotPlayer(steve);

        SimpleEvaluationContext steveContext = SimpleEvaluationContext.builder(steve).build();
        SimpleEvaluationContext alexContext = SimpleEvaluationContext.builder(alex).build();

        assertTrue(isSteve.evaluate(steveContext));
        assertFalse(isSteve.evaluate(alexContext));

        assertFalse(isNotSteve.evaluate(steveContext));
        assertTrue(isNotSteve.evaluate(alexContext));
    }
}