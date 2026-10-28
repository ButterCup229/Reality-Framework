package com.reality.common.creator.content;

import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.CardGraph;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemEffectOwnershipTest {
    private CardGraph owned(){var g=CardGraph.create();return new CardGraph(g.id(),"效果",EventType.ON_EAT_COMPLETE,ItemBlueprint.create().eventKey(),false,g.nodes(),g.edges());}
    @Test void existingBindingHasImplicitOwnership(){var g=owned();assertTrue(g.itemOwner().isPresent());var restored=CreatorWorkspaceStore.JSON.fromJson(CreatorWorkspaceStore.JSON.toJson(g),CardGraph.class);assertEquals(g.itemOwner(),restored.itemOwner());}
    @Test void changingEventDoesNotBroadenToAllItems(){var g=owned();var changed=g.withTrigger(EventType.ON_USE_COMPLETE);assertEquals(g.itemOwner(),changed.itemOwner());assertEquals(g.match(),changed.match());}
    @Test void itemCannotBeChangedToUnrelatedEvent(){assertThrows(IllegalArgumentException.class,()->owned().withTrigger(EventType.PLAYER_JOIN));}
    @Test void serverPolicyRejectsChangingOwner(){var g=owned();assertThrows(IllegalArgumentException.class,()->owned().requireSameItemOwner(g));assertThrows(IllegalArgumentException.class,()->CardGraph.create().requireSameItemOwner(g));assertDoesNotThrow(()->g.withTrigger(EventType.ON_USE_COMPLETE).requireSameItemOwner(g));}
    @Test void oldPublicRulesRemainReadable(){assertTrue(CardGraph.create().itemOwner().isEmpty());assertDoesNotThrow(()->CardGraph.create().validate(id->Optional.empty()));}
    @Test void effectDoesNotMatchOtherItemsEvenWithSameAppearance(){var g=owned();var enabled=new CardGraph(g.id(),g.name(),g.trigger(),g.match(),true,g.nodes(),g.edges());assertTrue(enabled.matches(g.trigger(),g.match()));assertFalse(enabled.matches(g.trigger(),ItemBlueprint.create().eventKey()));}
    @Test void invalidOwnerBindingFailsClosed(){var g=CardGraph.create();var bad=new CardGraph(g.id(),g.name(),g.trigger(),"reality:crafted/broken",false,g.nodes(),g.edges());assertThrows(IllegalArgumentException.class,bad::itemOwner);}
}
