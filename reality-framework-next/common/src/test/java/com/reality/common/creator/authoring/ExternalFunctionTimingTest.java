package com.reality.common.creator.authoring;

import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

class ExternalFunctionTimingTest {
    static JsonObject document(String ability,String mounts){
        var doc=ExternalDirectTriggerTest.document();var b=board(doc);
        var fn=JsonParser.parseString("{\"id\":\"function\",\"type\":\"function\",\"ability\":\""+ability+"\",\"parentId\":\"root\",\"enabled\":true,\"params\":{}}").getAsJsonObject();
        if(ability.equals("eat"))fn.getAsJsonObject("params").addProperty("food",4);
        b.getAsJsonArray("nodes").add(fn);b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("from","function");
        edge(b,"root","function","next");b.getAsJsonArray("edges").get(b.getAsJsonArray("edges").size()-1).getAsJsonObject().addProperty("mount",true);
        node(b,"trigger").addProperty("event",ability);if(mounts!=null)node(b,"trigger").add("mounts",JsonParser.parseString(mounts));return doc;
    }
    static String waiting(){return "{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"},\"window\":{\"enabled\":true,\"startTick\":22000,\"endTick\":2000}}";}
    static void sibling(JsonObject b,String id,boolean delayed){
        var effect=node(b,"effect").deepCopy();effect.addProperty("id",id);b.getAsJsonArray("nodes").add(effect);
        if(!delayed){edge(b,"function",id,"next");return;}
        var trigger=node(b,"trigger").deepCopy();trigger.addProperty("id",id+"-trigger");trigger.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",9);b.getAsJsonArray("nodes").add(trigger);edge(b,"function",id+"-trigger","next");edge(b,id+"-trigger",id,"next");
    }
    @Test void capabilityWaitPreservesPrefixAndSuffixAndIndependentSiblings(){
        var doc=document("eat",waiting());var b=board(doc);sibling(b,"immediate",false);sibling(b,"later",true);var source=doc.deepCopy();
        var item=item(doc);assertEquals(3,item.events().size());var c=new ExternalCanvasCompilerTest.Context();
        var pending=item.events().stream().filter(e->e.delay()!=null&&e.delay().timer().ticks()==5).findFirst().orElseThrow();
        assertNotNull(pending.functionSource());assertEquals(4,pending.triggerPriority(c));assertTrue(pending.acceptsTime(23000));assertFalse(pending.acceptsTime(12000));
        c.values.put("reality:item.energy",0d);assertNull(pending.triggerPriority(c));assertEquals(1,pending.evaluateFromTrigger(c,4).size());
        c.values.put("reality:item.energy",50d);assertTrue(pending.evaluateFromTrigger(c,4).isEmpty());
        assertEquals(1,item.events().stream().filter(e->e.delay()==null).flatMap(e->e.evaluate(c).stream()).count());
        assertNotEquals(pending.id(),item.events().stream().filter(e->e.delay()!=null&&e.delay().timer().ticks()==9).findFirst().orElseThrow().id());
        assertEquals(source,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        var active=item(doc);node(b,"function").addProperty("enabled",false);assertEquals(active,item(doc),"Mounted subcard ignores the retired activation flag");
    }
    @Test void functionClockUsesOriginalOnceDailyAndLimitedCadenceNotTriggerDefault(){
        for(String mode:List.of("once","daily","interval","window")){
            var doc=document("tick",waiting());var b=board(doc);sibling(b,"immediate",false);sibling(b,"later",true);
            var params=JsonParser.parseString("{\"timerMode\":\""+mode+"\",\"timeUnit\":\"tick\",\"interval\":7,\"delay\":3,\"repeat\":2,\"dayTime\":23000,\"windowStart\":22000,\"windowEnd\":2000}").getAsJsonObject();node(b,"function").add("params",params);
            var programs=item(doc).events();assertEquals(3,programs.size());assertEquals(1,programs.stream().map(CanvasEventProgram::clockIdentity).distinct().count());
            for(var p:programs){assertEquals(mode,p.schedule().timerMode());assertEquals(7,p.schedule().interval());assertEquals(3,p.schedule().delay());assertEquals(2,p.schedule().repeat());
                for(long now:new long[]{0,3,7,10,20})for(long day:new long[]{1000,12000,23000})assertEquals(p.schedule().due(now,day,0,null,null),p.clockInputDue(now,day,0,null,null));
                if(p.delay()!=null)assertTrue(p.singlePeriodicDelay());
            }
        }
    }
    @Test void legacyCatalogsCannotPretendToSupportNewFunctionClockSemantics(){
        var doc=document("tick",waiting());node(board(doc),"function").add("params",JsonParser.parseString("{\"timerMode\":\"once\",\"delay\":3}"));var item=item(doc);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(38,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
        var hash=ItemDefinitionSnapshotStore.fingerprint(item);
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(16,hash,item.id(),item));
        assertThrows(IllegalArgumentException.class,()->new ItemAuthoringSourceStore.Source(16,item.id(),hash,"direct",doc));
        assertDoesNotThrow(()->new ItemAuthoringSourceStore.Source(ItemAuthoringSourceStore.FORMAT,item.id(),hash,"direct",doc));
    }
    @Test void wrongEventSecondClockAndMixedSourcesFailWithoutDiscardingDraft(){
        var doc=document("tick",waiting());var b=board(doc);node(b,"trigger").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("mode","interval");var duplicateClock=doc;assertThrows(IllegalArgumentException.class,()->item(duplicateClock));
        doc=document("eat",waiting());b=board(doc);node(b,"trigger").addProperty("event","attack");assertNotNull(item(doc).events().getFirst().sequence());
        doc=document("eat",waiting());b=board(doc);edge(b,"root","trigger","next");var mixed=doc;assertThrows(IllegalArgumentException.class,()->item(mixed));
    }
    @Test void physicalFunctionRetainsExplicitPlayerAudienceAcrossIntermediateChecks(){
        String audience="{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}";
        var doc=ExternalEntityCompilerTest.eventDocument("tick",audience,"target","add");var b=board(doc);var trigger=node(b,"event");trigger.add("mounts",JsonParser.parseString(waiting()));
        var fn=JsonParser.parseString("{\"id\":\"fn\",\"type\":\"function\",\"ability\":\"tick\",\"enabled\":true,\"parentId\":\"root\",\"params\":{\"timerMode\":\"once\",\"delay\":3}}").getAsJsonObject();fn.add("players",trigger.remove("players"));b.getAsJsonArray("nodes").add(fn);
        for(var raw:b.getAsJsonArray("edges")){var e=raw.getAsJsonObject();if("event".equals(e.get("to").getAsString()))e.addProperty("from","fn");}edge(b,"root","fn","next");b.getAsJsonArray("edges").get(b.getAsJsonArray("edges").size()-1).getAsJsonObject().addProperty("mount",true);
        var result=ExternalContentCompiler.compile(doc,"entity-content").entity();var event=result.events().getFirst();assertEquals("range",event.players().mode());assertNotNull(event.program().functionSource());assertTrue(event.program().singlePeriodicDelay());
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(16,List.of(result)));
        trigger.add("players",JsonParser.parseString(audience));assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
    }
    @Test void functionCanStartASequenceButNeverSuppliesALaterAction(){
        var doc=document("eat",null);var b=board(doc);node(b,"trigger").addProperty("event","attack");sibling(b,"immediate",false);
        var programs=item(doc).events();var p=programs.stream().filter(e->e.sequence()!=null).findFirst().orElseThrow();var c=new ExternalCanvasCompilerTest.Context();
        assertNotNull(p.functionSource());assertEquals(List.of(EventType.ON_EAT_COMPLETE,EventType.ON_DAMAGE),p.combination().events());
        c.values.put("reality:item.energy",0d);var eaten=p.advanceCombination(EventType.ON_EAT_COMPLETE,1,1,"eat",null,c);assertEquals(1,eaten.next().cursor(),"future guards do not block the actual capability input");
        var blocked=p.advanceCombination(EventType.ON_DAMAGE,2,2,"attack-bad",eaten.next(),c);assertEquals(eaten.next(),blocked.next());
        c.values.put("reality:item.energy",8d);assertTrue(p.advanceCombination(EventType.ON_DAMAGE,3,3,"attack",eaten.next(),c).fire());
        assertEquals(1,programs.stream().filter(e->e.sequence()==null).count());
        assertEquals(item(doc),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item(doc)),ItemBlueprint.class));
        var active=item(doc);node(b,"function").addProperty("enabled",false);assertEquals(active,item(doc),"Mounted subcard ignores the retired activation flag");
    }
    @Test void matchedFunctionGateIsOneInputAndSourceClockKeepsItsOnceCadence(){
        var doc=document("tick",null);var b=board(doc);node(b,"function").add("params",JsonParser.parseString("{\"timerMode\":\"once\",\"delay\":3}"));
        var next=JsonParser.parseString("{\"id\":\"next\",\"type\":\"trigger\",\"event\":\"use_air\"}").getAsJsonObject();b.getAsJsonArray("nodes").add(next);
        b.getAsJsonArray("edges").get(3).getAsJsonObject().addProperty("to","next");edge(b,"next","effect","next");
        var p=item(doc).events().getFirst();assertEquals(2,p.sequence().stages().size());assertNotNull(p.functionSource());assertEquals("once",p.schedule().timerMode());
        var c=new ExternalCanvasCompilerTest.Context();var first=p.advanceCombination(EventType.INTERVAL,3,3,"clock",null,c);assertEquals(1,first.next().cursor());
        assertTrue(p.advanceCombination(EventType.ON_USE_AIR,4,4,"use",first.next(),c).fire());assertFalse(p.clockInputDue(4,4,1,3L,null));
        node(b,"trigger").add("events",JsonParser.parseString("[\"tick\"]"));node(b,"trigger").addProperty("eventMode","all");
        var unary=item(doc).events().getFirst();assertEquals(2,unary.sequence().stages().size(),"ALL with one matching event must not request a second source occurrence");
        first=unary.advanceCombination(EventType.INTERVAL,3,3,"clock",null,c);assertEquals(1,first.next().cursor());assertTrue(unary.advanceCombination(EventType.ON_USE_AIR,4,4,"use",first.next(),c).fire());
    }
    @Test void explicitEquipmentOutletsStayIndependentWhenOneHasFollowupEvents(){
        var doc=document("equip",null);var b=board(doc);node(b,"function").addProperty("ability","equipment");node(b,"function").add("params",JsonParser.parseString("{\"slot\":\"mainhand\"}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"next\",\"type\":\"trigger\",\"event\":\"attack\"}"));b.getAsJsonArray("edges").get(3).getAsJsonObject().addProperty("to","next");edge(b,"next","effect","next");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"off\",\"type\":\"trigger\",\"event\":\"unequip\"}"));edge(b,"function","off","next");edge(b,"off","effect","next");
        var programs=item(doc).events();assertEquals(2,programs.size());assertEquals(1,programs.stream().filter(e->e.sequence()!=null).count());
    }
}
