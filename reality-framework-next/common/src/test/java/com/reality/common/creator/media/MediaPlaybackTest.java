package com.reality.common.creator.media;

import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.common.resource.manifest.ServerResourceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest.*;

class MediaPlaybackTest {
    @TempDir Path folder;
    static CanvasMediaAction action(String mode,String channel){String hash="a".repeat(64);return new CanvasMediaAction("audio","reality:media/"+hash+".rfm",hash,mode,channel,1,false,0,0,100,100,1,"contain");}
    static MediaPlaybackQueue.Entry entry(String source,String mode){return new MediaPlaybackQueue.Entry(UUID.randomUUID(),source,action(mode,"main"));}
    static byte[] pack(boolean video)throws Exception{
        var image=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,0xffff3300);var encoded=new ByteArrayOutputStream();ImageIO.write(image,"png",encoded);byte[] frame=encoded.toByteArray();
        var b=ByteBuffer.allocate(32+MediaPackage.RATE*2+(video?4+frame.length:0));
        for(int n:new int[]{0x52464d31,video?2:0,video?2:0,1,1000,video?1:0,MediaPackage.RATE,MediaPackage.RATE*2})b.putInt(n);
        b.position(32+MediaPackage.RATE*2);if(video)b.putInt(frame.length).put(frame);return b.array();
    }
    @Test void overlayQueueReplaceAndStopAreScopedAndFifo(){
        var events=new ArrayList<String>();var q=new MediaPlaybackQueue(new MediaPlaybackQueue.Listener(){public void start(MediaPlaybackQueue.Entry e){events.add("start:"+e.id());}public void stop(UUID id){events.add("stop:"+id);}});
        MediaPlaybackQueue.Entry a=entry("ruleA","overlay"),b=entry("ruleA","overlay"),c=entry("ruleA","queue"),d=entry("ruleA","queue"),other=entry("ruleB","overlay");
        for(var e:List.of(a,b,c,d,other))assertTrue(q.submit(e));assertEquals(3,q.active().size());assertEquals(2,q.queued());
        q.complete(a.id());assertEquals(2,q.queued());q.complete(b.id());assertEquals(List.of(other,c),q.active());assertEquals(1,q.queued());
        q.complete(c.id());assertEquals(List.of(other,d),q.active());
        q.submit(entry("ruleA","queue"));var replacement=entry("ruleA","replace");q.submit(replacement);assertEquals(List.of(other,replacement),q.active());assertEquals(0,q.queued());
        q.submit(replacement);assertEquals(2,q.active().size(),"duplicate commands are idempotent");
        q.stopSource("ruleA");assertEquals(List.of(other),q.active());q.submit(entry("ruleB","stop"));assertTrue(q.active().isEmpty());q.clear();
    }
    @Test void queueCapacityDoesNotSilentlyStopExistingMedia(){
        var q=new MediaPlaybackQueue(new MediaPlaybackQueue.Listener(){public void start(MediaPlaybackQueue.Entry e){}public void stop(UUID id){}});
        for(int i=0;i<8;i++)assertTrue(q.submit(entry("A","overlay")));assertFalse(q.submit(entry("B","overlay")));
        for(int i=0;i<32;i++)assertTrue(q.submit(entry("A","queue")));assertFalse(q.submit(entry("A","queue")));
        assertTrue(q.submit(entry("A","replace")));assertEquals(1,q.active().size());assertEquals(0,q.queued());
    }
    @Test void pairedAdmissionIsAtomicAndDoesNotChangeExplicitQueueOrReplace(){
        var q=new MediaPlaybackQueue(new MediaPlaybackQueue.Listener(){public void start(MediaPlaybackQueue.Entry e){}public void stop(UUID id){}});
        for(int i=0;i<7;i++)q.submit(entry("old","overlay"));var before=q.active();
        assertFalse(q.submitBatch(List.of(entry("A","overlay"),entry("B","overlay"))));assertEquals(before,q.active());
        q.clear();var a=entry("A","overlay");var b=entry("A","queue");assertTrue(q.submitBatch(List.of(a,b)));assertEquals(List.of(a),q.active());assertEquals(1,q.queued());q.complete(a.id());assertEquals(List.of(b),q.active());
        var c=entry("A","replace");assertTrue(q.submitBatch(List.of(c)));assertEquals(List.of(c),q.active());
    }
    @Test void boundedPackageRoundTripAndCorruptionRejection()throws Exception{
        for(boolean video:List.of(false,true)){var bytes=pack(video);var media=MediaPackage.read(bytes);assertEquals(video?"video":"audio",media.kind());assertEquals(1,media.seconds);assertEquals(MediaPackage.RATE*2,media.audio().readAllBytes().length);
            if(video)assertEquals(2,ImageIO.read(new ByteArrayInputStream(media.frame(0))).getWidth());
            assertThrows(IOException.class,()->MediaPackage.read(Arrays.copyOf(bytes,bytes.length-1)));
            assertThrows(IOException.class,()->MediaPackage.read(Arrays.copyOf(bytes,bytes.length+1)));
            var wrong=bytes.clone();ByteBuffer.wrap(wrong).putInt(24,44100);assertThrows(IOException.class,()->MediaPackage.read(wrong));
        }
        var wrong=pack(true);ByteBuffer.wrap(wrong).putInt(4,3);assertThrows(IOException.class,()->MediaPackage.read(wrong));
    }
    @Test void uploadStaysDraftUntilExplicitPublicationAndHashMustMatch()throws Exception{
        var store=new MediaDraftStore(folder.resolve("data"));var assets=folder.resolve("assets");byte[] bytes=pack(false);String hash=ServerResourceManager.computeSha256(bytes);UUID p=UUID.randomUUID();
        assertEquals("audio",store.upload(p,hash,0,1,bytes).orElseThrow().kind());assertFalse(Files.exists(assets.resolve("media")));
        var a=new CanvasMediaAction("audio","reality:media/"+hash+".rfm",hash,"queue","main",1,false,0,0,100,100,1,"contain");
        store.publish(List.of(a),assets);assertArrayEquals(bytes,Files.readAllBytes(assets.resolve("media").resolve(hash+".rfm")));
        assertThrows(IOException.class,()->store.upload(p,"b".repeat(64),0,1,bytes));assertThrows(IOException.class,()->store.read("../escape",assets));
        assertThrows(IOException.class,()->store.upload(p,hash,1,2,bytes));
    }
    @Test void compileBothKindsAndPersistWithoutTreatingMediaAsVariable()throws Exception{
        var store=new ExternalRuleStore(folder);for(String kind:List.of("audio","video","image")){
            var d=ExternalRuleCompilerTest.document();var n=node(d,"out");n.addProperty("effect",kind);n.addProperty("mediaHash","a".repeat(64));n.addProperty("mediaResource","reality:media/"+"a".repeat(64)+".rfm");n.addProperty("mediaMode","queue");
            var result=ExternalRuleCompiler.compile(d,"daily");var effect=result.rule().eventPrograms().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow();
            assertEquals(kind,effect.mediaAction().kind());assertNull(effect.variable());assertEquals("queue",effect.mediaAction().mode());
            assertEquals(100,effect.mediaAction().width());assertEquals(100,effect.mediaAction().height());assertEquals("cover",effect.mediaAction().fit());assertEquals(5,effect.mediaAction().duration());
            assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(34,0,List.of(result.rule())));store.save(result.rule());assertEquals(effect.mediaAction(),new ExternalRuleStore(folder).catalog().rules().getFirst().eventPrograms().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().mediaAction());
            n.addProperty("target","world");assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(d,"daily"));
        }
        assertThrows(IllegalArgumentException.class,()->new CanvasMediaAction("video","file:///c:/secret","a".repeat(64),"replace","main",1,false,0,0,100,100,1,"contain"));
    }
    @Test void staticImageRetainsAlphaAndPublishesAsItsOwnKind()throws Exception{
        var image=new BufferedImage(4,3,BufferedImage.TYPE_INT_ARGB);image.setRGB(1,1,0x8080ff40);var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);byte[] frame=out.toByteArray();
        var buffer=ByteBuffer.allocate(36+frame.length);for(int n:new int[]{0x52464931,4,3,1,1000,1,MediaPackage.RATE,0,frame.length})buffer.putInt(n);buffer.put(frame);byte[] bytes=buffer.array();
        var pack=MediaPackage.read(bytes);assertEquals("image",pack.kind());assertEquals(1,pack.frameCount());assertEquals(0,pack.audioLength);assertEquals(0x8080ff40,ImageIO.read(new ByteArrayInputStream(pack.frame(0))).getRGB(1,1));
        String hash=ServerResourceManager.computeSha256(bytes);var action=new CanvasMediaAction("image","reality:media/"+hash+".rfm",hash,"queue","main",1,false,25,10,50,75,.6,"contain",9);
        var store=new MediaDraftStore(folder.resolve("draft"));store.upload(UUID.randomUUID(),hash,0,1,bytes);store.publish(List.of(action),folder.resolve("assets"));assertEquals(action,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(action),CanvasMediaAction.class));
        var wrong=bytes.clone();ByteBuffer.wrap(wrong).putInt(20,2);assertThrows(IOException.class,()->MediaPackage.read(wrong));
        assertThrows(IllegalArgumentException.class,()->new CanvasMediaAction("image",action.resource(),hash,"queue","main",1,false,0,0,0,100,1,"cover",5));
        assertThrows(IllegalArgumentException.class,()->new CanvasMediaAction("image",action.resource(),hash,"queue","main",1,false,0,0,100,100,1,"cover",0));
    }
}
