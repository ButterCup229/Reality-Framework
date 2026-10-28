package com.reality.common.creator.trigger;

import com.reality.common.creator.authoring.ExternalCanvasCompilerTest;
import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class CanvasSustainedStateTest {
    public static JsonObject document(){var d=ExternalRuleCompilerTest.document();var b=ExternalDirectTriggerTest.board(d);ExternalDirectTriggerTest.node(b,"trigger").addProperty("event","sustain");var condition=ExternalDirectTriggerTest.node(b,"check").getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("op","<");condition.addProperty("value",20);var out=ExternalDirectTriggerTest.node(b,"out");out.addProperty("effect","status");out.remove("ref");out.addProperty("text","minecraft:strength");out.addProperty("value",1);out.addProperty("duration",1000);out.addProperty("enabled",true);return d;}
    public static CanvasEventProgram program(JsonObject d){return ExternalRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst();}
    @Test void idleReadsDoNotWalkGraphOrWriteEveryTick(){
        var runtime=new CanvasSustainedState(program(document()));var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);int applications=0;
        for(int i=0;i<10000;i++)if(!runtime.sample(c,true,i).isEmpty())applications++;
        assertEquals(1,runtime.evaluations());assertEquals(20,applications,"renew at half remaining authored duration, not every sample");
    }
    @Test void losingConditionOnlyStopsRenewalAndRegainingStartsImmediately(){
        var runtime=new CanvasSustainedState(program(document()));var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);assertEquals(1,runtime.sample(c,true,0).size());
        c.values.put("rule:score",30d);assertTrue(runtime.sample(c,true,1).isEmpty());assertTrue(runtime.sample(c,true,1000).isEmpty());
        c.values.put("rule:score",10d);assertEquals(1,runtime.sample(c,true,1001).size());assertTrue(runtime.sample(c,false,1002).isEmpty());assertEquals(1,runtime.sample(c,true,1003).size());
        assertTrue(runtime.sample(c,true,1004).isEmpty());assertEquals(1,runtime.sample(c,true,1).size(),"time rewind safely rebuilds renewal schedule");
    }
    @Test void unrelatedChangesAndStillTrueConditionDoNotRefreshStatus(){
        var runtime=new CanvasSustainedState(program(document()));var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);runtime.sample(c,true,0);c.values.put("other:unused",99d);assertTrue(runtime.sample(c,true,1).isEmpty());assertEquals(1,runtime.evaluations());
        c.values.put("rule:score",11d);assertTrue(runtime.sample(c,true,2).isEmpty());assertEquals(2,runtime.evaluations());assertEquals(1,runtime.sample(c,true,500).size());
    }
    @Test void shortAndLongEffectsRenewIndependently(){
        var doc=document();var b=ExternalDirectTriggerTest.board(doc);var shortEffect=ExternalDirectTriggerTest.node(b,"out").deepCopy();shortEffect.addProperty("id","short");shortEffect.addProperty("text","minecraft:speed");shortEffect.addProperty("duration",20);b.getAsJsonArray("nodes").add(shortEffect);ExternalDirectTriggerTest.edge(b,"check","short","yes");
        var runtime=new CanvasSustainedState(program(doc));var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);assertEquals(2,runtime.sample(c,true,0).size());assertTrue(runtime.sample(c,true,9).isEmpty());var due=runtime.sample(c,true,10);assertEquals(1,due.size());assertEquals("minecraft:speed",due.getFirst().nativeStatus().id());runtime.retry(10);assertTrue(runtime.sample(c,true,29).isEmpty());assertEquals(2,runtime.sample(c,true,30).size());
    }
    @Test void supportsCustomModifiersButRejectsRepeatedBaseMutationAndClear(){
        var d=document();var out=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(d),"out");out.addProperty("effect","buff");out.addProperty("ref","rule:score");out.addProperty("text","test:bonus");assertNotNull(program(d));
        out.addProperty("enabled",false);assertThrows(IllegalArgumentException.class,()->program(d));out.addProperty("enabled",true);out.addProperty("effect","add");assertThrows(IllegalArgumentException.class,()->program(d));
        var doc=document();ExternalDirectTriggerTest.board(doc).addProperty("scope","world");assertThrows(IllegalArgumentException.class,()->program(doc));
    }
}
