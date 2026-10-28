package com.reality.neoforge.client.ui.hud;

import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ClientHudConfig Tests")
class ClientHudConfigTest {
    @Test void budgetPinsArePhysicalPreferencesAndSurviveReloadWithoutBalances()throws Exception{
        var file=temp.resolve("budget-hud.json");config.load(file);String pin=new com.reality.core.creator.trigger.CanvasBudgetDisplay.Key("item",java.util.UUID.randomUUID(),"test:charge").pin();
        assertTrue(config.toggleBudgetPinned(pin));assertTrue(config.isBudgetPinned(pin));
        var restored=new ClientHudConfig();restored.load(file);assertEquals(List.of(pin),restored.getPinnedBudgets());
        String json=java.nio.file.Files.readString(file);assertFalse(json.contains("balance"));assertFalse(json.contains("capacity"));
        restored.setPinned(VariableId.parse("test:player"),true);assertTrue(restored.isBudgetPinned(pin));
        assertFalse(restored.toggleBudgetPinned(pin));assertTrue(restored.getPinnedBudgets().isEmpty());
    }
    @Test void oldPreferencesStayReadOnlyUntilFirstSaveAndKeepAnExactBackup()throws Exception{
        var file=temp.resolve("old-hud.json");String old="{\"format\":1,\"pinned\":[\"test:player\"]}";java.nio.file.Files.writeString(file,old);
        config.load(file);assertEquals(old,java.nio.file.Files.readString(file));assertTrue(config.getPinnedBudgets().isEmpty());
        String pin=new com.reality.core.creator.trigger.CanvasBudgetDisplay.Key("rule",java.util.UUID.randomUUID(),"test:charge").pin();config.toggleBudgetPinned(pin);
        assertEquals(old,java.nio.file.Files.readString(file.resolveSibling("old-hud.json.format-1.backup")));
        assertTrue(config.isPinned(VariableId.parse("test:player")));var reload=new ClientHudConfig();reload.load(file);assertTrue(reload.isBudgetPinned(pin));
    }
    @Test void invalidPinsOrChangedLegacyFilesCannotOverwriteSelections()throws Exception{
        assertThrows(RuntimeException.class,()->config.toggleBudgetPinned("arbitrary:key"));assertTrue(config.getPinnedBudgets().isEmpty());
        var file=temp.resolve("changed.json");java.nio.file.Files.writeString(file,"{\"format\":1,\"pinned\":[]}");config.load(file);
        String changed="{\"format\":1,\"pinned\":[\"test:external\"]}";java.nio.file.Files.writeString(file,changed);
        String pin=new com.reality.core.creator.trigger.CanvasBudgetDisplay.Key("rule",java.util.UUID.randomUUID(),"test:charge").pin();
        assertThrows(IllegalStateException.class,()->config.toggleBudgetPinned(pin));assertTrue(config.getPinnedBudgets().isEmpty());assertEquals(changed,java.nio.file.Files.readString(file));
    }
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path temp;

    private ClientHudConfig config;

    @BeforeEach
    void setUp() {
        config = new ClientHudConfig();
    }

    @Test
    @DisplayName("Default pins are empty")
    void testDefaultPinned() {
        assertFalse(config.isPinned(DefaultVariables.SAN.id()));
        assertFalse(config.isPinned(DefaultVariables.FEAR.id()));
        assertFalse(config.isPinned(DefaultVariables.CORRUPTION.id()));

        List<VariableId> list = config.getPinnedVariables();
        assertTrue(list.isEmpty());
    }

    @Test
    @DisplayName("togglePinned adds unpinned variable and removes pinned variable")
    void testTogglePinned() {
        VariableId manaId = VariableId.of("custom", "mana");
        assertFalse(config.isPinned(manaId));

        boolean nowPinned = config.togglePinned(manaId);
        assertTrue(nowPinned);
        assertTrue(config.isPinned(manaId));
        assertEquals(1, config.getPinnedVariables().size());

        boolean unpinned = config.togglePinned(manaId);
        assertFalse(unpinned);
        assertFalse(config.isPinned(manaId));
        assertEquals(0, config.getPinnedVariables().size());
    }

    @Test
    @DisplayName("resetToDefaults clears pins without injecting examples")
    void testResetToDefaults() {
        VariableId manaId = VariableId.of("custom", "mana");
        config.setPinned(manaId, true);
        config.setPinned(DefaultVariables.SAN.id(), false);

        assertFalse(config.isPinned(DefaultVariables.SAN.id()));
        assertTrue(config.isPinned(manaId));

        config.resetToDefaults();
        assertFalse(config.isPinned(DefaultVariables.SAN.id()));
        assertFalse(config.isPinned(DefaultVariables.FEAR.id()));
        assertFalse(config.isPinned(manaId));
    }
    @Test void pinnedSelectionSurvivesRestart() throws Exception {
        var file=temp.resolve("config/hud.json");config.load(file);var id=VariableId.parse("custom:energy");
        config.setPinned(id,true);config.setPinned(DefaultVariables.SAN.id(),false);
        var reloaded=new ClientHudConfig();reloaded.load(file);assertTrue(reloaded.isPinned(id));assertFalse(reloaded.isPinned(DefaultVariables.SAN.id()));
        assertFalse(java.nio.file.Files.readString(file).contains("value"));
    }
    @Test void explicitlyEmptySelectionSurvivesRestart() throws Exception {
        var file=temp.resolve("hud.json");config.load(file);for(var id:config.getPinnedVariables())config.setPinned(id,false);
        var reloaded=new ClientHudConfig();reloaded.load(file);assertTrue(reloaded.getPinnedVariables().isEmpty());
    }
    @Test void corruptAndFutureFilesAreNotOverwritten() throws Exception {
        for(String content:List.of("bad","null","{\"format\":99,\"pinned\":[]}","{\"format\":1,\"pinned\":[\"bad id\"]}")){
            var file=temp.resolve("hud.json");java.nio.file.Files.writeString(file,content);var loaded=new ClientHudConfig();
            assertThrows(java.io.IOException.class,()->loaded.load(file));assertThrows(IllegalStateException.class,()->loaded.setPinned(VariableId.parse("test:x"),true));assertEquals(content,java.nio.file.Files.readString(file));
        }
    }
    @Test void diskFailureRetainsPreviousSelection() throws Exception {
        var file=temp.resolve("hud.json");config.load(file);java.nio.file.Files.createDirectory(file);java.nio.file.Files.writeString(file.resolve("keep"),"keep");
        var before=config.getPinnedVariables();assertThrows(IllegalStateException.class,()->config.togglePinned(VariableId.parse("test:x")));assertEquals(before,config.getPinnedVariables());
    }
}
