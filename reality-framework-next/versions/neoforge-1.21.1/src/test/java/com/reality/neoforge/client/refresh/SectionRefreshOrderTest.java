package com.reality.neoforge.client.refresh;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import java.util.AbstractCollection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SectionRefreshOrderTest {
    @Test void fartherVisibleSectionBeatsNearerOffscreenOneExceptFairnessSlot() {
        var oldest = SectionPos.of(200, 4, 0);
        var near = SectionPos.of(1, 4, 0);
        var visible = SectionPos.of(10, 4, 0);
        var input = List.of(oldest, near, visible);
        var view = new SectionRefreshOrder.View(8, 72, 8, visible::equals);
        assertEquals(List.of(visible), SectionRefreshOrder.select(input, Set.of(), 1, 1, view, false));
        assertEquals(List.of(oldest, visible), SectionRefreshOrder.select(input, Set.of(), 2, 1, view, false));
        assertEquals(List.of(oldest, near, visible), input);
    }

    @Test void mixedAndOffscreenOnlyBatchesRespectBothBudgets() {
        var input = java.util.stream.IntStream.range(1, 40).mapToObj(i -> SectionPos.of(i, 4, 0)).toList();
        var view = new SectionRefreshOrder.View(8, 72, 8, section -> section.x() >= 30);
        var selected = SectionRefreshOrder.select(input, Set.of(), 16, 4, view, false);
        assertEquals(14, selected.size(), "10 foreground + 4 background, not 16 plus 4");
        assertEquals(4, selected.stream().filter(s -> s.x() < 30).count());
        var offscreen = new SectionRefreshOrder.View(8, 72, 8, section -> false);
        assertEquals(4, SectionRefreshOrder.select(input, Set.of(), 16, 4, offscreen, false).size());
        assertEquals(2, SectionRefreshOrder.select(input, Set.of(), 2, 64, offscreen, false).size());
        assertEquals(1, SectionRefreshOrder.select(input, Set.of(), 16, 0, offscreen, false).size(),
                "even an invalid caller budget cannot starve old work");
    }

    @Test void unknownVisibilityKeepsDistanceScheduleAndFullConfiguredBudget() {
        var input = java.util.stream.IntStream.range(1, 40).mapToObj(i -> SectionPos.of(i, 4, 0)).toList();
        var view = new SectionRefreshOrder.View(8, 72, 8);
        assertEquals(16, SectionRefreshOrder.select(input, Set.of(), 16, 1, view, false).size());
    }

    @Test void currentCameraSectionStaysForegroundIncludingNegativeCoordinates() {
        var cameraSection = SectionPos.of(-2, -1, -1);
        var view = new SectionRefreshOrder.View(-24, -8, -8, ignored -> false);
        assertTrue(view.visible(cameraSection));
        assertFalse(view.visible(SectionPos.of(-1, -1, -1)));
    }

    @Test void turningReordersOnlyPendingWorkAndWaitingVisibleMeshCannotMonopolizeSlots() {
        var left = SectionPos.of(-2, 4, 0);
        var right = SectionPos.of(1, 4, 0);
        var input = List.of(left, right);
        var leftView = new SectionRefreshOrder.View(0, 72, 8, left::equals);
        var rightView = new SectionRefreshOrder.View(0, 72, 8, right::equals);
        assertEquals(List.of(left), SectionRefreshOrder.select(input, Set.of(), 1, 1, leftView, false));
        assertEquals(List.of(right), SectionRefreshOrder.select(input, Set.of(), 1, 1, rightView, false));
        assertEquals(List.of(right), SectionRefreshOrder.select(input, Set.of(left), 1, 1, leftView, false));
        assertEquals(List.of(left), SectionRefreshOrder.select(input, Set.of(left), 1, 1, leftView, true));
    }

    @Test void visibilityIsEvaluatedOncePerBoundedCandidateNotOnEveryComparison() {
        var calls = new java.util.HashMap<SectionPos, Integer>();
        var input = java.util.stream.IntStream.range(1, 10_001).mapToObj(i -> SectionPos.of(i, 4, 0)).toList();
        var view = new SectionRefreshOrder.View(8, 72, 8, section -> {
            calls.merge(section, 1, Integer::sum);
            return (section.x() & 1) == 0;
        });
        assertEquals(64, SectionRefreshOrder.select(input, Set.of(), 64, 4, view, false).size());
        assertEquals(128, calls.size());
        assertTrue(calls.values().stream().allMatch(value -> value == 1));
    }

    @Test void cameraDistanceUsesBlockCoordinatesIncludingNegativeSections() {
        var view = new SectionRefreshOrder.View(-24, 72, 8);
        assertEquals(0, view.distanceSquared(SectionPos.of(-2, 4, 0)));
        assertEquals(256, view.distanceSquared(SectionPos.of(-1, 4, 0)));
        assertEquals(256, view.distanceSquared(SectionPos.of(-2, 5, 0)));
    }

    @Test void reservesOldestThenUsesCurrentCameraRatherThanOldEnqueueOrder() {
        var oldest = SectionPos.of(100, 4, 0);
        var near = SectionPos.of(0, 4, 0);
        var middle = SectionPos.of(10, 4, 0);
        var input = List.of(oldest, middle, near);
        assertEquals(List.of(oldest, near), SectionRefreshOrder.select(input, Set.of(), 2,
                new SectionRefreshOrder.View(8, 72, 8), false));
        assertEquals(List.of(oldest, middle), SectionRefreshOrder.select(input, Set.of(), 2,
                new SectionRefreshOrder.View(168, 72, 8), false));
        assertEquals(List.of(oldest, middle, near), input, "selection never mutates membership");
    }

    @Test void waitingNearestDoesNotConsumeAllPrioritySlots() {
        var waiting = SectionPos.of(0, 4, 0);
        var ready = SectionPos.of(10, 4, 0);
        assertEquals(List.of(ready), SectionRefreshOrder.select(List.of(waiting, ready), Set.of(waiting), 1,
                new SectionRefreshOrder.View(8, 72, 8), false));
        assertEquals(List.of(waiting), SectionRefreshOrder.select(List.of(waiting, ready), Set.of(waiting), 1,
                new SectionRefreshOrder.View(8, 72, 8), true));
    }

    @Test void tiesRemainStableAndSelectionHasNoDuplicates() {
        var left = SectionPos.of(-1, 0, 0);
        var right = SectionPos.of(0, 0, 0);
        assertEquals(List.of(right, left), SectionRefreshOrder.select(List.of(right, left), Set.of(), 10,
                new SectionRefreshOrder.View(0, 8, 8), false));
    }

    @Test void lookAheadIsBoundedEvenWithMillionsOfDirtySections() {
        var input = new AbstractCollection<SectionPos>() {
            @Override public int size() { return 1_000_000; }
            @Override public Iterator<SectionPos> iterator() {
                return new Iterator<>() {
                    int reads;
                    public boolean hasNext() { return true; }
                    public SectionPos next() {
                        assertTrue(reads < SectionRefreshOrder.LOOK_AHEAD, "full queue scan");
                        return SectionPos.of(reads++, 4, 0);
                    }
                };
            }
        };
        assertEquals(4, SectionRefreshOrder.select(input, Set.of(), 4,
                new SectionRefreshOrder.View(8, 72, 8), false).size());
    }

    @Test void invalidOrZeroBudgetCannotDrainAndInvalidCameraIsRejected() {
        assertEquals(List.of(), SectionRefreshOrder.select(List.of(SectionPos.of(0, 0, 0)), Set.of(), 0,
                new SectionRefreshOrder.View(0, 0, 0), false));
        assertThrows(IllegalArgumentException.class, () -> new SectionRefreshOrder.View(Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SectionRefreshOrder.View(0, Double.POSITIVE_INFINITY, 0));
    }
}
