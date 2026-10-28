package com.reality.common.creator.schema;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalPlacementCompilerTest;
import com.reality.common.creator.authoring.ExternalTimeBudgetCompilerTest;
import com.reality.common.creator.content.BlockAuthoringSourceStore;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasBudgetReferences;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalObjectBudgetDelayTest {
    static JsonObject delay(){return JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}").getAsJsonObject();}
    static JsonObject blockDocument(){var doc=ExternalTimeBudgetCompilerTest.document();ExternalBlockEventTest.node(doc,"change").getAsJsonObject("mounts").add("timer",delay());return doc;}
    static JsonObject entityDocument(){
        var doc=ExternalEntityCompilerTest.eventDocument("interact","{\"mode\":\"user\"}","self","add");
        var mounts=ExternalBlockEventTest.node(blockDocument(),"change").getAsJsonObject("mounts").deepCopy();
        entityNode(doc,"event").add("mounts",mounts);return doc;
    }
    static JsonObject entityNode(JsonObject doc,String id){return ExternalEntityCompilerTest.board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    @Test void compiledObjectsKeepDelayCreditAndExactSource(){
        var doc=blockDocument();var before=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();
        assertEquals(before,doc);assertTrue(TimeConditionSchema.objectBudgetDelay(item));assertTrue(block.events().getFirst().program().nodes().getLast().effect().timingValue());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        var source=BlockAuthoringSourceStore.create(item.id(),doc,"place-test",block,Map.of());assertEquals(block,ExternalContentCompiler.compile(source.document(),source.board()).item().placements().values().iterator().next());
        var entityDoc=entityDocument();var original=entityDoc.deepCopy();var entity=ExternalContentCompiler.compile(entityDoc,"entity-content").entity();assertEquals(original,entityDoc);assertTrue(TimeConditionSchema.objectBudgetDelay(entity));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }
    @Test void nestedBlockRequiresNewLibrarySnapshotAndSources(){
        var doc=blockDocument();var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();var hash=ItemDefinitionSnapshotStore.fingerprint(item);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(34,List.of(item)));assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(35,List.of(item)));
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(12,hash,item.id(),item));assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(13,hash,item.id(),item));
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(12,item.id(),hash,"place-test",doc));assertDoesNotThrow(()->ItemAuthoringSourceStore.create(item.id(),doc,"place-test",item));
        var source=BlockAuthoringSourceStore.create(item.id(),doc,"place-test",block,Map.of());assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(8,source.item(),source.flow(),source.hash(),source.board(),source.document(),source.textures()));
        var locator=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id());assertThrows(IllegalArgumentException.class,()->new BlockInstanceOverrideStore.Entry(7,locator,1,block));assertDoesNotThrow(()->new BlockInstanceOverrideStore.Entry(8,locator,1,block));
    }
    @Test void entityRequiresNewLibrarySourceAndOverride(){
        var doc=entityDocument();var entity=ExternalContentCompiler.compile(doc,"entity-content").entity();assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(12,List.of(entity)));assertDoesNotThrow(()->new EntityBlueprintStore.Catalog(13,List.of(entity)));
        var source=EntityAuthoringSourceStore.create(entity.id(),doc,"entity-content",entity,Map.of());assertThrows(IllegalArgumentException.class,()->new EntityAuthoringSourceStore.Source(7,source.template(),source.hash(),source.board(),source.document(),source.textures()));
        var locator=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());assertThrows(IllegalArgumentException.class,()->new EntityInstanceOverrideStore.Entry(7,locator,1,entity));assertDoesNotThrow(()->new EntityInstanceOverrideStore.Entry(8,locator,1,entity));
    }
    @Test void fundedCombinationAllowsDelayButStillRejectsAutomaticInputs(){
        var doc=blockDocument();var t=ExternalBlockEventTest.node(doc,"change");t.add("events",JsonParser.parseString("[\"interact\",\"break\"]"));t.addProperty("eventMode","all");assertNotNull(ExternalBlockEventTest.block(doc).events().getFirst().program().combination());
        t.add("events",JsonParser.parseString("[\"interact\",\"tick\"]"));assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(doc));
        var broken=blockDocument();ExternalBlockEventTest.node(broken,"effect").addProperty("ref","timer:test:missing");assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(broken));
    }
    @Test void delayedReferenceCanUseAnExistingClockButNeverInventOne(){
        var doc=blockDocument();var board=ExternalPlacementCompilerTest.board(doc);var timer=ExternalBlockEventTest.node(doc,"change");
        var reference=timer.deepCopy();reference.addProperty("id","reference");reference.getAsJsonObject("mounts").remove("budget");board.getAsJsonArray("nodes").add(reference);ExternalBlockEventTest.edge(board,"changed","reference");ExternalBlockEventTest.edge(board,"reference","effect");
        var block=ExternalBlockEventTest.block(doc);assertEquals(2,block.events().size());assertTrue(TimeConditionSchema.objectBudgetDelay(block));
        timer.getAsJsonObject("mounts").remove("budget");assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(doc));
    }
    @Test void priorNonDelayedDocumentsStayReadableAtTheirPriorVersions(){
        var item=ExternalContentCompiler.compile(ExternalTimeBudgetCompilerTest.document(),"place-test").item();var hash=ItemDefinitionSnapshotStore.fingerprint(item);
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(27,List.of(item)));assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(5,hash,item.id(),item));
        var doc=entityDocument();entityNode(doc,"event").getAsJsonObject("mounts").remove("timer");var entity=ExternalContentCompiler.compile(doc,"entity-content").entity();assertDoesNotThrow(()->new EntityBlueprintStore.Catalog(12,List.of(entity)));
    }
    @Test void delayedClockDependencyChangesInvalidateButDisclosureDoesNot(){
        var doc=blockDocument();var event=ExternalBlockEventTest.block(doc).events().getFirst();var original=CanvasBudgetReferences.delayDependencies(event.program(),List.of(event.budget()));assertFalse(original.isEmpty());
        var binding=ExternalBlockEventTest.node(doc,"change").getAsJsonObject("mounts").getAsJsonObject("budget");binding.addProperty("display",true);var shown=ExternalBlockEventTest.block(doc).events().getFirst();assertEquals(original,CanvasBudgetReferences.delayDependencies(shown.program(),List.of(shown.budget())));
        binding.getAsJsonObject("value").addProperty("cost",.25);var changed=ExternalBlockEventTest.block(doc).events().getFirst();assertNotEquals(original,CanvasBudgetReferences.delayDependencies(changed.program(),List.of(changed.budget())));
        assertThrows(IllegalArgumentException.class,()->CanvasBudgetReferences.delayDependencies(event.program(),List.of()));
        var old=ExternalBlockEventTest.block(ExternalTimeBudgetCompilerTest.document()).events().getFirst();assertEquals("",CanvasBudgetReferences.delayDependencies(old.program(),List.of(old.budget())));
    }
}
