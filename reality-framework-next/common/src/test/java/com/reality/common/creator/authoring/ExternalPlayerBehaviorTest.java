package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalPlayerBehaviorTest {
    @TempDir Path temp;
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[
          {"id":"behavior:skill","name":"能力","domain":"player","initial":50},
          {"id":"behavior:world","name":"世界","domain":"world","initial":1}],
          "canvas":{"boards":[{"id":"behavior","name":"玩家行为","enabled":true,"nodes":[
            {"id":"root","type":"object","kind":"player","props":{},"values":{},"slots":[]},
            {"id":"gate","type":"check","priority":10,"mode":"all","conditions":[
              {"source":"actor","ref":"behavior:skill","op":"<","right":"number","value":20},
              {"source":"world","ref":"behavior:world","op":">","right":"number","value":0}]},
            {"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"break_block","behaviorDecision":"deny"}],
            "edges":[{"from":"root","to":"gate","port":"next"},{"from":"gate","to":"deny","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject board(JsonObject d){return ExternalPlayerViewCompilerTest.board(d);}
    private static JsonObject node(JsonObject d,String id){return ExternalPlayerViewCompilerTest.node(d,id);}
    private static StudioDataInput.Context context(Double player,double world){return new StudioDataInput.Context(){
        public boolean available(VariableDomain domain){return domain==VariableDomain.PLAYER||domain==VariableDomain.WORLD;}
        public OptionalDouble variable(VariableDomain domain,VariableId id){return domain==VariableDomain.WORLD?OptionalDouble.of(world):player==null?OptionalDouble.empty():OptionalDouble.of(player);}
        public OptionalDouble builtin(VariableDomain domain,String key){return OptionalDouble.empty();}
    };}
    @Test void newActionsPersistAndRemainIndependent()throws Exception{
        for(var action:Arrays.stream(CanvasPlayerBehavior.Action.values()).filter(a->a.ordinal()>=CanvasPlayerBehavior.Action.MOVE.ordinal()).toList()){
            var draft=document();node(draft,"deny").addProperty("behaviorAction",action.wire());
            var rule=ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior();
            assertFalse(rule.evaluate(action,context(10d,1)).orElseThrow().allowed());
            assertTrue(rule.evaluate(action,context(50d,1)).isEmpty());
            assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(10d,1)).isEmpty());
            assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(29,0,List.of(),List.of(),List.of(rule)));
            if(action.ordinal()>=CanvasPlayerBehavior.Action.EAT_ITEM.ordinal())assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(30,0,List.of(),List.of(),List.of(rule)));
            var store=new ExternalRuleStore(temp);store.save(rule);assertEquals(rule,new ExternalRuleStore(temp).catalog().behaviors().getFirst());
        }
    }
    @Test void disabledListDoesNotCompileStaleTargetReferences(){
        var draft=document();node(draft,"deny").addProperty("behaviorAction","move");
        node(draft,"deny").add("behaviorTargets",JsonParser.parseString("""
          {"whitelist":{"enabled":false,"ids":["minecraft:stone"],"mode":"all","conditions":[{"source":"target","ref":"removed:old","op":"has","right":"number","value":0}]}}
          """));
        assertFalse(ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior().nodes().getLast().targets().configured());
        node(draft,"deny").getAsJsonObject("behaviorTargets").getAsJsonObject("whitelist").addProperty("enabled",true);
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(draft,"behavior"));
    }
    @Test void currentActorAndWorldAreReadWithoutPermanentEligibilityOrDraftChanges(){
        var draft=document();var before=draft.deepCopy();var result=ExternalPlayerBehaviorCompiler.compile(draft,"behavior");var rule=result.behavior();
        assertEquals(before,draft);assertEquals(2,result.definitions().size());assertEquals(2,rule.references().size());
        assertFalse(rule.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(10d,1)).orElseThrow().allowed());
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(30d,1)).isEmpty());
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(10d,0)).isEmpty());
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,context(10d,1)).isEmpty());
        assertTrue(rule.enabled(false).evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(10d,1)).isEmpty());
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),CanvasPlayerBehavior.class));
    }
    @Test void missingValuesDoNotBecomeZeroAndExplicitMissingCanRestrict(){
        var draft=document();var rule=ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior();
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(null,1)).isEmpty());
        node(draft,"gate").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("op","missing");
        assertFalse(ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior().evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(null,1)).orElseThrow().allowed());
    }
    @Test void equalPriorityDisagreementDeniesAndHigherPriorityWins(){
        var denied=new CanvasPlayerBehavior.Decision(false,10,false);var allowed=new CanvasPlayerBehavior.Decision(true,10,false);
        assertEquals(new CanvasPlayerBehavior.Decision(false,10,true),denied.merge(allowed));
        assertEquals(denied.merge(allowed),allowed.merge(denied));
        assertEquals(new CanvasPlayerBehavior.Decision(true,20,false),denied.merge(allowed).merge(new CanvasPlayerBehavior.Decision(true,20,false)));
        var draft=document();var nodes=board(draft).getAsJsonArray("nodes");var edges=board(draft).getAsJsonArray("edges");
        var high=node(draft,"gate").deepCopy();high.addProperty("id","high");high.addProperty("priority",20);nodes.add(high);
        var permit=node(draft,"deny").deepCopy();permit.addProperty("id","allow");permit.addProperty("behaviorDecision","allow");nodes.add(permit);
        edges.add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"high\",\"port\":\"next\"}"));edges.add(JsonParser.parseString("{\"from\":\"high\",\"to\":\"allow\",\"port\":\"yes\"}"));
        var rule=ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior();assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(10d,1)).orElseThrow().allowed());
        high.addProperty("priority",10);assertTrue(ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior().evaluate(CanvasPlayerBehavior.Action.BREAK_BLOCK,context(10d,1)).orElseThrow().conflict());
    }
    @Test void persistencePreservesOtherRulesAndSupportsDisableAndDowngradeProtection()throws Exception{
        var store=new ExternalRuleStore(temp);var view=ExternalPlayerViewCompiler.compile(ExternalPlayerViewCompilerTest.document(),"sight").view();store.save(view);
        var behavior=ExternalPlayerBehaviorCompiler.compile(document(),"behavior").behavior();store.save(behavior);
        store=new ExternalRuleStore(temp);assertEquals(List.of(view),store.catalog().views());assertEquals(List.of(behavior),store.catalog().behaviors());
        store.save(behavior.enabled(false));assertFalse(new ExternalRuleStore(temp).catalog().behaviors().getFirst().enabled());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(23,0,List.of(),List.of(),List.of(behavior)));
        var sameId=new CanvasPlayerView(behavior.id(),view.name(),view.enabled(),view.nodes());store.save(sameId);assertTrue(store.catalog().behaviors().isEmpty());
        store.save(behavior);assertEquals(List.of(view),store.catalog().views());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(24,0,List.of(),List.of(sameId),List.of(behavior)));
    }
    @Test void oldCatalogIsNotRewrittenUntilFirstSaveAndThenGetsExactBackup()throws Exception{
        String original="{\"format\":23,\"revision\":2,\"rules\":[],\"views\":[]}";var file=temp.resolve("external-rules.json");Files.writeString(file,original);
        var store=new ExternalRuleStore(temp);assertTrue(store.catalog().behaviors().isEmpty());assertEquals(original,Files.readString(file));
        store.save(ExternalPlayerBehaviorCompiler.compile(document(),"behavior").behavior());assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());
        try(var files=Files.list(temp)){var backups=files.filter(p->p.getFileName().toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void contactAndCollisionCompileIndependentlyAndRequireNewCatalog()throws Exception{
        var draft=document();node(draft,"deny").addProperty("behaviorAction","entity_collision");
        var collision=ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior();
        assertFalse(collision.evaluate(CanvasPlayerBehavior.Action.ENTITY_COLLISION,context(10d,1)).orElseThrow().allowed());
        assertTrue(collision.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,context(10d,1)).isEmpty());
        assertTrue(collision.evaluate(CanvasPlayerBehavior.Action.ENTITY_COLLISION,context(30d,1)).isEmpty());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(24,0,List.of(),List.of(),List.of(collision)));
        var store=new ExternalRuleStore(temp);store.save(collision);assertEquals(collision,new ExternalRuleStore(temp).catalog().behaviors().getFirst());
        node(draft,"deny").addProperty("behaviorAction","hurt_player");
        var contact=ExternalPlayerBehaviorCompiler.compile(draft,"behavior").behavior();
        assertFalse(contact.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,context(10d,1)).orElseThrow().allowed());
        assertTrue(contact.evaluate(CanvasPlayerBehavior.Action.ENTITY_COLLISION,context(10d,1)).isEmpty());
    }
    @Test void rejectsForeignRolesMixedOutputsCyclesAndOrphans(){
        for(String role:List.of("observer","self")){
            var draft=document();node(draft,"gate").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source",role);
            assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(draft,"behavior"));
        }
        var mixed=document();node(mixed,"deny").addProperty("effect","add");assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(mixed,"behavior"));
        var cycle=document();board(cycle).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"gate\",\"to\":\"root\",\"port\":\"yes\"}"));assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(cycle,"behavior"));
        var orphan=document();board(orphan).getAsJsonArray("edges").remove(1);assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(orphan,"behavior"));
        var skin=document();node(skin,"root").getAsJsonObject("props").addProperty("skinSource","online_random");assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(skin,"behavior"));
    }
    @Test void legacyDefaultRoleSurvivesSerializationAndCannotSmuggleObservers(){
        var gate=new CanvasPlayerBehavior.Node(List.of(new CanvasItemProgram.Test(StudioDataInput.variable(VariableDomain.PLAYER,"behavior:skill"),"<",StudioDataInput.constant(20))),true,10,null,null,false,List.of(new CanvasItemProgram.Edge(1,true)),"gate");
        var end=new CanvasPlayerBehavior.Node(List.of(),true,Integer.MIN_VALUE,null,CanvasPlayerBehavior.Action.PICKUP_ITEM,false,List.of(),"end");
        var rule=new CanvasPlayerBehavior(UUID.randomUUID(),"legacy",true,List.of(gate,end));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),CanvasPlayerBehavior.class).evaluate(CanvasPlayerBehavior.Action.PICKUP_ITEM,context(10d,1)).orElseThrow().allowed());
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerBehavior.Node(List.of(new CanvasItemProgram.Test(StudioDataInput.builtin(VariableDomain.PLAYER,"health"),"<",StudioDataInput.constant(20))),true,10,null,null,false,List.of(),"bad"));
    }
    private static StudioDataInput.Context targetContext(Double target){return new StudioDataInput.Context(){
        public boolean available(VariableDomain domain){return true;}
        public OptionalDouble variable(VariableDomain domain,VariableId id){return OptionalDouble.of(domain==VariableDomain.WORLD?1:10);}
        public OptionalDouble builtin(VariableDomain domain,String key){return OptionalDouble.empty();}
        public boolean available(StudioDataInput.Subject subject){return subject.role()!=StudioDataInput.Role.OBSERVER;}
        public OptionalDouble variable(StudioDataInput.Subject subject,VariableId id){return subject.role()==StudioDataInput.Role.TARGET?(target==null?OptionalDouble.empty():OptionalDouble.of(target)):variable(subject.domain(),id);}
    };}
    @Test void targetWhitelistReadsRealTargetNotActorAndBlacklistWins()throws Exception{
        var doc=document();var n=node(doc,"deny");n.addProperty("behaviorAction","hurt_player");
        n.add("behaviorTargets",JsonParser.parseString("""
            {"whitelist":{"enabled":true,"mode":"all","ids":[],"conditions":[{"source":"target","ref":"behavior:skill","op":"has","right":"number","value":0}]},
             "blacklist":{"enabled":true,"mode":"all","ids":[],"conditions":[{"source":"target","ref":"behavior:skill","op":">=","right":"number","value":30}]}}
            """));
        var before=doc.deepCopy();var rule=ExternalPlayerBehaviorCompiler.compile(doc,"behavior").behavior();
        assertFalse(rule.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,targetContext(null),Set.of("minecraft:player")).orElseThrow().allowed());
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,targetContext(20d),Set.of("minecraft:player")).orElseThrow().allowed());
        assertFalse(rule.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,targetContext(30d),Set.of("minecraft:player")).orElseThrow().allowed());
        assertFalse(rule.evaluate(CanvasPlayerBehavior.Action.HURT_PLAYER,context(10d,1),Set.of("minecraft:player")).orElseThrow().allowed(),"actor is not silently borrowed as target");
        assertEquals(before,doc);var store=new ExternalRuleStore(temp);store.save(rule);assertEquals(rule,new ExternalRuleStore(temp).catalog().behaviors().getFirst());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(25,0,List.of(),List.of(),List.of(rule)));
    }
    @Test void blockListsHaveStrictEmptyAndOverlapSemantics(){
        var doc=document();var n=node(doc,"deny");n.addProperty("behaviorAction","block_contact");n.addProperty("behaviorDecision","allow");
        n.add("behaviorTargets",JsonParser.parseString("""
            {"whitelist":{"enabled":true,"ids":["minecraft:stone","minecraft:chest"],"conditions":[]},
             "blacklist":{"enabled":true,"ids":["minecraft:chest"],"conditions":[]}}
            """));
        var rule=ExternalPlayerBehaviorCompiler.compile(doc,"behavior").behavior();
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BLOCK_CONTACT,context(10d,1),Set.of("minecraft:stone")).orElseThrow().allowed());
        for(String id:List.of("minecraft:chest","minecraft:dirt"))assertFalse(rule.evaluate(CanvasPlayerBehavior.Action.BLOCK_CONTACT,context(10d,1),Set.of(id)).orElseThrow().allowed());
        var white=n.getAsJsonObject("behaviorTargets").getAsJsonObject("whitelist");white.getAsJsonArray("ids").remove(1);white.getAsJsonArray("ids").remove(0);
        assertFalse(ExternalPlayerBehaviorCompiler.compile(doc,"behavior").behavior().evaluate(CanvasPlayerBehavior.Action.BLOCK_CONTACT,context(10d,1),Set.of("minecraft:stone")).orElseThrow().allowed(),"enabled empty whitelist allows nothing");
        white.addProperty("enabled",false);rule=ExternalPlayerBehaviorCompiler.compile(doc,"behavior").behavior();
        assertTrue(rule.evaluate(CanvasPlayerBehavior.Action.BLOCK_CONTACT,context(10d,1),Set.of("minecraft:dirt")).orElseThrow().allowed());
        assertFalse(rule.evaluate(CanvasPlayerBehavior.Action.BLOCK_CONTACT,context(10d,1),Set.of("minecraft:chest")).orElseThrow().allowed());
    }
    @Test void listsRejectActorSpoofingInvalidIdsAndWrongDomain(){
        var doc=document();var n=node(doc,"deny");n.addProperty("behaviorAction","hurt_player");
        n.add("behaviorTargets",JsonParser.parseString("""
            {"whitelist":{"enabled":true,"ids":[],"conditions":[{"source":"actor","ref":"behavior:skill","op":"has","right":"number","value":0}]}}
            """));
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(doc,"behavior"));
        var white=n.getAsJsonObject("behaviorTargets").getAsJsonObject("whitelist");white.add("conditions",new JsonArray());white.getAsJsonArray("ids").add("../bad");
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerBehaviorCompiler.compile(doc,"behavior"));
    }
}
