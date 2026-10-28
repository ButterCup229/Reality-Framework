package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Item clocks are physical-item elapsed time, not the global rule's gameTime clock. */
class ExternalItemIntervalTest {
    @TempDir Path directory;
    static JsonObject document(String mode,String... events){
        var doc=ExternalDirectTriggerTest.document();var trigger=node(board(doc),"trigger");
        trigger.addProperty("event",events[0]);trigger.addProperty("eventMode",mode);trigger.addProperty("ticks",20);
        var list=new JsonArray();for(String event:events)list.add(event);trigger.add("events",list);return doc;
    }
    static JsonObject trigger(JsonObject doc){return node(board(doc),"trigger");}
    static CanvasEventProgram program(JsonObject doc){return item(doc).events().getFirst();}

    @Test void everyModeSupportsEitherEventOrderAndPreservesDraftAndRoundTrip(){
        for(String mode:List.of("any","all","ordered"))for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"})){
            var doc=document(mode,events);var original=doc.deepCopy();var item=item(doc);var p=item.events().getFirst();
            assertTrue(p.periodicCombination());assertEquals(mode,p.combination().mode());
            assertTrue(p.accepts(EventType.INTERVAL));assertTrue(p.accepts(EventType.ON_EAT_COMPLETE));
            assertEquals(20,p.schedule().interval());assertTrue(item.requiresIndividual());assertNull(item.capabilities().food());
            assertEquals(original,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        }
    }

    @Test void intervalUsesExactPositiveIntAndDoesNotReuseTheCompletionDeadline(){
        for(Number value:List.<Number>of(0,-1,1.5,2147483648L,4294967297L,Double.NaN,Double.POSITIVE_INFINITY)){
            var doc=document("all","eat","tick");trigger(doc).addProperty("ticks",value);
            assertThrows(IllegalArgumentException.class,()->item(doc),value.toString());
        }
        var doc=document("all","eat","tick");trigger(doc).remove("ticks");assertEquals(20,program(doc).schedule().interval());
        trigger(doc).addProperty("ticks",1);trigger(doc).addProperty("eventWindow",200);
        assertEquals(1,program(doc).schedule().interval());assertEquals(200,program(doc).combination().windowTicks());
        trigger(doc).addProperty("ticks",Integer.MAX_VALUE);assertEquals(Integer.MAX_VALUE,program(doc).schedule().interval());
        trigger(doc).addProperty("event","attack");assertThrows(IllegalArgumentException.class,()->item(doc));
    }

    @Test void elapsedClockDoesNotCatchUpOrFireTwiceAtTheSameObservation(){
        var clock=program(document("all","tick","eat")).schedule();
        assertFalse(clock.due(0,12345,0,null));assertFalse(clock.due(19,12364,0,null));
        assertTrue(clock.due(20,12365,0,null));assertFalse(clock.due(20,12365,1,20L));
        assertFalse(clock.due(61,12406,1,20L));assertTrue(clock.due(80,12425,1,20L));
        assertEquals(40,clock.nextCheck(20,1));assertEquals(80,clock.nextCheck(61,1));
    }

    @Test void repeatedTicksAreOnlyAllowedInOrderedCombinations(){
        var p=program(document("ordered","tick","eat","tick"));
        var first=p.combination().step(EventType.INTERVAL,20,"tick:20",null);
        var action=p.combination().step(EventType.ON_EAT_COMPLETE,21,"eat",first.next());
        assertFalse(first.fire());assertFalse(action.fire());
        assertTrue(p.combination().step(EventType.INTERVAL,40,"tick:40",action.next()).fire());
        for(String mode:List.of("any","all"))assertThrows(IllegalArgumentException.class,()->item(document(mode,"tick","tick")));
    }

    @Test void completionDelayAndInsideRangeDoNotReplaceThePeriodicInput(){
        for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"})){
            var doc=document("all",events);var mounts=rangeMount();
            mounts.add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":7,\"exit\":\"continue\"}"));
            trigger(doc).add("mounts",mounts);var p=program(doc);
            assertEquals(20,p.schedule().interval());assertEquals(7,p.delay().timer().duration());
            assertFalse(p.reachesTrigger(new ExternalCanvasCompilerTest.Context()));
            var inside=new ExternalCanvasCompilerTest.Context(){@Override public CanvasRegion.Position position(String subject){return new CanvasRegion.Position(5,5,5,"minecraft:overworld");}};
            assertEquals(4,p.triggerPriority(inside));assertEquals(1,p.evaluateFromTrigger(inside,4).size());
        }
    }

    @Test void windowIsAnInputGateButSecondClockIsRejectedRegardlessOfEventOrder(){
        for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"}))for(String mode:List.of("interval","window")){
            var doc=document("all",events);var mounts=JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\""+mode+"\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\",\"windowStart\":0,\"windowEnd\":1000}}").getAsJsonObject();
            if(mode.equals("interval")){mounts.getAsJsonObject("timer").remove("windowStart");mounts.getAsJsonObject("timer").remove("windowEnd");}
            trigger(doc).add("mounts",mounts);
            if(mode.equals("interval"))assertThrows(IllegalArgumentException.class,()->item(doc));
            else assertEquals(new CanvasTimeWindow(0,1000),program(doc).timeWindow());
            mounts.getAsJsonObject("timer").addProperty("enabled",false);var original=doc.deepCopy();
            var p=program(doc);assertEquals(20,p.schedule().interval());assertNull(p.delay());assertNull(p.timeWindow());assertEquals(original,doc);
        }
    }

    @Test void ownerBoundariesAndDifferentPeriodsRetainDistinctClockIdentities(){
        var doc=document("all","eat","tick");var b=board(doc);
        var other=trigger(doc).deepCopy();other.addProperty("id","slow");other.addProperty("ticks",100);
        b.getAsJsonArray("nodes").add(other);edge(b,"root","slow","next");edge(b,"slow","effect","next");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"bread\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:bread\"}}"));
        edge(b,"pre","bread","yes");edge(b,"bread","trigger","next");
        var item=item(doc);assertEquals(3,item.events().size());
        assertEquals(3,item.events().stream().map(CanvasEventProgram::id).distinct().count());
        assertEquals(2,item.events().stream().map(CanvasEventProgram::owner).distinct().count());
        assertEquals(1,item.events().stream().filter(p->p.owner().equals(item.resolve(new ExternalCanvasCompilerTest.Context()).stateId())).count());
        assertEquals(Set.of(20L,100L),new HashSet<>(item.events().stream().map(p->p.schedule().interval()).toList()));
    }

    @Test void untimedConveniencePlannerNeverInventsAPeriodicPulseButActualAnyActionStillWorks(){
        var doc=document("any","eat","tick");var product=ExternalContentCompiler.compile(doc,"direct");var item=product.item();
        var c=new ExternalCanvasCompilerTest.Context();var holder=new SimpleVariableHolder(HolderType.ITEM,"test");holder.set(VariableId.parse("reality:item.energy"),8);
        Map<VariableDomain,VariableHolder> holders=Map.of(VariableDomain.ITEM,holder);var engine=new CanvasEffectEngine();
        assertTrue(engine.plan(item,item.resolve(c).stateId(),EventType.INTERVAL,c,holders,id->product.definitions().stream().filter(d->d.id().equals(id)).findFirst()).isEmpty());
        assertEquals(1,engine.plan(item,item.resolve(c).stateId(),EventType.ON_EAT_COMPLETE,c,holders,id->product.definitions().stream().filter(d->d.id().equals(id)).findFirst()).size());
    }

    @Test void groundClocksAreSupportedWithoutGrantingForeignCapabilitiesOrUnpublishedCode(){
        for(String kind:List.of("block","entity")){
            var doc=document("all","eat","tick");node(board(doc),"root").addProperty("kind",kind);
            node(board(doc),"root").getAsJsonObject("props").addProperty("appearance",kind.equals("entity")?"minecraft:pig":"minecraft:stone");
            assertThrows(IllegalArgumentException.class,()->item(doc),kind);
        }
        for(String mode:List.of("any","all","ordered")){
            var doc=ExternalGroundCompilerTest.document();var t=node(ExternalGroundCompilerTest.ground(doc),"trigger");
            t.add("events",JsonParser.parseString("[\"tick\"]"));t.addProperty("eventMode",mode);
            var p=item(doc).events().getLast();assertEquals(com.reality.core.event.EventType.INTERVAL,p.event());assertNotNull(p.schedule());
        }
        var doc=document("all","eat","tick");node(board(doc),"effect").addProperty("type","script");
        assertThrows(IllegalArgumentException.class,()->item(doc));
    }

    @Test void sustainedOrSourceLessRangeCannotHideAfterTheFirstCombinationMember(){
        for(String event:List.of("sustain","enter_range","leave_range")){
            var doc=document("all","tick",event);assertThrows(IllegalArgumentException.class,()->item(doc),event);
        }
        for(String event:List.of("change","potion_hit","potion_drink","potion_pulse","equipment_tick","block_hit")){
            var p=item(document("all","tick",event)).events().getFirst();assertEquals(2,p.combination().events().size());assertNotNull(p.schedule());
            if(event.equals("change"))assertNotNull(p.changeWatch());
        }
    }

    @Test void periodicInputCannotBorrowTransientHitTargetEvenFromRangeOnly(){
        for(String mode:List.of("any","all","ordered")){
            var doc=document(mode,"attack","tick");var mounts=rangeMount();
            mounts.getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","target");trigger(doc).add("mounts",mounts);
            assertThrows(IllegalArgumentException.class,()->item(doc));
            var region=mounts.getAsJsonObject("range").getAsJsonObject("region");region.addProperty("subject","actor");region.addProperty("shape","sphere");region.addProperty("origin","target");region.addProperty("radius",5);
            assertThrows(IllegalArgumentException.class,()->item(doc));
            region.addProperty("origin","fixed");assertNotNull(item(doc));
        }
    }

    @Test void oldV22ReadIsUnchangedAndFirstClockSaveMakesOneExactBackup()throws Exception{
        var old=item(ExternalDirectTriggerTest.document());
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(22,List.of(old)));
        var path=directory.resolve("creator-items.json");Files.writeString(path,original);
        var store=new ItemBlueprintStore(directory);assertEquals(22,store.catalog().format());assertEquals(original,Files.readString(path));
        var next=item(document("all","eat","tick"));store.save(next,old,value->{});
        assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());assertEquals(next,new ItemBlueprintStore(directory).find(next.id()).orElseThrow());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(22,List.of(next)));
        var disguised=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(store.catalog()).getAsJsonObject();disguised.addProperty("format",22);
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(disguised,ItemBlueprintStore.Catalog.class));
        store.save(next,next,value->{});
        try(var files=Files.list(directory)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }

    @Test void persistedProgramsCannotOmitOrReplaceTheirCombinationClock(){
        var item=item(document("all","eat","tick"));var raw=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject();
        raw.getAsJsonArray("events").get(0).getAsJsonObject().remove("schedule");
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,ItemBlueprint.class));
        for(String key:List.of("repeat","delay","dayTime","windowStart")){
            var copy=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject();
            copy.getAsJsonArray("events").get(0).getAsJsonObject().getAsJsonObject("schedule").addProperty(key,1);
            assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(copy,ItemBlueprint.class),key);
        }
        for(Number invalid:List.<Number>of(1.5,2147483648L,Double.NaN)){
            var copy=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject();
            copy.getAsJsonArray("events").get(0).getAsJsonObject().getAsJsonObject("schedule").addProperty("interval",invalid);
            assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(copy,ItemBlueprint.class));
        }
        // A persisted ground flow must not bypass the compiler's rejection.
        var ground=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject();ground.add("ground",ground.remove("canvas"));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(ground,ItemBlueprint.class));
    }
}
