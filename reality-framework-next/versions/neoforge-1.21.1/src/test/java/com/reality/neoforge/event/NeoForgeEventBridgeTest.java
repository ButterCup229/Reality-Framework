package com.reality.neoforge.event;

import com.reality.common.event.EventDispatcher;
import com.reality.common.holder.VariableHolderService;
import com.reality.common.scheduler.GlobalSchedulerService;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.neoforge.holder.NeoForgeHolderBridge;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("NeoForgeEventBridge Unit Tests")
class NeoForgeEventBridgeTest {

    @Test
    @DisplayName("NeoForgeEventBridge constructor rejects null parameters")
    void testConstructorNullChecks() {
        EventDispatcher dispatcher = new EventDispatcher();
        VariableHolderService holderService = new VariableHolderService();
        NeoForgeHolderBridge holderBridge = new NeoForgeHolderBridge(holderService);
        GlobalSchedulerService scheduler = new GlobalSchedulerService(dispatcher, id -> SimpleVariableHolder.player(id), SimpleVariableHolder.world());

        assertThrows(NullPointerException.class, () -> new NeoForgeEventBridge(null, scheduler, holderBridge));
        assertThrows(NullPointerException.class, () -> new NeoForgeEventBridge(dispatcher, null, holderBridge));
        assertThrows(NullPointerException.class, () -> new NeoForgeEventBridge(dispatcher, scheduler, null));
    }

    @Test
    @DisplayName("NeoForgeEventBridge successfully instantiates with valid parameters")
    void testInstantiation() {
        EventDispatcher dispatcher = new EventDispatcher();
        VariableHolderService holderService = new VariableHolderService();
        NeoForgeHolderBridge holderBridge = new NeoForgeHolderBridge(holderService);
        GlobalSchedulerService scheduler = new GlobalSchedulerService(dispatcher, id -> SimpleVariableHolder.player(id), SimpleVariableHolder.world());

        NeoForgeEventBridge bridge = new NeoForgeEventBridge(dispatcher, scheduler, holderBridge);
        assertNotNull(bridge);
    }
}
