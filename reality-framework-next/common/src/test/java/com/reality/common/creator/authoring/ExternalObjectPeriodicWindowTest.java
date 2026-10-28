package com.reality.common.creator.authoring;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalObjectPeriodicWindowTest {
    public static JsonObject mounts(){return ExternalIndependentTimeWindowTest.independent();}
    public static JsonObject itemDocument(){var doc=ExternalDirectTriggerTest.document();var t=node(board(doc),"trigger");t.addProperty("event","tick");t.add("mounts",mounts());return doc;}
    public static JsonObject blockDocument(){var doc=ExternalBlockEventTest.document();var t=ExternalBlockEventTest.node(doc,"change");t.addProperty("event","tick");t.remove("watches");t.remove("watchMode");t.add("mounts",mounts());return doc;}
    public static JsonObject entityDocument(){var doc=ExternalEntityCompilerTest.eventDocument("tick","{\"mode\":\"none\"}","self","add");node(board(doc),"event").add("mounts",mounts());return doc;}
    public static JsonObject groundDocument(){var doc=ExternalGroundCompilerTest.document();node(ExternalGroundCompilerTest.ground(doc),"trigger").add("mounts",mounts());return doc;}
    public static ItemBlueprint placed(JsonObject doc){return ExternalContentCompiler.compile(doc,"place-test").item();}
    public static EntityBlueprint entity(JsonObject doc){return ExternalContentCompiler.compile(doc,"entity-content").entity();}
    private static void assertClock(CanvasEventProgram p){assertTrue(p.singlePeriodicWindow());assertEquals(20,p.schedule().interval());assertNull(p.delay());assertNull(p.combination());assertNull(p.transition());assertEquals(new CanvasTimeWindow(22000,2000),p.timeWindow());}

    @Test void allFourPhysicalFormsCompileWithoutDraftMutationOrDomainMixing(){
        var itemDoc=itemDocument();var blockDoc=blockDocument();var entityDoc=entityDocument();var groundDoc=groundDocument();
        var original=List.of(itemDoc.deepCopy(),blockDoc.deepCopy(),entityDoc.deepCopy(),groundDoc.deepCopy());
        var held=item(itemDoc);var placed=placed(blockDoc);var entity=entity(entityDoc);var ground=item(groundDoc);
        assertClock(held.events().getFirst());assertTrue(placed.events().isEmpty());assertClock(placed.placements().values().iterator().next().events().getFirst().program());
        assertClock(entity.events().getFirst().program());var dropped=ground.events().stream().filter(CanvasEventProgram::singlePeriodicWindow).findFirst().orElseThrow();assertClock(dropped);
        assertTrue(ground.automaticAllowed(dropped,ItemBlueprint.Form.GROUND));assertFalse(ground.automaticAllowed(dropped,ItemBlueprint.Form.HELD));
        assertEquals(original,List.of(itemDoc,blockDoc,entityDoc,groundDoc));
        for(var definition:List.of(held,placed,ground))assertEquals(definition,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(definition),ItemBlueprint.class));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }

    @Test void explicitUnitsNormalizeToExactTicksAndDisabledTimerUsesFallback(){
        var doc=itemDocument();var t=node(board(doc),"trigger");t.addProperty("ticks",7);
        for(String unit:List.of("tick","second","day")){
            var timer=JsonParser.parseString("{\"enabled\":true,\"mode\":\"interval\",\"unit\":\""+unit+"\",\"ticks\":3,\"exit\":\"cancel\"}").getAsJsonObject();
            t.getAsJsonObject("mounts").add("timer",timer);long interval=3L*(unit.equals("second")?20:unit.equals("day")?24000:1);
            var p=item(doc).events().getFirst();assertTrue(p.singlePeriodicWindow());assertEquals(interval,p.schedule().interval());assertEquals("tick",p.schedule().timeUnit());
            assertTrue(p.timerInputDue(interval,1000,0,null,null));assertFalse(p.timerInputDue(interval-1,1000,0,null,null));
            timer.addProperty("enabled",false);assertEquals(7,item(doc).events().getFirst().schedule().interval());
        }
    }

    @Test void editingWindowAlonePreservesEntryIdentityAndLocalClockSignature(){
        var doc=itemDocument();var t=node(board(doc),"trigger");t.getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",false);
        var old=item(doc).events().getFirst();assertNull(old.timeWindow());
        t.getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",true);var updated=item(doc).events().getFirst();
        assertEquals(old.id(),updated.id());assertEquals(old.owner(),updated.owner());assertEquals(old.schedule().toString(),updated.schedule().toString());
        for(var d:List.of(blockDocument(),entityDocument())){
            boolean block=board(d).get("id").getAsString().equals("place-test");var trigger=block?ExternalBlockEventTest.node(d,"change"):node(board(d),"event");
            var before=block?placed(d).placements().values().iterator().next().events().getFirst().program():entity(d).events().getFirst().program();
            trigger.getAsJsonObject("mounts").getAsJsonObject("window").addProperty("startTick",21000);
            var after=block?placed(d).placements().values().iterator().next().events().getFirst().program():entity(d).events().getFirst().program();
            assertEquals(before.id(),after.id());assertEquals(before.schedule(),after.schedule());
        }
    }

    @Test void groundAutomaticPlayerReadsOrOutputsRemainSuspended(){
        var doc=groundDocument();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"player.sanity\",\"domain\":\"player\",\"initial\":50}"));
        var ground=ExternalGroundCompilerTest.ground(doc);var output=node(ground,"effect");output.addProperty("target","actor");output.addProperty("ref","player.sanity");
        var blocked=item(doc);assertFalse(blocked.automaticAllowed(blocked.events().getLast(),ItemBlueprint.Form.GROUND));
        output.addProperty("target","self");output.addProperty("ref","item.energy");var c=node(ground,"pre").getAsJsonArray("conditions").get(0).getAsJsonObject();c.addProperty("source","actor");c.addProperty("ref","player.sanity");
        blocked=item(doc);assertFalse(blocked.automaticAllowed(blocked.events().getLast(),ItemBlueprint.Form.GROUND));
    }

    @Test void blockAndEntityAutomaticEventsCannotInventUsers(){
        var block=blockDocument();ExternalBlockEventTest.node(block,"change").add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        assertThrows(IllegalArgumentException.class,()->placed(block));
        var entity=entityDocument();node(board(entity),"event").add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        assertThrows(IllegalArgumentException.class,()->entity(entity));
        node(board(entity),"event").add("players",JsonParser.parseString("{\"mode\":\"target\"}"));assertThrows(IllegalArgumentException.class,()->entity(entity));
    }

    @Test void explicitRangeTargetsRemainValidForBlockAndEntity(){
        var range=JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}").getAsJsonObject();
        var block=blockDocument();ExternalBlockEventTest.node(block,"change").add("players",range.deepCopy());assertEquals("range",ExternalBlockEventTest.block(block).events().getFirst().players().mode());
        var entity=ExternalEntityCompilerTest.eventDocument("tick",range.toString(),"target","add");node(board(entity),"event").add("mounts",mounts());assertEquals("range",entity(entity).events().getFirst().players().mode());
    }

    @Test void oldTimerWindowsRemainExplicitAndFunctionOutletsKeepTheirClock(){
        var doc=itemDocument();var t=node(board(doc),"trigger");t.add("mounts",ExternalTimeWindowTest.window());assertThrows(IllegalArgumentException.class,()->item(doc));
        t.add("mounts",ExternalIndependentTimeWindowTest.delayed());assertTrue(item(doc).events().getFirst().singlePeriodicDelay());
        t.add("mounts",mounts());var b=board(doc);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"timer\",\"type\":\"function\",\"ability\":\"tick\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"timerMode\":\"interval\",\"interval\":20}}"));
        for(var raw:b.getAsJsonArray("edges")){var e=raw.getAsJsonObject();if("trigger".equals(e.get("to").getAsString())){e.addProperty("from","timer");e.addProperty("port","next");}}
        edge(b,"root","timer","next");b.getAsJsonArray("edges").get(b.getAsJsonArray("edges").size()-1).getAsJsonObject().addProperty("mount",true);
        var inherited=item(doc).events().getFirst();assertTrue(inherited.singlePeriodicWindow());assertNotNull(inherited.functionSource());assertEquals(20,inherited.schedule().interval());
    }

    @Test void globalRuleCannotSmugglePhysicalClockInsideItsSyntheticProgram(){
        var global=ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(),"daily").rule();
        var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(global).getAsJsonObject();raw.add("program",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item(itemDocument())));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,ExternalRule.class));
    }
}
