package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TickWorkBudgetTest {
    @Test void frameCallbacksSpendTheSameTickOnce() {
        var budget = new TickWorkBudget();
        for (int configured : new int[]{16, 32, 64, 128}) {
            budget.begin(configured, configured);
            for (int frame = 0; frame < 4; frame++) {
                budget.begin(configured, configured * 2);
                budget.spend(configured / 4);
            }
            assertEquals(0, budget.sections());
        }
    }

    @Test void aNewTickPicksUpTheNewSetting() {
        var budget = new TickWorkBudget();
        budget.begin(5, 32);
        budget.spend(16);
        budget.begin(5, 0);
        assertEquals(16, budget.sections());
        budget.begin(6, 0);
        budget.spend(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, budget.sections());
        budget.begin(7, Integer.MAX_VALUE);
        budget.spend(1);
        assertEquals(Integer.MAX_VALUE - 1, budget.sections());
    }

    @Test void noWorkDoesNotUseAnAllowanceAndOverrunsCannotGoNegative() {
        var budget = new TickWorkBudget();
        budget.begin(1, 16);
        budget.spend(0);
        assertEquals(16, budget.sections());
        budget.spend(17);
        assertEquals(0, budget.sections());
    }

    @Test void changingWorldRevokesThePreviousTick() {
        var budget = new TickWorkBudget();
        budget.begin(2, 0);
        budget.clear();
        assertFalse(budget.opened(2));
        assertEquals(0, budget.sections());
        budget.begin(2, 16);
        assertTrue(budget.opened(2));
        assertEquals(16, budget.sections());
    }

    @Test void slowFramesLateArrivalsAndRepeatedCallbacksShareOneConfiguredTick() {
        var budget = new TickWorkBudget();
        budget.begin(1, 128);
        assertEquals(32, budget.sectionsForFrame(0, .25f));
        budget.spend(12);
        assertEquals(20, budget.sectionsForFrame(0, .25f));
        assertEquals(52, budget.sectionsForFrame(.25f, .25f));
        budget.spend(52);
        assertEquals(0, budget.sectionsForFrame(.25f, .25f));
        assertEquals(64, budget.sectionsForFrame(.75f, .25f));
        budget.spend(64);
        assertEquals(0, budget.sectionsForFrame(.9f, 1.5f));
        budget.begin(2, 128);
        assertEquals(128, budget.sectionsForFrame(.1f, 1.5f));
        budget.begin(3, 0);
        assertEquals(Integer.MAX_VALUE, budget.sectionsForFrame(0, .01f));
    }
}
