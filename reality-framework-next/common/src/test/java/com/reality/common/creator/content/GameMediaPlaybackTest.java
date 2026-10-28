package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalMediaActions;
import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.rule.ExternalPlayerRuleCompilerTest;
import com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest;
import com.reality.common.creator.media.MediaPlaybackEnvelope;
import com.reality.common.creator.media.MediaPlaybackQueue;
import com.reality.common.creator.schema.CanvasMediaActionCodec;

import com.google.gson.JsonObject;
import com.reality.core.creator.media.CanvasMediaAction;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GameMediaPlaybackTest {
    private static CanvasMediaAction action(String kind,String mode,String channel,String group,String repeat,String hash){
        return new CanvasMediaAction(kind,"reality:media/"+hash+".rfm",hash,mode,channel,1,false,0,0,100,100,1,"contain",5,null,null,group,repeat,0,0);
    }
    private static MediaPlaybackQueue.Entry entry(String kind,String mode,String channel,String group,String repeat,UUID batch){return new MediaPlaybackQueue.Entry(UUID.randomUUID(),"rule",action(kind,mode,channel,group,repeat,"a".repeat(64)),batch);}
    private static class Listener implements MediaPlaybackQueue.Listener {
        final List<UUID> starts=new ArrayList<>(),stops=new ArrayList<>(),pauses=new ArrayList<>(),resumes=new ArrayList<>();
        final List<Double> fades=new ArrayList<>();
        public void start(MediaPlaybackQueue.Entry e){starts.add(e.id());}public void stop(UUID id){stops.add(id);}
        public void stop(UUID id,double seconds){stops.add(id);fades.add(seconds);}public void pause(UUID id){pauses.add(id);}public void resume(UUID id){resumes.add(id);}
    }
    @Test void sameCardDefaultReplacementKeepsBothAudioAndPicture(){
        var listener=new Listener();var q=new MediaPlaybackQueue(listener);UUID batch=UUID.randomUUID();
        var audio=entry("audio","replace","main","card-test","restart",batch);var image=entry("image","replace","main","card-test","restart",batch);
        assertTrue(q.submitBatch(List.of(audio,image)));assertEquals(List.of(audio,image),q.active());assertTrue(listener.stops.isEmpty());
        UUID next=UUID.randomUUID();var secondAudio=entry("audio","replace","main","card-test","restart",next);var secondImage=entry("image","replace","main","card-test","restart",next);
        assertTrue(q.submitBatch(List.of(secondAudio,secondImage)));assertEquals(List.of(secondAudio,secondImage),q.active());assertEquals(List.of(audio.id(),image.id()),listener.stops);
    }
    @Test void groupedQueueWaitsForAllCompanionsThenStartsTogether(){
        var q=new MediaPlaybackQueue(new Listener());UUID batch=UUID.randomUUID();
        var a=entry("audio","replace","main","group","restart",batch);var b=entry("image","replace","main","group","restart",batch);q.submitBatch(List.of(a,b));
        UUID next=UUID.randomUUID();var c=entry("audio","queue","main","group","restart",next);var d=entry("image","queue","main","group","restart",next);q.submitBatch(List.of(c,d));
        assertEquals(2,q.queued());q.complete(a.id());assertEquals(List.of(b),q.active());q.complete(b.id());assertEquals(List.of(c,d),q.active());assertEquals(0,q.queued());
    }
    @Test void legacyCrossTypeQueueIsStillSequential(){
        var q=new MediaPlaybackQueue(new Listener());UUID batch=UUID.randomUUID();
        var a=entry("audio","replace","main","","restart",batch);var b=entry("image","queue","main","","restart",batch);
        q.submitBatch(List.of(a,b));assertEquals(List.of(a),q.active());assertEquals(1,q.queued());q.complete(a.id());assertEquals(List.of(b),q.active());
    }
    @Test void rejectedGroupHasNoPartialStartOrReplacement(){
        var listener=new Listener();var q=new MediaPlaybackQueue(listener);
        for(int i=0;i<7;i++)q.submit(entry("audio","overlay","other"+i,"","restart",UUID.randomUUID()));var before=q.active();int starts=listener.starts.size();
        UUID batch=UUID.randomUUID();assertFalse(q.submitBatch(List.of(entry("audio","replace","main","group","restart",batch),entry("image","replace","main","group","restart",batch))));
        assertEquals(before,q.active());assertEquals(starts,listener.starts.size());assertTrue(listener.stops.isEmpty());
    }
    @Test void sameBgmIgnoresRepeatedTriggersButDifferentTrackReplaces(){
        var listener=new Listener();var q=new MediaPlaybackQueue(listener);var first=entry("audio","replace","bgm","","ignore",UUID.randomUUID());q.submit(first);
        q.submit(entry("audio","replace","bgm","","ignore",UUID.randomUUID()));assertEquals(List.of(first),q.active());assertEquals(1,listener.starts.size());
        var second=new MediaPlaybackQueue.Entry(UUID.randomUUID(),"rule",action("audio","replace","bgm","","ignore","b".repeat(64)));q.submit(second);
        assertEquals(List.of(second),q.active());assertEquals(List.of(first.id()),listener.stops);
    }
    @Test void repeatQueueOverridesReplacementAndRemainsBounded(){
        var q=new MediaPlaybackQueue(new Listener());var first=entry("audio","replace","bgm","","queue",UUID.randomUUID());q.submit(first);
        for(int i=0;i<32;i++)assertTrue(q.submit(entry("audio","replace","bgm","","queue",UUID.randomUUID())));
        assertFalse(q.submit(entry("audio","replace","bgm","","queue",UUID.randomUUID())));assertEquals(List.of(first),q.active());assertEquals(32,q.queued());
    }
    @Test void controlsAreScopedIdempotentAndNeverLoadAnAsset(){
        var listener=new Listener();var q=new MediaPlaybackQueue(listener);var a=entry("audio","overlay","bgm","","restart",UUID.randomUUID());var b=entry("image","overlay","main","","restart",UUID.randomUUID());q.submitBatch(List.of(a,b));
        var pause=entry("audio","pause","bgm","","restart",UUID.randomUUID());assertFalse(pause.action().hasResource());assertEquals("",pause.action().resource());q.submit(pause);q.submit(pause);assertEquals(List.of(a.id()),listener.pauses);assertEquals(2,q.active().size());
        q.submit(entry("audio","resume","bgm","","restart",UUID.randomUUID()));assertEquals(List.of(a.id()),listener.resumes);
        q.submit(entry("audio","stop","bgm","","restart",UUID.randomUUID()));assertEquals(List.of(b),q.active());q.stopSource("rule");assertTrue(q.active().isEmpty());assertTrue(listener.fades.stream().allMatch(v->v==0));
    }
    @Test void waitingGroupCannotBeOvertakenBySmallerSameChannelTrack(){
        var q=new MediaPlaybackQueue(new Listener());var first=entry("audio","overlay","main","","restart",UUID.randomUUID());q.submit(first);
        for(int i=0;i<7;i++)q.submit(entry("audio","overlay","other"+i,"","restart",UUID.randomUUID()));
        UUID batch=UUID.randomUUID();var a=entry("audio","queue","main","group","restart",batch);var b=entry("image","queue","main","group","restart",batch);q.submitBatch(List.of(a,b));
        var last=entry("audio","queue","main","","restart",UUID.randomUUID());q.submit(last);q.complete(first.id());assertEquals(3,q.queued());assertFalse(q.active().contains(last));
        q.complete(q.active().getFirst().id());assertTrue(q.active().containsAll(List.of(a,b)));assertFalse(q.active().contains(last));
    }
    @Test void compilerDefaultsBgmAndKeepsLegacyQueueUngrouped(){
        var n=new JsonObject();n.addProperty("effect","bgm");n.addProperty("mediaHash","a".repeat(64));n.addProperty("mediaResource","reality:media/"+"a".repeat(64)+".rfm");
        var bgm=ExternalMediaActions.action(n);assertEquals("audio",bgm.kind());assertEquals("bgm",bgm.channel());assertTrue(bgm.loop());assertEquals("ignore",bgm.repeat());assertEquals("",bgm.group());
        n.addProperty("effect","image");n.addProperty("effectHostId","host");assertEquals("",ExternalMediaActions.action(n).group());
        n.addProperty("mediaMode","queue");assertEquals("",ExternalMediaActions.action(n).group());n.addProperty("mediaGroup","card");assertTrue(ExternalMediaActions.action(n).group().startsWith("card-"));
        n.addProperty("effect","media_control");n.addProperty("mediaMode","pause");assertFalse(ExternalMediaActions.action(n).hasResource());n.addProperty("mediaMode","replace");assertThrows(IllegalArgumentException.class,()->ExternalMediaActions.action(n));
    }
    @Test void oldJsonDefaultsAndInvalidOptionsAreValidated(){
        String old="{\"kind\":\"audio\",\"resource\":\"\",\"hash\":\"\",\"mode\":\"stop\",\"channel\":\"main\",\"volume\":1,\"width\":100,\"height\":100,\"opacity\":1,\"fit\":\"contain\",\"duration\":5}";
        var action=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(old,CanvasMediaAction.class);assertEquals("",action.group());assertEquals("restart",action.repeat());assertEquals(0,action.fadeIn());
        assertThrows(IllegalArgumentException.class,()->action("audio","replace","main","../../","restart","a".repeat(64)));
        assertThrows(IllegalArgumentException.class,()->action("audio","replace","main","","unknown","a".repeat(64)));
    }
    @Test void canonicalLegacyMediaJsonAndItsFingerprintAreUnchanged(){
        String old="{\"kind\":\"audio\",\"resource\":\"\",\"hash\":\"\",\"mode\":\"stop\",\"channel\":\"main\",\"volume\":1.0,\"loop\":false,\"x\":0.0,\"y\":0.0,\"width\":100.0,\"height\":100.0,\"opacity\":1.0,\"fit\":\"contain\",\"duration\":5.0}";
        var json=new com.google.gson.GsonBuilder().registerTypeAdapterFactory(CanvasMediaActionCodec.FACTORY).create();
        String saved=json.toJson(json.fromJson(old,CanvasMediaAction.class));assertEquals(old,saved);
        assertEquals(com.reality.common.resource.manifest.ServerResourceManager.computeSha256(old.getBytes(java.nio.charset.StandardCharsets.UTF_8)),com.reality.common.resource.manifest.ServerResourceManager.computeSha256(saved.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var grouped=action("audio","replace","main","card-abc","ignore","a".repeat(64));assertEquals(grouped,json.fromJson(json.toJson(grouped),CanvasMediaAction.class));
        assertTrue(json.toJson(grouped).contains("\"group\":\"card-abc\""));assertTrue(json.toJson(grouped).contains("\"repeat\":\"ignore\""));
    }
    @Test void realPlayerCompilerPreservesMainChildGroupThroughFormLowering(){
        var state=ExternalPlayerViewCompilerTest.document();var board=ExternalPlayerViewCompilerTest.board(state);
        var nodes=new com.google.gson.JsonArray();nodes.add(com.google.gson.JsonParser.parseString("{\"id\":\"root\",\"type\":\"object\",\"kind\":\"player\",\"props\":{},\"values\":{}}"));
        nodes.add(com.google.gson.JsonParser.parseString("{\"id\":\"health\",\"type\":\"function\",\"parentId\":\"root\",\"ability\":\"health\",\"enabled\":true,\"params\":{\"health\":30}}"));
        nodes.add(com.google.gson.JsonParser.parseString("{\"id\":\"eat\",\"type\":\"trigger\",\"event\":\"eat\"}"));
        for(String kind:List.of("audio","image")){
            var media=new JsonObject();media.addProperty("id",kind);media.addProperty("type","effect");media.addProperty("effect",kind);media.addProperty("target","actor");media.addProperty("mediaMode","replace");media.addProperty("mediaGroup","card");
            media.addProperty("mediaResource","reality:media/"+"a".repeat(64)+".rfm");media.addProperty("mediaHash","a".repeat(64));if(kind.equals("image"))media.addProperty("effectHostId","audio");nodes.add(media);
        }
        board.add("nodes",nodes);board.add("edges",com.google.gson.JsonParser.parseString("[{\"from\":\"root\",\"to\":\"health\",\"port\":\"next\",\"mount\":true},{\"from\":\"root\",\"to\":\"eat\",\"port\":\"next\"},{\"from\":\"eat\",\"to\":\"audio\",\"port\":\"next\"},{\"from\":\"eat\",\"to\":\"image\",\"port\":\"next\"}]"));
        var unchanged=state.deepCopy();var compiled=ExternalPlayerRuleCompiler.compile(state,"sight");assertNotNull(compiled.rule().playerObjects());
        var actions=ExternalPlayerRuleCompilerTest.effects(compiled.rule()).stream().map(com.reality.core.creator.trigger.CanvasEventProgram.Effect::mediaAction).filter(Objects::nonNull).toList();
        assertEquals(2,actions.size());assertFalse(actions.getFirst().group().isEmpty());assertEquals(actions.getFirst().group(),actions.getLast().group());assertEquals(unchanged,state);
        var queue=new MediaPlaybackQueue(new Listener());UUID batch=UUID.randomUUID();assertTrue(queue.submitBatch(actions.stream().map(a->new MediaPlaybackQueue.Entry(UUID.randomUUID(),"rule",a,batch)).toList()));assertEquals(2,queue.active().size());
    }
    @Test void envelopesAndResumeOffsetDoNotRestartOrFadeAtEveryLoop(){
        assertEquals(.5,MediaPlaybackEnvelope.gain(1,1,10,false,2,2));assertEquals(.5,MediaPlaybackEnvelope.gain(9,9,10,false,2,2));
        assertEquals(1,MediaPlaybackEnvelope.gain(11,1,10,true,2,2));assertEquals(0,MediaPlaybackEnvelope.gain(10,10,10,false,0,2));
        assertEquals(96000,MediaPlaybackEnvelope.pcmOffset(1,192000,48000));assertEquals(192000,MediaPlaybackEnvelope.pcmOffset(9,192000,48000));assertEquals(0,MediaPlaybackEnvelope.pcmOffset(-1,192000,48000));
    }
}
