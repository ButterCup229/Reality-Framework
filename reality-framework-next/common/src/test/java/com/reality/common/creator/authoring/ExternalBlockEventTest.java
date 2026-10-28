package com.reality.common.creator.authoring;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.google.gson.*;
import com.reality.core.variable.VariableDomain;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalBlockEventTest {
    public static JsonObject document(){var doc=ExternalPlacementCompilerTest.document();var b=ExternalPlacementCompilerTest.board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
          {"id":"change","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"self","ref":"place:energy"}],"players":{"mode":"none"}}
          """));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
          {"id":"effect","type":"effect","effect":"add","target":"self","ref":"place:energy","value":-1}
          """));
        edge(b,"changed","change");edge(b,"change","effect");return doc;
    }
    public static void edge(JsonObject board,String from,String to){var e=new JsonObject();e.addProperty("from",from);e.addProperty("to",to);e.addProperty("port","next");board.getAsJsonArray("edges").add(e);}
    public static JsonObject node(JsonObject doc,String id){for(var raw:ExternalPlacementCompilerTest.board(doc).getAsJsonArray("nodes"))if(raw.getAsJsonObject().get("id").getAsString().equals(id))return raw.getAsJsonObject();throw new AssertionError(id);}
    public static BlockBlueprint block(JsonObject doc){return ExternalContentCompiler.compile(doc,"place-test").item().placements().values().iterator().next();}
    @Test void placedEventsKeepBlockDomainAndNeverLeakToHeldFlow(){var doc=document();var before=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();assertTrue(item.events().isEmpty());var e=block.events().getFirst();assertEquals(EventType.VARIABLE_CHANGED,e.program().event());assertEquals(VariableDomain.BLOCK,e.program().changeWatch().references().getFirst().source());assertEquals(VariableDomain.BLOCK,e.program().nodes().getLast().effect().target());assertEquals(before,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));}
    @Test void rangeSelectionCanReadTargetButAutomaticNeverInventsUser(){var doc=document();var t=node(doc,"change");t.add("players",JsonParser.parseString("""
        {"mode":"range","region":{"subject":"target","shape":"sphere","origin":"self","dimension":"*","radius":8}}
        """));doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"place:p\",\"domain\":\"player\",\"initial\":0}"));
        var e=node(doc,"effect");e.addProperty("target","target");e.addProperty("ref","place:p");assertEquals("range",block(doc).events().getFirst().players().mode());
        e.addProperty("target","actor");assertThrows(IllegalArgumentException.class,()->block(doc));e.addProperty("target","target");
        t.getAsJsonObject("players").addProperty("mode","user");t.getAsJsonObject("players").remove("region");assertThrows(IllegalArgumentException.class,()->block(doc));
        t.addProperty("event","interact");t.remove("watches");assertEquals("user",block(doc).events().getFirst().players().mode());
    }
    @Test void invalidTemporalAndItemReferencesCannotSilentlyDisappear(){var doc=document();var t=node(doc,"change");t.addProperty("event","tick");t.addProperty("ticks",7);assertEquals(7,block(doc).events().getFirst().program().schedule().interval());
        t.addProperty("event","eat");assertThrows(IllegalArgumentException.class,()->block(doc));
        t.addProperty("event","interact");t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));assertEquals(3,block(doc).events().getFirst().program().delay().timer().duration());
    }
    @Test void v14BlocksRemainReadableWithoutRewriting(){var doc=document();var item=ExternalContentCompiler.compile(doc,"place-test").item();var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject();for(var raw:json.getAsJsonObject("placements").entrySet())raw.getValue().getAsJsonObject().remove("events");var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,ItemBlueprint.class);assertTrue(restored.placements().values().iterator().next().events().isEmpty());}
    @Test void rangeTimerMayTargetSelectedPlayerButPhysicalItemCannotBorrowAHitTarget(){
        var doc=document();var t=node(doc,"change");t.addProperty("event","tick");t.addProperty("ticks",5);t.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}"));
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"place:p\",\"domain\":\"player\",\"initial\":0}"));
        node(doc,"effect").addProperty("target","target");node(doc,"effect").addProperty("ref","place:p");var program=block(doc).events().getFirst().program();assertEquals(EventType.INTERVAL,program.event());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprint(UUID.randomUUID(),"bad","minecraft:stone","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),null,List.of(program)));
    }
    @Test void userCombinationRoundTripsAndUnsupportedMembersNeverDisappear(){
        var doc=document();var t=node(doc,"change");t.addProperty("event","interact");t.addProperty("eventMode","ordered");t.add("events",JsonParser.parseString("[\"interact\",\"break\"]"));t.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        var block=block(doc);assertEquals(List.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE),block.events().getFirst().program().combination().events());assertEquals(block,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(block),BlockBlueprint.class));
        t.add("events",JsonParser.parseString("[\"interact\",\"eat\"]"));assertThrows(IllegalArgumentException.class,()->block(doc));
    }
    @Test void automaticRangeCannotSilentlyReadUnavailableActor(){
        var doc=document();var t=node(doc,"change");t.addProperty("event","tick");t.add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"dimension\",\"dimension\":\"minecraft:overworld\"}}}"));
        assertThrows(IllegalArgumentException.class,()->block(doc));
    }
    @Test void sustainedBlockStateRemainsSeparateFromHeldItemAndNeverInventsAnActor(){
        var doc=document();var t=node(doc,"change");t.addProperty("event","sustain");var e=node(doc,"effect");e.addProperty("effect","buff");e.addProperty("text","place:field");e.addProperty("duration",20);e.addProperty("enabled",true);
        var item=ExternalContentCompiler.compile(doc,"place-test").item();assertTrue(item.events().isEmpty());var program=block(doc).events().getFirst().program();assertEquals(EventType.CONDITION_SUSTAINED,program.event());assertNull(program.schedule());assertEquals(VariableDomain.BLOCK,program.nodes().getLast().effect().target());assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        e.addProperty("enabled",false);assertThrows(IllegalArgumentException.class,()->block(doc));e.addProperty("enabled",true);e.addProperty("effect","add");assertThrows(IllegalArgumentException.class,()->block(doc));e.addProperty("effect","buff");t.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));assertThrows(IllegalArgumentException.class,()->block(doc));
    }
    @Test void spatialBlockKeepsExplicitTargetAndPersistentDelay(){
        var doc=document();var t=node(doc,"change");t.addProperty("event","leave_range");t.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}"));
        t.add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"leave\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));
        var b=block(doc);assertEquals(EventType.ON_LEAVE_RANGE,b.events().getFirst().program().event());assertNotNull(b.events().getFirst().program().transition());assertEquals(b,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(b),BlockBlueprint.class));
        t.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","actor");assertThrows(IllegalArgumentException.class,()->block(doc));
    }
    @Test void blockTimerFunctionKeepsEveryTimeOptionAndExplicitAudience(){
        for(String mode:List.of("interval","once","daily","window")){
            var doc=document();var t=node(doc,"change");t.addProperty("type","function");t.addProperty("ability","tick");t.addProperty("parentId","changed");t.addProperty("enabled",true);t.add("params",JsonParser.parseString("{\"timerMode\":\""+mode+"\",\"timeUnit\":\"second\",\"interval\":2,\"delay\":3,\"repeat\":4,\"dayTime\":6000,\"windowStart\":23000,\"windowEnd\":1000}"));
            for(var raw:ExternalPlacementCompilerTest.board(doc).getAsJsonArray("edges")){var e=raw.getAsJsonObject();if(e.get("to").getAsString().equals("change"))e.addProperty("mount",true);}
            var timer=block(doc).events().getFirst().program().schedule();assertEquals(mode,timer.timerMode());assertEquals(3,timer.delay());assertEquals(4,timer.repeat());assertEquals("second",timer.timeUnit());
            t.getAsJsonObject("params").addProperty("ignoredOption",1);assertThrows(IllegalArgumentException.class,()->block(doc));
        }
    }
}
