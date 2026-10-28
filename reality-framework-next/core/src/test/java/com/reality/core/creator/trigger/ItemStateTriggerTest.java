package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.CardGraph;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemStateTriggerTest {
    private CardGraph owned(UUID owner) {
        var g=CardGraph.create();
        return new CardGraph(g.id(),g.name(),g.trigger(),"reality:crafted/"+owner,true,g.nodes(),g.edges());
    }
    @Test void formScopeNeedsBothCorrectItemAndCorrectState() {
        UUID owner=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
        var graph=owned(owner).withItemStateScope(a.toString());
        String event="reality:crafted/"+owner;
        assertEquals(Optional.of(owner),graph.itemOwner());
        assertTrue(graph.matches(EventType.ON_USE_COMPLETE,event,a.toString()));
        assertFalse(graph.matches(EventType.ON_USE_COMPLETE,event,b.toString()));
        assertFalse(graph.matches(EventType.ON_USE_COMPLETE,"reality:crafted/"+UUID.randomUUID(),a.toString()));
        assertFalse(graph.matches(EventType.ON_EAT_COMPLETE,event,a.toString()));
        assertFalse(graph.matches(EventType.ON_USE_COMPLETE,event));
    }
    @Test void sharedLegacyAndDefaultRemainDistinct() {
        UUID owner=UUID.randomUUID();var shared=owned(owner);String event=shared.match();
        assertTrue(shared.matches(EventType.ON_USE_COMPLETE,event));
        assertTrue(shared.matches(EventType.ON_USE_COMPLETE,event,UUID.randomUUID().toString()));
        var fallback=shared.withItemStateScope("default");
        assertTrue(fallback.matches(EventType.ON_USE_COMPLETE,event,"default"));
        assertFalse(fallback.matches(EventType.ON_USE_COMPLETE,event,null));
        assertFalse(fallback.matches(EventType.ON_USE_COMPLETE,event,UUID.randomUUID().toString()));
        assertEquals(shared, fallback.withItemStateScope(null));
    }
    @Test void changingEventOrNodesPreservesScopeAndCannotChangeOwner() {
        var graph=owned(UUID.randomUUID()).withItemStateScope(UUID.randomUUID().toString());
        assertEquals(graph.itemStateScope(),graph.withTrigger(EventType.ON_EAT_COMPLETE).itemStateScope());
        graph.withItemStateScope("default").requireSameItemOwner(graph);
        assertThrows(IllegalArgumentException.class,()->owned(UUID.randomUUID()).requireSameItemOwner(graph));
        assertThrows(IllegalArgumentException.class,()->graph.withItemStateScope("broken"));
        assertThrows(IllegalArgumentException.class,()->CardGraph.create().withItemStateScope("default"));
    }
}
