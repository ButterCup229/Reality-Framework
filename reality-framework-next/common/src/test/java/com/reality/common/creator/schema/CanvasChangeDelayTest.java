package com.reality.common.creator.schema;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalItemChangeTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.rule.ExternalRuleDelayRuntime;
import com.reality.common.creator.rule.ExternalRuleDelayStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.common.creator.variables.VariableChangeIntegrationTest;
import com.reality.core.creator.trigger.CanvasRegion;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasChangeDelayTest {
    @TempDir Path data;
    static com.google.gson.JsonObject mounts(){return JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"},\"window\":{\"enabled\":true,\"startTick\":0,\"endTick\":100}}").getAsJsonObject();}
    @Test void itemAndGlobalDelayKeepWatchAndDoNotAcceptOldContentFormat(){
        var doc=ExternalItemChangeTest.changeDocument();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",mounts());
        var item=ExternalDirectTriggerTest.item(doc);assertNotNull(item.events().getFirst().changeWatch());assertNotNull(item.events().getFirst().delay());
        assertTrue(TimeConditionSchema.functionTime(item));assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(38,List.of(item)));
        var global=VariableChangeIntegrationTest.document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(global),"trigger").add("mounts",mounts());
        var rule=ExternalRuleCompiler.compile(global,"daily").rule();assertTrue(rule.mounts().delayed());assertNotNull(rule.changeWatch());assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(19,0,List.of(rule)));
    }
    @Test void deferredTaskHelpersAndV9UpgradeRetainOriginalTrace()throws Exception{
        var trace=new CanvasChangeOrigins.Trace(Set.of(UUID.randomUUID()));var point=new CanvasRegion.Position(1,2,3,"minecraft:overworld");
        var old=new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),null,point.dimension(),1,6,0,"s",false,point,"PENDING","");
        var source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasDeferredStore.Catalog(9,List.of(old)));Files.writeString(data.resolve("creator-deferred-events.json"),source);
        var task=old.withChangeTrace(trace).withPulse(UUID.randomUUID()).withRangeInside(true).withPotionSource(new CanvasDeferredStore.PotionSource(UUID.randomUUID(),false,false));
        assertEquals(trace,task.withoutItem().state("FAILED","reason").changeTrace());assertEquals(trace,task.withItemReference("").withSequenceStage(0).changeTrace());
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(9,List.of(task)));
        var store=new CanvasDeferredStore(data);store.replace(store.catalog(),List.of(task));assertEquals(task,new CanvasDeferredStore(data).catalog().tasks().getFirst());
        try(var paths=Files.list(data)){assertEquals(source,Files.readString(paths.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
    }
    @Test void globalWaitingResumesSameLineageAfterReloadAndLegacyUpgradePreservesBytes()throws Exception{
        var doc=VariableChangeIntegrationTest.document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",mounts());var rule=ExternalRuleCompiler.compile(doc,"daily").rule();
        var player=UUID.randomUUID();var source="{\"format\":1,\"entries\":[]}";Files.writeString(data.resolve("creator-rule-delays.json"),source);
        var queue=new CanvasChangeQueue();queue.origins(new CanvasChangeOrigins(data));var store=new ExternalRuleDelayStore(data);var runtime=new ExternalRuleDelayRuntime(store,queue);
        var key=new CanvasChangeQueue.Key(rule.id(),player.toString());queue.submit(List.of(new CanvasChangeQueue.Task(key,()->{try{runtime.accept(rule,player,true,1,1,()->true,()->null,()->7);return true;}catch(Exception e){throw new RuntimeException(e);}})));queue.drain(10);
        assertNotNull(store.catalog().entries().getFirst().changeTrace());assertEquals(7,store.catalog().entries().getFirst().priority());
        var loaded=new CanvasChangeQueue();loaded.origins(new CanvasChangeOrigins(data));var loadedRuntime=new ExternalRuleDelayRuntime(new ExternalRuleDelayStore(data),loaded);var count=new AtomicInteger();
        assertTrue(loadedRuntime.finish(rule,List.of(player),6,()->{assertEquals(7,loadedRuntime.priority(rule,player));loaded.submit(List.of(new CanvasChangeQueue.Task(key,()->{count.incrementAndGet();return true;})));}));
        loaded.drain(10);assertEquals(0,count.get(),"wait output cannot restart the original rule");
        try(var paths=Files.list(data)){assertEquals(source,Files.readString(paths.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
    }
}
