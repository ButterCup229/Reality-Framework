package com.reality.common.creator.authoring;

import com.reality.common.creator.effect.CanvasEffectBatch;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.TriggerQuotaStore;
import com.reality.common.creator.trigger.TriggerQuotaTarget;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTriggerQuota;

import com.google.gson.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TriggerQuotaTest {
    @TempDir Path temp;
    static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    static JsonObject node(JsonObject b,String id){return b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    static void mount(JsonObject n,String kind,String json){if(!n.has("mounts"))n.add("mounts",new JsonObject());n.getAsJsonObject("mounts").add(kind,JsonParser.parseString(json));}
    static final String ONCE="{\"enabled\":true,\"scope\":\"player\",\"capacity\":1,\"initial\":1,\"reset\":\"keep\"}";
    static final class Holder extends SimpleVariableHolder implements TriggerQuotaTarget {
        final TriggerQuotaStore store;final UUID player;
        Holder(TriggerQuotaStore store,UUID player){super(player==null?HolderType.WORLD:HolderType.PLAYER,player==null?"world":player.toString());this.store=store;this.player=player;}
        public Account triggerQuota(CanvasTriggerQuota q){return store.account(q,player);}
    }
    static StudioDataInput.Context context(TriggerQuotaStore store,UUID player,boolean condition){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return d!=VariableDomain.PLAYER||player!=null;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return condition?OptionalDouble.of(10):OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain d,String key){return key.startsWith(CanvasTriggerQuota.PREFIX)?OptionalDouble.of(store.account(CanvasTriggerQuota.parse(key),player).remaining()):OptionalDouble.empty();}
    };}
    static CanvasTriggerQuota quota(CanvasEventProgram p){return p.nodes().stream().flatMap(n->CanvasTriggerQuota.of(n).stream()).findFirst().orElseThrow();}
    @Test void triggerRestoresAnotherTriggerWithoutAnEffectCard()throws Exception{
        var doc=ExternalRuleCompilerTest.document();var b=board(doc);b.addProperty("scope","event");var t=node(b,"trigger");t.addProperty("event","eat");mount(t,"once",ONCE);
        var restore=JsonParser.parseString("{\"id\":\"restore\",\"type\":\"trigger\",\"event\":\"sneak_use\"}").getAsJsonObject();mount(restore,"restore","{\"enabled\":true,\"trigger\":\"trigger\",\"amount\":1,\"full\":false}");b.getAsJsonArray("nodes").add(restore);ExternalBlockEventTest.edge(b,"root","restore");
        var original=doc.deepCopy();var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertEquals(original,doc);
        var use=rule.eventPrograms().stream().filter(p->p.nodes().stream().anyMatch(n->!CanvasTriggerQuota.of(n).isEmpty())).findFirst().orElseThrow();
        var recover=rule.eventPrograms().stream().filter(p->p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().operation().equals("quota_restore"))).findFirst().orElseThrow();
        var q=quota(use);var store=new TriggerQuotaStore(temp);var a=UUID.randomUUID();var bPlayer=UUID.randomUUID();var holder=new Holder(store,a);var engine=new CanvasEffectEngine();
        assertTrue(use.evaluate(context(store,a,false)).isEmpty(),"failed downstream check must not consume");
        var accepted=use.evaluate(context(store,a,true));assertEquals(1,accepted.stream().filter(e->e.operation().equals("quota_use")).count());
        engine.apply(engine.planEffectsForSubjects(accepted.stream().filter(CanvasEventProgram.Effect::quotaAction).toList(),s->holder,id->Optional.empty()));
        assertEquals(0,store.account(q,a).remaining());assertTrue(use.evaluate(context(store,a,true)).isEmpty());assertFalse(use.evaluate(context(store,bPlayer,true)).isEmpty());
        engine.apply(engine.planEffectsForSubjects(recover.evaluate(context(store,a,true)),s->holder,id->Optional.empty()));assertEquals(1,store.account(q,a).remaining());
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
        assertEquals(ExternalDraftNormalizer.normalize(doc),ExternalDraftNormalizer.normalize(ExternalDraftNormalizer.normalize(doc)));
    }
    @Test void branchesConsumeOnlyOnceAndTransactionRollbackPreservesBalance()throws Exception{
        var store=new TriggerQuotaStore(temp);var q=new CanvasTriggerQuota(UUID.randomUUID(),"player",2,2,"keep");var a=UUID.randomUUID();var holder=new Holder(store,a);var engine=new CanvasEffectEngine();var e=q.effect("quota_use",1,"quota:"+q.id());
        var writes=engine.planEffectsForSubjects(List.of(e,e),s->holder,id->Optional.empty());assertEquals(1,writes.size());engine.apply(writes);assertEquals(1,store.account(q,a).remaining());engine.restore(writes);assertEquals(2,store.account(q,a).remaining());
        var pending=store.account(q,a).plan(true,0,false);store.account(q,a).plan(true,0,false).apply();assertThrows(IllegalStateException.class,pending::apply);pending.restore();assertEquals(1,store.account(q,a).remaining(),"failed stale write must not erase committed data");
        store.account(q,a).plan(false,20,false).apply();assertEquals(2,store.account(q,a).remaining());store.account(q,a).plan(true,0,false).apply();store.account(q,a).plan(false,0,true).apply();assertEquals(2,store.account(q,a).remaining());
    }
    @Test void restartLoginAndSharedPoliciesAreConfigurable()throws Exception{
        var a=UUID.randomUUID();var b=UUID.randomUUID();for(String reset:List.of("keep","login","server","session")){
            var folder=temp.resolve(reset);var store=new TriggerQuotaStore(folder);var q=new CanvasTriggerQuota(UUID.randomUUID(),"player",1,1,reset);store.login(a);store.account(q,a).plan(true,0,false).apply();store.flush();
            var next=new TriggerQuotaStore(folder);assertEquals(Set.of("server","session").contains(reset)?1:0,next.account(q,a).remaining());next.login(a);assertEquals(reset.equals("keep")?0:1,next.account(q,a).remaining());
        }
        var store=new TriggerQuotaStore(temp.resolve("shared"));var shared=new CanvasTriggerQuota(UUID.randomUUID(),"shared",1,1,"keep");store.account(shared,a).plan(true,0,false).apply();assertEquals(0,store.account(shared,b).remaining());
    }
    @Test void placedBlockQuotaUsesSameCompilerAndInvalidTargetIsRejected(){
        var doc=ExternalBlockEventTest.document();var t=ExternalBlockEventTest.node(doc,"change");mount(t,"once",ONCE.replace("player","shared"));var block=ExternalBlockEventTest.block(doc);assertEquals("shared",quota(block.events().getFirst().program()).scope());
        var rule=ExternalRuleCompilerTest.document();mount(node(board(rule),"trigger"),"restore","{\"enabled\":true,\"trigger\":\"missing\",\"amount\":1,\"full\":false}");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(rule,"daily"));
    }
    @Test void nonzeroMinimumStopsAndSharedBroadcastConsumesOnce()throws Exception{
        var store=new TriggerQuotaStore(temp);var q=new CanvasTriggerQuota(UUID.randomUUID(),"shared",3,5,4,"keep");var world=new Holder(store,null);var engine=new CanvasEffectEngine();
        var e=q.effect("quota_use",1,"q");var a=engine.planEffectsForSubjects(List.of(e),s->world,id->Optional.empty());var b=engine.planEffectsForSubjects(List.of(e),s->world,id->Optional.empty());engine.apply(CanvasEffectBatch.merge(List.of(a,b)));assertEquals(3,store.account(q,null).remaining());assertThrows(IllegalStateException.class,()->store.account(q,null).plan(true,0,false));
        store.account(q,null).plan(false,99,false).apply();assertEquals(5,store.account(q,null).remaining());
        var doc=ExternalRuleCompilerTest.document();mount(node(board(doc),"trigger"),"once","{\"enabled\":true,\"scope\":\"shared\",\"minimum\":3,\"capacity\":5,\"initial\":4,\"reset\":\"keep\"}");var p=ExternalRuleCompiler.compile(doc,"daily").rule().eventPrograms().getFirst();assertEquals(3,quota(p).minimum());
        assertThrows(IllegalArgumentException.class,()->new CanvasTriggerQuota(UUID.randomUUID(),"shared",2,1,1,"keep"));
    }
}
