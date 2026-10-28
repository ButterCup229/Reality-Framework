package com.reality.neoforge.client.state;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ObserverPresenceTest {
    @Test void absentZeroAndRemovedAreDifferentStates() {
        var cache = ClientObserverStateCache.getInstance();
        cache.clear();
        var count = new AtomicInteger();
        ClientObserverStateCache.VariableChangeListener listener = (id, old, value) -> count.incrementAndGet();
        cache.addListener(listener);
        try {
            UUID player = UUID.randomUUID();
            var id = VariableId.parse("test:zero");
            cache.applyUpdate(player, player, id, 0);
            assertEquals(1, count.get());
            cache.applyUpdate(player, player, id, 0);
            assertEquals(1, count.get());
            cache.applySnapshot(player, player, Map.of());
            assertEquals(2, count.get());
            assertTrue(cache.getRaw(id).isEmpty());
            cache.applySnapshot(player, player, Map.of(id, 0.0));
            assertEquals(3, count.get());
        } finally { cache.removeListener(listener); cache.clear(); }
    }
}
