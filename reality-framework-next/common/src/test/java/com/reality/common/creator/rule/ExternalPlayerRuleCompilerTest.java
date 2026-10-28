package com.reality.common.creator.rule;
import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest.*;

public class ExternalPlayerRuleCompilerTest {
    @TempDir Path root;
    @Test void behaviorAndEatingPublishAndReloadAsOneIdentity()throws Exception{
        var d=mixed();board(d).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"deny\",\"type\":\"effect\",\"effect\":\"behavior\",\"target\":\"actor\",\"behaviorAction\":\"break_block\",\"behaviorDecision\":\"deny\"}"));edge(d,"root","deny");
        var r=ExternalPlayerRuleCompiler.compile(d,"sight");assertNotNull(r.rule());assertNotNull(r.view());assertNotNull(r.behavior());assertEquals(r.rule().id(),r.behavior().id());
        var s=new ExternalRuleStore(root);s.save(r.rule(),r.view(),r.behavior());var reloaded=new ExternalRuleStore(root).catalog();assertEquals(1,reloaded.rules().size());assertEquals(1,reloaded.behaviors().size());assertEquals(1,reloaded.views().size());assertEquals(1,reloaded.revision());
        s.save(r.rule().enabled(false),r.view().enabled(false),r.behavior().enabled(false));assertFalse(new ExternalRuleStore(root).catalog().behaviors().getFirst().enabled());
        var bytes=Files.readAllBytes(root.resolve("external-rules.json"));assertThrows(IllegalArgumentException.class,()->s.save(r.rule().enabled(true),r.view().enabled(false),r.behavior().enabled(true)));assertArrayEquals(bytes,Files.readAllBytes(root.resolve("external-rules.json")));
        edge(d,"eat","deny");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"),"permissions cannot run event side effects");
    }
    public static JsonObject mixed(){
        var d=document();var b=board(d);var nodes=b.getAsJsonArray("nodes");
        nodes.add(JsonParser.parseString("{\"id\":\"eat\",\"type\":\"trigger\",\"event\":\"eat\"}"));
        nodes.add(JsonParser.parseString("{\"id\":\"add\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"target\",\"ref\":\"SAN\",\"value\":1}"));
        nodes.add(JsonParser.parseString("{\"id\":\"skin\",\"type\":\"effect\",\"effect\":\"appearance\",\"target\":\"target\",\"skinSource\":\"online_random\",\"displayTicks\":40}"));
        edge(d,"root","eat");edge(d,"eat","add");edge(d,"eat","skin");return d;
    }
    public static void edge(JsonObject d,String from,String to){var e=new JsonObject();e.addProperty("from",from);e.addProperty("to",to);e.addProperty("port","next");board(d).getAsJsonArray("edges").add(e);}
    public static List<CanvasEventProgram.Effect> effects(ExternalRule r){return r.eventPrograms().stream().flatMap(p->p.nodes().stream()).map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).toList();}
    @Test void splitsOnlyReachableBranchesWithoutEditingAuthorDraft(){
        var d=mixed();var original=d.deepCopy();var r=ExternalPlayerRuleCompiler.compile(d,"sight");
        assertEquals(original,d);assertEquals(r.rule().id(),r.view().id());assertEquals(2,effects(r.rule()).size());
        assertTrue(r.view().references().stream().anyMatch(v->v.role()==StudioDataInput.Role.OBSERVER));
        assertFalse(r.rule().eventPrograms().stream().flatMap(p->p.references().stream()).anyMatch(v->v.role()==StudioDataInput.Role.OBSERVER));
        var display=effects(r.rule()).stream().map(CanvasEventProgram.Effect::displayAction).filter(Objects::nonNull).findFirst().orElseThrow();
        assertEquals(r.rule().id(),display.rule());assertEquals("skin",display.card());assertEquals(40,display.duration());
        assertEquals("skin",display.display().kind());
    }
    @Test void timerAndCombinationUseRealEventPrograms(){
        for(String event:List.of("tick","eat")){
            var d=mixed();node(d,"eat").addProperty("event",event);
            if(event.equals("tick"))node(d,"eat").addProperty("ticks",7);
            else {node(d,"eat").add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));node(d,"eat").addProperty("eventMode","all");}
            var r=ExternalPlayerRuleCompiler.compile(d,"sight");assertNotNull(r.rule().flow());assertTrue(effects(r.rule()).stream().anyMatch(e->e.displayAction()!=null));
        }
    }
    @Test void displayOnlyEventAndRootSkinBothWork(){
        var d=mixed();board(d).getAsJsonArray("nodes").asList().removeIf(n->!Set.of("root","eat","skin").contains(n.getAsJsonObject().get("id").getAsString()));
        board(d).getAsJsonArray("edges").asList().removeIf(e->!Set.of("eat","skin").contains(e.getAsJsonObject().get("to").getAsString()));
        assertNull(ExternalPlayerRuleCompiler.compile(d,"sight").view());
        node(d,"root").getAsJsonObject("props").addProperty("skinSource","online_random");assertNotNull(ExternalPlayerRuleCompiler.compile(d,"sight").view());
    }
    @Test void rejectsObserverSideEffectsAndRealtimeEventConvergence(){
        var d=mixed();edge(d,"gate","eat");board(d).getAsJsonArray("edges").asList().getLast().getAsJsonObject().addProperty("port","yes");
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
        var converged=mixed();edge(converged,"root","skin");assertTrue(assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(converged,"sight")).getMessage().contains("同时接"));
    }
    @Test void rejectsUnconnectedCycleAndBadDurationWithoutDroppingCards(){
        var d=mixed();board(d).getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("skin"));assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
        var cycle=mixed();edge(cycle,"eat","root");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(cycle,"sight"));
        for(double value:List.of(-1d,0.5d,Double.MAX_VALUE)){var bad=mixed();node(bad,"skin").addProperty("displayTicks",value);assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(bad,"sight"));}
    }
    @Test void reportsOnlyTheBranchWithoutATriggerAndNeverInsertsOne(){
        var d=mixed();var status=JsonParser.parseString("{\"id\":\"poison\",\"name\":\"中毒\",\"type\":\"effect\",\"effect\":\"status\",\"target\":\"actor\",\"text\":\"minecraft:poison\",\"value\":1,\"duration\":200,\"enabled\":true}");
        board(d).getAsJsonArray("nodes").add(status);edge(d,"root","poison");var original=d.deepCopy();
        var message=assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight")).getMessage();
        assertTrue(message.contains("这条分支没有经过触发卡"));assertTrue(message.contains("中毒（minecraft:poison）"));assertTrue(message.contains("其他分支"));assertEquals(original,d);
        board(d).getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("poison"));edge(d,"eat","poison");
        assertNotNull(ExternalPlayerRuleCompiler.compile(d,"sight").rule(),"an actual trigger on this path is recognized");
    }
    @Test void catalogSavesBothPartsTogetherAndKeepsVersionBoundary()throws Exception{
        var r=ExternalPlayerRuleCompiler.compile(mixed(),"sight");var store=new ExternalRuleStore(root);store.save(r.rule(),r.view());
        var reload=new ExternalRuleStore(root).catalog();assertEquals(1,reload.rules().size());assertEquals(1,reload.views().size());assertEquals(1,reload.revision());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(26,1,reload.rules(),reload.views()));
        var bytes=Files.readAllBytes(root.resolve("external-rules.json"));
        assertThrows(IllegalArgumentException.class,()->store.save(r.rule().enabled(false),r.view()));assertArrayEquals(bytes,Files.readAllBytes(root.resolve("external-rules.json")));
        store.save(r.rule().enabled(false),r.view().enabled(false));var disabled=new ExternalRuleStore(root).catalog();assertFalse(disabled.rules().getFirst().enabled());assertFalse(disabled.views().getFirst().enabled());
    }
    @Test void failedAtomicMixedSavePreservesBothOldParts()throws Exception{
        var r=ExternalPlayerRuleCompiler.compile(mixed(),"sight");new ExternalRuleStore(root).save(r.rule(),r.view());
        var store=new ExternalRuleStore(root,(a,b,options)->{throw new java.io.IOException("locked for test");});
        assertThrows(java.io.IOException.class,()->store.save(r.rule().enabled(false),r.view().enabled(false)));
        assertTrue(store.catalog().rules().getFirst().enabled());assertTrue(new ExternalRuleStore(root).catalog().views().getFirst().enabled());
    }
}
