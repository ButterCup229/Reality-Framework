package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleFlowPlanner;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRandomOutputsTest {
    static JsonObject document(String kind,String mode,double a,double b){
        var doc=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"random:value","name":"Value","domain":"world","initial":0}],"canvas":{"boards":[{"id":"random-test","name":"Random","values":{},"nodes":[
        {"id":"root","type":"object","kind":"item","name":"Root","props":{"appearance":"minecraft:stone"}},
        {"id":"trigger","type":"trigger","event":"use"},
        {"id":"check","type":"check","mode":"all","priority":42,"conditions":[]},
        {"id":"random","type":"random","name":"Random","randomMode":"exclusive","results":[{"id":"a","name":"A","probability":25},{"id":"b","name":"B","probability":50}]},
        {"id":"a","type":"effect","effect":"add","target":"world","ref":"random:value","value":1},
        {"id":"b","type":"effect","effect":"add","target":"world","ref":"random:value","value":2}],"edges":[
        {"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"check","port":"next"},{"from":"check","to":"random","port":"yes"},
        {"from":"random","to":"a","port":"result:a"},{"from":"random","to":"b","port":"result:b"}]}]}}}}
        """).getAsJsonObject();
        var board=ExternalDirectTriggerTest.board(doc);var root=ExternalDirectTriggerTest.node(board,"root");root.addProperty("kind",kind);
        if(Set.of("world","player").contains(kind))root.add("props",new JsonObject());else if(kind.equals("entity"))root.getAsJsonObject("props").addProperty("appearance","minecraft:pig");
        if(Set.of("block","entity").contains(kind))ExternalDirectTriggerTest.node(board,"trigger").addProperty("event","interact");
        var random=ExternalDirectTriggerTest.node(board,"random");random.addProperty("randomMode",mode);random.getAsJsonArray("results").get(0).getAsJsonObject().addProperty("probability",a);random.getAsJsonArray("results").get(1).getAsJsonObject().addProperty("probability",b);return doc;
    }
    static CanvasEventProgram program(JsonObject doc){
        var kind=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"root").get("kind").getAsString();
        if(kind.equals("world"))return ExternalRuleCompiler.compile(doc,"random-test").rule().program().events().getFirst();
        if(kind.equals("player")){var rule=ExternalPlayerRuleCompiler.compile(doc,"random-test").rule();return rule.flow()==null?rule.program().events().getFirst():rule.flow().routes().getFirst().program();}
        var result=ExternalContentCompiler.compile(doc,"random-test");if(kind.equals("entity"))return result.entity().events().getFirst().program();
        if(kind.equals("block"))return result.item().placements().values().iterator().next().events().getFirst().program();
        return result.item().events().getFirst();
    }
    static final class Input implements StudioDataInput.Context {
        double sample;int draws;
        Input(double sample){this.sample=sample;}
        public OptionalDouble random(String key){draws++;return OptionalDouble.of(sample);}
        public boolean available(VariableDomain d){return true;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(0);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
    }
    @Test void allFiveObjectKindsCompileAndOnlyAcceptedExecutionDraws(){
        for(String kind:List.of("item","world","player","block","entity")){
            var doc=document(kind,"exclusive",25,50);var saved=doc.deepCopy();var p=program(doc);var input=new Input(10);
            assertNotNull(p.triggerPriority(input));assertEquals(0,input.draws,"preflight must not roll");
            var effects=p.evaluatePlan(input).effects();assertEquals(1,effects.size(),kind);assertEquals("a",effects.getFirst().sourceId());assertEquals(42,effects.getFirst().priority());assertEquals(1,input.draws);
            assertEquals(saved,doc);assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
            assertTrue(p.references().stream().noneMatch(r->r.kind()==StudioDataInput.Kind.RANDOM),"random values are not variable subscriptions");
        }
    }
    @Test void exactBoundariesRemainderAndFractions(){
        var p=program(document("item","exclusive",25,50));
        assertEquals("b",p.evaluate(new Input(25)).getFirst().sourceId());assertTrue(p.evaluate(new Input(75)).isEmpty());
        assertEquals("b",program(document("item","exclusive",0,100)).evaluate(new Input(0)).getFirst().sourceId());
        assertEquals("a",program(document("item","exclusive",.125,0)).evaluate(new Input(.1)).getFirst().sourceId());
        assertTrue(program(document("item","exclusive",.125,0)).evaluate(new Input(.125)).isEmpty());
    }
    @Test void independentResultsCanBothSucceedAndEveryAcceptedEventGetsNewSamples(){
        var p=program(document("item","independent",100,100));var input=new Input(99.999);
        assertEquals(2,p.evaluate(input).size());assertEquals(2,input.draws);assertEquals(2,p.evaluate(input).size());assertEquals(4,input.draws);
    }
    @Test void sharedResultFanoutAndDelayedResumeReuseOneSample(){
        var doc=document("item","exclusive",25,50);ExternalDirectTriggerTest.board(doc).getAsJsonArray("edges").get(4).getAsJsonObject().addProperty("port","result:a");
        var p=program(doc);var input=new Input(10);assertEquals(2,p.evaluatePlanFromTrigger(input,17).effects().size());assertEquals(1,input.draws);
    }
    @Test void malformedProbabilitiesAndWrongEventBoundariesAreRejected(){
        for(double value:new double[]{-1,101})assertThrows(IllegalArgumentException.class,()->program(document("item","independent",value,0)));
        assertThrows(IllegalArgumentException.class,()->program(document("item","exclusive",60,60)));
        var before=document("item","exclusive",25,50);ExternalDirectTriggerTest.board(before).getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("from","root");
        assertTrue(assertThrows(IllegalArgumentException.class,()->program(before)).getMessage().contains("真实触发"));
        var after=document("item","exclusive",25,50);ExternalDirectTriggerTest.edge(ExternalDirectTriggerTest.board(after),"random","trigger","result:a");assertThrows(IllegalArgumentException.class,()->program(after));
        var sustained=document("world","exclusive",25,50);ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(sustained),"trigger").addProperty("event","sustain");assertThrows(IllegalArgumentException.class,()->program(sustained));
    }
    @Test void sharedCardAcrossTwoAcceptedEntrancesSharesASampleInOneDispatch(){
        var doc=document("world","exclusive",25,50);var board=ExternalDirectTriggerTest.board(doc);
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"other\",\"type\":\"trigger\",\"event\":\"use\"}"));
        ExternalDirectTriggerTest.edge(board,"root","other","next");ExternalDirectTriggerTest.edge(board,"other","check","next");
        var rule=ExternalRuleCompiler.compile(doc,"random-test").rule();assertNotNull(rule.flow());var input=new Input(10);
        var plan=ExternalRuleFlowPlanner.accept(rule,List.of(),com.reality.core.event.EventType.ON_USE_COMPLETE,"event",0,0,"minecraft:overworld",input,UUID.randomUUID(),new CanvasSequenceBudgetPlanner(0,id->null));
        assertFalse(plan.effects().isEmpty());assertTrue(plan.effects().stream().allMatch(e->e.sourceId().equals("a")));assertEquals(1,input.draws);
        ExternalRuleFlowPlanner.accept(rule,plan.entries(),com.reality.core.event.EventType.ON_USE_COMPLETE,"next-event",1,1,"minecraft:overworld",input,UUID.randomUUID(),new CanvasSequenceBudgetPlanner(1,id->null));assertEquals(2,input.draws);
    }
    @Test void resolvingItemAppearanceDoesNotDraw(){
        var item=ExternalContentCompiler.compile(document("item","exclusive",25,50),"random-test").item();var input=new Input(10);
        for(int i=0;i<100;i++)assertEquals("minecraft:stone",item.resolve(input).appearance());assertEquals(0,input.draws);
    }
    @Test void emptyRandomAndEmptyTriggerRemainInertWithoutChangingTheDraft(){
        for(boolean emptyRandom:List.of(true,false)){
            var doc=document("item","exclusive",25,50);var board=ExternalDirectTriggerTest.board(doc);
            if(emptyRandom)ExternalDirectTriggerTest.node(board,"random").add("results",new JsonArray());
            else ExternalDirectTriggerTest.node(board,"trigger").addProperty("event","");
            var saved=doc.deepCopy();var item=ExternalContentCompiler.compile(doc,"random-test").item();
            assertTrue(item.events().isEmpty());assertEquals(saved,doc);
        }
    }
}
