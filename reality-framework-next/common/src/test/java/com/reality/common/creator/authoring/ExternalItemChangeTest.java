package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalItemChangeTest {
    @TempDir Path directory;
    public static JsonObject changeDocument(){var d=document();var t=node(board(d),"trigger");t.addProperty("event","change");t.addProperty("watchMode","selected");t.add("watches",JsonParser.parseString("[{\"source\":\"self\",\"ref\":\"item.energy\"}]"));return d;}
    @Test void explicitWatchRoundTripKeepsDraftAndBothSidesOfCondition(){
        var doc=changeDocument();var original=doc.deepCopy();var item=item(doc);var event=item.events().getFirst();
        assertEquals(EventType.VARIABLE_CHANGED,event.event());assertTrue(item.requiresIndividual());assertTrue(event.changeWatch().matches(HolderType.ITEM,VariableId.parse("reality:item.energy")));
        assertFalse(event.changeWatch().matches(HolderType.PLAYER,VariableId.parse("reality:item.energy")));assertEquals(original,doc);
        var context=new ExternalCanvasCompilerTest.Context();assertEquals(1,event.evaluate(context).size());context.values.put("reality:item.energy",20d);assertTrue(event.evaluate(context).isEmpty());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void watchOnlyVariablesArePublishedAndIndependentWatchesRetainDistinctIdentity(){
        var doc=changeDocument();var vars=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables");vars.add(JsonParser.parseString("{\"id\":\"test:weather\",\"domain\":\"world\",\"initial\":0}"));
        var t=node(board(doc),"trigger");t.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"test:weather\"}]"));
        var copy=t.deepCopy();copy.addProperty("id","other");copy.add("watches",JsonParser.parseString("[{\"source\":\"self\",\"ref\":\"item.energy\"}]"));board(doc).getAsJsonArray("nodes").add(copy);edge(board(doc),"root","other","next");edge(board(doc),"other","effect","next");
        var product=ExternalContentCompiler.compile(doc,"direct");assertTrue(product.definitions().stream().anyMatch(d->d.id().toString().equals("test:weather")));assertEquals(2,product.item().events().stream().map(CanvasEventProgram::id).distinct().count());
    }
    @Test void emptyAllAndUnsafeRoleOrTemporalCombinationsAreExplicit(){
        var doc=changeDocument();var t=node(board(doc),"trigger");t.add("watches",new JsonArray());assertFalse(item(doc).events().getFirst().changeWatch().matches(HolderType.ITEM,VariableId.parse("test:x")));
        t.addProperty("watchMode","all");assertTrue(item(doc).events().getFirst().changeWatch().matches(HolderType.ITEM,VariableId.parse("test:x")));
        t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));assertNotNull(item(doc).events().getFirst().delay());t.remove("mounts");
        t.add("events",JsonParser.parseString("[\"change\",\"eat\"]"));assertNotNull(item(doc).events().getFirst().combination());t.remove("events");
        t.addProperty("watchMode","selected");t.add("watches",JsonParser.parseString("[{\"source\":\"observer\",\"ref\":\"item.energy\"}]"));assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void firstV14SavePreservesExactOldFileAndOldEventSignatures()throws Exception{
        var old=item(document());var next=item(changeDocument());String source="{\"format\":13,\"items\":["+com.reality.common.creator.schema.CreatorJson.JSON.toJson(old)+"]}";var file=directory.resolve("creator-items.json");Files.writeString(file,source);
        var store=new ItemBlueprintStore(directory);assertEquals(source,Files.readString(file));store.save(next,old,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());assertEquals(next,new ItemBlueprintStore(directory).find(next.id()).orElseThrow());
        try(var files=Files.list(directory)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(old).contains("changeWatch"),"missing optional fields do not invalidate preexisting delayed signature data");
    }
    @Test void groundChangeWatchNeverBorrowsAnActorOrHeldBranch(){
        var doc=ExternalGroundCompilerTest.document();var ground=ExternalGroundCompilerTest.ground(doc);var t=node(ground,"trigger");t.addProperty("event","change");t.addProperty("watchMode","selected");t.add("watches",JsonParser.parseString("[{\"source\":\"self\",\"ref\":\"item.energy\"}]"));
        var item=item(doc);var p=item.events().getLast();assertTrue(item.automaticAllowed(p,ItemBlueprint.Form.GROUND));assertFalse(item.automaticAllowed(p,ItemBlueprint.Form.HELD));
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"test:p\",\"domain\":\"player\",\"initial\":50}"));
        t.add("watches",JsonParser.parseString("[{\"source\":\"actor\",\"ref\":\"test:p\"}]"));item=item(doc);assertFalse(item.automaticAllowed(item.events().getLast(),ItemBlueprint.Form.GROUND));
    }
}
