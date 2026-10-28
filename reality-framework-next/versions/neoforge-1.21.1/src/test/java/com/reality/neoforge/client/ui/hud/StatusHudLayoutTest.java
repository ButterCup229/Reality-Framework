package com.reality.neoforge.client.ui.hud;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StatusHudLayoutTest {
    @Test void badgesFollowVanillaSizeAndRightToLeftOrder(){
        var slots=StatusHudLayout.layout(480,300,53,2,4,0);
        assertEquals(4,slots.size());assertEquals(454,slots.getFirst().x());assertEquals(53,slots.getFirst().y());
        assertEquals(25,slots.get(0).x()-slots.get(1).x());assertEquals(0,slots.getFirst().index());
    }
    @Test void manyEffectsStayWithinTwoRowsAndExposeTheRest(){
        var slots=StatusHudLayout.layout(320,240,68,2,128,7);
        assertEquals(16,slots.size());assertEquals(-1,slots.getLast().index());assertEquals(120,slots.getLast().omitted());
        for(var slot:slots){assertTrue(slot.x()>=0&&slot.x()+24<=320);assertTrue(slot.y()>=68&&slot.y()+24<=118);}
    }
    @Test void serverTruncationIsShownEvenWhenLocalRowsAreFew(){
        var slots=StatusHudLayout.layout(480,300,1,2,2,3);
        assertEquals(3,slots.size());assertEquals(3,slots.getLast().omitted());
    }
    @Test void shortInventoryTopSpaceUsesOnlyOneRow(){
        var slots=StatusHudLayout.layout(320,37,1,1,12,0);
        assertEquals(8,slots.size());assertEquals(5,slots.getLast().omitted());
        for(var slot:slots)assertTrue(slot.y()+24<=37);
    }
    @Test void absentSpaceOrEffectsNeverCreatesPhantomBadges(){
        assertTrue(StatusHudLayout.layout(480,300,1,2,0,0).isEmpty());
        assertTrue(StatusHudLayout.layout(20,240,1,2,1,0).isEmpty());
        assertTrue(StatusHudLayout.layout(480,20,1,2,1,0).isEmpty());
        assertTrue(StatusHudLayout.layout(480,300,1,0,1,0).isEmpty());
    }
    @Test void hoverUsesExactBadgeBounds(){
        var slot=StatusHudLayout.layout(480,300,1,2,1,0).getFirst();
        assertTrue(slot.contains(slot.x(),slot.y()));assertTrue(slot.contains(slot.x()+23.99,slot.y()+23.99));
        assertFalse(slot.contains(slot.x()+24,slot.y()));assertFalse(slot.contains(slot.x(),slot.y()-1));
    }
    @Test void exactFitAndExtremeOmittedCountStayValid(){
        assertEquals(1,StatusHudLayout.layout(26,25,1,1,1,0).size());
        var slots=StatusHudLayout.layout(320,240,1,2,128,Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE,slots.getLast().omitted());
    }
    @Test void inventoryBadgesDoNotEnterEitherItemBrowserSidebar(){
        var slots=StatusHudLayout.layoutInBounds(153,1,329,65,1,12,0);
        assertEquals(7,slots.size());assertEquals(6,slots.getLast().omitted());
        for(var slot:slots){assertTrue(slot.x()>=153&&slot.x()+24<=329);assertTrue(slot.y()>=1&&slot.y()+24<=65);}
        var shifted=StatusHudLayout.layoutInBounds(230,1,406,65,1,12,0);
        assertEquals(77,shifted.getFirst().x()-slots.getFirst().x());
    }
    @Test void emptyContainerStripAndExactBoundedFitAreHandled(){
        assertTrue(StatusHudLayout.layoutInBounds(20,1,20,65,1,4,0).isEmpty());
        assertTrue(StatusHudLayout.layoutInBounds(20,1,196,24,1,4,0).isEmpty());
        var slots=StatusHudLayout.layoutInBounds(20,1,46,25,1,1,0);
        assertEquals(1,slots.size());assertEquals(20,slots.getFirst().x());assertEquals(1,slots.getFirst().y());
    }
}
