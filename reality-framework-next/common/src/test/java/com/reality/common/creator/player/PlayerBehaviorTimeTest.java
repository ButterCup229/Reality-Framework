package com.reality.common.creator.player;

import com.reality.common.creator.authoring.ExternalPlayerBehaviorCompiler;
import com.reality.common.creator.authoring.ExternalPlayerBehaviorTest;
import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.ReversibleChange;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerBehaviorAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class PlayerBehaviorTimeTest {
    @TempDir Path root;
    public static JsonObject draft(){
        var d=ExternalPlayerBehaviorTest.document();var b=board(d);
        node(d,"gate").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","target");
        var effect=node(d,"deny");effect.addProperty("behaviorMode","timed");effect.addProperty("behaviorTicks",200);effect.addProperty("behaviorAction","eat_item");
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"eat\",\"type\":\"trigger\",\"event\":\"eat\"}"));
        b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("to","eat");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"eat\",\"to\":\"gate\",\"port\":\"next\"}"));return d;
    }
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->id.equals(n.get("id").getAsString())).findFirst().orElseThrow();}
    private static StudioDataInput.Context input(double value){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return true;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.of(d==VariableDomain.WORLD?1:value);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
    };}
    @Test void conditionTargetIsThisPlayerButWhitelistTargetIsNotRewritten(){
        var d=ExternalPlayerBehaviorTest.document();node(d,"gate").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","target");
        node(d,"deny").addProperty("target","target");var before=d.deepCopy();var r=ExternalPlayerBehaviorCompiler.compile(d,"behavior").behavior();
        assertFalse(r.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,input(10)).orElseThrow().allowed());
        assertTrue(r.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,input(30)).isEmpty());assertEquals(before,d);
    }
    @Test void eventCompilesAndPreservesDurationThroughEvaluationSerializationAndReload()throws Exception {
        var d=draft();var before=d.deepCopy();var result=ExternalPlayerRuleCompiler.compile(d,"behavior");var rule=result.rule();assertNull(result.behavior());
        var p=rule.eventPrograms().getFirst();var effect=p.evaluate(input(10)).getFirst();assertNotNull(effect.behaviorAction());assertEquals(200,effect.behaviorAction().duration());assertEquals(10,effect.priority());
        assertEquals(effect.behaviorAction(),p.semanticNodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().behaviorAction());
        assertTrue(p.evaluate(input(30)).isEmpty());assertEquals(before,d);
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(32,0,List.of(rule)));
        var s=new ExternalRuleStore(root);s.save(rule);assertEquals(rule.generation(1),new ExternalRuleStore(root).catalog().rules().getFirst());
    }
    @Test void malformedOrUnguardedTimedBehaviorIsNotSilentlyAccepted(){
        for(double duration:List.of(0d,-1d,.5d,Double.MAX_VALUE)){
            var d=draft();node(d,"deny").addProperty("behaviorTicks",duration);assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"behavior"));
        }
        var d=draft();node(d,"deny").addProperty("target","world");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"behavior"));
        var missing=draft();board(missing).getAsJsonArray("nodes").asList().removeIf(n->n.getAsJsonObject().get("id").getAsString().equals("eat"));
        board(missing).getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("from").getAsString().equals("eat"));board(missing).getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("to","gate");
        assertTrue(assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(missing,"behavior")).getMessage().contains("没有经过触发卡"));
    }
    @Test void expiryReloadAndDisableOnlyRemoveTheirOwnSources()throws Exception {
        var rule=ExternalPlayerRuleCompiler.compile(draft(),"behavior").rule();var action=rule.eventPrograms().getFirst().evaluate(input(10)).getFirst().behaviorAction();
        var other=new CanvasPlayerBehaviorAction(action.rule(),"other",action.action(),false,action.targets(),400);var player=UUID.randomUUID();var second=UUID.randomUUID();
        var early=new PlayerBehaviorEventStore.Entry(player,rule.generation(),10,10,action);var late=new PlayerBehaviorEventStore.Entry(player,rule.generation(),30,10,other);var outsider=new PlayerBehaviorEventStore.Entry(second,rule.generation(),50,10,action);
        var s=new PlayerBehaviorEventStore(root);s.replace(player,List.of(),List.of(early,late));s.replace(second,List.of(),List.of(outsider));s=new PlayerBehaviorEventStore(root);
        var file=root.resolve("player-behavior-events.json");var before=Files.getLastModifiedTime(file);s.discardExpired(9);assertEquals(before,Files.getLastModifiedTime(file));
        s.discardExpired(10);assertEquals(List.of(late),s.player(player));assertEquals(List.of(outsider),s.player(second));
        assertFalse(late.action().output(late.priority()).decide(input(30),Set.of()).allowed(),"event lease does not recheck old condition");
        var store=s;assertThrows(IllegalStateException.class,()->store.replace(player,List.of(early,late),List.of()));
        s.retain(Map.of(rule.id(),rule.enabled(false)),11);assertTrue(s.player(player).isEmpty());assertTrue(s.player(second).isEmpty());
    }
    private static class Receiver extends SimpleVariableHolder implements PlayerBehaviorTarget {
        boolean applied;Receiver(){super(HolderType.PLAYER,"p");}
        public ReversibleChange planPlayerBehaviors(List<CanvasEventProgram.Effect> e){return new ReversibleChange(){public void apply(){applied=true;}public void restore(){applied=false;}};}
    }
    @Test void behaviorWriteParticipatesInTheExistingAtomicOutputPlan(){
        var result=ExternalPlayerRuleCompiler.compile(draft(),"behavior");var effect=result.rule().eventPrograms().getFirst().evaluate(input(10)).getFirst();var holder=new Receiver();
        var engine=new CanvasEffectEngine();var writes=engine.planEffectsForSubjects(List.of(effect),s->holder,id->Optional.empty());assertFalse(holder.applied);engine.apply(writes);assertTrue(holder.applied);engine.restore(writes);assertFalse(holder.applied);
        var failed=List.of(effect,new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,"behavior:skill",1,1));
        assertThrows(IllegalArgumentException.class,()->engine.planEffectsForSubjects(failed,s->holder,id->result.definitions().stream().filter(d->d.id().equals(id)).findFirst()));assertFalse(holder.applied);
    }
}
