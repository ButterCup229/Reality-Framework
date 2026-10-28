package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleClockStore;
import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventSource;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalGlobalFunctionsTest {
    @TempDir Path temp;
    static JsonObject document(String mode){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"test:x","domain":"world","initial":10}],"canvas":{"boards":[{"id":"clock","scope":"world","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"clock","type":"function","ability":"tick","enabled":true,"parentId":"root","params":{"timerMode":"%s","timeUnit":"tick","interval":2,"delay":0,"repeat":0,"dayTime":6000,"windowStart":22000,"windowEnd":2000}},
        {"id":"out","type":"effect","effect":"add","target":"world","ref":"test:x","value":1}],
        "edges":[{"from":"root","to":"clock","port":"next","mount":true},{"from":"clock","to":"out","port":"next"}]}]}}}}
        """.formatted(mode)).getAsJsonObject();}
    static ExternalRule rule(JsonObject d){return ExternalRuleCompiler.compile(d,"clock").rule().generation(1);}
    static List<CanvasEventSource> sources(ExternalRule r){return r.flow().programs().stream().flatMap(p->p.eventSources().stream()).distinct().toList();}
    @Test void nativeFunctionOutletUsesOneClockAndRealTriggerBoundary(){
        var d=document("once");var before=d.deepCopy();var r=rule(d);assertEquals(before,d);assertEquals(1,r.flow().functionClocks().size());
        var c=new ExternalRuleFlowTest.Input();c.sources=r.flow().functionClocks();assertEquals(1,ExternalRuleFlowTest.input(r,List.of(),c,EventType.INTERVAL,4).effects().size());
        assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(21,1,List.of(r)));
        var board=ExternalRuleFlowTest.board(d);board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"wait\",\"type\":\"trigger\",\"event\":\"tick\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}}"));
        board.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("from","wait");board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"clock\",\"to\":\"wait\",\"port\":\"next\"}"));
        var delayed=rule(d);assertEquals(r.flow().functionClocks(),delayed.flow().functionClocks());var accepted=ExternalRuleFlowTest.input(delayed,List.of(),c,EventType.INTERVAL,4);assertTrue(accepted.effects().isEmpty());assertEquals(1,ExternalRuleFlowPlanner.waits(delayed,accepted.entries(),7,c).effects().size());
    }
    @Test void onceFiniteDailyAndWindowKeepSourceProgressAcrossReload()throws Exception{
        for(String mode:List.of("once","interval","daily","window")){
            var d=document(mode);var params=ExternalRuleFlowTest.node(d,"clock").getAsJsonObject("params");if(mode.equals("once"))params.addProperty("delay",5);if(mode.equals("interval"))params.addProperty("repeat",2);
            var r=rule(d);var root=temp.resolve(mode);var store=new ExternalRuleClockStore(root);store.register(r,100);var inputs=sources(r);
            if(mode.equals("once")){assertTrue(store.sample(r,inputs,104,0).isEmpty());assertEquals(1,store.sample(r,inputs,105,0).size());store=new ExternalRuleClockStore(root);assertTrue(store.sample(r,inputs,106,0).isEmpty());}
            if(mode.equals("interval")){assertEquals(1,store.sample(r,inputs,102,0).size());assertTrue(store.sample(r,inputs,102,0).isEmpty());store=new ExternalRuleClockStore(root);assertEquals(1,store.sample(r,inputs,104,0).size());assertTrue(new ExternalRuleClockStore(root).sample(r,inputs,106,0).isEmpty());}
            if(mode.equals("daily")){assertEquals(1,store.sample(r,inputs,101,6000).size());store=new ExternalRuleClockStore(root);assertTrue(store.sample(r,inputs,102,6000).isEmpty());assertEquals(1,store.sample(r,inputs,103,30000).size());}
            if(mode.equals("window")){assertTrue(store.sample(r,inputs,102,12000).isEmpty());assertEquals(1,store.sample(r,inputs,104,23000).size());store.checkpoint();assertTrue(new ExternalRuleClockStore(root).sample(r,inputs,104,23000).isEmpty());}
        }
    }
    @Test void unlimitedTickDoesNotWriteAFilePerPulseAndGenerationRestartsClock()throws Exception{
        var r=rule(document("interval"));var store=new ExternalRuleClockStore(temp);store.register(r,100);var file=temp.resolve("rule-progress/function-clocks.json");var before=Files.readAllBytes(file);
        for(long now=102;now<120;now+=2)assertEquals(1,store.sample(r,sources(r),now,0).size());assertArrayEquals(before,Files.readAllBytes(file));store.checkpoint();assertFalse(Arrays.equals(before,Files.readAllBytes(file)));
        store=new ExternalRuleClockStore(temp);store.register(r,500);assertEquals(100,store.entries().getFirst().start());store.register(r.generation(2),500);assertEquals(500,store.entries().getFirst().start());assertEquals(0,store.entries().getFirst().count());
    }
    @Test void sustainedSiblingAndClockCompileWithoutTurningSustainIntoAnEventCombo(){
        var d=document("interval");var board=ExternalRuleFlowTest.board(d);board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"sustain\",\"type\":\"trigger\",\"event\":\"sustain\"}"));board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"status\",\"type\":\"effect\",\"effect\":\"buff\",\"target\":\"world\",\"ref\":\"test:x\",\"text\":\"test:boost\",\"value\":2,\"duration\":20,\"enabled\":true}"));
        for(String edge:List.of("{\"from\":\"root\",\"to\":\"sustain\",\"port\":\"next\"}","{\"from\":\"sustain\",\"to\":\"status\",\"port\":\"next\"}"))board.getAsJsonArray("edges").add(JsonParser.parseString(edge));
        var r=rule(d);assertEquals(Set.of("tick","sustain"),Set.copyOf(r.listenedEvents()));var program=r.flow().programs().stream().filter(p->p.event()==EventType.CONDITION_SUSTAINED).findFirst().orElseThrow();var state=new CanvasSustainedState(program);var input=new ExternalRuleFlowTest.Input();
        assertEquals(1,state.sample(input,true,0,0).size());assertTrue(state.sample(input,true,1,0).isEmpty());assertEquals(1,state.current().size());assertTrue(state.sample(input,false,2,0).isEmpty());assertTrue(state.current().isEmpty());
        ExternalRuleFlowTest.node(d,"status").addProperty("effect","add");assertThrows(IllegalArgumentException.class,()->rule(d));
    }
    @Test void singleSustainUsesTheSameWorldAndPlayerContractAsParallelSustain(){
        for(String scope:List.of("world","all")){
            var d=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"test:x","domain":"world","initial":10}],"canvas":{"boards":[{"id":"clock","scope":"%s","nodes":[
                {"id":"root","type":"object","kind":"world","props":{}},
                {"id":"sustain","type":"trigger","event":"sustain"},
                {"id":"out","type":"effect","effect":"buff","target":"world","ref":"test:x","text":"test:boost","value":2,"duration":20,"enabled":true}],
                "edges":[{"from":"root","to":"sustain","port":"next"},{"from":"sustain","to":"out","port":"next"}]}]}}}}
                """.formatted(scope)).getAsJsonObject();
            var before=d.deepCopy();var r=rule(d);assertNotNull(r.flow());assertEquals(List.of("sustain"),r.listenedEvents());assertEquals(before,d);
            assertEquals(r,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(r),ExternalRule.class));
            if(scope.equals("all")){
                var out=ExternalRuleFlowTest.node(d,"out");out.addProperty("effect","status");out.addProperty("target","actor");out.addProperty("text","minecraft:strength");out.remove("ref");assertNotNull(rule(d).flow());
            }
            ExternalRuleFlowTest.node(d,"out").addProperty("effect","add");assertThrows(IllegalArgumentException.class,()->rule(d));
        }
    }
}
