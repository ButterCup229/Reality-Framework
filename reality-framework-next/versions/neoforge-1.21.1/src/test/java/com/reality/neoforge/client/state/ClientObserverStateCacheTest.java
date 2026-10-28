package com.reality.neoforge.client.state;

import com.reality.core.variable.DefaultVariables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ClientObserverStateCache Tests")
class ClientObserverStateCacheTest {

    private ClientObserverStateCache cache;
    private UUID playerA;
    private UUID playerB;

    @BeforeEach
    void setUp() {
        cache = ClientObserverStateCache.getInstance();
        cache.clear();
        playerA = UUID.randomUUID();
        playerB = UUID.randomUUID();
    }

    @Test
    @DisplayName("Initial snapshot populates observer state and reflects custom values")
    void testInitialSnapshotApplied() {
        assertEquals(100.0, cache.get(DefaultVariables.SAN));

        assertTrue(cache.applySnapshot(playerA, playerA, Map.of(
                DefaultVariables.SAN.id(), 65.0,
                DefaultVariables.FEAR.id(), 4.5
        )));

        assertEquals(playerA, cache.getObservedPlayerId());
        assertEquals(65.0, cache.get(DefaultVariables.SAN));
        assertEquals(4.5, cache.get(DefaultVariables.FEAR));
        assertEquals(0.0, cache.get(DefaultVariables.CORRUPTION)); // default fallback
    }

    @Test
    @DisplayName("Incremental update accurately updates single variable")
    void testIncrementalUpdateUpdatesCache() {
        assertTrue(cache.applySnapshot(playerA, playerA, Map.of(DefaultVariables.SAN.id(), 80.0)));
        assertEquals(80.0, cache.get(DefaultVariables.SAN));

        assertTrue(cache.applyUpdate(playerA, playerA, DefaultVariables.SAN.id(), 75.0));
        assertEquals(75.0, cache.get(DefaultVariables.SAN));
    }

    @Test
    @DisplayName("Updates for a different player UUID are strictly ignored to prevent A/B cross-pollution")
    void testUpdatesForDifferentPlayerIgnored() {
        assertTrue(cache.applySnapshot(playerA, playerA, Map.of(DefaultVariables.SAN.id(), 30.0)));
        assertEquals(playerA, cache.getObservedPlayerId());
        assertEquals(30.0, cache.get(DefaultVariables.SAN));

        // Packet arrived intended for Player B
        assertFalse(cache.applyUpdate(playerA, playerB, DefaultVariables.SAN.id(), 99.0));
        assertFalse(cache.applySnapshot(playerA, playerB, Map.of(DefaultVariables.SAN.id(), 10.0)));

        // Player A's cache must remain intact at 30.0
        assertEquals(30.0, cache.get(DefaultVariables.SAN));
        assertEquals(playerA, cache.getObservedPlayerId());
    }

    @Test
    @DisplayName("Cache clears completely on disconnect and accepts clean reconnect snapshot")
    void testReconnectSnapshot() {
        assertTrue(cache.applySnapshot(playerA, playerA, Map.of(DefaultVariables.SAN.id(), 20.0)));
        assertEquals(20.0, cache.get(DefaultVariables.SAN));

        // Player disconnects
        cache.clear();
        assertNull(cache.getObservedPlayerId());
        assertEquals(100.0, cache.get(DefaultVariables.SAN)); // default

        // Reconnect snapshot
        assertTrue(cache.applySnapshot(playerA, playerA, Map.of(DefaultVariables.SAN.id(), 100.0)));
        assertEquals(100.0, cache.get(DefaultVariables.SAN));
        assertEquals(playerA, cache.getObservedPlayerId());
    }

    @Test
    @DisplayName("A foreign packet received before the local snapshot cannot claim the cache")
    void testForeignPacketCannotClaimUninitializedCache() {
        assertFalse(cache.applySnapshot(playerA, playerB, Map.of(DefaultVariables.SAN.id(), 10.0)));
        assertNull(cache.getObservedPlayerId());
        assertEquals(100.0, cache.get(DefaultVariables.SAN));

        assertTrue(cache.applySnapshot(playerA, playerA, Map.of(DefaultVariables.SAN.id(), 60.0)));
        assertEquals(playerA, cache.getObservedPlayerId());
        assertEquals(60.0, cache.get(DefaultVariables.SAN));
    }

    @Test
    @DisplayName("Client cache rejects malformed values before accepting a server payload")
    void testCacheRejectsMalformedValues() {
        assertThrows(IllegalArgumentException.class, () ->
                cache.applySnapshot(playerA, playerA, Map.of(DefaultVariables.SAN.id(), Double.NaN))
        );
        assertThrows(IllegalArgumentException.class, () ->
                cache.applyUpdate(playerA, playerA, DefaultVariables.SAN.id(), Double.POSITIVE_INFINITY)
        );
    }
    @Test void removalOfZeroNotifiesConditionsAndRejectsOtherPlayer(){
        var id=DefaultVariables.SAN.id();cache.applySnapshot(playerA,playerA,Map.of(id,0d));
        var changes=new java.util.concurrent.atomic.AtomicInteger();
        ClientObserverStateCache.VariableChangeListener listener=(key,oldValue,newValue)->{assertEquals(id,key);assertTrue(cache.getRaw(id).isEmpty());changes.incrementAndGet();};
        cache.addListener(listener);
        try{assertFalse(cache.applyRemoval(playerA,playerB,id));assertTrue(cache.getRaw(id).isPresent());assertTrue(cache.applyRemoval(playerA,playerA,id));assertEquals(1,changes.get());cache.applyRemoval(playerA,playerA,id);assertEquals(1,changes.get());}
        finally{cache.removeListener(listener);}
    }
}
