package com.reality.core.creator.trigger;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasTimeBudgetTest {
    private static CanvasTimeBudget config(String mode, double increment, double threshold,
                                           double capacity, double cost, double initial) {
        return new CanvasTimeBudget(mode, "player", "tick", 10, increment, threshold, capacity, cost, initial);
    }
    private static void amount(String expected, CanvasTimeBudget.State state) {
        assertEquals(0, new BigDecimal(expected).compareTo(state.balance()));
    }

    @Test void pauseWhenReadyWaitsWithoutAccumulatingAndResumesAfterDebit() {
        var budget = config("pause_ready", 1, 1, 9, 1, 0);
        var full = budget.advance(budget.start(0), 12);
        amount("1", full); assertNull(full.nextTick());
        amount("1", budget.advance(full, 999));
        var use = budget.debit(full, 12);
        assertTrue(use.accepted()); amount("0", use.next()); assertEquals(22L, use.next().nextTick());
        assertFalse(budget.ready(budget.advance(use.next(), 21)));
        assertTrue(budget.ready(budget.advance(use.next(), 22)));
    }

    @Test void independentCostNeverClearsAllStoredValue() {
        var budget = config("pause_ready", 2.5, 1, 8, .25, 0);
        var first = budget.debit(budget.start(0), 10);
        amount("2.25", first.next()); assertNull(first.next().nextTick());
        var second = budget.debit(first.next(), 11);
        amount("2", second.next()); assertNull(second.next().nextTick());
    }

    @Test void fractionsAreExactAcrossSeparateObservations() {
        var budget = config("pause_ready", .1, 1, 1, .3, 0);
        var state = budget.start(0);
        for (int i = 1; i <= 10; i++) state = budget.advance(state, i * 10L);
        amount("1", state); assertTrue(budget.ready(state));
        var use = budget.debit(state, 100);
        amount(".7", use.next());
        assertEquals(130L, budget.readyAt(use.next(), 100));
        amount("1", budget.advance(use.next(), 130));
    }

    @Test void fixedClockCapsStorageButRetainsPhaseWhileFull() {
        var budget = config("fixed", 1, 1, 3, .5, 0);
        var full = budget.advance(budget.start(0), 95);
        amount("3", full); assertEquals(100L, full.nextTick());
        var use = budget.debit(full, 95);
        amount("2.5", use.next()); assertEquals(100L, use.next().nextTick());
        amount("3", budget.advance(use.next(), 100));
    }

    @Test void capacityCanHoldMultipleUsesAndInitialAmountIsConfigurable() {
        var budget = config("fixed", .2, 1, 4, 1, 3);
        var state = budget.start(50);
        for (int i = 0; i < 3; i++) { var use = budget.debit(state, 50); assertTrue(use.accepted()); state = use.next(); }
        amount("0", state); assertFalse(budget.debit(state, 50).accepted());
        assertEquals(100L, budget.readyAt(state, 50));
    }

    @Test void thresholdAndAbilityToPayAreBothRequired() {
        var budget = config("pause_ready", .5, 1, 4, 2, 0);
        assertEquals(40L, budget.readyAt(budget.start(0), 0));
        assertFalse(budget.debit(budget.start(0), 20).accepted());
        var full = budget.advance(budget.start(0), 100);
        amount("2", full); assertNull(full.nextTick());
    }

    @Test void zeroCostDoesNotReplenishOrCreateAnEventLoop() {
        var budget = config("pause_ready", 1, 1, 5, 0, 1);
        var use = budget.debit(budget.start(0), 200);
        assertTrue(use.accepted()); amount("1", use.next()); assertNull(use.next().nextTick());
    }

    @Test void longAbsenceIsOneCalculationNotBillionsOfEvents() {
        var budget = new CanvasTimeBudget("fixed", "shared", "tick", 1, .1, 1, 5, .4, 0);
        var state = budget.advance(budget.start(0), 8_000_000_000_000_000L);
        amount("5", state); assertEquals(8_000_000_000_000_001L, state.nextTick());
    }

    @Test void unitsAndActivationDoNotUseWorldDayTime() {
        var seconds = new CanvasTimeBudget("pause_ready", "player", "second", 10, 1, 1, 1, 1, 0);
        assertEquals(250L, seconds.readyAt(seconds.start(50), 50));
        var days = new CanvasTimeBudget("fixed", "shared", "day", 2, 1, 1, 1, 1, 0);
        assertEquals(48050L, days.start(50).nextTick());
    }

    @Test void backwardsTimeOrMismatchedSavedDataIsNotResetSilently() {
        var budget = config("pause_ready", 1, 1, 2, 1, 0);
        assertThrows(IllegalArgumentException.class, () -> budget.advance(budget.start(50), 49));
        assertThrows(IllegalArgumentException.class, () -> budget.validate(new CanvasTimeBudget.State(BigDecimal.valueOf(3), null, 0)));
        assertThrows(IllegalArgumentException.class, () -> budget.validate(new CanvasTimeBudget.State(BigDecimal.ZERO, null, 0)));
        assertThrows(IllegalArgumentException.class, () -> budget.validate(new CanvasTimeBudget.State(BigDecimal.ONE, 10L, 0)));
    }

    @Test void representationLimitCannotWrapToImmediateFreeRefills() {
        var budget = config("fixed", 1, 1, 1, 1, 0);
        var state = budget.start(CanvasTimeBudget.MAX_TICK - 5);
        assertNull(state.nextTick()); assertNull(budget.readyAt(state, CanvasTimeBudget.MAX_TICK));
        var tiny = config("pause_ready", Double.MIN_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, 1, 0);
        assertNull(tiny.readyAt(tiny.start(0), 0));
        assertDoesNotThrow(() -> tiny.advance(tiny.start(0), 100));
    }

    @Test void invalidNumbersAndHostilePersistedScalesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> config("fixed", Double.NaN, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> config("fixed", 0, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> config("fixed", 1, 2, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> config("fixed", 1, 1, 1, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> new CanvasTimeBudget("fixed", "player", "day", CanvasTimeBudget.MAX_TICK, 1, 1, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new CanvasTimeBudget.State(new BigDecimal("1e-1000000"), 10L, 0));
    }

    @Test void samplingInOneJumpEqualsIncrementalSampling() {
        for (String mode : new String[]{"pause_ready", "fixed"}) {
            var budget = config(mode, .13, 1.1, 2.7, .7, .2);
            var incremental = budget.start(17);
            for (int tick = 18; tick <= 451; tick++) incremental = budget.advance(incremental, tick);
            assertEquals(budget.advance(budget.start(17), 451), incremental);
        }
    }
}
