package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
public class ExternalCanvasCompilerTest {
    @Test void hiddenPlayerValuesStillDriveBothAppearanceBranches() {
        var doc = document();
        var studio = doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        studio.getAsJsonArray("variables").get(0).getAsJsonObject().addProperty("playerVisible", false);
        var product = ExternalContentCompiler.compile(doc, "conditional");
        assertFalse(product.definitions().stream().filter(d -> d.domain() == VariableDomain.PLAYER).findFirst().orElseThrow().playerVisible());
        assertEquals(ExternalVariableDefinitions.parse(studio).get("player.sanity"),
                product.definitions().stream().filter(d -> d.domain() == VariableDomain.PLAYER).findFirst().orElseThrow());
        var context = new Context();
        assertEquals("minecraft:apple", product.item().resolve(context).appearance());
        context.values.put("reality:player.sanity", 80d);
        assertEquals("minecraft:bread", product.item().resolve(context).appearance());
    }

    @Test void catalogVisibilityDefaultsTrueAndRejectsNonBooleanInput() {
        var studio = document().getAsJsonObject("privateContent").getAsJsonObject("studio");
        assertTrue(ExternalVariableDefinitions.parse(studio).values().stream().allMatch(com.reality.core.variable.VariableDefinition::playerVisible));
        var player = studio.getAsJsonArray("variables").get(0).getAsJsonObject();
        for (var invalid : List.of(JsonNull.INSTANCE, new JsonPrimitive("false"), new JsonPrimitive(0))) {
            player.add("playerVisible", invalid);
            assertThrows(IllegalArgumentException.class, () -> ExternalVariableDefinitions.parse(studio));
        }
    }

    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"player.sanity","name":"理智","domain":"player","initial":50},{"id":"world.pollution","name":"污染","domain":"world","initial":0},{"id":"item.energy","name":"能量","domain":"item","initial":8}],"canvas":{"boards":[{"id":"conditional","name":"异变果实","form":"held","values":{"item.energy":8},"nodes":[
        {"id":"root","type":"object","kind":"item","groupId":"root","name":"默认","props":{"appearance":"minecraft:stone"}},
        {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"actor","ref":"player.sanity","op":"<","right":"number","value":30},{"source":"world","ref":"world.pollution","op":">=","right":"number","value":5},{"source":"self","ref":"item.energy","op":">","right":"number","value":0}]},
        {"id":"apple","type":"object","kind":"item","groupId":"root","name":"苹果","props":{"appearance":"minecraft:apple"}},
        {"id":"bread","type":"object","kind":"item","groupId":"root","name":"面包","props":{"appearance":"minecraft:bread"}},
        {"id":"eat","type":"function","ability":"eat","enabled":true,"parentId":"apple","params":{"food":7}}],
        "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"apple","port":"yes"},{"from":"check","to":"bread","port":"no"},{"from":"apple","to":"eat","port":"next","mount":true}]}]}}}}
        """).getAsJsonObject();}
    public static class Context implements StudioDataInput.Context {
        public final Map<String,Double> values=new HashMap<>(Map.of("reality:player.sanity",20d,"reality:world.pollution",5d,"reality:item.energy",8d));
        int reads;
        public boolean available(VariableDomain d){return true;}
        public OptionalDouble variable(VariableDomain d,VariableId id){reads++;var v=values.get(id.toString());return v==null?OptionalDouble.empty():OptionalDouble.of(v);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
    }
    @Test void multiSourceConditionsAndBothBranchesAreLiveAndFoodBelongsToChosenObject(){
        var doc=document();var unchanged=doc.deepCopy();var product=ExternalContentCompiler.compile(doc,"conditional");var c=new Context();
        assertEquals(3,product.definitions().size());assertEquals(8d,product.item().initialValues().get("reality:item.energy"));
        assertEquals("minecraft:apple",product.item().resolve(c).appearance());assertEquals(7,product.item().resolve(c).capabilities().food().nutrition());
        for(String key:List.of("reality:world.pollution","reality:item.energy")){double before=c.values.get(key);c.values.put(key,0d);assertEquals("minecraft:bread",product.item().resolve(c).appearance());assertNull(product.item().resolve(c).capabilities().food());c.values.put(key,before);}
        c.values.put("reality:player.sanity",50d);assertEquals("minecraft:bread",product.item().resolve(c).appearance());
        c.values.remove("reality:player.sanity");assertEquals("minecraft:bread",product.item().resolve(c).appearance());assertEquals(unchanged,doc);
        var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class);assertEquals(product.item(),restored);
    }
    @Test void cacheSharesSameInputsButInvalidatesRelatedChangesAndDefinitionEdits(){
        var item=ExternalContentCompiler.compile(document(),"conditional").item();var cache=new ItemResolutionCache(2,4);var c=new Context();
        var result=cache.resolve(item,c);for(int i=0;i<10000;i++){c.values.put("unrelated",(double)i);assertSame(result,cache.resolve(item,c));}
        assertEquals(1,cache.evaluations());assertEquals(10000,cache.hits());
        c.values.put("reality:item.energy",0d);assertEquals("minecraft:bread",cache.resolve(item,c).appearance());assertEquals(2,cache.evaluations());
        c.values.remove("reality:item.energy");cache.resolve(item,c);assertEquals(3,cache.evaluations());
        var changed=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class);cache.resolve(changed,c);assertEquals(4,cache.evaluations());
        for(int i=0;i<40;i++){c.values.put("reality:item.energy",(double)i);cache.resolve(changed,c);}assertTrue(cache.size()<=2*4,"variant capacity is per definition identity, including private overrides");
    }
    @Test void validatesEveryBranchBeforePublication(){
        var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").addProperty("modelAsset","unsupported");
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"conditional"));
        board.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").remove("modelAsset");
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"bread\",\"to\":\"root\",\"port\":\"next\"}"));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"conditional"));
    }
    @Test void overlappingSamePriorityFailsClosedAndHigherPriorityWins(){
        var input=StudioDataInput.variable(VariableDomain.PLAYER,"reality:player.sanity");
        var yes=new CanvasItemProgram.Test(input,"<",StudioDataInput.constant(100));
        var nodes=List.of(new CanvasItemProgram.Node(UUID.randomUUID(),"默认","minecraft:stone",null,true,List.of(),0,List.of(new CanvasItemProgram.Edge(1,true),new CanvasItemProgram.Edge(2,true))),
            new CanvasItemProgram.Node(UUID.randomUUID(),"条件1",null,null,true,List.of(yes),10,List.of(new CanvasItemProgram.Edge(3,true))),
            new CanvasItemProgram.Node(UUID.randomUUID(),"条件2",null,null,true,List.of(yes),10,List.of(new CanvasItemProgram.Edge(4,true))),
            new CanvasItemProgram.Node(UUID.randomUUID(),"苹果","minecraft:apple",new ItemBlueprint.Food(4,0,32,false,true),true,List.of(),0,List.of()),
            new CanvasItemProgram.Node(UUID.randomUUID(),"面包","minecraft:bread",null,true,List.of(),0,List.of()));
        assertEquals("条件冲突",new CanvasItemProgram(nodes).resolve("测试","",new Context()).stateName());
        var higher=new ArrayList<>(nodes);var n=nodes.get(2);higher.set(2,new CanvasItemProgram.Node(n.id(),n.name(),null,null,n.all(),n.tests(),20,n.outputs()));
        assertEquals("minecraft:bread",new CanvasItemProgram(higher).resolve("测试","",new Context()).appearance());
    }
    @Test void equalLookingParallelObjectsCannotHideConflictingEventOutputs(){
        var doc=document();var b=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").addProperty("appearance","minecraft:apple");
        b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("port","yes");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"eat2\",\"type\":\"function\",\"parentId\":\"bread\",\"ability\":\"eat\",\"enabled\":true,\"params\":{\"food\":7}}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"bread\",\"to\":\"eat2\",\"port\":\"next\",\"mount\":true}"));
        for(String ability:List.of("eat","eat2")){
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out-"+ability+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"item.energy\",\"value\":"+(ability.equals("eat")?1:2)+"}"));
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+ability+"\",\"to\":\"out-"+ability+"\",\"port\":\"next\"}"));
        }
        assertEquals("条件冲突",ExternalContentCompiler.compile(doc,"conditional").item().resolve(new Context()).stateName());
        b.getAsJsonArray("nodes").get(b.getAsJsonArray("nodes").size()-1).getAsJsonObject().addProperty("value",1);
        assertNotNull(ExternalContentCompiler.compile(doc,"conditional").item().resolve(new Context()).stateId(),"identical behavior with different card identities is not a conflict");
    }
    @Test void eventEffectsUseSelectedObjectAndPlanAllTargetsBeforeWriting(){
        var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        for(String target:List.of("actor","world","self")){String ref=switch(target){case "actor"->"player.sanity";case "world"->"world.pollution";default->"item.energy";};
            var node=new JsonObject();node.addProperty("id",target);node.addProperty("type","effect");node.addProperty("effect","add");node.addProperty("target",target);node.addProperty("ref",ref);node.addProperty("value",-1);board.getAsJsonArray("nodes").add(node);
            var e=new JsonObject();e.addProperty("from","eat");e.addProperty("to",target);e.addProperty("port","next");board.getAsJsonArray("edges").add(e);}
        var product=ExternalContentCompiler.compile(doc,"conditional");var context=new Context();var owner=product.item().resolve(context).stateId();
        var player=com.reality.core.holder.SimpleVariableHolder.player("p");var world=new com.reality.core.holder.SimpleVariableHolder(com.reality.core.holder.HolderType.WORLD,"w");var self=new com.reality.core.holder.SimpleVariableHolder(com.reality.core.holder.HolderType.ITEM,"i");
        var p=VariableId.parse("player.sanity");var w=VariableId.parse("world.pollution");var i=VariableId.parse("item.energy");player.set(p,20);world.set(w,5);
        var holders=Map.of(VariableDomain.PLAYER,(com.reality.core.holder.VariableHolder)player,VariableDomain.WORLD,world,VariableDomain.ITEM,self);
        java.util.function.Function<VariableId,Optional<com.reality.core.variable.VariableDefinition>> defs=id->product.definitions().stream().filter(d->d.id().equals(id)).findFirst();
        var engine=new CanvasEffectEngine();assertThrows(IllegalArgumentException.class,()->engine.plan(product.item(),owner,com.reality.core.event.EventType.ON_EAT_COMPLETE,context,holders,defs));assertEquals(20,player.get(p));assertEquals(5,world.get(w));
        self.set(i,8);var writes=engine.plan(product.item(),owner,com.reality.core.event.EventType.ON_EAT_COMPLETE,context,holders,defs);assertEquals(3,writes.size());engine.apply(writes);assertEquals(19,player.get(p));assertEquals(4,world.get(w));assertEquals(7,self.get(i));
        assertTrue(engine.plan(product.item(),UUID.randomUUID(),com.reality.core.event.EventType.ON_EAT_COMPLETE,context,holders,defs).isEmpty());
        assertTrue(engine.plan(product.item(),owner,com.reality.core.event.EventType.ON_USE_COMPLETE,context,holders,defs).isEmpty());
        assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class));
    }

}
