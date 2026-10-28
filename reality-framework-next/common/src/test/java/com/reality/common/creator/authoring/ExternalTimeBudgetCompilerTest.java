package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.core.creator.content.BlockResolutionCache;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.trigger.CanvasTimeBudget;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalTimeBudgetCompilerTest {
    public static JsonObject document(){
        var doc=ExternalBlockEventTest.document();var trigger=ExternalBlockEventTest.node(doc,"change");
        trigger.addProperty("event","interact");trigger.remove("watches");trigger.remove("watchMode");
        trigger.add("mounts",JsonParser.parseString("""
            {"budget":{"enabled":true,"id":"test:charge","name":"储量","value":{"mode":"pause_ready","scope":"shared","unit":"tick","interval":10,"increment":0.1,"threshold":1,"capacity":2,"cost":0.5,"initial":0}}}
            """));
        var effect=ExternalBlockEventTest.node(doc,"effect");effect.addProperty("ref","timer:test:charge");effect.addProperty("value",0.1);return doc;
    }
    @Test void compiledBudgetIsSingleSourceAndAuthorDataStaysUntouched(){
        var doc=document();var before=doc.deepCopy();var product=ExternalContentCompiler.compile(doc,"place-test");var block=product.item().placements().values().iterator().next();
        assertEquals(before,doc);assertNotNull(block.events().getFirst().budget());assertTrue(block.events().getFirst().program().nodes().getLast().effect().timingValue());
        assertTrue(product.definitions().stream().noneMatch(d->d.id().toString().equals("test:charge")));
        assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(26,java.util.List.of(product.item())));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(27,java.util.List.of(product.item())));
    }
    @Test void wrongReferenceAndFractionalTickCannotPublish(){
        var doc=document();ExternalBlockEventTest.node(doc,"effect").addProperty("ref","timer:test:missing");assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(doc));
        var broken=document();ExternalBlockEventTest.node(broken,"change").getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value").addProperty("interval",1.5);assertThrows(RuntimeException.class,()->ExternalBlockEventTest.block(broken));
    }
    @Test void timerDrivenVisualProjectionIsPrivateAndCacheIncludesTheBalance(){
        var doc=document();var condition=ExternalBlockEventTest.node(doc,"check").getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("ref","timer:test:charge");condition.addProperty("value",.5);
        var product=ExternalContentCompiler.compile(doc,"place-test");var block=product.item().placements().values().iterator().next();var cache=new BlockResolutionCache(2,4);
        class Context implements StudioDataInput.Context{
            double balance;
            public boolean available(com.reality.core.variable.VariableDomain d){return true;}
            public java.util.OptionalDouble variable(com.reality.core.variable.VariableDomain d,com.reality.core.id.VariableId id){return java.util.OptionalDouble.empty();}
            public java.util.OptionalDouble builtin(com.reality.core.variable.VariableDomain d,String id){return java.util.OptionalDouble.empty();}
            public java.util.OptionalDouble timer(StudioDataInput.Subject s,com.reality.core.id.VariableId id){return java.util.OptionalDouble.of(balance);}
        }
        var context=new Context();var low=cache.resolve(block,context);assertEquals("minecraft:stone",low.appearance());context.balance=1;var high=cache.resolve(block,context);assertEquals("minecraft:dirt",high.appearance());
        for(int i=0;i<100;i++)assertEquals(high,cache.resolve(block,context));assertEquals(2,cache.evaluations());
        assertEquals(high.appearance(),cache.resolve(block,new CanvasPeek(java.util.List.of()).view(context)).appearance(),"peek must retain the same private timer without mutating it");
        var projection=ItemDefinitionProjection.create(product.item()).placements().values().iterator().next();
        assertTrue(CanvasBudgetView.serverSelected(projection.canvas()));assertTrue(projection.canvas().references().isEmpty());assertTrue(projection.events().isEmpty());
        String wire=com.reality.common.creator.schema.CreatorJson.JSON.toJson(projection);assertFalse(wire.contains("test:charge"));assertFalse(wire.contains("pause_ready"));
        var selected=CanvasBudgetView.selected(projection.canvas(),high.stateId());assertEquals(high.appearance(),selected.appearance());assertEquals(high.capabilities(),selected.capabilities());
        assertEquals("条件冲突",CanvasBudgetView.selected(projection.canvas(),null).stateName());assertEquals("正在同步",CanvasBudgetView.pending().stateName());
    }
    @Test void persistedClockNumbersCannotBeStringsFractionsOrMissing(){
        for(String invalid:java.util.List.of("{}","{\"balance\":\"1\",\"time\":0}","{\"balance\":1,\"time\":0.1}","{\"balance\":1,\"time\":0,\"nextTick\":1.1}"))
            assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(invalid,CanvasTimeBudget.State.class));
        assertNotNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson("{\"balance\":1,\"time\":0}",CanvasTimeBudget.State.class));
    }
}
