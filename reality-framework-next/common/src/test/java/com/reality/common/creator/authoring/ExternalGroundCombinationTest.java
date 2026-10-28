package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.content.ItemBlueprint;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalGroundCombinationTest {
    static JsonObject document(){
        var doc=ExternalGroundDelayTest.document();var t=node(ExternalGroundCompilerTest.ground(doc),"trigger");
        t.add("events",JsonParser.parseString("[\"tick\",\"tick\"]"));t.addProperty("eventMode","ordered");return doc;
    }
    @Test void twoGroundPeriodsShareTheOriginalItemAndCanDelay(){
        var doc=document();var before=doc.deepCopy();var item=item(doc);var p=item.events().getLast();
        assertTrue(item.automaticAllowed(p,ItemBlueprint.Form.GROUND));assertFalse(item.automaticAllowed(p,ItemBlueprint.Form.HELD));
        assertTrue(p.periodicCombination());assertEquals(7,p.schedule().interval());assertEquals(11,p.delay().timer().duration());
        var first=p.combination().stepClock(7,"tick7",null);assertFalse(first.fire());
        assertFalse(p.combination().stepClock(7,"tick7",first.next()).fire());assertTrue(p.combination().stepClock(14,"tick14",first.next()).fire());
        assertEquals(before,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void groundCannotHideAHeldActionInALaterCombinationMember(){
        var doc=document();var t=node(ExternalGroundCompilerTest.ground(doc),"trigger");t.add("events",JsonParser.parseString("[\"tick\",\"eat\"]"));
        assertThrows(IllegalArgumentException.class,()->item(doc));
        t.add("events",JsonParser.parseString("[\"tick\",\"tick\"]"));
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"player.sanity\",\"domain\":\"player\",\"initial\":0}"));
        var output=node(ExternalGroundCompilerTest.ground(doc),"effect");output.addProperty("target","actor");output.addProperty("ref","player.sanity");
        var def=item(doc);assertFalse(def.automaticAllowed(def.events().getLast(),ItemBlueprint.Form.GROUND),"no borrowed thrower or later holder");
    }
    @Test void oldEnvelopesCannotSmuggleGroundAccumulation(){
        var doc=document();var def=item(doc);var hash=ItemDefinitionSnapshotStore.fingerprint(def);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(37,List.of(def)));
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(15,hash,def.id(),def));
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(15,def.id(),hash,"direct",doc));
        assertDoesNotThrow(()->ItemAuthoringSourceStore.create(def.id(),doc,"direct",def));
    }
}
