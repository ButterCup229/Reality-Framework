package com.reality.common.creator.authoring;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
public class ExternalPlacementCompilerTest {
    public static JsonObject document(){return JsonParser.parseString("""
    {"privateContent":{"studio":{"variables":[{"id":"place:energy","name":"方块能量","domain":"block","initial":10}],"canvas":{"boards":[{"id":"place-test","name":"放置测试","values":{},"nodes":[
    {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
    {"id":"place","type":"function","ability":"place","enabled":true,"parentId":"root","routeChoice":"block","params":{}},
    {"id":"block","type":"object","kind":"block","values":{"place:energy":10},"props":{"appearance":"minecraft:stone"}},
    {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"self","ref":"place:energy","op":">","right":"number","value":5}]},
    {"id":"changed","type":"object","kind":"block","props":{"appearance":"minecraft:dirt"}},
    {"id":"loot","type":"function","ability":"loot","enabled":true,"parentId":"changed","params":{"drop":"minecraft:diamond"}},
    {"id":"physics","type":"function","ability":"physics","enabled":true,"parentId":"changed","params":{"visible":true,"interactable":true,"passable":true}}],
    "edges":[{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},{"from":"block","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"},{"from":"changed","to":"loot","port":"next","mount":true},{"from":"changed","to":"physics","port":"next","mount":true}]}]}}}}
    """).getAsJsonObject();}
    @Test void placedFlowHasItsOwnRootDomainAndCapabilities(){var original=document();var product=ExternalContentCompiler.compile(original,"place-test");var held=product.item().resolve(new Context(10));var block=product.item().placements().get(held.stateId());assertNotNull(block);assertEquals(VariableDomain.BLOCK,product.definitions().getFirst().domain());assertEquals(VariableDomain.BLOCK,block.canvas().references().getFirst().source());
        var high=block.canvas().resolve("测试","",new Context(10));assertEquals("minecraft:dirt",high.appearance());assertTrue(block.properties(high).passable());assertEquals("minecraft:diamond",block.properties(high).drop());
        var low=block.canvas().resolve("测试","",new Context(0));assertEquals("minecraft:stone",low.appearance());assertFalse(block.properties(low).passable());assertEquals("inherit",block.properties(low).drop());
        assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class));assertEquals(document(),original);}
    @Test void disconnectedPlacementIsInertAndStaleChoiceRejected(){var doc=document();var b=board(doc);b.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("routeChoice","missing");assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"place-test"));
        var ns=new JsonArray();ns.add(b.getAsJsonArray("nodes").get(0));ns.add(b.getAsJsonArray("nodes").get(1));b.add("nodes",ns);var es=new JsonArray();es.add(b.getAsJsonArray("edges").get(0));b.add("edges",es);assertTrue(ExternalContentCompiler.compile(doc,"place-test").item().placements().isEmpty());}
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public record Context(double energy) implements StudioDataInput.Context{public boolean available(VariableDomain d){return true;}public OptionalDouble variable(VariableDomain d,VariableId id){return d==VariableDomain.BLOCK?OptionalDouble.of(energy):OptionalDouble.empty();}public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}}
    @Test void standaloneBlockGetsCarrierWithoutRewritingAuthoredGraph(){var doc=document();var b=board(doc);b.getAsJsonArray("nodes").remove(0);b.getAsJsonArray("nodes").remove(0);b.getAsJsonArray("edges").remove(0);b.getAsJsonArray("edges").remove(0);var before=doc.deepCopy();var product=ExternalContentCompiler.compile(doc,"place-test");assertEquals(before,doc);assertEquals(1,product.item().placements().size());var block=product.item().placements().values().iterator().next();assertEquals(10,block.initialValues().get("place:energy"));assertEquals("minecraft:dirt",block.canvas().resolve("","",new Context(10)).appearance());}
    @Test void twoHeldFormsCanReuseOnePlacedEntryButCannotCrossIntoItsDescendant(){
        var doc=document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"second\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:bread\"}}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"second-place\",\"type\":\"function\",\"ability\":\"place\",\"enabled\":true,\"parentId\":\"second\",\"params\":{}}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"second\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"second\",\"to\":\"second-place\",\"port\":\"next\",\"mount\":true}"));
        var route=JsonParser.parseString("{\"from\":\"second-place\",\"to\":\"block\",\"port\":\"next\"}").getAsJsonObject();b.getAsJsonArray("edges").add(route);
        var before=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();assertEquals(before,doc);assertEquals(2,item.placements().size());assertEquals(1,item.placements().values().stream().map(BlockBlueprint::id).distinct().count());
        route.addProperty("to","changed");assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"place-test"));
    }
    @Test void placementSuccessBranchIsSeparatedFromBlockFlowAndSharedOutputRunsOnce(){
        var doc=document();var b=board(doc);var before=doc.deepCopy();
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"place:cost\",\"name\":\"消耗\",\"domain\":\"world\",\"initial\":10}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"success\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"place:cost\",\"value\":-1}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"placed\",\"type\":\"trigger\",\"event\":\"place\"}"));
        for(String edge:List.of("{\"from\":\"place\",\"to\":\"success\",\"port\":\"next\"}","{\"from\":\"root\",\"to\":\"placed\",\"port\":\"next\"}","{\"from\":\"placed\",\"to\":\"success\",\"port\":\"next\"}"))b.getAsJsonArray("edges").add(JsonParser.parseString(edge));
        var unchanged=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();assertEquals(unchanged,doc);
        assertEquals(1,item.placements().size());assertEquals(1,item.events().size());assertEquals(com.reality.core.event.EventType.ON_PLACE_COMPLETE,item.events().getFirst().event());
        assertEquals(1,item.events().getFirst().evaluate(new Context(10)).size());assertEquals(3,item.placements().values().iterator().next().canvas().nodes().size());
        b.getAsJsonArray("edges").remove(1);assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"place-test"),"success effects cannot hide a missing block destination");
    }
}
