package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.PlayerIdentity;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest.*;

class CheckIdentityTest {
    @TempDir Path folder;
    static StudioDataInput.Context context(String actor,String target,String observer,double value){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return true;}
        public boolean available(StudioDataInput.Subject s){return s.domain()==VariableDomain.WORLD||switch(s.role()){case DEFAULT,ACTOR->actor!=null;case TARGET->target!=null;case OBSERVER->observer!=null;};}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(value);}
        public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return OptionalDouble.of(value);}
        public OptionalDouble builtin(VariableDomain d,String key){return PlayerIdentity.read(key,UUID.nameUUIDFromBytes("actor".getBytes()),actor);}
        public OptionalDouble builtin(StudioDataInput.Subject s,String key){String name=switch(s.role()){case DEFAULT,ACTOR->actor;case TARGET->target;case OBSERVER->observer;};return PlayerIdentity.read(key,name==null?null:UUID.nameUUIDFromBytes(name.getBytes()),name);}
    };}
    static void lock(JsonObject n,String id,String role){n.addProperty("playerId",id);n.addProperty("playerIdSource",role);}
    @Test void identityAndAnyRowsUseAndWithoutMutatingDraftAndFollowNoExit()throws Exception{
        var d=ExternalRuleCompilerTest.document();var gate=node(d,"check");lock(gate,"PlayerX","actor");gate.addProperty("mode","any");
        var other=node(d,"out").deepCopy();other.addProperty("id","other");other.addProperty("value",4);board(d).getAsJsonArray("nodes").add(other);
        board(d).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"check\",\"to\":\"other\",\"port\":\"no\"}"));
        var before=d.deepCopy();var rule=ExternalRuleCompiler.compile(d,"daily").rule();assertEquals(before,d);
        var p=rule.eventPrograms().getFirst();assertEquals(-1,p.evaluate(context("playerx","Other",null,20)).getFirst().value());
        assertEquals(4,p.evaluate(context("Other","PlayerX",null,20)).getFirst().value(),"ID mismatch follows NO even if ANY numeric row is true");
        assertTrue(p.evaluate(context(null,"PlayerX",null,20)).isEmpty(),"no actual actor cannot impersonate target");
        var store=new ExternalRuleStore(folder);store.save(rule);assertEquals(rule.program(),new ExternalRuleStore(folder).catalog().rules().getFirst().program());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(34,0,List.of(rule)));
        lock(gate,"","actor");assertEquals(-1,ExternalRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst().evaluate(context("Other",null,null,20)).getFirst().value());
    }
    @Test void emptyAllAllowsIdOnlyAndEmptyAnyDoesNotBecomeTrue(){
        var d=ExternalRuleCompilerTest.document();var gate=node(d,"check");lock(gate,"PlayerX","actor");gate.add("conditions",new JsonArray());
        assertEquals(1,ExternalRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst().evaluate(context("PlayerX",null,null,0)).size());
        gate.addProperty("mode","any");assertTrue(ExternalRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst().evaluate(context("PlayerX",null,null,0)).isEmpty());
    }
    @Test void projectionSeparatesObserverAndTargetAndRejectsMissingActor(){
        var d=document();lock(node(d,"gate"),"Viewer","observer");lock(node(d,"san"),"PlayerX","target");
        var view=ExternalPlayerViewCompiler.compile(d,"sight").view();
        assertTrue(view.evaluate(context(null,"PlayerX","Other",20)).isEmpty());
        assertEquals(0xff0000,view.evaluate(context(null,"PlayerX","Viewer",20)).stream().filter(o->o.display().kind().equals("glow")).findFirst().orElseThrow().display().color());
        assertEquals(0x0000ff,view.evaluate(context(null,"Other","Viewer",20)).stream().filter(o->o.display().kind().equals("glow")).findFirst().orElseThrow().display().color());
        lock(node(d,"gate"),"Viewer","actor");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
    }
    @Test void behaviorAndInventoryDirectPathsIncludeGuards(){
        var d=ExternalPlayerBehaviorTest.document();lock(node(d,"gate"),"PlayerX","target");var before=d.deepCopy();
        var b=ExternalPlayerBehaviorCompiler.compile(d,"behavior").behavior();assertEquals(before,d);
        assertFalse(b.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context("PlayerX",null,null,10)).orElseThrow().allowed());
        assertTrue(b.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context("Other","PlayerX",null,10)).isEmpty());
        d=ExternalPlayerInventoryCompilerTest.document();lock(node(d,"gate"),"PlayerX","actor");var inv=ExternalPlayerInventoryCompiler.compile(d,"inventory-qa").inventory();
        assertEquals("qa:b",inv.evaluate(context("PlayerX",null,null,3)).orElseThrow().selection().profile());
        assertEquals("qa:a",inv.evaluate(context("Other",null,null,3)).orElseThrow().selection().profile());
    }
    @Test void guardsAreIdempotentAndInvalidInputNeverBecomesUnlimited(){
        var d=ExternalRuleCompilerTest.document();lock(node(d,"check"),"PlayerX","actor");var once=ExternalCheckIdentity.materialize(d);
        assertEquals(once,ExternalCheckIdentity.materialize(once));
        for(String invalid:List.of("@a","Player X","https://example.com")){lock(node(d,"check"),invalid,"actor");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(d,"daily"));}
        lock(node(d,"check"),"PlayerX","world");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(d,"daily"));
    }
}
