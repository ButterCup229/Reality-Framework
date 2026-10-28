package com.reality.common.creator.authoring;

import com.reality.common.creator.content.BlockAuthoringSourceStore;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalActionIntervalTest {
    static JsonObject mounts(){return JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"second\",\"ticks\":2,\"exit\":\"cancel\"}}").getAsJsonObject();}
    static JsonObject itemDocument(){var doc=ExternalDirectTriggerTest.document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",mounts());return doc;}
    static JsonObject blockDocument(){var doc=ExternalBlockEventTest.document();var t=ExternalBlockEventTest.node(doc,"change");t.addProperty("event","interact");t.remove("watches");t.remove("watchMode");t.add("mounts",mounts());return doc;}
    static JsonObject entityDocument(){var doc=ExternalEntityCompilerTest.eventDocument("interact","{\"mode\":\"none\"}","self","add");ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"event").add("mounts",mounts());return doc;}
    static CanvasEventProgram program(){return ExternalDirectTriggerTest.item(itemDocument()).events().getFirst();}
    @Test void compiledActionsAreStatelessGatesNotTimersOrDeferredActions(){
        var itemDoc=itemDocument();var before=itemDoc.deepCopy();var item=ExternalDirectTriggerTest.item(itemDoc);
        var block=ExternalBlockEventTest.block(blockDocument());var entity=ExternalContentCompiler.compile(entityDocument(),"entity-content").entity();
        for(var p:List.of(item.events().getFirst(),block.events().getFirst().program(),entity.events().getFirst().program())){
            assertEquals(40L,p.actionInterval());assertNull(p.schedule());assertNull(p.delay());assertNull(p.combination());
            for(long tick:new long[]{-1,0,1,39,41,79})assertFalse(p.acceptsActionTime(tick));
            for(long tick:new long[]{40,80,120}){assertTrue(p.acceptsActionTime(tick));assertTrue(p.acceptsActionTime(tick),"another real participant is not suppressed by a previous read");}
            assertFalse(p.timerInputDue(40,0,0,null,null));assertFalse(p.accepts(EventType.INTERVAL));
        }
        assertEquals(before,itemDoc);assertEquals(ExternalDirectTriggerTest.item(ExternalDirectTriggerTest.document()).requiresIndividual(),item.requiresIndividual(),"the gate does not introduce a new physical identity requirement");
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }
    @Test void unitsAndDailyWindowStayIndependent(){
        for(var unit:Map.of("tick",1L,"second",20L,"day",24000L).entrySet()){
            var doc=itemDocument();var m=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").getAsJsonObject("mounts");m.getAsJsonObject("timer").addProperty("unit",unit.getKey());m.add("window",JsonParser.parseString("{\"enabled\":true,\"startTick\":22000,\"endTick\":2000}"));
            var p=ExternalDirectTriggerTest.item(doc).events().getFirst();assertEquals(2*unit.getValue(),p.actionInterval());assertTrue(p.acceptsActionTime(2*unit.getValue()));assertTrue(p.acceptsTime(1000));assertFalse(p.acceptsTime(12000));assertFalse(p.acceptsActionTime(1));
        }
    }
    @Test void disabledMountPreservesOldExecutableIdentityAndHash(){
        var doc=ExternalDirectTriggerTest.document();var old=ExternalDirectTriggerTest.item(doc);var m=mounts();m.getAsJsonObject("timer").addProperty("enabled",false);ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",m);
        var item=ExternalDirectTriggerTest.item(doc);assertEquals(old,item);assertEquals(old.toString(),item.toString());assertEquals(ItemDefinitionSnapshotStore.fingerprint(old),ItemDefinitionSnapshotStore.fingerprint(item));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item).contains("actionInterval"));assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(35,List.of(item)));assertTrue(item.events().getFirst().acceptsActionTime(0));
    }
    @Test void parallelActionGatesKeepTheirOwnIntervalsAndOutputIdentity(){
        var doc=itemDocument();var b=ExternalDirectTriggerTest.board(doc);var t=ExternalDirectTriggerTest.node(b,"trigger");var other=t.deepCopy();other.addProperty("id","other");other.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",3);b.getAsJsonArray("nodes").add(other);ExternalDirectTriggerTest.edge(b,"root","other","next");ExternalDirectTriggerTest.edge(b,"other","effect","next");
        var ps=ExternalDirectTriggerTest.item(doc).events();assertEquals(2,ps.size());assertNotEquals(ps.get(0).id(),ps.get(1).id());assertEquals(Set.of(40L,60L),new HashSet<>(ps.stream().map(CanvasEventProgram::actionInterval).toList()));
        assertEquals(1,ps.stream().filter(p->p.acceptsActionTime(40)).count());assertEquals(2,ps.stream().filter(p->p.acceptsActionTime(120)).count());assertEquals(ps.get(0).nodes().getLast().effect().sourceId(),ps.get(1).nodes().getLast().effect().sourceId());
    }
    @Test void unsupportedCombinationsBudgetAndReactiveInputsAreRejected(){
        for(String event:List.of("change","sustain","equipment_tick")){
            var doc=itemDocument();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").addProperty("event",event);assertThrows(RuntimeException.class,()->ExternalDirectTriggerTest.item(doc));
        }
        var doc=itemDocument();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");t.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));t.addProperty("eventMode","any");assertThrows(RuntimeException.class,()->ExternalDirectTriggerTest.item(doc));
        var budget=ExternalTimeBudgetCompilerTest.document();ExternalBlockEventTest.node(budget,"change").getAsJsonObject("mounts").add("timer",mounts().get("timer"));assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(budget));
        var ground=ExternalGroundCompilerTest.document();var trigger=ExternalDirectTriggerTest.node(ExternalGroundCompilerTest.ground(ground),"trigger");trigger.addProperty("event","interact");trigger.add("mounts",mounts());assertThrows(RuntimeException.class,()->ExternalContentCompiler.compile(ground,"direct"));
    }
    @Test void fractionalOrCoercedPersistedIntervalsCannotTruncate(){
        for(String invalid:List.of("0","-1","1.5","9007199254740992","9223372036854775808","\"40\"","true","[]","{}")){
            var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(program()).getAsJsonObject();raw.add("actionInterval",JsonParser.parseString(invalid));assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasEventProgram.class),invalid);
        }
        var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(program()).getAsJsonObject();raw.addProperty("actionInterval",9_007_199_254_740_991L);assertEquals(9_007_199_254_740_991L,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasEventProgram.class).actionInterval());
    }
    @Test void librarySnapshotAndAuthorSourcesRequireNewFormats(){
        for(var pair:Map.of("direct",itemDocument(),"place-test",blockDocument()).entrySet()){
            var item=ExternalContentCompiler.compile(pair.getValue(),pair.getKey()).item();var hash=ItemDefinitionSnapshotStore.fingerprint(item);
            assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(35,List.of(item)));assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(36,List.of(item)));
            assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(13,hash,item.id(),item));assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(14,hash,item.id(),item));
            var source=ItemAuthoringSourceStore.create(item.id(),pair.getValue(),pair.getKey(),item);assertEquals(ItemAuthoringSourceStore.FORMAT,source.format());assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(13,item.id(),hash,source.board(),source.document(),source.textures()));
        }
    }
    @Test void physicalSourcesAndOverridesCannotSmuggleNewSemanticsIntoOldVersions(){
        var doc=blockDocument();var item=ExternalContentCompiler.compile(doc,"place-test").item();var block=item.placements().values().iterator().next();var source=BlockAuthoringSourceStore.create(item.id(),doc,"place-test",block,Map.of());assertEquals(BlockAuthoringSourceStore.FORMAT,source.format());
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(9,source.item(),source.flow(),source.hash(),source.board(),source.document(),source.textures()));
        var locator=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id());assertThrows(IllegalArgumentException.class,()->new BlockInstanceOverrideStore.Entry(8,locator,1,block));assertDoesNotThrow(()->new BlockInstanceOverrideStore.Entry(9,locator,1,block));
        var ed=entityDocument();var entity=ExternalContentCompiler.compile(ed,"entity-content").entity();assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(13,List.of(entity)));assertDoesNotThrow(()->new EntityBlueprintStore.Catalog(14,List.of(entity)));
        var es=EntityAuthoringSourceStore.create(entity.id(),ed,"entity-content",entity,Map.of());assertEquals(EntityAuthoringSourceStore.FORMAT,es.format());assertThrows(IllegalArgumentException.class,()->new EntityAuthoringSourceStore.Source(8,es.template(),es.hash(),es.board(),es.document(),es.textures()));
        var el=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());assertThrows(IllegalArgumentException.class,()->new EntityInstanceOverrideStore.Entry(8,el,1,entity));assertDoesNotThrow(()->new EntityInstanceOverrideStore.Entry(9,el,1,entity));
    }
    @Test void globalRulesKeepTheirExistingEnvelopeGate(){
        var doc=ExternalRuleCompilerTest.document();var b=ExternalDirectTriggerTest.board(doc);b.addProperty("scope","event");var t=ExternalDirectTriggerTest.node(b,"trigger");t.addProperty("event","eat");t.add("mounts",mounts());var rule=ExternalRuleCompiler.compile(doc,"daily").rule();
        assertNotNull(rule.mounts());assertTrue(rule.program().events().stream().allMatch(p->p.actionInterval()==null));assertDoesNotThrow(()->new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(rule)));
    }
}
