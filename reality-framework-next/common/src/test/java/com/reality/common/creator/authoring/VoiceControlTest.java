package com.reality.common.creator.authoring;

import com.reality.common.creator.media.MediaDraftStore;
import com.reality.common.creator.media.VoiceControlState;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasVoiceAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

public class VoiceControlTest {
    @TempDir Path folder;
    public static CanvasVoiceAction config(boolean sustained,String send,String receive,Double input){return new CanvasVoiceAction(sustained,send,receive,32d,8d,input,null,"keep","","NORMAL",false);}
    public static CanvasMediaAction media(CanvasVoiceAction voice,String channel,String mode,double duration){return new CanvasMediaAction("voice","","",mode,channel,0,false,0,0,100,100,1,"cover",duration,null,voice);}
    @Test void continuousGraphCompilesAndRenewsOnlyWhileConditionHolds()throws Exception{
        var d=ScreenEffectTest.document(false);var out=node(board(d),"out");out.addProperty("effect","voice");out.addProperty("voiceSend","deny");out.addProperty("voiceGroupMode","join");out.addProperty("voiceGroupName","test");
        var original=d.deepCopy();var prepared=ExternalDraftNormalizer.normalize(d);assertEquals(prepared,ExternalDraftNormalizer.normalize(prepared));assertEquals(original,d);
        var rule=ExternalPlayerRuleCompiler.compile(d,"daily").rule();var program=rule.eventPrograms().getFirst();assertEquals(EventType.CONDITION_SUSTAINED,program.event());
        var runtime=new CanvasSustainedState(program);var c=new ExternalCanvasCompilerTest.Context();c.values.put("rule:score",10d);
        var first=runtime.sample(c,true,0).getFirst();assertTrue(first.sustainedMedia());assertEquals("deny",first.mediaAction().voice().send());assertFalse(first.mediaAction().hasResource());
        assertTrue(runtime.sample(c,true,9).isEmpty());assertEquals(1,runtime.sample(c,true,10).size());c.values.put("rule:score",30d);assertTrue(runtime.sample(c,true,11).isEmpty());
        new MediaDraftStore(folder.resolve("media")).publish(List.of(first.mediaAction()),folder.resolve("assets"));
        var store=new ExternalRuleStore(folder);store.save(rule);assertEquals(store.catalog().rules(),new ExternalRuleStore(folder).catalog().rules());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(35,0,List.of(rule)));
    }
    @Test void timedActionCannotSilentlyTurnIntoContinuousAndWorldIsNotVoiceTarget(){
        var d=ScreenEffectTest.document(true);var out=node(board(d),"out");out.addProperty("effect","voice");out.addProperty("voiceMode","timed");out.addProperty("voiceDuration",2.5);out.addProperty("voiceInputGain",.25);
        var p=ExternalPlayerRuleCompiler.compile(d,"daily").rule().eventPrograms().getFirst();var a=p.nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().mediaAction();
        assertEquals(2.5,a.duration());assertEquals(.25,a.voice().inputGain());assertEquals(a,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(a),CanvasMediaAction.class));
        out.addProperty("voiceMode","condition");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"daily"));out.addProperty("voiceMode","timed");out.addProperty("target","world");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"daily"));
    }
    @Test void independentPlayersPrioritiesSourcesStopAndExpiry(){
        var state=new VoiceControlState();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var deny=media(config(false,"deny","keep",.5),"v","replace",10);var allow=media(config(false,"allow","deny",null),"v","replace",1);
        state.apply(a,"r1",deny,10,0);state.apply(a,"r2",allow,20,0);state.apply(b,"r1",deny,10,0);
        var p=state.snapshot(1).get(a);assertTrue(p.send());assertFalse(p.receive());assertEquals(.5,p.inputGain());assertFalse(state.snapshot(1).get(b).send());
        state.apply(a,"r2",media(allow.voice(),"v","stop",1),20,2);assertFalse(state.snapshot(2).get(a).send());assertTrue(state.snapshot(2).get(a).receive());
        state.apply(a,"r2",allow,20,3);assertTrue(state.snapshot(22).get(a).send());assertFalse(state.snapshot(23).get(a).send());
        state.stopSource("r1");assertTrue(state.snapshot(24).isEmpty());
    }
    @Test void leaseRenewalsDoNotStealEqualPriorityAndSnapshotsStayImmutable(){
        var state=new VoiceControlState();UUID id=UUID.randomUUID();var deny=media(config(true,"deny","keep",null),"v","replace",1.5);var allow=media(config(true,"allow","keep",null),"v","replace",1.5);
        state.apply(id,"old",deny,1,0);var snapshot=state.snapshot(0);state.apply(id,"new",allow,1,1);state.apply(id,"old",deny,1,10);
        assertTrue(state.snapshot(10).get(id).send());assertFalse(snapshot.get(id).send());assertThrows(UnsupportedOperationException.class,snapshot::clear);
        state.stopSource("new");assertFalse(state.snapshot(11).get(id).send());state.remove(id);assertTrue(state.snapshot(12).isEmpty());
    }
    @Test void invalidVoiceMediaAndUnsafeInputsAreRejected(){
        assertThrows(IllegalArgumentException.class,()->config(false,"invalid","keep",1d));
        assertThrows(IllegalArgumentException.class,()->config(false,"keep","keep",Double.NaN));
        assertThrows(IllegalArgumentException.class,()->media(config(false,"keep","keep",1d),"v","queue",1));
        assertThrows(IllegalArgumentException.class,()->new CanvasVoiceAction(true,"keep","keep",null,null,null,null,"keep","","NORMAL",true));
        assertThrows(IllegalArgumentException.class,()->new CanvasVoiceAction(true,"keep","keep",null,null,null,null,"join","","NORMAL",false));
    }
    @Test void gainUsesSaturatingPcmAndDoesNotMutateSharedInput(){
        short[] raw={30000,-30000,101,-101};assertSame(raw,VoiceControlState.gain(raw,1));
        assertArrayEquals(new short[]{32767,-32768,202,-202},VoiceControlState.gain(raw,2));assertArrayEquals(new short[4],VoiceControlState.gain(raw,0));assertArrayEquals(new short[]{30000,-30000,101,-101},raw);
    }
    @Test void recipientListsCompileRoundTripClearAndExpire(){
        var n=new com.google.gson.JsonObject();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        n.addProperty("voiceSendTo","PlayerB，PlayerB; "+b);n.addProperty("voiceReceiveFrom","PlayerB");n.addProperty("voiceDistance",0);n.addProperty("voiceWhisperDistance",0);
        var action=ExternalVoiceEffects.action(n);assertEquals(List.of("playerb",b.toString()),action.voice().sendTo());assertEquals(0d,action.voice().distance());
        assertEquals(action,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(action),CanvasMediaAction.class));
        var state=new VoiceControlState();state.apply(a,"r",action,1,0);var p=state.snapshot(0).get(a);
        assertTrue(p.permitsSendTo(b,null));assertTrue(p.permitsReceiveFrom(b,"PLAYERB"));assertFalse(p.permitsReceiveFrom(b,"PlayerC"));assertFalse(p.permitsSendTo(null,"PlayerB"));
        assertThrows(UnsupportedOperationException.class,()->p.sendTo().clear());
        n.remove("voiceSendTo");n.remove("voiceReceiveFrom");state.apply(a,"r",ExternalVoiceEffects.action(n),1,1);assertTrue(state.snapshot(1).get(a).permitsSendTo(UUID.randomUUID(),"PlayerC"));assertTrue(state.snapshot(31).isEmpty());
        n.addProperty("voiceSendTo","not a valid name!");assertThrows(IllegalArgumentException.class,()->ExternalVoiceEffects.action(n));
    }
}
