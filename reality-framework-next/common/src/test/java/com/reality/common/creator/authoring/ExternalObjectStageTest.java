package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ObjectStageTarget;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

class ExternalObjectStageTest {
    static JsonObject document(){
        var doc=ExternalCanvasCompilerTest.document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"trigger\",\"type\":\"trigger\",\"event\":\"use\"}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"next\",\"type\":\"trigger\",\"event\":\"use\"}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"item.energy\",\"value\":-1}"));
        b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("from","trigger");
        edge(b,"root","trigger","next");edge(b,"apple","next","next");edge(b,"next","out","next");return doc;
    }
    static ExternalContentCompiler.Product compile(JsonObject doc){return ExternalContentCompiler.compile(doc,"conditional");}
    static class Holder extends SimpleVariableHolder implements ObjectStageTarget {
        final Map<UUID,UUID> stages=new HashMap<>();
        Holder(){super(HolderType.ITEM,"original");set(VariableId.parse("item.energy"),8);}
        public UUID objectStage(UUID flow){return stages.get(flow);}
        public void objectStage(UUID flow,UUID node){if(node==null)stages.remove(flow);else stages.put(flow,node);}
    }
    static class Context extends ExternalCanvasCompilerTest.Context {
        final Holder holder=new Holder();
        @Override public OptionalDouble builtin(VariableDomain domain,String key){return key.startsWith(CanvasObjectStage.PREFIX)?CanvasObjectStage.parse(key).read(holder.objectStage(CanvasObjectStage.parse(key).flow())):super.builtin(domain,key);}
        @Override public OptionalDouble variable(VariableDomain domain,VariableId id){return domain==VariableDomain.ITEM?OptionalDouble.of(holder.get(id)):super.variable(domain,id);}
    }
    static List<CanvasEffectEngine.Write> plan(ExternalContentCompiler.Product product,Context c){return new CanvasEffectEngine().plan(product.item(),product.item().resolve(c).stateId(),EventType.ON_USE_COMPLETE,c,Map.of(VariableDomain.ITEM,c.holder),id->product.definitions().stream().filter(d->d.id().equals(id)).findFirst());}
    @Test void eventSelectsCurrentBranchAndNextObjectWaitsForAnotherInput(){
        var product=compile(document());var item=product.item();var c=new Context();var engine=new CanvasEffectEngine();
        assertTrue(item.requiresIndividual());assertEquals("minecraft:stone",item.resolve(c).appearance());
        engine.apply(plan(product,c));assertEquals("minecraft:apple",item.resolve(c).appearance());assertEquals(8,c.holder.get(VariableId.parse("item.energy")));
        assertEquals(7,item.resolve(c).capabilities().food().nutrition());
        c.values.put("reality:player.sanity",100d);assertEquals("minecraft:apple",item.resolve(c).appearance(),"a new value cannot undo the stored phase");
        engine.apply(plan(product,c));assertEquals(7,c.holder.get(VariableId.parse("item.energy")));assertEquals("original",c.holder.holderId());
        var other=new Context();other.values.put("reality:player.sanity",100d);engine.apply(plan(product,other));assertEquals("minecraft:bread",item.resolve(other).appearance());
    }
    @Test void stageRoundTripsAndParticipatesInResolutionCache(){
        var product=compile(document());var item=product.item();assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(45,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
        var c=new Context();var cache=new ItemResolutionCache(2,8);var before=cache.resolve(item,c);assertSame(before,cache.resolve(item,c));
        new CanvasEffectEngine().apply(plan(product,c));assertEquals("minecraft:apple",cache.resolve(item,c).appearance());assertEquals(2,cache.evaluations());
    }
    @Test void pureConditionalSelectionRemainsLive(){
        var item=compile(ExternalCanvasCompilerTest.document()).item();var c=new Context();assertNull(item.canvas().stages());
        assertEquals("minecraft:apple",item.resolve(c).appearance());c.values.put("reality:player.sanity",100d);assertEquals("minecraft:bread",item.resolve(c).appearance());
    }
    @Test void presentActionIgnoresLegacySwitchAndWaitsForActualEvent(){
        var doc=document();var b=board(doc);var trigger=node(b,"trigger");trigger.addProperty("type","function");trigger.addProperty("ability","use");trigger.addProperty("parentId","root");trigger.addProperty("enabled",false);trigger.add("params",new JsonObject());
        for(var e:b.getAsJsonArray("edges"))if(e.getAsJsonObject().get("to").getAsString().equals("trigger"))e.getAsJsonObject().addProperty("mount",true);
        var product=compile(doc);var c=new Context();assertFalse(plan(product,c).isEmpty());assertEquals("minecraft:stone",product.item().resolve(c).appearance());new CanvasEffectEngine().apply(plan(product,c));assertEquals("minecraft:apple",product.item().resolve(c).appearance());
    }
    @Test void delayedResultHasNoPrematureWriteAndSequenceStopsAtObject(){
        var doc=document();node(board(doc),"trigger").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}}"));
        var product=compile(doc);var c=new Context();assertTrue(plan(product,c).isEmpty());var p=product.item().events().stream().filter(e->e.delay()!=null).findFirst().orElseThrow();
        var accepted=p.triggerPriority(c);c.values.put("reality:player.sanity",100d);var result=p.evaluateFromTrigger(c,accepted);assertEquals(1,result.size());assertEquals("object_stage",result.getFirst().operation());
        var engine=new CanvasEffectEngine();engine.apply(engine.planEffects(result,Map.of(VariableDomain.ITEM,c.holder),id->Optional.empty()));assertEquals("minecraft:bread",product.item().resolve(c).appearance());
        var b=board(doc);node(b,"trigger").remove("mounts");b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"first\",\"type\":\"trigger\",\"event\":\"attack\"}"));
        for(var e:b.getAsJsonArray("edges"))if(e.getAsJsonObject().get("from").getAsString().equals("root"))e.getAsJsonObject().addProperty("to","first");edge(b,"first","trigger","next");
        var programs=compile(doc).item().events();assertTrue(programs.stream().anyMatch(e->e.sequence()!=null&&e.sequence().stages().size()==2));assertTrue(programs.stream().noneMatch(e->e.sequence()!=null&&e.sequence().stages().size()>2));
    }
    @Test void equalPriorityConflictAndStaleInstanceWriteFailAtomically(){
        var product=compile(document());var c=new Context();var item=product.item();var engine=new CanvasEffectEngine();
        var flow=item.canvas().nodes().getFirst().id();var ids=item.canvas().stages().entries();
        var a=new CanvasEventProgram.Effect("object_stage",VariableDomain.ITEM,new CanvasObjectStage(flow,ids.get(0)).key(),0,10,null,"a");
        var b=new CanvasEventProgram.Effect("object_stage",VariableDomain.ITEM,new CanvasObjectStage(flow,ids.get(1)).key(),0,10,null,"b");
        assertThrows(IllegalArgumentException.class,()->engine.planEffects(List.of(a,b),Map.of(VariableDomain.ITEM,c.holder),id->Optional.empty()));assertTrue(c.holder.stages.isEmpty());
        var higher=new CanvasEventProgram.Effect("object_stage",VariableDomain.ITEM,b.variable(),0,11,null,"b");engine.apply(engine.planEffects(List.of(a,higher),Map.of(VariableDomain.ITEM,c.holder),id->Optional.empty()));assertEquals(ids.get(1),c.holder.objectStage(flow));
        var pending=engine.planEffects(List.of(a),Map.of(VariableDomain.ITEM,c.holder),id->Optional.empty());var newer=UUID.randomUUID();c.holder.objectStage(flow,newer);assertThrows(IllegalStateException.class,()->engine.apply(pending));assertEquals(newer,c.holder.objectStage(flow),"failed stale write must not roll back a newer stage");
    }
}
