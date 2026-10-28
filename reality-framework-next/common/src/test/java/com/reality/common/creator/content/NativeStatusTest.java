package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.NativeStatusTarget;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class NativeStatusTest {
    @TempDir Path dir;
    public static final class Target extends SimpleVariableHolder implements NativeStatusTarget {
        List<CanvasEventProgram.NativeStatus> active=List.of();int plans,applies;public boolean fail;
        public Target(){super(HolderType.PLAYER,"p");}
        public Change planNativeStatus(List<CanvasEventProgram.NativeStatus> next){plans++;var old=active;return new Change(){public void apply(){applies++;active=next;if(fail)throw new IllegalStateException("test failure");}public void restore(){active=old;}};}
    }
    public static CanvasEventProgram.Effect effect(String card,int level,int duration,boolean enabled,int priority,StudioDataInput.Role role){return new CanvasEventProgram.Effect("status",VariableDomain.PLAYER,null,0,priority,null,card,role,null,new CanvasEventProgram.NativeStatus("minecraft:strength",duration,level,enabled));}
    public static List<CanvasEffectEngine.Write> plan(Target target,CanvasEventProgram.Effect... effects){return new CanvasEffectEngine().planEffectsForSubjects(List.of(effects),s->target,id->{throw new AssertionError("native status must not query numerical definitions");});}
    @Test void mergesNativeCandidatesAndRoleAliasesWithoutNumericalBindings(){
        var h=new Target();var a=effect("a",1,100,true,0,null);var b=effect("b",3,20,true,0,StudioDataInput.Role.TARGET);var writes=plan(h,a,b,a);
        assertEquals(1,writes.size());assertEquals(0,h.applies);new CanvasEffectEngine().apply(writes);assertEquals(1,h.applies);assertEquals(List.of(a.nativeStatus(),b.nativeStatus()),h.active);assertTrue(h.snapshot().isEmpty());
    }
    @Test void priorityResolvesOpposingOperationButEqualPriorityIsConflict(){
        var h=new Target();assertThrows(IllegalArgumentException.class,()->plan(h,effect("a",1,100,true,0,null),effect("b",1,100,false,0,null)));assertEquals(0,h.plans);
        new CanvasEffectEngine().apply(plan(h,effect("a",3,100,true,0,null),effect("b",1,100,false,1,null)));assertFalse(h.active.getFirst().enabled());
    }
    @Test void preservesSameCardIdentityValidationAndRollsBackNativeFailure(){
        var h=new Target();assertThrows(IllegalArgumentException.class,()->plan(h,effect("a",1,20,true,0,null),effect("a",2,20,true,0,null)));
        var first=plan(h,effect("old",1,100,true,0,null));new CanvasEffectEngine().apply(first);var before=h.active;h.fail=true;
        assertThrows(IllegalStateException.class,()->new CanvasEffectEngine().apply(plan(h,effect("new",2,20,true,0,null))));assertEquals(before,h.active);
    }
    @Test void nativeFailureRestoresPrecedingBaseAndCustomModifier(){
        var h=new Target();var id=VariableId.parse("test:base");h.set(id,50);h.modifiers(List.of(new TemporaryModifier("test:boost",id.toString(),10,100)));
        var def=new VariableDefinition(id,"base",VariableType.FLOAT,0,1,0,"",VariableDomain.PLAYER,false,false);var engine=new CanvasEffectEngine();
        var plan=engine.planEffectsForSubjects(List.of(effect("native",2,20,true,0,null),new CanvasEventProgram.Effect("remove",VariableDomain.PLAYER,id.toString(),0,0)),s->h,x->Optional.of(def));h.fail=true;
        assertThrows(IllegalStateException.class,()->engine.apply(plan));assertEquals(50,h.getRaw(id).orElseThrow());assertEquals(60,h.get(id));
    }
    public static com.google.gson.JsonObject document(){var doc=ExternalDirectTriggerTest.document();var n=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect");n.addProperty("effect","status");n.addProperty("target","actor");n.remove("ref");n.addProperty("text","minecraft:strength");n.addProperty("value",2);n.addProperty("duration",40);n.addProperty("enabled",true);return doc;}
    @Test void compilerRoundtripWithoutAStatusVariableOrChangedLegacySignature(){
        var item=ExternalDirectTriggerTest.item(document());var e=item.events().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow();assertNull(e.variable());assertEquals(2,e.nativeStatus().level());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));assertNotNull(item.events().getFirst().semanticNodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().nativeStatus());
        assertEquals("Effect[operation=add, target=PLAYER, variable=test:x, value=1.0, priority=0, grantSource=null, sourceId=null]",new CanvasEventProgram.Effect("add",VariableDomain.PLAYER,"test:x",1,0).toString());
    }
    @Test void rejectsUnsupportedTargetsAndLossyNumbers(){
        for(var target:List.of("self","world","observer")){var doc=document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect").addProperty("target",target);assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(doc));}
        for(double level:new double[]{0,-1,1.5,257,Double.NaN}){var doc=document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect").addProperty("value",level);assertThrows(RuntimeException.class,()->ExternalDirectTriggerTest.item(doc));}
        for(double duration:new double[]{0,-1,1.5,2147483648d}){var doc=document();ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect").addProperty("duration",duration);assertThrows(RuntimeException.class,()->ExternalDirectTriggerTest.item(doc));}
    }
    @Test void savedNativeSchemaNeverTruncatesFractionsOrAcceptsFutureFields(){
        String valid="{\"id\":\"minecraft:speed\",\"duration\":20,\"level\":1,\"enabled\":true}";
        for(var json:List.of(valid.replace("20","20.5"),valid.replace("\"level\":1","\"level\":1.5"),valid.replace("true","\"true\""),valid.replace("20","2147483648"),valid.replace("true}","true,\"future\":1}")))assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,CanvasEventProgram.NativeStatus.class));
        var status=new CanvasEventProgram.NativeStatus("minecraft:speed",20,1,true);assertEquals(status,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(status),CanvasEventProgram.NativeStatus.class));
    }
    @Test void schemaUpgradePreservesExactV12Source()throws Exception{
        var old=ExternalDirectTriggerTest.item(ExternalDirectTriggerTest.document());var next=ExternalDirectTriggerTest.item(document());String source="{\"format\":12,\"items\":["+com.reality.common.creator.schema.CreatorJson.JSON.toJson(old)+"]}";var file=dir.resolve("creator-items.json");Files.writeString(file,source);var store=new ItemBlueprintStore(dir);assertEquals(source,Files.readString(file));store.save(next,old,x->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());assertEquals(next,new ItemBlueprintStore(dir).find(next.id()).orElseThrow());try(var files=Files.list(dir)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
    }
    @Test void globalStatusV4UpgradeAndWorldOnlyScopeRejection()throws Exception{
        var doc=ExternalRuleCompilerTest.document();var board=ExternalDirectTriggerTest.board(doc);var out=ExternalDirectTriggerTest.node(board,"out");out.addProperty("effect","status");out.addProperty("text","minecraft:speed");out.addProperty("value",1);out.remove("ref");out.addProperty("duration",40);
        var rule=ExternalRuleCompiler.compile(doc,"daily").rule();String source="{\"format\":4,\"revision\":0,\"rules\":[]}";var file=dir.resolve("external-rules.json");Files.writeString(file,source);var store=new ExternalRuleStore(dir);assertEquals(source,Files.readString(file));store.save(rule);assertEquals(ExternalRuleStore.FORMAT,store.catalog().format());assertEquals(store.catalog(),new ExternalRuleStore(dir).catalog());try(var files=Files.list(dir)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
        board.addProperty("scope","world");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(doc,"daily"));
    }
}
