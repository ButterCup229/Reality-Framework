package com.reality.neoforge.blockbreak;

import com.reality.common.blockbreak.BreakSettlementService;
import com.reality.common.drop.DropSettlementService;
import com.reality.neoforge.drop.NeoForgeDropHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("NeoForgeBreakDropSettlement Tests")
class NeoForgeBreakDropSettlementTest {

    @Test
    @DisplayName("NeoForgeBreakHandler constructor rejects null parameters")
    void testBreakHandlerConstructor() {
        assertThrows(NullPointerException.class, () -> new NeoForgeBreakHandler(null));
        NeoForgeBreakHandler handler = new NeoForgeBreakHandler(new BreakSettlementService());
        assertNotNull(handler);
    }

    @Test
    @DisplayName("NeoForgeDropHandler constructor rejects null parameters")
    void testDropHandlerConstructor() {
        assertThrows(NullPointerException.class, () -> new NeoForgeDropHandler(null));
        NeoForgeDropHandler handler = new NeoForgeDropHandler(new DropSettlementService());
        assertNotNull(handler);
    }
}
