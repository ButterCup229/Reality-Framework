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

class ExternalGroundDelayTest {
    static JsonObject document(){
        var d=ExternalGroundCompilerTest.document();var trigger=node(ExternalGroundCompilerTest.ground(d),"trigger");
        trigger.addProperty("ticks",7);trigger.add("mounts",JsonParser.parseString("""
            {"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":11,"exit":"continue"},
            "window":{"enabled":true,"startTick":22000,"endTick":2000}}
            """));return d;
    }
    @Test void groundWaitUsesPhysicalIdentityAndFreezesOnlyTheAcceptedPrefix(){
        var d=document();var original=d.deepCopy();var item=item(d);var p=item.events().getLast();
        assertTrue(item.automaticAllowed(p,ItemBlueprint.Form.GROUND));assertFalse(item.automaticAllowed(p,ItemBlueprint.Form.HELD));
        assertTrue(p.singlePeriodicDelay());assertEquals(7,p.schedule().interval());assertEquals(11,p.delay().timer().duration());
        assertTrue(p.timerInputDue(7,1000,0,null,null));assertFalse(p.timerInputDue(7,12000,0,null,null));
        var values=new ExternalCanvasCompilerTest.Context();int priority=p.triggerPriority(values);
        values.values.put("reality:item.energy",0d);assertNull(p.triggerPriority(values));
        assertEquals(1,p.evaluateFromTrigger(values,priority).size());
        values.values.put("reality:item.energy",12d);assertTrue(p.evaluateFromTrigger(values,priority).isEmpty());
        assertEquals(original,d);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void delayedGroundRangeStillCannotBorrowAPlayer(){
        var d=document();var trigger=node(ExternalGroundCompilerTest.ground(d),"trigger");var range=rangeMount().getAsJsonObject("range");
        trigger.getAsJsonObject("mounts").add("range",range);var region=range.getAsJsonObject("region");
        region.addProperty("shape","sphere");region.addProperty("radius",4);region.addProperty("subject","self");
        for(String origin:List.of("self","fixed","actor","observer")){
            region.addProperty("origin",origin);var item=item(d);assertEquals(Set.of("self","fixed").contains(origin),item.automaticAllowed(item.events().getLast(),ItemBlueprint.Form.GROUND));
        }
    }
    @Test void spatialWaitKeepsEntryTypeAndItsCancellationRange(){
        for(String mode:List.of("enter","leave")){
            var d=document();var trigger=node(ExternalGroundCompilerTest.ground(d),"trigger");trigger.addProperty("event",mode+"_range");
            var range=rangeMount().getAsJsonObject("range");range.addProperty("mode",mode);range.getAsJsonObject("region").addProperty("subject","self");
            trigger.getAsJsonObject("mounts").add("range",range);
            var item=item(d);var p=item.events().getLast();assertNotNull(p.transition());assertEquals(p.transition(),p.delay().range());assertNull(p.schedule());assertTrue(item.automaticAllowed(p,ItemBlueprint.Form.GROUND));
        }
    }
    @Test void newGroundSemanticsRequireCurrentEnvelopesWithoutChangingAuthorSource(){
        var d=document();var item=item(d);var hash=ItemDefinitionSnapshotStore.fingerprint(item);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(29,List.of(item)));
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(7,hash,item.id(),item));
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(7,item.id(),hash,"direct",d));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
        assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,hash,item.id(),item));
        assertDoesNotThrow(()->ItemAuthoringSourceStore.create(item.id(),d,"direct",item));
    }
}
