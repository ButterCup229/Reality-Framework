package com.reality.common.creator.authoring;

import com.reality.core.creator.appearance.YsmSkin;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalPlayerViewCompilerTest {
    public static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[
        {"id":"view:sight","name":"阴阳眼","domain":"player","initial":0},
        {"id":"SAN","name":"理智","domain":"player","initial":50},
        {"id":"view:world","name":"世界","domain":"world","initial":0}],
        "canvas":{"boards":[{"id":"sight","name":"观察玩家","enabled":true,"nodes":[
          {"id":"root","type":"object","kind":"player","props":{},"values":{}},
          {"id":"gate","type":"check","priority":4,"mode":"all","conditions":[{"source":"observer","ref":"view:sight","op":">","right":"number","value":0}]},
          {"id":"san","type":"check","priority":20,"mode":"all","conditions":[{"source":"target","ref":"SAN","op":"<","right":"number","value":30}]},
          {"id":"red","type":"effect","effect":"glow","target":"target","color":"#ff0000","range":"view","requireSight":true},
          {"id":"blue","type":"effect","effect":"glow","target":"target","color":"#0000ff","range":"loaded","requireSight":false},
          {"id":"number","type":"effect","effect":"value","target":"target","ref":"SAN","color":"#ffffff","range":"distance","distance":32}],
          "edges":[{"from":"root","to":"gate","port":"next"},{"from":"gate","to":"san","port":"yes"},{"from":"gate","to":"number","port":"yes"},{"from":"san","to":"red","port":"yes"},{"from":"san","to":"blue","port":"no"}]}]}}}}
      """).getAsJsonObject();}
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    private static StudioDataInput.Context context(Double observer,Double target){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return d==VariableDomain.WORLD;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        public boolean available(StudioDataInput.Subject s){return s.domain()==VariableDomain.WORLD||s.role()==StudioDataInput.Role.OBSERVER||s.role()==StudioDataInput.Role.TARGET;}
        public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){Double v=s.role()==StudioDataInput.Role.OBSERVER?observer:s.role()==StudioDataInput.Role.TARGET?target:null;return v==null?OptionalDouble.empty():OptionalDouble.of(v);}
    };}
    @Test void lockedPlayerOwnValueChoosesModelsWithoutBorrowingObserverValue(){
        var d=document();node(d,"root").addProperty("playerId","PlayerX");
        var b=board(d);b.getAsJsonArray("nodes").asList().removeIf(n->Set.of("gate","number").contains(n.getAsJsonObject().get("id").getAsString()));
        b.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"san\",\"port\":\"next\"},{\"from\":\"san\",\"to\":\"red\",\"port\":\"yes\"},{\"from\":\"san\",\"to\":\"blue\",\"port\":\"no\"}]"));
        for(String id:List.of("red","blue")){var n=node(d,id);n.addProperty("effect","appearance");n.addProperty("skinSource","ysm");n.addProperty("ysmModel",id);n.addProperty("range","loaded");n.addProperty("requireSight",false);}
        var view=ExternalPlayerRuleCompiler.compile(d,"sight").view();assertEquals("PlayerX",view.playerId());
        assertEquals("red",view.evaluate(context(999d,20d)).getFirst().display().skin().ysm().model());
        assertEquals("blue",view.evaluate(context(0d,50d)).getFirst().display().skin().ysm().model());
        assertTrue(view.enabled(false).evaluate(context(999d,20d)).isEmpty());
    }
    @Test void ysmUsesObserverQualificationWithoutReplacingPersonalBaseline(){
        var d=document();var effect=node(d,"red");effect.addProperty("effect","appearance");effect.addProperty("skinSource","ysm");effect.addProperty("ysmModel","wine_fox/01_taisho_maid");effect.addProperty("range","loaded");effect.addProperty("requireSight",false);
        var before=d.deepCopy();var result=ExternalPlayerRuleCompiler.compile(d,"sight");var view=result.view();
        assertEquals(before,d);assertNull(result.rule());
        var eligible=view.evaluate(context(1d,20d)).stream().filter(o->o.display().kind().equals("skin")).findFirst().orElseThrow();
        assertEquals(new YsmSkin("wine_fox/01_taisho_maid","default"),eligible.display().skin().ysm());
        assertTrue(view.evaluate(context(0d,20d)).isEmpty(),"ineligible observer receives no override");
        assertTrue(view.evaluate(context(1d,50d)).stream().noneMatch(o->o.display().kind().equals("skin")));
        assertTrue(view.enabled(false).evaluate(context(1d,20d)).isEmpty());
        assertEquals(view,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(view),CanvasPlayerView.class));
        effect.addProperty("textureAsset","mixed");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
    }
    @Test void ysmRootAndEventAreBothCompiledAndInvalidNamesAreRejected(){
        var d=document();var root=node(d,"root");root.getAsJsonObject("props").addProperty("skinSource","ysm");root.getAsJsonObject("props").addProperty("ysmModel","fox");
        assertNotNull(ExternalPlayerRuleCompiler.compile(d,"sight").view().nodes().getFirst().display().skin().ysm());
        var effect=node(d,"red");effect.addProperty("effect","appearance");effect.addProperty("skinSource","ysm");effect.addProperty("ysmModel","fox");effect.addProperty("range","loaded");effect.addProperty("requireSight",false);
        var event=node(d,"san");event.addProperty("type","trigger");event.addProperty("event","eat");event.remove("conditions");
        // Event displays compile through the same entry point; isolate an action-only board.
        board(d).getAsJsonArray("nodes").asList().removeIf(n->!Set.of("root","san","red").contains(n.getAsJsonObject().get("id").getAsString()));
        board(d).add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"san\",\"port\":\"next\"},{\"from\":\"san\",\"to\":\"red\",\"port\":\"next\"}]"));
        assertNotNull(ExternalPlayerRuleCompiler.compile(d,"sight").rule());
        effect.addProperty("ysmModel","");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
    }
    @Test void skinQualificationCannotSilentlyUseGlowVisibilityOptions(){
        for(String source:List.of("ysm","online_random")){
            var d=document();var effect=node(d,"red");
            effect.addProperty("effect","appearance");effect.addProperty("skinSource",source);
            if(source.equals("ysm"))effect.addProperty("ysmModel","fox");
            effect.addProperty("requireSight",false);
            for(String range:List.of("view","distance")){
                effect.addProperty("range",range);
                assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
            }
            effect.addProperty("range","loaded");effect.addProperty("requireSight",true);
            assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
            effect.addProperty("requireSight",false);
            var skin=ExternalPlayerRuleCompiler.compile(d,"sight").view().evaluate(context(1d,20d)).stream()
                    .filter(o->o.display().kind().equals("skin")).findFirst().orElseThrow().display();
            assertEquals("loaded",skin.range());assertFalse(skin.requireSight());
            assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Display("skin",null,"",true,0xffffff,"view",0,false,skin.skin()));
            assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Display("skin",null,"",true,0xffffff,"loaded",0,true,skin.skin()));
        }
    }
    @Test void pureProjectionSeparatesRolesAndNormalizesDisplayedReference(){
        var d=document();var original=d.deepCopy();assertTrue(ExternalPlayerViewCompiler.applies(d,"sight"));var result=ExternalPlayerViewCompiler.compile(d,"sight");var view=result.view();
        assertEquals(original,d);assertEquals(2,result.definitions().size());assertEquals(2,view.references().size());
        var low=view.evaluate(context(1d,20d));assertEquals(2,low.size());var glow=low.stream().filter(o->o.display().kind().equals("glow")).findFirst().orElseThrow();assertEquals(0xff0000,glow.display().color());assertEquals(20,glow.priority());assertTrue(glow.display().requireSight());
        var number=low.stream().filter(o->o.display().kind().equals("value")).findFirst().orElseThrow();assertEquals("reality:san",number.display().variable());assertEquals("理智",number.display().label());assertEquals(4,number.priority());
        assertEquals(0x0000ff,view.evaluate(context(1d,50d)).stream().filter(o->o.display().kind().equals("glow")).findFirst().orElseThrow().display().color());
        assertTrue(view.evaluate(context(0d,20d)).isEmpty());assertTrue(view.evaluate(context(null,20d)).isEmpty());assertTrue(view.enabled(false).evaluate(context(1d,20d)).isEmpty());
        assertEquals(view,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(view),CanvasPlayerView.class));
    }
    @Test void missingValuesAreNotCreatedAndWorldReferencesAreAccepted(){
        var d=document();var condition=node(d,"gate").getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("source","world");condition.addProperty("ref","view:world");condition.addProperty("op","missing");
        var view=ExternalPlayerViewCompiler.compile(d,"sight").view();assertEquals(2,view.evaluate(context(null,20d)).size());assertTrue(view.references().stream().anyMatch(r->r.source()==VariableDomain.WORLD));
    }
    @Test void rejectsNonObserverRolesAndMixedSideEffectsWithoutMutatingDraft(){
        for(String role:List.of("actor","self")){var d=document();node(d,"gate").getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source",role);var original=d.deepCopy();assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));assertEquals(original,d);}
        var d=document();node(d,"red").addProperty("effect","add");node(d,"red").addProperty("ref","SAN");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
    }
    @Test void rejectsCyclesDisconnectedNodesAndInvalidRanges(){
        var d=document();board(d).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"san\",\"to\":\"gate\",\"port\":\"yes\"}"));assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
        var orphan=document();board(orphan).getAsJsonArray("edges").remove(2);assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(orphan,"sight"));
        var bad=document();node(bad,"red").addProperty("distance",Double.NaN);assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(bad,"sight"));
        node(bad,"red").addProperty("distance",32);node(bad,"red").addProperty("range","global");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(bad,"sight"));
    }
    @Test void missingPriorityProducesAuthoringDiagnosticInsteadOfNullPointer(){
        var d=document();node(d,"gate").remove("priority");var error=assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));assertTrue(error.getMessage().contains("优先级"));
    }
    @Test void projectionRejectsUnsupportedObjectConfigurationAndActions(){
        var d=document();node(d,"root").getAsJsonObject("props").addProperty("skin","custom");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
        var trigger=document();node(trigger,"gate").addProperty("type","trigger");node(trigger,"gate").addProperty("event","eat");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(trigger,"sight"));
    }
    @Test void persistedRecordsCannotBypassRoleAndLeafValidation(){
        var bad=new CanvasItemProgram.Test(StudioDataInput.variable(VariableDomain.PLAYER,"reality:san"),">",StudioDataInput.constant(0));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Node(List.of(bad),true,1,null,null,List.of()));
        var display=new CanvasPlayerView.Display("value","SAN","理智",true,0xffffff,"loaded",0,false);assertEquals("reality:san",display.variable());
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Node(List.of(),true,1,null,display,List.of(new CanvasItemProgram.Edge(1,true))));
        var leaf=new CanvasPlayerView.Node(List.of(),true,0,null,display,List.of());assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView(UUID.randomUUID(),"bad",true,List.of(leaf,leaf)));
    }
    @Test void onlineSkinCompilesAsPureConditionalProjectionWithoutDroppingOtherDisplays(){
        var d=document();var effect=node(d,"red");effect.addProperty("effect","appearance");effect.addProperty("skinSource","online_random");effect.addProperty("range","loaded");effect.addProperty("requireSight",false);
        var before=d.deepCopy();var result=ExternalPlayerViewCompiler.compile(d,"sight");
        assertEquals(before,d);var skin=result.view().evaluate(context(1d,20d)).stream().filter(o->o.display().kind().equals("skin")).findFirst().orElseThrow();
        assertEquals(new CanvasPlayerView.Skin(true,true,"keep"),skin.display().skin());assertEquals(20,skin.priority());
        assertEquals(2,result.view().evaluate(context(1d,20d)).size());
        assertTrue(result.view().evaluate(context(1d,50d)).stream().noneMatch(o->o.display().kind().equals("skin")));
        assertEquals(result.view(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(result.view()),CanvasPlayerView.class));
    }
    @Test void rootSkinKeepsItsOutputsAndOnlySupportedPropsPublish(){
        var d=document();node(d,"root").getAsJsonObject("props").addProperty("skinSource","online_random");
        var result=ExternalPlayerViewCompiler.compile(d,"sight");assertEquals(3,result.view().evaluate(context(1d,20d)).size());
        assertEquals(1,result.view().evaluate(context(0d,20d)).size());
        node(d,"root").getAsJsonObject("props").addProperty("modelAsset","custom");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
    }
    @Test void pureRandomSkinBoardDetectedButTimedActionSkinIsNotSilentlyMadeContinuous(){
        var d=document();board(d).getAsJsonArray("nodes").asList().removeIf(n->!n.getAsJsonObject().get("id").getAsString().equals("root"));board(d).add("edges",new JsonArray());
        node(d,"root").getAsJsonObject("props").addProperty("skinSource","online_random");assertTrue(ExternalPlayerViewCompiler.applies(d,"sight"));assertEquals(1,ExternalPlayerViewCompiler.compile(d,"sight").view().nodes().size());
        var invalid=document();node(invalid,"red").addProperty("effect","appearance");node(invalid,"red").addProperty("skinSource","online_random");
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(invalid,"sight"),"camera display settings cannot silently change random entry timing");
    }
    public static JsonObject windowDocument(){
        var d=document();var b=board(d);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
          {"id":"time","type":"trigger","event":"sustain","mounts":{"window":{"enabled":true,"startTick":23000,"endTick":1000}}}
          """));
        b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("from","time");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"time\",\"port\":\"next\"}"));return d;
    }
    @Test void realtimeWindowsUseDayClockWithInclusiveMidnightAndDoNotChangeDraft(){
        var d=windowDocument();var before=d.deepCopy();var view=ExternalPlayerViewCompiler.compile(d,"sight").view();
        assertEquals(before,d);assertThrows(IllegalArgumentException.class,()->view.evaluate(context(1d,20d)));
        for(long day:new long[]{23000,23999,0,1000,24000+1000,-1})assertEquals(2,view.evaluate(context(1d,20d),day).size());
        for(long day:new long[]{1001,22999,24000+1001})assertTrue(view.evaluate(context(1d,20d),day).isEmpty());
        assertTrue(view.evaluate(context(0d,20d),0).isEmpty());
        assertEquals(view,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(view),CanvasPlayerView.class));
    }
    @Test void displayWindowOnlyGatesItsBranchAndDoesNotSuppressUnrelatedRootSkin(){
        var d=windowDocument();node(d,"root").getAsJsonObject("props").addProperty("skinSource","online_random");
        var view=ExternalPlayerViewCompiler.compile(d,"sight").view();assertEquals(3,view.evaluate(context(1d,20d),0).size());
        var closed=view.evaluate(context(1d,20d),6000);assertEquals(1,closed.size());assertEquals("skin",closed.getFirst().display().kind());
        node(d,"time").getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",false);
        assertEquals(3,ExternalPlayerViewCompiler.compile(d,"sight").view().evaluate(context(1d,20d)).size());
    }
    @Test void displayRangeMountsUseObserverTargetAndCannotSmuggleEventsOrTimers(){
        var d=windowDocument();var mounts=node(d,"time").getAsJsonObject("mounts");
        mounts.add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"observer\",\"dimension\":\"*\",\"radius\":8}}"));
        assertNotNull(ExternalPlayerViewCompiler.compile(d,"sight").view().nodes().stream().filter(n->n.key().equals("time")).findFirst().orElseThrow().region());
        mounts.getAsJsonObject("range").getAsJsonObject("region").addProperty("origin","actor");assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
        mounts.remove("range");mounts.add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":10,\"exit\":\"cancel\"}"));assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
        mounts.getAsJsonObject("timer").addProperty("enabled",false);assertNotNull(ExternalPlayerViewCompiler.compile(d,"sight"));
        mounts.getAsJsonObject("window").addProperty("startTick",1.5);assertThrows(IllegalArgumentException.class,()->ExternalPlayerViewCompiler.compile(d,"sight"));
    }
}
