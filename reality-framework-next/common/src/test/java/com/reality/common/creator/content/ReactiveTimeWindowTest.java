package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalBlockEventTest;
import com.reality.common.creator.authoring.ExternalCanvasCompilerTest;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalGroundCompilerTest;
import com.reality.common.creator.authoring.ExternalItemChangeTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalTimeWindowTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.common.creator.trigger.CanvasSustainedStateTest;
import com.reality.common.creator.variables.VariableChangeIntegrationTest;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ReactiveTimeWindowTest {
    @TempDir Path directory;
    private static JsonObject mount(){return JsonParser.parseString("{\"window\":{\"enabled\":true,\"startTick\":22000,\"endTick\":2000}}").getAsJsonObject();}
    private static JsonObject gate(JsonObject doc,String trigger){node(board(doc),trigger).add("mounts",mount());return doc;}
    private static JsonObject held(){return gate(ExternalItemChangeTest.changeDocument(),"trigger");}
    private static JsonObject ground(){var doc=ExternalGroundCompilerTest.document();var t=node(ExternalGroundCompilerTest.ground(doc),"trigger");t.addProperty("event","change");t.addProperty("watchMode","all");t.add("mounts",mount());return doc;}
    private static JsonObject block(boolean sustained){
        var doc=gate(ExternalBlockEventTest.document(),"change");if(sustained){node(board(doc),"change").addProperty("event","sustain");var e=node(board(doc),"effect");e.addProperty("effect","buff");e.addProperty("text","place:field");e.addProperty("duration",20);e.addProperty("enabled",true);}return doc;
    }
    private static JsonObject entity(boolean sustained){
        var doc=ExternalEntityCompilerTest.eventDocument(sustained?"sustain":"change","{\"mode\":\"none\"}","self",sustained?"buff":"add");
        var t=node(board(doc),"event");t.addProperty("watchMode","all");node(board(doc),"effect").addProperty("enabled",true);return gate(doc,"event");
    }
    private static ItemBlueprint placed(JsonObject doc){return ExternalContentCompiler.compile(doc,"place-test").item();}
    private static EntityBlueprint creature(JsonObject doc){return ExternalContentCompiler.compile(doc,"entity-content").entity();}
    private static ExternalRule rule(JsonObject doc){return ExternalRuleCompiler.compile(doc,"daily").rule();}
    private static <T> void rejectsPrevious(T record,Class<T> type,int format){
        assertEquals(record,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(record),type));
        var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(record).getAsJsonObject();raw.addProperty("format",format);
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,type));
    }
    private static void verifyProgram(CanvasEventProgram p){
        assertTrue(p.reactiveWindow());assertFalse(p.singlePeriodicWindow());assertNull(p.schedule());assertNull(p.delay());assertNull(p.combination());
        assertTrue(p.acceptsTime(22000));assertTrue(p.acceptsTime(23999));assertTrue(p.acceptsTime(24000));assertTrue(p.acceptsTime(26000));assertFalse(p.acceptsTime(21999));assertFalse(p.acceptsTime(26001));
    }

    @Test void allSupportedReactiveProgramsPreserveSourceAndNoNewTimers(){
        var held=held();var original=held.deepCopy();verifyProgram(item(held).events().getFirst());assertEquals(original,held);
        var ground=ground();original=ground.deepCopy();var dropped=item(ground);verifyProgram(dropped.events().getLast());assertEquals(original,ground);
        assertTrue(dropped.automaticAllowed(dropped.events().getLast(),ItemBlueprint.Form.GROUND));
        for(boolean sustained:List.of(false,true)){
            var block=block(sustained);original=block.deepCopy();verifyProgram(ExternalBlockEventTest.block(block).events().getFirst().program());assertEquals(original,block);
            var entity=entity(sustained);original=entity.deepCopy();verifyProgram(creature(entity).events().getFirst().program());assertEquals(original,entity);
        }
        for(var doc:List.of(gate(VariableChangeIntegrationTest.document(),"trigger"),gate(CanvasSustainedStateTest.document(),"trigger"))){
            original=doc.deepCopy();var r=rule(doc);assertNull(r.combination());
            if(r.flow()==null){assertTrue(r.reactiveWindow());assertNull(r.program().events().getFirst().timeWindow());}
            else verifyProgram(r.eventPrograms().getFirst());
            assertEquals(original,doc);
            assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
        }
    }

    @Test void reactiveChangeCanWaitOrCombineButCannotInventAClockOrPlayer(){
        var doc=held();var t=node(board(doc),"trigger");
        for(String mode:List.of("delay","interval")){
            t.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\""+mode+"\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}"));
            if(mode.equals("delay")){var p=item(doc).events().getFirst();assertNotNull(p.changeWatch());assertEquals(20,p.delay().timer().duration());}
            else assertThrows(IllegalArgumentException.class,()->item(doc));
        }
        t.add("mounts",ExternalTimeWindowTest.window());assertThrows(IllegalArgumentException.class,()->item(doc));
        t.add("mounts",mount());t.add("events",JsonParser.parseString("[\"change\",\"eat\"]"));var combined=item(doc).events().getFirst();assertNotNull(combined.combination());assertNotNull(combined.changeWatch());
        var b=block(true);node(board(b),"change").add("players",JsonParser.parseString("{\"mode\":\"user\"}"));assertThrows(IllegalArgumentException.class,()->placed(b));
        var e=entity(false);node(board(e),"event").add("players",JsonParser.parseString("{\"mode\":\"user\"}"));assertThrows(IllegalArgumentException.class,()->creature(e));
    }

    @Test void closedSustainWindowHasNoReadsWritesOrCatchUpAndReopensOnCurrentConditions(){
        var base=CanvasSustainedStateTest.program(CanvasSustainedStateTest.document());
        var p=new CanvasEventProgram(base.owner(),EventType.CONDITION_SUSTAINED,base.nodes(),base.id(),null,null,null,null,null,new CanvasTimeWindow(22000,2000));
        var state=new CanvasSustainedState(p);var context=new ExternalCanvasCompilerTest.Context();context.values.put("rule:score",10d);
        assertThrows(IllegalArgumentException.class,()->state.sample(context,true,0));
        assertEquals(1,state.sample(context,true,0,22000).size());assertTrue(state.sample(context,true,1,22001).isEmpty());
        assertTrue(state.sample(null,true,2,12000).isEmpty());long evaluations=state.evaluations();
        for(int now=3;now<1000;now++)assertTrue(state.sample(null,true,now,12000).isEmpty());
        assertEquals(evaluations,state.evaluations());
        context.values.put("rule:score",30d);assertTrue(state.sample(context,true,1000,22000).isEmpty());
        context.values.put("rule:score",10d);assertEquals(1,state.sample(context,true,1001,22001).size());
        assertTrue(state.sample(context,true,1002,22002).isEmpty());assertEquals(1,state.sample(context,true,1501,22501).size());
    }

    @Test void globalClosedWindowCanStopRenewalBeforeEvenAllocatingItsInput(){
        var r=rule(gate(CanvasSustainedStateTest.document(),"trigger"));var p=r.eventPrograms().getFirst();var state=new CanvasSustainedState(p);
        var context=new ExternalCanvasCompilerTest.Context();context.values.put("rule:score",10d);
        assertEquals(1,state.sample(context,true,1,22000).size());
        assertTrue(state.sample(null,true,2,2001).isEmpty());
        assertEquals(1,state.sample(context,true,3,24000).size());
    }

    @Test void allEightPhysicalEnvelopesAndRulesRejectNewSemanticsInPriorFormats(){
        var h=item(held());var placed=placed(block(false));var block=placed.placements().values().iterator().next();var e=creature(entity(false));
        for(var definition:List.of(h,placed,item(ground()),placed(block(true))))rejectsPrevious(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(definition)),ItemBlueprintStore.Catalog.class,25);
        rejectsPrevious(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(e)),EntityBlueprintStore.Catalog.class,8);
        String hash=ItemDefinitionSnapshotStore.fingerprint(h);rejectsPrevious(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,hash,h.id(),h),ItemDefinitionSnapshotStore.Entry.class,3);
        rejectsPrevious(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",37,placed.id(),block.id()),1,block),BlockInstanceOverrideStore.Entry.class,3);
        rejectsPrevious(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),e.id()),1,e),EntityInstanceOverrideStore.Entry.class,3);
        rejectsPrevious(ItemAuthoringSourceStore.create(h.id(),held(),"direct",h),ItemAuthoringSourceStore.Source.class,3);
        rejectsPrevious(BlockAuthoringSourceStore.create(placed.id(),block(false),"place-test",block,Map.of()),BlockAuthoringSourceStore.Source.class,4);
        rejectsPrevious(EntityAuthoringSourceStore.create(e.id(),entity(false),"entity-content",e),EntityAuthoringSourceStore.Source.class,3);
        for(var d:List.of(gate(VariableChangeIntegrationTest.document(),"trigger"),gate(CanvasSustainedStateTest.document(),"trigger")))rejectsPrevious(new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(rule(d))),ExternalRuleStore.Catalog.class,12);
    }

    @Test void previousCatalogAndImmutableSnapshotAreReadOnlyUntilExplicitNewSave()throws Exception{
        var old=item(ExternalItemChangeTest.changeDocument());var next=item(held());var file=directory.resolve("creator-items.json");String source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(25,List.of(old)));Files.writeString(file,source);
        var store=new ItemBlueprintStore(directory);assertEquals(25,store.catalog().format());assertEquals(source,Files.readString(file));store.save(next,old,i->{});
        assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());try(var files=Files.list(directory)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(source,Files.readString(backups.getFirst()));}
        String oldHash=ItemDefinitionSnapshotStore.fingerprint(old);var snapshot=directory.resolve("item-definition-snapshots").resolve(oldHash+".json");Files.createDirectories(snapshot.getParent());
        String encoded=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemDefinitionSnapshotStore.Entry(3,oldHash,old.id(),old));Files.writeString(snapshot,encoded);
        var snapshots=new ItemDefinitionSnapshotStore(directory);assertEquals(oldHash,snapshots.save(old));String newHash=snapshots.save(next);assertNotEquals(oldHash,newHash);assertEquals(encoded,Files.readString(snapshot));
        assertEquals(next,new ItemDefinitionSnapshotStore(directory).find(newHash).orElseThrow());
    }
}
