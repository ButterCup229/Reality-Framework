package com.reality.common.playerstate;

import com.reality.common.storage.JsonPlayerStateStorage;
import com.reality.common.variable.DefaultVariableRegistry;
import com.reality.common.variable.VariableRegistry;
import com.reality.core.variable.DefaultVariables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PlayerStateService Tests")
class PlayerStateServiceTest {

    @TempDir
    Path tempDir;

    private JsonPlayerStateStorage storage;
    private VariableRegistry registry;
    private PlayerStateService service;

    @BeforeEach
    void setUp() {
        Path playersDir = tempDir.resolve("players");
        storage = new JsonPlayerStateStorage(playersDir);
        registry = new DefaultVariableRegistry(true);
        service = new PlayerStateService(storage, registry);
    }

    @Test
    @DisplayName("Lifecycle: getOrCreate, mutate, save, unload, and reload")
    void testPlayerLifecycleGetOrCreateSaveUnloadReload() throws Exception {
        UUID playerId = UUID.randomUUID();

        // 1. Initial creation
        PlayerVariableState state = service.getOrCreate(playerId);
        assertNotNull(state);
        assertEquals(playerId, state.getPlayerId());
        assertTrue(service.get(playerId).isPresent());
        assertEquals(100.0, state.get(DefaultVariables.SAN));

        // 2. Mutation
        state.set(DefaultVariables.SAN, 65.0);
        assertTrue(state.isDirty());

        // 3. Save
        service.save(playerId);
        assertFalse(state.isDirty());
        assertTrue(storage.exists(playerId));

        // 4. Unload
        service.unload(playerId);
        assertTrue(service.get(playerId).isEmpty());
        assertFalse(service.getActivePlayerIds().contains(playerId));

        // 5. Reload from storage
        PlayerVariableState reloaded = service.getOrCreate(playerId);
        assertEquals(65.0, reloaded.get(DefaultVariables.SAN));
        assertTrue(service.get(playerId).isPresent());
    }

    @Test
    @DisplayName("saveAll persists all dirty active player states and resets dirty flags")
    void testSaveAllPersistsAllDirtyStates() throws Exception {
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        PlayerVariableState stateA = service.getOrCreate(playerA);
        PlayerVariableState stateB = service.getOrCreate(playerB);

        stateA.set(DefaultVariables.SAN, 20.0);
        stateB.set(DefaultVariables.SAN, 80.0);
        stateB.set(DefaultVariables.FEAR, 5.0);

        assertTrue(stateA.isDirty());
        assertTrue(stateB.isDirty());

        service.saveAll();

        assertFalse(stateA.isDirty());
        assertFalse(stateB.isDirty());
        assertTrue(storage.exists(playerA));
        assertTrue(storage.exists(playerB));

        // Direct storage verification
        PlayerVariableState diskA = storage.load(playerA, registry);
        PlayerVariableState diskB = storage.load(playerB, registry);

        assertEquals(20.0, diskA.get(DefaultVariables.SAN));
        assertEquals(80.0, diskB.get(DefaultVariables.SAN));
        assertEquals(5.0, diskB.get(DefaultVariables.FEAR));
    }

    @Test
    @DisplayName("unload automatically persists dirty changes before evicting")
    void testUnloadSavesDirtyStateBeforeEviction() throws Exception {
        UUID player = UUID.randomUUID();
        PlayerVariableState state = service.getOrCreate(player);
        state.set(DefaultVariables.SAN, 35.0);
        assertTrue(state.isDirty());

        service.unload(player);
        assertTrue(service.get(player).isEmpty());

        // File on disk must reflect dirty state that was flushed during unload
        assertTrue(storage.exists(player));
        PlayerVariableState diskState = storage.load(player, registry);
        assertEquals(35.0, diskState.get(DefaultVariables.SAN));
    }

    @Test
    @DisplayName("unloadAll persists all dirty states and clears cache")
    void testUnloadAllFlushesAllStates() throws Exception {
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        PlayerVariableState stateA = service.getOrCreate(playerA);
        PlayerVariableState stateB = service.getOrCreate(playerB);

        stateA.set(DefaultVariables.SAN, 10.0);
        stateB.set(DefaultVariables.SAN, 90.0);

        assertEquals(2, service.getActivePlayerIds().size());

        service.unloadAll();

        assertEquals(0, service.getActivePlayerIds().size());
        assertTrue(service.getActiveStates().isEmpty());

        // States persisted on disk
        assertEquals(10.0, storage.load(playerA, registry).get(DefaultVariables.SAN));
        assertEquals(90.0, storage.load(playerB, registry).get(DefaultVariables.SAN));
    }
}
