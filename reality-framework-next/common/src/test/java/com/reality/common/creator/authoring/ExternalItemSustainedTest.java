package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.creator.content.ItemBlueprint;

import com.google.gson.*;
import com.reality.core.event.EventType;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

class ExternalItemSustainedTest {
    private static void sustain(JsonObject b){
        node(b,"trigger").addProperty("event","sustain");var e=node(b,"effect");e.addProperty("effect","buff");e.addProperty("text","test:boost");e.addProperty("duration",20);e.addProperty("value",1);e.addProperty("enabled",true);
    }
    static JsonObject document(){var d=ExternalDirectTriggerTest.document();sustain(board(d));return d;}
    @Test void heldCompilesWithStableIdentityAndRetainsAuthorData(){
        var d=document();var before=d.deepCopy();var item=item(d);assertEquals(before,d);assertEquals(EventType.CONDITION_SUSTAINED,item.events().getFirst().event());assertTrue(item.requiresIndividual());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        var p=item.events().getFirst();var state=new CanvasSustainedState(p);var input=new ExternalCanvasCompilerTest.Context();
        assertEquals(1,state.sample(input,true,0).size());for(int tick=1;tick<10;tick++)assertTrue(state.sample(input,true,tick).isEmpty());assertEquals(1,state.evaluations());
        assertEquals(1,state.sample(input,true,10).size());input.values.put("reality:item.energy",0d);assertTrue(state.sample(input,true,11).isEmpty());assertTrue(state.sample(input,true,50).isEmpty());
        input.values.put("reality:item.energy",8d);assertEquals(1,state.sample(input,true,51).size());assertTrue(state.sample(input,false,52).isEmpty());
    }
    @Test void independentGroundOnlyExecutesOwnOrWorldRenewals(){
        var d=ExternalGroundCompilerTest.document();sustain(board(d));var ground=ExternalGroundCompilerTest.ground(d);sustain(ground);
        var item=item(d);var held=item.events().getFirst();var dropped=item.events().getLast();
        assertTrue(item.automaticAllowed(held,ItemBlueprint.Form.HELD));assertFalse(item.automaticAllowed(held,ItemBlueprint.Form.GROUND));assertTrue(item.automaticAllowed(dropped,ItemBlueprint.Form.GROUND));
        var variables=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables");variables.add(JsonParser.parseString("{\"id\":\"test:player\",\"domain\":\"player\",\"initial\":0}"));
        var effect=node(ground,"effect");effect.addProperty("target","actor");effect.addProperty("ref","test:player");item=item(d);assertFalse(item.automaticAllowed(item.events().getLast(),ItemBlueprint.Form.GROUND));
        effect.addProperty("target","self");effect.addProperty("ref","item.energy");var condition=node(ground,"pre").getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("source","actor");condition.addProperty("ref","test:player");
        item=item(d);assertFalse(item.automaticAllowed(item.events().getLast(),ItemBlueprint.Form.GROUND));
    }
    @Test void noHitTargetClearsOrOrdinaryWritesInSustainedBranch(){
        var d=document();var effect=node(board(d),"effect");effect.addProperty("effect","add");assertThrows(RuntimeException.class,()->item(d));
        effect.addProperty("effect","buff");effect.addProperty("enabled",false);assertThrows(RuntimeException.class,()->item(d));
        effect.addProperty("effect","status");effect.remove("ref");effect.addProperty("text","minecraft:strength");effect.addProperty("enabled",true);effect.addProperty("target","target");assertThrows(RuntimeException.class,()->item(d));
        effect.addProperty("target","actor");assertDoesNotThrow(()->item(d));
    }
    @Test void oldEnvelopesCannotPretendToSupportItemSustainedSemantics(){
        var d=document();var item=item(d);assertThrows(RuntimeException.class,()->new ItemBlueprintStore.Catalog(27,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(28,List.of(item)));
        assertThrows(RuntimeException.class,()->new ItemDefinitionSnapshotStore.Entry(5,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item));
        var source=ItemAuthoringSourceStore.create(item.id(),d,"direct",item);assertEquals(ItemAuthoringSourceStore.FORMAT,source.format());
        assertThrows(RuntimeException.class,()->new ItemAuthoringSourceStore.Source(5,source.template(),source.definitionHash(),source.board(),source.document(),source.textures()));
    }
    @Test void windowClosesWithoutReadingAndReopensWithoutHistoricalReplay(){
        var d=document();node(board(d),"trigger").add("mounts",JsonParser.parseString("{\"window\":{\"enabled\":true,\"startTick\":22000,\"endTick\":2000}}"));
        var p=item(d).events().getFirst();var state=new CanvasSustainedState(p);var input=new ExternalCanvasCompilerTest.Context();
        assertEquals(1,state.sample(input,true,0,23000).size());assertTrue(state.sample(null,true,1,12000).isEmpty());assertEquals(1,state.sample(input,true,100000,23000).size());
    }
}
