package com.reality.neoforge.holder;

import com.reality.common.holder.VariableHolderService;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("NeoForgeHolderBridge Unit Tests")
class NeoForgeHolderBridgeTest {

    @Test
    @DisplayName("Holder bridge handles null inputs gracefully")
    void testNullInputs() {
        VariableHolderService service = new VariableHolderService();
        NeoForgeHolderBridge bridge = new NeoForgeHolderBridge(service);

        assertSame(service, bridge.getHolderService());
        assertNull(bridge.ofPlayer(null));
        assertNull(bridge.ofEntity(null));
        assertNull(bridge.ofItemStack(null));
    }

    @Test
    @DisplayName("ofLevel returns world holder from service")
    void testOfLevel() {
        VariableHolderService service = new VariableHolderService();
        NeoForgeHolderBridge bridge = new NeoForgeHolderBridge(service);

        VariableHolder worldHolder = bridge.ofLevel(null);
        assertNotNull(worldHolder);
        assertEquals(HolderType.WORLD, worldHolder.type());
        assertEquals("world", worldHolder.holderId());
    }

    @Test
    @DisplayName("Bridge requires non-null service")
    void testConstructorNullCheck() {
        assertThrows(NullPointerException.class, () -> new NeoForgeHolderBridge(null));
    }

}
