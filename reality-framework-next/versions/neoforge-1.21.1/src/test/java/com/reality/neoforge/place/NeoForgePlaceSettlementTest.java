package com.reality.neoforge.place;

import com.reality.common.place.PlaceSettlementService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("NeoForgePlaceSettlement Tests")
class NeoForgePlaceSettlementTest {

    @Test
    @DisplayName("NeoForgePlaceHandler constructor rejects null parameters")
    void testPlaceHandlerConstructor() {
        assertThrows(NullPointerException.class, () -> new NeoForgePlaceHandler(null));
        NeoForgePlaceHandler handler = new NeoForgePlaceHandler(new PlaceSettlementService());
        assertNotNull(handler);
    }
}
