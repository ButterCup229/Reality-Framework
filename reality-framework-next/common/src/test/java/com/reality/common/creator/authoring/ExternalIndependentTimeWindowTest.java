package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalIndependentTimeWindowTest {
    public static JsonObject independent(){return JsonParser.parseString("""
        {"window":{"enabled":true,"startTick":22000,"endTick":2000}}
        """).getAsJsonObject();}
    public static JsonObject delayed(){var result=independent();result.add("timer",JsonParser.parseString("""
        {"enabled":true,"mode":"delay","unit":"tick","ticks":7,"exit":"continue"}
        """));return result;}
    private static CanvasTimeWindow expected(){return new CanvasTimeWindow(22000,2000);}
    private static JsonObject trigger(JsonObject doc){return node(board(doc),"trigger");}

    @Test void itemActualActionCanGateInputAndWaitWithoutMutatingAuthorSource(){
        var doc=document();trigger(doc).add("mounts",delayed());var original=doc.deepCopy();
        var item=item(doc);var event=item.events().getFirst();
        assertEquals(expected(),event.timeWindow());assertEquals(expected(),event.delay().timeWindow());
        assertEquals(7,event.delay().timer().duration());assertNull(event.schedule());assertNull(event.combination());
        assertTrue(event.acceptsTime(1000));assertFalse(event.acceptsTime(3000));assertEquals(original,doc);
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }

    @Test void itemPeriodicAnyAllAndOrderedAcceptEitherMemberOrderAndEitherWindowEncoding(){
        for(String mode:List.of("any","all","ordered"))for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"}))
            for(JsonObject mounts:List.of(ExternalTimeWindowTest.window(),independent(),delayed())){
                var doc=ExternalItemIntervalTest.document(mode,events);trigger(doc).add("mounts",mounts);var original=doc.deepCopy();
                var item=item(doc);var event=item.events().getFirst();assertTrue(event.periodicCombination());
                assertEquals(mode,event.combination().mode());assertEquals(20,event.schedule().interval());assertEquals(expected(),event.timeWindow());
                assertEquals(mounts.has("timer")&&mounts.getAsJsonObject("timer").get("mode").getAsString().equals("delay"),event.delay()!=null);
                assertEquals(original,doc);assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
            }
    }

    @Test void globalPeriodicAnyAllAndOrderedKeepTimeConditionsAtRuleEnvelope(){
        for(String mode:List.of("any","all","ordered"))for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"}))
            for(JsonObject mounts:List.of(ExternalTimeWindowTest.window(),independent(),delayed())){
                var doc=ExternalRuleIntervalTest.document(mode,events);trigger(doc).add("mounts",mounts);var original=doc.deepCopy();
                var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertEquals(List.of(events),rule.listenedEvents());
                assertEquals(mode,rule.combination().mode());assertEquals(20,rule.ticks());assertEquals(expected(),rule.mounts().timeWindow());
                assertNull(rule.program().events().getFirst().timeWindow());assertNull(rule.program().events().getFirst().delay());
                assertEquals(List.of(),rule.scheduledInputs(61,false));assertEquals(List.of("tick"),rule.scheduledInputs(80,false));
                assertEquals(original,doc);assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
            }
    }

    @Test void disabledNewWindowKeepsLegacyExecutableBytesAndAuthorParameters(){
        var doc=document();var originalItem=item(doc);var mounts=independent();mounts.getAsJsonObject("window").addProperty("enabled",false);
        trigger(doc).add("mounts",mounts);var originalDoc=doc.deepCopy();var updated=item(doc);
        assertEquals(originalItem,updated);assertEquals(ItemDefinitionSnapshotStore.fingerprint(originalItem),ItemDefinitionSnapshotStore.fingerprint(updated));
        assertEquals(com.reality.common.creator.schema.CreatorJson.JSON.toJson(originalItem),com.reality.common.creator.schema.CreatorJson.JSON.toJson(updated));assertEquals(originalDoc,doc);
        var decoded=ExternalItemEventCompiler.parseMounts(mounts);assertFalse(decoded.window().enabled());assertEquals(22000,decoded.window().startTick());
        assertNull(decoded.timeWindow());assertTrue(decoded.acceptsTime(3000));
    }

    @Test void newWindowCannotHideASecondIntervalOrUnsupportedAutomaticInput(){
        for(var events:List.of(new String[]{"eat","tick"},new String[]{"tick","eat"})){
            var mounts=delayed();mounts.getAsJsonObject("timer").addProperty("mode","interval");
            var item=ExternalItemIntervalTest.document("all",events);trigger(item).add("mounts",mounts);
            assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(item));
            var global=ExternalRuleIntervalTest.document("all",events);trigger(global).add("mounts",mounts);
            assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(global,"daily"));
        }
        for(String event:List.of("tick","change","sustain")){
            var item=document();trigger(item).addProperty("event",event);trigger(item).add("mounts",independent());
            if(event.equals("tick"))assertTrue(ExternalDirectTriggerTest.item(item).events().getFirst().singlePeriodicWindow());
            else if(event.equals("change"))assertTrue(ExternalDirectTriggerTest.item(item).events().getFirst().reactiveWindow());
            else assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(item));
            var global=ExternalRuleCompilerTest.document();trigger(global).addProperty("event",event);trigger(global).add("mounts",independent());
            if(event.equals("tick"))assertTrue(ExternalRuleCompiler.compile(global,"daily").rule().singlePeriodicWindow());
            else if(event.equals("change"))assertTrue(ExternalRuleCompiler.compile(global,"daily").rule().reactiveWindow());
            else assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(global,"daily"));
        }
    }

    @Test void blockEntityAndGroundPreservePeriodicCombinationWindows(){
        var block=ExternalBlockEventTest.document();var bt=ExternalBlockEventTest.node(block,"change");
        bt.addProperty("event","interact");bt.remove("watches");bt.add("events",JsonParser.parseString("[\"interact\",\"tick\"]"));bt.addProperty("eventMode","all");bt.add("mounts",independent());
        assertEquals(expected(),ExternalBlockEventTest.block(block).events().getFirst().program().timeWindow());
        var entity=entityDocument();var et=node(board(entity),"t");et.add("events",JsonParser.parseString("[\"interact\",\"tick\"]"));et.addProperty("eventMode","all");et.add("mounts",independent());
        assertEquals(expected(),ExternalContentCompiler.compile(entity,"entity-content").entity().events().getFirst().program().timeWindow());
        var ground=ExternalGroundCompilerTest.document();var gt=node(ExternalGroundCompilerTest.ground(ground),"trigger");
        gt.add("events",JsonParser.parseString("[\"tick\"]"));gt.addProperty("eventMode","all");gt.add("mounts",independent());
        assertEquals(expected(),item(ground).events().stream().filter(p->p.accepts(com.reality.core.event.EventType.INTERVAL)).findFirst().orElseThrow().timeWindow());
    }

    @Test void actualBlockAndEntityInputsKeepBothWindowAndDelayAfterRemapping(){
        var blockDoc=ExternalBlockEventTest.document();var bt=ExternalBlockEventTest.node(blockDoc,"change");
        bt.addProperty("event","interact");bt.remove("watches");bt.add("mounts",delayed());
        var block=ExternalBlockEventTest.block(blockDoc);var bp=block.events().getFirst().program();
        assertEquals(expected(),bp.timeWindow());assertEquals(expected(),bp.delay().timeWindow());assertEquals(7,bp.delay().timer().duration());
        var doc=entityDocument();node(board(doc),"t").add("mounts",delayed());
        var entity=ExternalContentCompiler.compile(doc,"entity-content").entity();var ep=entity.events().getFirst().program();
        assertEquals(expected(),ep.timeWindow());assertEquals(expected(),ep.delay().timeWindow());assertEquals(7,ep.delay().timer().duration());
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }

    @Test void codeDelayUsesNewFlowButLegacyEnvelopeCannotSmuggleTimers(){
        var doc=ExternalJavaScriptCompilerTest.document();trigger(doc).add("mounts",independent());
        var accepted=ExternalJavaScriptCompilerTest.rule(doc);assertEquals(expected(),accepted.mounts().timeWindow());
        assertEquals(accepted,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(accepted),ExternalRule.class));
        for(String mode:List.of("delay","interval")){
            var mounts=delayed();mounts.getAsJsonObject("timer").addProperty("mode",mode);trigger(doc).add("mounts",mounts);
            if(mode.equals("delay")){
                var updated=ExternalJavaScriptCompilerTest.rule(doc);assertNotNull(updated.flow());
                var p=updated.eventPrograms().getFirst();assertEquals(expected(),p.timeWindow());assertEquals(7,p.delay().timer().duration());
            }else assertThrows(IllegalArgumentException.class,()->ExternalJavaScriptCompilerTest.rule(doc));
            var persisted=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(accepted).getAsJsonObject();persisted.add("mounts",mounts);
            assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(persisted,ExternalRule.class));
        }
    }

    @Test void strictWindowSchemaRejectsTruncationCoercionUnknownFieldsAndDoubleEnabledWindows(){
        for(String invalid:List.of("-1","24000","1.5","4294967297","\"1000\"","true","null","[]","{}")){
            var raw=independent();raw.getAsJsonObject("window").add("startTick",JsonParser.parseString(invalid));rejectedMounts(raw);
        }
        for(String field:List.of("enabled","startTick","endTick")){var raw=independent();raw.getAsJsonObject("window").remove(field);rejectedMounts(raw);}
        var extra=independent();extra.getAsJsonObject("window").addProperty("repeat",3);rejectedMounts(extra);
        var booleanText=independent();booleanText.getAsJsonObject("window").addProperty("enabled","true");rejectedMounts(booleanText);
        var nil=independent();nil.add("window",JsonNull.INSTANCE);rejectedMounts(nil);
        var both=ExternalTimeWindowTest.window();both.add("window",independent().get("window"));rejectedMounts(both);
        both.getAsJsonObject("window").addProperty("enabled",false);assertEquals(expected(),ExternalItemEventCompiler.parseMounts(both).timeWindow());
        both.getAsJsonObject("window").addProperty("enabled",true);both.getAsJsonObject("timer").addProperty("enabled",false);
        assertEquals(expected(),ExternalItemEventCompiler.parseMounts(both).timeWindow());
    }

    @Test void functionOutletMustNotSilentlyDiscardDownstreamWindow(){
        var doc=document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"eat\",\"type\":\"function\",\"ability\":\"eat\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"food\":4}}"));
        b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("from","eat");edge(b,"root","eat","next");
        b.getAsJsonArray("edges").get(b.getAsJsonArray("edges").size()-1).getAsJsonObject().addProperty("mount",true);
        trigger(doc).add("mounts",independent());assertEquals(expected(),item(doc).events().getFirst().timeWindow());
        trigger(doc).getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",false);
        assertNull(item(doc).events().getFirst().timeWindow());
    }

    private static void rejectedMounts(JsonObject raw){
        assertThrows(IllegalArgumentException.class,()->ExternalItemEventCompiler.parseMounts(raw));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasTriggerMounts.class));
    }
    private static JsonObject entityDocument(){
        var doc=ExternalEntityCompilerTest.document();var b=board(doc);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"t\",\"type\":\"trigger\",\"event\":\"interact\",\"players\":{\"mode\":\"none\"}}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"e\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"entityqa:charge\",\"value\":1}"));
        edge(b,"root","t","next");edge(b,"t","e","next");return doc;
    }
}
