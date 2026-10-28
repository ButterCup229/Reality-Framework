package com.reality.neoforge.client.ui.player;

import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlayerPanelModelTest {
    @Test void statusSearchUsesOnlyAuthorVisibleNameAndDescriptionNotInternalKey(){
        var row=new com.reality.core.creator.effect.CanvasStatusDisplay("secret-internal-id","buff","力量","允许交互","item:minecraft:apple",20,0);
        assertEquals(List.of(row),PlayerPanelModel.statuses(List.of(row),"力量"));assertEquals(List.of(row),PlayerPanelModel.statuses(List.of(row),"交互"));assertTrue(PlayerPanelModel.statuses(List.of(row),"secret-internal-id").isEmpty());
    }
    @Test void hiddenDefinitionsCannotBeSearchedOrDisplayedButTheirValuesRemainReadable() {
        var visible = def("shown", VariableDomain.PLAYER);
        var hidden = def("secret", VariableDomain.PLAYER).withPlayerVisible(false);
        var cache = new com.reality.neoforge.client.state.ClientObserverStateCache();
        var player = UUID.randomUUID();
        cache.applySnapshot(player, player, Map.of(visible.id(), 12d, hidden.id(), 50d));
        assertEquals(List.of(visible), PlayerPanelModel.visible(List.of(visible, hidden), cache.getSnapshot(), ""));
        assertTrue(PlayerPanelModel.visible(List.of(visible, hidden), cache.getSnapshot(), "secret").isEmpty());
        assertFalse(PlayerPanelModel.canDisplay(hidden));
        assertFalse(PlayerPanelModel.canDisplay(null));
        assertEquals(50d, cache.getRaw(hidden.id()).orElseThrow());
        cache.applyUpdate(player, player, hidden.id(), 18d);
        assertEquals(18d, cache.getRaw(hidden.id()).orElseThrow());
        assertEquals(List.of(hidden.withPlayerVisible(true)), PlayerPanelModel.visible(List.of(hidden.withPlayerVisible(true)), cache.getSnapshot(), ""));
    }

    @Test void hidingAnAlreadyPinnedValueSuppressesDisplayWithoutDeletingPreference() {
        var pinned = DefaultVariables.SAN;
        var config = new com.reality.neoforge.client.ui.hud.ClientHudConfig();
        config.setPinned(pinned.id(), true);
        assertTrue(config.isPinned(pinned.id()));
        assertFalse(PlayerPanelModel.canDisplay(pinned.withPlayerVisible(false)));
        assertTrue(config.isPinned(pinned.id()));
        assertTrue(PlayerPanelModel.canDisplay(pinned.withPlayerVisible(true)));
        assertFalse(PlayerPanelModel.canDisplay(def("world", VariableDomain.WORLD)));
    }
    private VariableDefinition def(String id,VariableDomain domain){return new VariableDefinition(VariableId.parse("test:"+id),id,VariableType.FLOAT,0,0,0,"",domain,false,false);}
    @Test void onlyOwnedPlayerValuesIncludingZeroAppear(){
        var a=def("owned",VariableDomain.PLAYER);var b=def("missing",VariableDomain.PLAYER);var c=def("world",VariableDomain.WORLD);var d=def("legacy",VariableDomain.LEGACY);
        var all=List.of(a,b,c,d);var owned=Map.of(a.id(),0d,c.id(),9d);
        assertEquals(List.of(a),PlayerPanelModel.visible(all,owned,""));
        assertEquals(List.of(a),PlayerPanelModel.visible(all,owned,"OWN"));
        assertTrue(PlayerPanelModel.visible(all,Map.of(),"").isEmpty());
    }
}
