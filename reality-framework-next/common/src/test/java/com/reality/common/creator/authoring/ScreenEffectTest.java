package com.reality.common.creator.authoring;

import com.reality.common.creator.media.MediaDraftStore;
import com.reality.common.creator.media.ScreenEffectLayer;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.common.creator.trigger.CanvasSustainedStateTest;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasScreenEffect;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

class ScreenEffectTest {
    @TempDir Path folder;
    static JsonObject document(boolean timed){
        var d=CanvasSustainedStateTest.document();var b=board(d);node(b,"root").addProperty("kind","player");b.addProperty("scope","event");
        var out=node(b,"out");out.addProperty("effect","screen");out.addProperty("screenMode",timed?"timed":"condition");out.addProperty("screenDriver","value");out.addProperty("screenSource","target");out.addProperty("screenRef","rule:score");out.addProperty("screenInputFrom",0);out.addProperty("screenInputTo",100);
        if(timed)node(b,"trigger").addProperty("event","eat");
        else{b.getAsJsonArray("nodes").asList().removeIf(n->n.getAsJsonObject().get("id").getAsString().equals("trigger"));b.getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("from").getAsString().equals("trigger"));b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("to","check");}
        return d;
    }
    static CanvasScreenEffect config(double intensity,StudioDataInput input,String motion){return new CanvasScreenEffect("vignette",true,intensity,input,0,100,0,1,0,20,motion,4,.2,.4,.8);}
    static CanvasMediaAction action(double intensity){return new CanvasMediaAction("screen","","","replace","test",0,false,0,0,100,100,1,"cover",1.5,config(intensity,null,"none"));}
    @Test void mappingReverseMissingAndExtremeFiniteInputs(){
        var c=new ExternalCanvasCompilerTest.Context();var a=config(.5,StudioDataInput.variable(VariableDomain.PLAYER,"rule:score"),"none");
        assertEquals(0,a.resolve(c).intensity());c.values.put("rule:score",50d);assertEquals(.5,a.resolve(c).intensity());c.values.put("rule:score",1000d);assertEquals(1,a.resolve(c).intensity());
        var reverse=new CanvasScreenEffect("vignette",true,.5,a.input(),100,0,0,1,0,20,"none",4,.2,0,0);c.values.put("rule:score",25d);assertEquals(.75,reverse.resolve(c).intensity());
        var extreme=new CanvasScreenEffect("vignette",true,0,a.input(),-Double.MAX_VALUE,Double.MAX_VALUE,0,1,0,20,"none",4,.2,0,0);c.values.put("rule:score",Double.MAX_VALUE);assertEquals(1,extreme.resolve(c).intensity());
        for(String motion:List.of("none","breathe","pulse"))for(double t=0;t<8;t+=.1){double m=config(1,null,motion).modulation(t);assertTrue(m>=.8&&m<=1);}
    }
    @Test void continuousCompilesWithoutChangingAuthoringAndTracksIntensityDependency()throws Exception{
        var d=document(false);var original=d.deepCopy();var prepared=ExternalDraftNormalizer.normalize(d);assertEquals(prepared,ExternalDraftNormalizer.normalize(prepared));assertEquals(original,d);
        var compiled=ExternalPlayerRuleCompiler.compile(d,"daily");var p=compiled.rule().eventPrograms().getFirst();assertEquals(EventType.CONDITION_SUSTAINED,p.event());assertEquals(original,d);
        var runtime=new CanvasSustainedState(p);var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);
        var first=runtime.sample(c,true,0).getFirst();assertTrue(first.sustainedMedia());assertEquals(.1,first.mediaAction().screen().intensity());assertNull(first.mediaAction().screen().input());assertFalse(first.mediaAction().hasResource());
        assertTrue(runtime.sample(c,true,9).isEmpty());assertEquals(1,runtime.sample(c,true,10).size());assertEquals(1,runtime.evaluations());
        c.values.put("rule:score",15d);assertEquals(.15,runtime.sample(c,true,11).getFirst().mediaAction().screen().intensity());
        c.values.put("rule:score",30d);assertTrue(runtime.sample(c,true,12).isEmpty());assertTrue(runtime.sample(c,true,100).isEmpty());
        var store=new ExternalRuleStore(folder);store.save(compiled.rule());assertEquals(store.catalog().rules(),new ExternalRuleStore(folder).catalog().rules());
        new MediaDraftStore(folder.resolve("media")).publish(List.of(first.mediaAction()),folder.resolve("assets"));
    }
    @Test void filterCompilesAndRoundTripsWithNumericLeaseAndNoImageResource() {
        var doc=document(false);
        var output=node(board(doc),"out");
        output.addProperty("screenType","filter");
        output.addProperty("screenFilterColor","#a0b0c0");
        output.addProperty("screenSaturation",1.4);
        output.addProperty("mediaResource","unused-after-changing-type");
        var program=ExternalPlayerRuleCompiler.compile(doc,"daily").rule().eventPrograms().getFirst();
        var ctx=new ExternalCanvasCompilerTest.Context();
        ctx.values.put("rule:score",10d);
        var action=new CanvasSustainedState(program).sample(ctx,true,0).getFirst().mediaAction();
        assertFalse(action.hasResource());
        assertEquals(.1,action.screen().intensity());
        assertEquals(0xa0b0c0,action.screen().color());
        assertEquals(1.4,action.screen().saturation());
        var codec=com.reality.common.creator.schema.CreatorJson.JSON;
        assertEquals(action,codec.fromJson(codec.toJson(action),CanvasMediaAction.class));
        assertFalse(codec.toJson(action(.5)).contains("saturation"));
        output.addProperty("screenSaturation",2.1);
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(doc,"daily"));
    }
    @Test void timedRequiresActionAndContinuousCannotIgnoreAnActionGate(){
        var d=document(true);assertNotNull(ExternalPlayerRuleCompiler.compile(d,"daily").rule());
        node(board(d),"out").addProperty("screenMode","condition");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"daily"));
        var missing=document(false);node(board(missing),"out").addProperty("screenMode","timed");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(missing,"daily"));
        node(board(missing),"out").addProperty("emptyEffect",true);assertFalse(ExternalDraftNormalizer.normalize(missing).toString().contains("_screen_sustain"));
    }
    @Test void sourcesAreDistinctAndWorldHasNoScreen(){
        var d=document(false);var a=ExternalPlayerRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().mediaAction();
        board(d).addProperty("id","another");var b=ExternalPlayerRuleCompiler.compile(d,"another").rule().eventPrograms().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().mediaAction();assertNotEquals(a.channel(),b.channel());
        node(board(d),"out").addProperty("target","world");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"another"));
    }
    @Test void leaseRenewalKeepsFadeProgressAndReleasesAfterExpiry(){
        var state=new ScreenEffectLayer(action(1));assertEquals(0,state.opacity());state.advance(.2);assertEquals(.5,state.opacity(),.00001);
        state.renew(action(1));state.advance(.2);assertEquals(1,state.opacity(),.00001);
        state.renew(action(.5));state.advance(.4);assertEquals(.75,state.opacity(),.00001);
        state.advance(.4);assertEquals(.5,state.opacity(),.00001);
        state.advance(.7);assertFalse(state.expired());state.advance(.4);assertEquals(.25,state.opacity(),.00001);state.advance(.4);assertTrue(state.expired());assertEquals(0,state.opacity(),.00001);
        state.renew(action(.5));assertFalse(state.expired());state.advance(.4);assertEquals(.5,state.opacity(),.00001);
        assertThrows(IllegalArgumentException.class,()->state.advance(Double.NaN));
    }
    @Test void rejectUnsafeReferencesAndRetainImageLayout(){
        var d=document(true);var out=node(board(d),"out");out.addProperty("screenType","image");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(d,"daily"));
        out.addProperty("mediaHash","a".repeat(64));out.addProperty("mediaResource","reality:media/"+"a".repeat(64)+".rfm");out.addProperty("mediaWidth",33);out.addProperty("screenDuration",2);
        var a=ExternalRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().mediaAction();assertEquals(33,a.width());assertEquals(100,a.height());assertEquals(2,a.duration());assertTrue(a.hasResource());
        out.addProperty("screenInputTo",0);assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(d,"daily"));
    }
    @Test void placedScreenIntensityKeepsBlockIdentityInsteadOfReadingAnItem(){
        var d=ExternalBlockEventTest.document();var t=ExternalBlockEventTest.node(d,"change");t.addProperty("event","interact");t.remove("watches");t.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        var out=ExternalBlockEventTest.node(d,"effect");out.addProperty("effect","screen");out.addProperty("target","target");out.addProperty("screenMode","timed");out.addProperty("screenDriver","value");out.addProperty("screenSource","self");out.addProperty("screenRef","place:energy");
        var block=ExternalBlockEventTest.block(d);var p=block.events().getFirst().program();var a=p.nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().mediaAction();assertEquals(VariableDomain.BLOCK,a.screen().input().source());assertTrue(p.references().stream().allMatch(r->r.source()!=VariableDomain.ITEM));
        assertEquals(block,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(block),BlockBlueprint.class));
    }
}
