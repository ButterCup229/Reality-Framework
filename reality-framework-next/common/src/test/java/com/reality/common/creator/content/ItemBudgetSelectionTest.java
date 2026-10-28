package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalItemTimeBudgetTest;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemBudgetView;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemBudgetSelectionTest {
    private static JsonObject document(boolean ground){
        var doc=ExternalItemTimeBudgetTest.document();var board=ExternalItemTimeBudgetTest.board(doc);
        board.addProperty("ownerId","one-original");
        var nodes=board.getAsJsonArray("nodes");
        nodes.add(JsonParser.parseString("""
            {"id":"view","type":"check","mode":"all","priority":10,"conditions":[{"source":"observer","ref":"timer:test:charge","op":">=","right":"number","value":1}]}
            """));
        nodes.add(JsonParser.parseString("""
            {"id":"apple","name":"已补满","type":"object","kind":"item","props":{"appearance":"minecraft:apple","handSkin":"minecraft:diamond"}}
            """));
        nodes.add(JsonParser.parseString("""
            {"id":"food","type":"function","parentId":"apple","ability":"eat","enabled":true,"params":{"food":7}}
            """));
        var edges=board.getAsJsonArray("edges");
        edges.add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"view\",\"port\":\"next\"}"));
        edges.add(JsonParser.parseString("{\"from\":\"view\",\"to\":\"apple\",\"port\":\"yes\"}"));
        edges.add(JsonParser.parseString("{\"from\":\"apple\",\"to\":\"food\",\"port\":\"next\",\"mount\":true}"));
        if(ground)doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").add(JsonParser.parseString("""
            {"id":"on-ground","name":"地面","ownerId":"one-original","form":"ground","nodes":[
            {"id":"base","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
            {"id":"view","type":"check","mode":"all","priority":10,"conditions":[{"source":"observer","ref":"timer:test:charge","op":">=","right":"number","value":1}]},
            {"id":"full","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}}],
            "edges":[{"from":"base","to":"view","port":"next"},{"from":"view","to":"full","port":"yes"}]}
            """));
        return doc;
    }
    private static StudioDataInput.Context context(double balance){return new StudioDataInput.Context(){
        public boolean available(VariableDomain domain){return true;}
        public boolean available(StudioDataInput.Subject subject){return subject.role()!=StudioDataInput.Role.TARGET;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return OptionalDouble.of(balance);}
    };}
    @Test void heldGroundAndCapabilitiesResolveFromSameExplicitReadWithoutGrantingValues(){
        var doc=document(true);var before=doc.deepCopy();var compiled=ExternalContentCompiler.compile(doc,"item-budget");var item=compiled.item();
        assertEquals(before,doc);assertEquals(1,compiled.definitions().size());assertEquals(1,item.budgets().size());
        assertEquals("minecraft:stick",item.resolve(context(0)).appearance());assertNull(item.resolve(context(0)).capabilities().food());
        assertEquals("minecraft:apple",item.resolve(context(1)).appearance());assertEquals(7,item.resolve(context(1)).capabilities().food().nutrition());
        assertEquals("minecraft:dirt",item.resolve(context(0),ItemBlueprint.Form.GROUND).appearance());
        assertEquals("minecraft:diamond",item.resolve(context(1),ItemBlueprint.Form.GROUND).appearance());
    }
    @Test void publicProjectionCannotExecuteStrippedGraphOrExposeTimers(){
        var item=ExternalItemTimeBudgetTest.compile(document(true));var projection=ItemDefinitionProjection.create(item);
        assertTrue(ItemDefinitionProjection.isPublic(projection));assertEquals(projection,ItemDefinitionProjection.create(projection));
        assertTrue(CanvasBudgetView.serverSelected(projection.canvas()));assertTrue(CanvasBudgetView.serverSelected(projection.ground()));
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(projection);assertFalse(json.contains("test:charge"));assertFalse(json.contains("pause_ready"));assertTrue(projection.visualReferences().isEmpty());
        assertEquals("minecraft:barrier",projection.resolve(context(100)).appearance());assertNull(projection.resolve(context(100)).capabilities().food());
        var node=item.resolve(context(1)).stateId();var key=new ItemBudgetView.Key(UUID.randomUUID(),item.id(),"","a".repeat(64),ItemBlueprint.Form.HELD);
        var selected=new ItemBudgetView(key,false,true,node).resolve(projection);
        assertEquals("minecraft:apple",selected.appearance());assertEquals("minecraft:diamond",selected.handAppearance());assertEquals(item.name(),selected.name());assertEquals(7,selected.capabilities().food().nutrition());
        assertNull(new ItemBudgetView(key,false,true,null).resolve(projection).capabilities().food());
        assertEquals("minecraft:barrier",new ItemBudgetView(key,false,true,UUID.randomUUID()).resolve(projection).appearance());
    }
    @Test void projectionsBypassDependencyCacheAndAlwaysAskForCurrentServerResult(){
        var item=ItemDefinitionProjection.create(ExternalItemTimeBudgetTest.compile(document(false)));var node=new UUID[]{item.canvas().nodes().getFirst().id()};
        var input=new CanvasBudgetView.Selection(){
            public boolean available(VariableDomain d){return false;}
            public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.empty();}
            public OptionalDouble builtin(VariableDomain d,String id){return OptionalDouble.empty();}
            public ItemBlueprint.Resolved selectedObject(CanvasItemProgram canvas,String name,String desc){return CanvasBudgetView.selected(canvas,node[0],name,desc);}
        };
        var cache=new ItemResolutionCache(2,2);assertEquals("minecraft:stick",cache.resolve(item,input).appearance());node[0]=item.canvas().nodes().getLast().id();
        assertEquals("minecraft:apple",cache.resolve(item,input).appearance());assertEquals(0,cache.size());
    }
    @Test void configurationRoleAndFormIdentityCannotBeInterchanged(){
        var item=ExternalItemTimeBudgetTest.compile(document(true));String revision=ItemDefinitionSnapshotStore.fingerprint(item);var physical=UUID.randomUUID();
        var key=new ItemBudgetView.Key(physical,item.id(),revision,revision,ItemBlueprint.Form.HELD);
        assertNotEquals(key,new ItemBudgetView.Key(physical,item.id(),"",revision,ItemBlueprint.Form.HELD));
        assertNotEquals(key,new ItemBudgetView.Key(physical,item.id(),revision,revision,ItemBlueprint.Form.GROUND));
        assertThrows(IllegalArgumentException.class,()->new ItemBudgetView.Key(physical,item.id(),revision,"f".repeat(64),ItemBlueprint.Form.HELD));
        var bad=document(false);var condition=ExternalItemTimeBudgetTest.node(bad,"view").getAsJsonArray("conditions").get(0).getAsJsonObject();
        condition.addProperty("source","target");assertThrows(RuntimeException.class,()->ExternalItemTimeBudgetTest.compile(bad));
        condition.addProperty("source","observer");condition.addProperty("ref","timer:test:unknown");assertThrows(RuntimeException.class,()->ExternalItemTimeBudgetTest.compile(bad));
    }
    @Test void sharedScopeIsSelfAndNewSemanticsRequireNewVersionButOldHashesStillRead(){
        var doc=document(true);ExternalItemTimeBudgetTest.node(doc,"t").getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value").addProperty("scope","shared");
        for(var raw:doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"))for(var node:raw.getAsJsonObject().getAsJsonArray("nodes"))if(node.getAsJsonObject().has("conditions"))node.getAsJsonObject().getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","self");
        var item=ExternalItemTimeBudgetTest.compile(doc);assertEquals("minecraft:diamond",item.resolve(context(1),ItemBlueprint.Form.GROUND).appearance());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(31,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(32,List.of(item)));
        String hash=ItemDefinitionSnapshotStore.fingerprint(item);assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(9,hash,item.id(),item));
        assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(10,hash,item.id(),item));
        var source=ItemAuthoringSourceStore.create(item.id(),doc,"item-budget",item);assertEquals(ItemAuthoringSourceStore.FORMAT,source.format());
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(9,source.template(),source.definitionHash(),source.board(),source.document(),source.textures()));
        assertEquals(item,ExternalItemTimeBudgetTest.compile(source.document()));
    }
    @Test void privateConditionChangeHasDifferentRevisionEvenWithIdenticalPublicObjects(){
        var a=document(false);var first=ExternalItemTimeBudgetTest.compile(a);
        ExternalItemTimeBudgetTest.node(a,"view").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("value",2);
        var next=ExternalItemTimeBudgetTest.compile(a);assertEquals(ItemDefinitionProjection.create(first),ItemDefinitionProjection.create(next));
        assertNotEquals(ItemDefinitionSnapshotStore.fingerprint(first),ItemDefinitionSnapshotStore.fingerprint(next));
    }
    @Test void groundCannotBorrowUnrelatedBoardOrChangeTimerThroughAutomaticEffects(){
        var doc=document(true);var boards=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
        var ground=boards.get(1).getAsJsonObject();ground.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"tick\",\"type\":\"trigger\",\"event\":\"tick\",\"ticks\":20}"));
        ground.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"write\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"actor\",\"ref\":\"timer:test:charge\",\"value\":1}"));
        ground.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"full\",\"to\":\"tick\",\"port\":\"next\"}"));
        ground.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"tick\",\"to\":\"write\",\"port\":\"next\"}"));
        assertThrows(RuntimeException.class,()->ExternalItemTimeBudgetTest.compile(doc));
    }
}
