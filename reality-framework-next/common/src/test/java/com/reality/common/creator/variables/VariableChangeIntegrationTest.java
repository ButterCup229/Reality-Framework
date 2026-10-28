package com.reality.common.creator.variables;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.common.creator.content.NativeStatusTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.google.gson.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.common.playerstate.PlayerVariableState;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
public class VariableChangeIntegrationTest {
    @TempDir Path dir;
    final List<List<VariableChangeJournal.Change>> events=new ArrayList<>();
    @BeforeEach void listen(){VariableChangeJournal.listen(events::add);}
    @AfterEach void stop(){VariableChangeJournal.listen(null);}
    public static JsonObject document(){var d=ExternalRuleCompilerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(d),"trigger");t.addProperty("event","change");t.addProperty("watchMode","selected");t.add("watches",JsonParser.parseString("[{\"source\":\"target\",\"ref\":\"rule:score\"}]"));return d;}
    @Test void enginePublishesFinalTransactionAndDiscardsFailedNativeTail(){var h=new NativeStatusTest.Target();var id=VariableId.parse("test:x");h.set(id,1);events.clear();var engine=new CanvasEffectEngine();var write=new CanvasEffectEngine.Write(h,id,1d,2d);h.fail=true;var nativeWrites=NativeStatusTest.plan(h,NativeStatusTest.effect("a",1,20,true,0,null));var all=new ArrayList<CanvasEffectEngine.Write>();all.add(write);all.addAll(nativeWrites);assertThrows(IllegalStateException.class,()->engine.apply(all));assertEquals(1,h.get(id));assertTrue(events.isEmpty());engine.apply(List.of(write));assertEquals(1,events.size());assertEquals(2d,events.getFirst().getFirst().after());}
    @Test void playerStateIncludesBindingRemovalAndEffectiveExpiry(){var state=new PlayerVariableState(UUID.randomUUID());var id=VariableId.parse("test:x");var def=new VariableDefinition(id,"x",VariableType.FLOAT,0,1,0,"",VariableDomain.PLAYER,false,false);var now=new java.util.concurrent.atomic.AtomicLong();state.clock(now::get);state.set(def,50);state.modifiers(List.of(new TemporaryModifier("test:up",id.toString(),10,20)));events.clear();state.set(def,20);assertEquals(60d,events.getFirst().getFirst().before());assertEquals(30d,events.getFirst().getFirst().after());now.set(20);state.expireModifiers();assertEquals(30d,events.getLast().getFirst().before());assertEquals(20d,events.getLast().getFirst().after());state.remove(id);assertNull(events.getLast().getFirst().after());}
    @Test void selectedWatchRoundTripsAndUpgradeKeepsExactOriginal() throws Exception {var doc=document();var original=doc.deepCopy();var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertEquals(original,doc);assertTrue(rule.changeWatch().matches(HolderType.PLAYER,VariableId.parse("rule:score")));assertFalse(rule.changeWatch().matches(HolderType.WORLD,VariableId.parse("rule:score")));assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),com.reality.core.creator.rule.ExternalRule.class));String old="{\"format\":5,\"revision\":0,\"rules\":[]}";Files.writeString(dir.resolve("external-rules.json"),old);var store=new ExternalRuleStore(dir);store.save(rule);assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());try(var files=Files.list(dir)){assertEquals(old,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}assertEquals(store.catalog(),new ExternalRuleStore(dir).catalog());}
    @Test void emptyWatchIsInertAndUnsafeScopesOrTimersAreRejected(){var doc=document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");t.add("watches",new JsonArray());var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertFalse(rule.changeWatch().matches(HolderType.PLAYER,VariableId.parse("rule:score")));t.addProperty("watchMode","all");assertTrue(ExternalRuleCompiler.compile(doc,"daily").rule().changeWatch().all());t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));assertTrue(ExternalRuleCompiler.compile(doc,"daily").rule().mounts().delayed());t.remove("mounts");t.addProperty("watchMode","selected");t.add("watches",JsonParser.parseString("[{\"source\":\"observer\",\"ref\":\"rule:score\"}]"));assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(doc,"daily"));}
    @Test void loadingSavedWorldAndPlayerStatusesNeverManufacturesChangeEvents()throws Exception {
        var id=VariableId.parse("restore:x");var h=SimpleVariableHolder.world();h.set(id,50);h.modifiers(List.of(new TemporaryModifier("restore:boost",id.toString(),10,20)));var worlds=new com.reality.common.world.JsonWorldVariableStorage(dir);worlds.save(h);
        var def=new VariableDefinition(id,"x",VariableType.FLOAT,0,1,0,"",VariableDomain.PLAYER,false,false);var state=new PlayerVariableState(UUID.randomUUID());state.set(def,50);state.modifiers(h.modifiers());var players=new com.reality.common.storage.JsonPlayerStateStorage(dir.resolve("players"));players.save(state);var registry=new com.reality.common.variable.DefaultVariableRegistry();registry.register(def);
        events.clear();var restored=SimpleVariableHolder.world();worlds.load(restored);var loaded=players.load(state.getPlayerId(),registry);assertEquals(60,restored.get(id));assertEquals(60,loaded.get(def));assertTrue(events.isEmpty(),"loading retained data is not a new game input");
    }
}
