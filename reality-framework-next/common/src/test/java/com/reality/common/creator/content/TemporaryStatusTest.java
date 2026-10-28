package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.common.holder.DefinitionConstrainedVariableHolder;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.common.storage.*;
import com.reality.common.world.JsonWorldVariableStorage;
import com.reality.common.variable.DefaultVariableRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

public class TemporaryStatusTest {
    @TempDir Path directory;
    public static final VariableId X=VariableId.parse("status:x"),Y=VariableId.parse("status:y");
    final CanvasEffectEngine engine=new CanvasEffectEngine();
    public static VariableDefinition definition(VariableId id,VariableDomain domain){return new VariableDefinition(id,"X",VariableType.FLOAT,0,100,50,"",domain,false,false);}
    public static CanvasEventProgram.Effect buff(String id,String variable,double amount,long duration,boolean enabled,int priority){return new CanvasEventProgram.Effect("buff",VariableDomain.PLAYER,variable,amount,priority,null,null,null,new CanvasEventProgram.Status(id,duration,enabled));}
    public static CanvasEventProgram.Effect number(String op,VariableId id,double value){return new CanvasEventProgram.Effect(op,VariableDomain.PLAYER,id.toString(),value,0);}
    List<CanvasEffectEngine.Write> plan(VariableHolder h,CanvasEventProgram.Effect... effects){return engine.planEffects(List.of(effects),Map.of(VariableDomain.PLAYER,h),id->Optional.of(definition(id,VariableDomain.PLAYER)));}
    @Test void baseWritesNeverConsumeTheModifierAndExpiryNeverRestoresOldBase(){
        var time=new AtomicLong(100);var h=SimpleVariableHolder.player("a");h.clock(time::get);h.set(X,50);
        engine.apply(plan(h,buff("status:bonus",X.toString(),10,20,true,0)));assertEquals(60,h.get(X));assertEquals(50,h.getRaw(X).orElseThrow());assertEquals(50,h.snapshot().get(X));assertEquals(60,h.effectiveSnapshot().get(X));
        engine.apply(plan(h,number("set",X,20)));assertEquals(30,h.get(X));
        engine.apply(plan(h,number("add",X,2)));assertEquals(32,h.get(X));assertEquals(22,h.getRaw(X).orElseThrow());
        time.set(120);assertEquals(22,h.get(X));assertEquals(1,h.modifiers().size(),"read-only expiry does not rewrite physical storage");
    }
    @Test void sameIdRefreshesAndDifferentIdsAddWithoutCrossHolderLeak(){
        var time=new AtomicLong();var h=SimpleVariableHolder.player("a");h.clock(time::get);h.set(X,50);h.set(Y,20);var b=SimpleVariableHolder.player("b");b.set(X,50);
        engine.apply(plan(h,buff("status:one",X.toString(),10,20,true,0),buff("status:two",X.toString(),-2,30,true,0)));assertEquals(58,h.get(X));assertEquals(50,b.get(X));
        time.set(10);engine.apply(plan(h,buff("status:one",X.toString(),15,20,true,0)));assertEquals(63,h.get(X));assertEquals(2,h.modifiers().size());time.set(20);assertEquals(63,h.get(X));
        engine.apply(plan(h,buff("status:one",Y.toString(),5,20,true,0)));assertEquals(48,h.get(X));assertEquals(25,h.get(Y));
        engine.apply(plan(h,buff("status:two",X.toString(),0,20,false,0)));assertEquals(50,h.get(X));
        h.removeExplicit(Y);h.set(Y,20);assertEquals(20,h.get(Y));assertTrue(h.modifiers().isEmpty());
    }
    @Test void conflictsMissingBindingsAndOverflowRejectBeforeAnyWrite(){
        var h=SimpleVariableHolder.player("a");h.set(X,50);
        assertThrows(IllegalArgumentException.class,()->plan(h,number("add",X,-5),buff("status:missing",Y.toString(),10,20,true,0)));assertEquals(50,h.get(X));
        assertThrows(IllegalArgumentException.class,()->plan(h,buff("status:one",X.toString(),10,20,true,0),buff("status:one",X.toString(),20,20,true,0)));
        engine.apply(plan(h,buff("status:one",X.toString(),10,20,true,0),buff("status:one",X.toString(),20,20,true,1)));assertEquals(70,h.get(X));
        assertThrows(IllegalArgumentException.class,()->plan(h,number("remove",X,0),buff("status:one",X.toString(),10,20,true,0)));assertEquals(70,h.get(X));
        h.clock(()->Long.MAX_VALUE-1);assertThrows(ArithmeticException.class,()->plan(h,buff("status:one",X.toString(),1,3,true,0)));
    }
    @Test void actorTargetAliasesShareOneStatusAndRollbackRestoresRemovedBindingsAndStatuses(){
        var h=SimpleVariableHolder.player("a");h.set(X,50);h.set(Y,20);engine.apply(plan(h,buff("status:x",X.toString(),10,20,true,0),buff("status:y",Y.toString(),5,20,true,0)));
        var old=h.modifiers();var writes=plan(h,number("remove",X,0),number("remove",Y,0));engine.apply(writes);assertTrue(h.modifiers().isEmpty());engine.restore(writes);assertEquals(old,h.modifiers());assertEquals(60,h.get(X));assertEquals(25,h.get(Y));
        var first=buff("status:same",X.toString(),3,20,true,0);var alias=new CanvasEventProgram.Effect("buff",VariableDomain.PLAYER,X.toString(),3,0,null,"target",StudioDataInput.Role.TARGET,first.status());
        engine.apply(engine.planEffectsForSubjects(List.of(first,alias),s->h,id->Optional.of(definition(id,VariableDomain.PLAYER))));assertEquals(63,h.get(X));assertEquals(3,h.modifiers().size());
    }
    @Test void failedStatusCommitRollsBackBaseWrites(){
        var h=new SimpleVariableHolder(HolderType.PLAYER,"a"){@Override public void modifiers(List<TemporaryModifier> v){if(!v.isEmpty())throw new IllegalStateException("storage unavailable");super.modifiers(v);}};h.set(X,50);
        var writes=plan(h,number("add",X,2),buff("status:one",X.toString(),10,20,true,0));assertThrows(IllegalStateException.class,()->engine.apply(writes));assertEquals(50,h.get(X));assertTrue(h.modifiers().isEmpty());
    }
    @Test void worldAndPlayerFilesStoreBaseAndIndependentDeadline()throws Exception{
        var world=new DefinitionConstrainedVariableHolder(HolderType.WORLD,"world",id->Optional.of(definition(id,VariableDomain.WORLD)),true);world.set(X,50);world.modifiers(List.of(new TemporaryModifier("status:one",X.toString(),10,120)));world.clock(()->100);world.add(X,2);assertEquals(62,world.get(X));
        var storage=new JsonWorldVariableStorage(directory);storage.save(world);var restored=new DefinitionConstrainedVariableHolder(HolderType.WORLD,"world",id->Optional.of(definition(id,VariableDomain.WORLD)),true);storage.load(restored);restored.clock(()->119);assertEquals(62,restored.get(X));restored.clock(()->120);assertEquals(52,restored.get(X));
        var registry=new DefaultVariableRegistry();var def=definition(X,VariableDomain.PLAYER);registry.register(def);var state=new PlayerVariableState(UUID.randomUUID());state.set(def,50);state.modifiers(List.of(new TemporaryModifier("status:one",X.toString(),10,120)));state.clock(()->100);state.set(def,20);assertEquals(30,state.get(def));state.add(def,2);assertEquals(32,state.get(def));
        var players=new JsonPlayerStateStorage(directory.resolve("players"));players.save(state);var loaded=players.load(state.getPlayerId(),registry);loaded.clock(()->119);assertEquals(32,loaded.get(def));assertEquals(22,loaded.getRaw(X).orElseThrow());loaded.clock(()->120);assertEquals(22,loaded.get(def));loaded.remove(X);loaded.set(def,50);assertEquals(50,loaded.get(def));
    }
    @Test void finiteBoundaryDoesNotCorruptPersistentBaseOrNaN(){
        var h=SimpleVariableHolder.player("a");h.set(X,Double.MAX_VALUE);h.modifiers(List.of(new TemporaryModifier("status:one",X.toString(),Double.MAX_VALUE,20)));assertEquals(Double.MAX_VALUE,h.get(X));assertEquals(Double.MAX_VALUE,h.getRaw(X).orElseThrow());
        assertThrows(IllegalArgumentException.class,()->new TemporaryModifier("status:bad",X.toString(),Double.NaN,10));assertThrows(IllegalArgumentException.class,()->new CanvasEventProgram.Status("status:bad",0,true));
    }
    @Test void compilerPreservesStatusAndUpgradeDoesNotRewriteSource()throws Exception{
        var doc=ExternalDirectTriggerTest.document();var n=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect");n.addProperty("effect","buff");n.addProperty("text","status:boost");n.addProperty("duration",60);n.addProperty("enabled",true);
        var next=ExternalDirectTriggerTest.item(doc);var e=next.events().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow();assertEquals(new CanvasEventProgram.Status("status:boost",60,true),e.status());
        assertEquals(next,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(next),ItemBlueprint.class));
        var old=ExternalDirectTriggerTest.item(ExternalDirectTriggerTest.document());String source="{\"format\":11,\"items\":["+com.reality.common.creator.schema.CreatorJson.JSON.toJson(old)+"]}";var file=directory.resolve("creator-items.json");Files.writeString(file,source);var store=new ItemBlueprintStore(directory);assertEquals(source,Files.readString(file));store.save(next,old,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());
        try(var files=Files.list(directory)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
        n.addProperty("duration",0.5);assertThrows(ArithmeticException.class,()->ExternalDirectTriggerTest.item(doc));
    }
    @Test void globalRuleStatusUpgradesExactV3SourceAndKeepsBaseWritesSeparate()throws Exception{
        var doc=ExternalRuleCompilerTest.document();var out=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"out");out.addProperty("effect","buff");out.addProperty("text","status:global");out.addProperty("duration",200);out.addProperty("enabled",true);
        var rule=ExternalRuleCompiler.compile(doc,"daily").rule();var effect=rule.program().events().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow();assertEquals(new CanvasEventProgram.Status("status:global",200,true),effect.status());
        String old="{\"format\":3,\"revision\":0,\"rules\":[]}";var file=directory.resolve("external-rules.json");Files.writeString(file,old);var store=new ExternalRuleStore(directory);assertEquals(old,Files.readString(file));store.save(rule);assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());assertEquals(effect,new ExternalRuleStore(directory).catalog().rules().getFirst().program().events().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow());
        try(var files=Files.list(directory)){assertEquals(old,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
    }
    @Test void malformedStatusPersistenceNeverSilentlyDropsOrReplacesBase(){
        for(String json:List.of("{\"temporaryModifiers\":{\"format\":1.5,\"entries\":[]}}","{\"temporaryModifiers\":{\"format\":2,\"entries\":[]}}","{\"temporaryModifiers\":{\"format\":1,\"entries\":[{\"id\":\"status:x\",\"variable\":\"status:x\",\"amount\":1,\"expiresAt\":1.5}]}}")){
            assertThrows(RuntimeException.class,()->TemporaryModifierJson.read(com.google.gson.JsonParser.parseString(json).getAsJsonObject()));
        }
    }
}
