package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalDirectTriggerTest {
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"item.energy","name":"能量","domain":"item","initial":8}],"canvas":{"boards":[{"id":"direct","name":"直接事件","values":{"item.energy":8},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"pre","type":"check","mode":"all","priority":4,"conditions":[{"source":"self","ref":"item.energy","op":">","right":"number","value":0}]},
        {"id":"trigger","type":"trigger","event":"eat"},
        {"id":"post","type":"check","mode":"all","priority":9,"conditions":[{"source":"self","ref":"item.energy","op":"<","right":"number","value":10}]},
        {"id":"effect","type":"effect","effect":"add","target":"self","ref":"item.energy","value":-1}],
        "edges":[{"from":"root","to":"pre","port":"next"},{"from":"pre","to":"trigger","port":"yes"},{"from":"trigger","to":"post","port":"next"},{"from":"post","to":"effect","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    public static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject node(JsonObject b,String id){for(var n:b.getAsJsonArray("nodes"))if(n.getAsJsonObject().get("id").getAsString().equals(id))return n.getAsJsonObject();throw new AssertionError(id);}
    public static void edge(JsonObject b,String from,String to,String port){b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+from+"\",\"to\":\""+to+"\",\"port\":\""+port+"\"}"));}
    public static ItemBlueprint item(JsonObject doc){return ExternalContentCompiler.compile(doc,"direct").item();}
    public static List<CanvasEventProgram.Effect> effects(ItemBlueprint item,ExternalCanvasCompilerTest.Context c,EventType event){var owner=item.resolve(c).stateId();return item.events().stream().filter(p->p.owner().equals(owner)&&p.event()==event).flatMap(p->p.evaluate(c).stream()).toList();}

    @Test void directTriggerHonorsBothGuardsWithoutGrantingCapabilitiesOrPollingEventOnlyInputs(){
        var doc=document();var original=doc.deepCopy();var item=item(doc);var c=new ExternalCanvasCompilerTest.Context();
        assertEquals(1,item.canvas().nodes().size());assertTrue(item.references().isEmpty());
        assertNull(item.resolve(c).capabilities().food(),"an eat listener must not grant an edible ability");assertEquals(0,c.reads);
        assertEquals(1,effects(item,c,EventType.ON_EAT_COMPLETE).size());assertEquals(9,effects(item,c,EventType.ON_EAT_COMPLETE).getFirst().priority());
        assertTrue(effects(item,c,EventType.ON_USE_COMPLETE).isEmpty());
        for(double v:new double[]{0,10,100}){c.values.put("reality:item.energy",v);assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());}
        c.values.remove("reality:item.energy");assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());
        assertEquals(original,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void parallelTriggersAndMountedOutletShareEffectExactlyOnce(){
        var doc=document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"second\",\"type\":\"trigger\",\"event\":\"eat\"}"));edge(b,"root","second","next");edge(b,"second","effect","next");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"eat\",\"type\":\"function\",\"ability\":\"eat\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"food\":4}}"));
        edge(b,"root","eat","next");b.getAsJsonArray("edges").get(b.getAsJsonArray("edges").size()-1).getAsJsonObject().addProperty("mount",true);edge(b,"eat","effect","next");
        var item=item(doc);assertEquals(1,item.events().size());assertEquals(1,effects(item,new ExternalCanvasCompilerTest.Context(),EventType.ON_EAT_COMPLETE).size());assertNotNull(item.resolve(new ExternalCanvasCompilerTest.Context()).capabilities().food());
        node(b,"eat").addProperty("enabled",false);assertEquals(1,effects(item(doc),new ExternalCanvasCompilerTest.Context(),EventType.ON_EAT_COMPLETE).size());
    }
    @Test void distinctEventsCanReachTheSameEffectWithoutLeakingAcrossEventTypes(){
        var doc=document();var b=board(doc);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"drop\",\"type\":\"trigger\",\"event\":\"drop\"}"));edge(b,"root","drop","next");edge(b,"drop","effect","next");
        var item=item(doc);var c=new ExternalCanvasCompilerTest.Context();c.values.put("reality:item.energy",100d);
        assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());assertEquals(1,effects(item,c,EventType.ON_DROP).size());
    }
    @Test void previousFormCannotExecuteItsDirectBranchAndDataReadsNeverExecuteEffects(){
        var doc=document();var b=board(doc);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"apple\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:bread\"}}"));edge(b,"pre","apple","yes");
        var item=item(doc);var c=new ExternalCanvasCompilerTest.Context();assertEquals("minecraft:bread",item.resolve(c).appearance());assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());
        for(int i=0;i<10000;i++)item.resolve(c);assertEquals(8,c.values.get("reality:item.energy"));
    }
    @Test void sameLookingFormsWithDifferentDirectBehaviorConflict(){
        var doc=ExternalCanvasCompilerTest.document();var b=board(doc);b.addProperty("id","direct");
        b.getAsJsonArray("nodes").remove(4);b.getAsJsonArray("edges").remove(3);
        node(b,"bread").getAsJsonObject("props").addProperty("appearance","minecraft:apple");b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("port","yes");
        for(String owner:List.of("apple","bread")){
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"t-"+owner+"\",\"type\":\"trigger\",\"event\":\"drop\"}"));
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"e-"+owner+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"item.energy\",\"value\":"+(owner.equals("apple")?1:2)+"}"));edge(b,owner,"t-"+owner,"next");edge(b,"t-"+owner,"e-"+owner,"next");
        }
        assertEquals("条件冲突",item(doc).resolve(new ExternalCanvasCompilerTest.Context()).stateName());
        node(b,"e-bread").addProperty("value",1);assertNotNull(item(doc).resolve(new ExternalCanvasCompilerTest.Context()).stateId());
    }
    @Test void effectsCannotBypassTheTriggerEvenWhenSharedWithAValidBranch(){
        var doc=document();edge(board(doc),"pre","effect","no");assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void sequentialTriggersCannotPretendToBeSimultaneousOrIgnoreMounts(){
        var doc=document();var b=board(doc);var n=node(b,"post");n.addProperty("type","trigger");n.addProperty("event","eat");b.getAsJsonArray("edges").get(3).getAsJsonObject().addProperty("port","next");
        assertTrue(item(doc).events().stream().anyMatch(p->p.sequence()!=null),"consecutive real inputs retain explicit sequence metadata");
        var mounted=document();node(board(mounted),"trigger").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true}}"));assertThrows(IllegalArgumentException.class,()->item(mounted));
    }
    @Test void unsupportedOutputOnDisabledFunctionIsStillRejected(){
        var doc=document();var b=board(doc);var trigger=node(b,"trigger");trigger.addProperty("type","function");trigger.addProperty("parentId","root");trigger.addProperty("ability","use");trigger.addProperty("enabled",false);trigger.add("params",new JsonObject());
        b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("from","root");b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("port","next");b.getAsJsonArray("edges").get(1).getAsJsonObject().addProperty("mount",true);node(b,"effect").addProperty("effect","not-implemented");
        assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    public static JsonObject rangeMount(){return JsonParser.parseString("""
        {"range":{"enabled":true,"mode":"inside","region":{"subject":"actor","shape":"box","origin":"fixed","dimension":"minecraft:overworld","minX":0,"minY":0,"minZ":0,"maxX":10,"maxY":10,"maxZ":10}}}
        """).getAsJsonObject();}
    @Test void mountedRangeChecksActualPositionIncludingDimensionAndUnavailableTarget(){
        var doc=document();node(board(doc),"trigger").add("mounts",rangeMount());var unchanged=doc.deepCopy();var item=item(doc);
        class Spatial extends ExternalCanvasCompilerTest.Context{CanvasRegion.Position position;@Override public CanvasRegion.Position position(String subject){return subject.equals("actor")?position:null;}}
        var c=new Spatial();assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());
        c.position=new CanvasRegion.Position(5,5,5,"minecraft:overworld");assertEquals(1,effects(item,c,EventType.ON_EAT_COMPLETE).size());
        c.position=new CanvasRegion.Position(10,10,10,"minecraft:overworld");assertEquals(1,effects(item,c,EventType.ON_EAT_COMPLETE).size());
        c.position=new CanvasRegion.Position(11,5,5,"minecraft:overworld");assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());
        c.position=new CanvasRegion.Position(5,5,5,"minecraft:the_nether");assertTrue(effects(item,c,EventType.ON_EAT_COMPLETE).isEmpty());
        assertEquals(unchanged,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        node(board(doc),"trigger").getAsJsonObject("mounts").getAsJsonObject("range").addProperty("enabled",false);
        assertEquals(1,effects(item(doc),new ExternalCanvasCompilerTest.Context(),EventType.ON_EAT_COMPLETE).size());
    }
    @Test void sharedOutputCanBeReachedThroughAnotherSpatiallyAllowedTriggerExactlyOnce(){
        var doc=document();var b=board(doc);node(b,"trigger").add("mounts",rangeMount());
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"other\",\"type\":\"trigger\",\"event\":\"eat\"}"));edge(b,"root","other","next");edge(b,"other","effect","next");
        var item=item(doc);assertEquals(1,effects(item,new ExternalCanvasCompilerTest.Context(),EventType.ON_EAT_COMPLETE).size());
        var inside=new ExternalCanvasCompilerTest.Context(){@Override public CanvasRegion.Position position(String subject){return new CanvasRegion.Position(5,5,5,"minecraft:overworld");}};
        assertEquals(1,effects(item,inside,EventType.ON_EAT_COMPLETE).size());
    }
    @Test void unsupportedTransitionsAndInvalidDisabledMountsNeverSilentlyPublish(){
        var doc=document();var mount=rangeMount();node(board(doc),"trigger").add("mounts",mount);
        mount.getAsJsonObject("range").addProperty("mode","enter");assertThrows(IllegalArgumentException.class,()->item(doc));
        mount.getAsJsonObject("range").addProperty("enabled",false);assertNotNull(item(doc));
        mount.getAsJsonObject("range").getAsJsonObject("region").addProperty("shape","unknown");assertThrows(IllegalArgumentException.class,()->item(doc));
        node(board(doc),"trigger").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":false,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":1.5,\"exit\":\"cancel\"}}"));assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void tickTriggerCompilesPersistentClockTogetherWithSpatialGate(){
        var doc=document();var trigger=node(board(doc),"trigger");trigger.addProperty("event","tick");trigger.add("mounts",rangeMount());
        trigger.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"second\",\"ticks\":2,\"exit\":\"cancel\"}"));
        var item=item(doc);var program=item.events().getFirst();assertEquals(EventType.INTERVAL,program.event());assertNotNull(program.id());
        assertFalse(program.schedule().due(0,0,0,null));assertFalse(program.schedule().due(39,39,0,null));assertTrue(program.schedule().due(40,40,0,null));assertFalse(program.schedule().due(40,40,1,40L));
        assertTrue(effects(item,new ExternalCanvasCompilerTest.Context(),EventType.INTERVAL).isEmpty(),"unavailable actor cannot pass range");
        var inside=new ExternalCanvasCompilerTest.Context(){@Override public CanvasRegion.Position position(String subject){return new CanvasRegion.Position(5,5,5,"minecraft:overworld");}};
        assertEquals(1,effects(item,inside,EventType.INTERVAL).size());assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void rawTickRetainsExactIntervalAndIndependentClocksCannotDuplicateSharedOutput(){
        var doc=document();var b=board(doc);var trigger=node(b,"trigger");trigger.addProperty("event","tick");trigger.addProperty("ticks",7);
        assertEquals(7,item(doc).events().getFirst().schedule().interval());trigger.addProperty("ticks",1.5);assertThrows(IllegalArgumentException.class,()->item(doc));trigger.addProperty("ticks",0);assertThrows(IllegalArgumentException.class,()->item(doc));trigger.addProperty("ticks",7);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"clock2\",\"type\":\"trigger\",\"event\":\"tick\",\"ticks\":10}"));edge(b,"root","clock2","next");edge(b,"clock2","effect","next");
        var item=item(doc);assertEquals(2,item.events().size());
        var c=new ExternalCanvasCompilerTest.Context();var holder=new com.reality.core.holder.SimpleVariableHolder(com.reality.core.holder.HolderType.ITEM,"test");holder.set(com.reality.core.id.VariableId.parse("item.energy"),8);
        var product=ExternalContentCompiler.compile(doc,"direct");
        var writes=new CanvasEffectEngine().plan(item,item.resolve(c).stateId(),EventType.INTERVAL,c,Map.of(com.reality.core.variable.VariableDomain.ITEM,holder),id->product.definitions().stream().filter(d->d.id().equals(id)).findFirst());
        assertEquals(1,writes.size());assertEquals(7d,writes.getFirst().after());
    }
    @Test void sharedTriggerAcrossFormsHasDistinctPersistentClockIdentity(){
        var doc=document();var b=board(doc);node(b,"trigger").addProperty("event","tick");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"apple\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:bread\"}}"));edge(b,"pre","apple","yes");edge(b,"apple","trigger","next");
        var programs=item(doc).events();assertEquals(2,programs.size());assertNotEquals(programs.get(0).id(),programs.get(1).id());
    }
    @Test void combinationRoundTripsAndNeverFiresThroughStatelessPlanner(){
        var doc=document();var trigger=node(board(doc),"trigger");trigger.add("events",JsonParser.parseString("[\"eat\",\"attack\",\"drop\"]"));trigger.addProperty("eventMode","all");trigger.addProperty("eventWindow",100);
        var product=ExternalContentCompiler.compile(doc,"direct");var item=product.item();var program=item.events().getFirst();
        assertEquals("all",program.combination().mode());assertTrue(program.accepts(EventType.ON_DROP));assertTrue(item.requiresIndividual());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        var c=new ExternalCanvasCompilerTest.Context();assertTrue(program.reachesTrigger(c));c.values.put("reality:item.energy",0d);assertFalse(program.reachesTrigger(c));
        assertTrue(new CanvasEffectEngine().plan(item,program.owner(),EventType.ON_DROP,c,Map.of(),id->Optional.empty()).isEmpty());
        trigger.addProperty("eventWindow",0.5);assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void combinationCannotSilentlyDisappearAfterFunctionOrIgnoreSpatialGate(){
        var doc=document();var b=board(doc);var trigger=node(b,"trigger");trigger.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));trigger.addProperty("eventMode","all");trigger.add("mounts",rangeMount());
        assertFalse(item(doc).events().getFirst().reachesTrigger(new ExternalCanvasCompilerTest.Context()));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"food\",\"type\":\"function\",\"ability\":\"eat\",\"enabled\":true,\"parentId\":\"root\",\"params\":{\"food\":4}}"));
        edge(b,"root","food","next");b.getAsJsonArray("edges").get(b.getAsJsonArray("edges").size()-1).getAsJsonObject().addProperty("mount",true);edge(b,"food","trigger","next");
        assertThrows(IllegalArgumentException.class,()->item(doc),"a functional sequence still cannot share its trigger with a direct object entry");
    }
    @Test void delayedTriggerPreservesAcceptedPrefixPriorityAndEvaluatesSuffixAtCompletion(){
        var doc=document();var trigger=node(board(doc),"trigger");trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"second\",\"ticks\":2,\"exit\":\"continue\"}}"));
        var item=item(doc);var p=item.events().getFirst();assertEquals(40,p.delay().timer().duration());assertTrue(item.requiresIndividual());
        var c=new ExternalCanvasCompilerTest.Context();assertEquals(4,p.triggerPriority(c));
        c.values.put("reality:item.energy",0d);assertNull(p.triggerPriority(c));assertEquals(1,p.evaluateFromTrigger(c,4).size(),"previously accepted precondition is not retried");
        c.values.put("reality:item.energy",100d);assertTrue(p.evaluateFromTrigger(c,4).isEmpty(),"conditions after trigger use completion values");
        assertTrue(new CanvasEffectEngine().plan(item,p.owner(),EventType.ON_EAT_COMPLETE,c,Map.of(),id->Optional.empty()).isEmpty());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
}
