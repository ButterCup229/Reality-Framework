package com.reality.neoforge.collision;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@DisplayName("ServerCollisionValidator Unit Tests")
class ServerCollisionValidatorTest {

    @Test
    @DisplayName("validatePlayer gracefully handles null player")
    void testValidatePlayerWithNullPlayer() {
        assertDoesNotThrow(() -> ServerCollisionValidator.validatePlayer(null));
    }
}
