package com.reality.common.creator.media;

import com.reality.core.creator.media.CanvasMediaAction;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MediaStartBarrierTest {
    private static MediaPlaybackQueue.Entry entry(String source,UUID batch,String kind,String channel,String group,String mode,String repeat){
        String hash="a".repeat(64);var action=new CanvasMediaAction(kind,"reality:media/"+hash+".rfm",hash,mode,channel,1,false,0,0,100,100,1,"contain",5,null,null,group,repeat,0,0);
        return new MediaPlaybackQueue.Entry(UUID.randomUUID(),source,action,batch);
    }
    private static MediaStartBarrier.Track<MediaStartBarrier.Scope> track(MediaPlaybackQueue.Entry entry,boolean ready){
        return new MediaStartBarrier.Track<>(MediaStartBarrier.scope(entry),ready,!entry.action().kind().equals("audio"));
    }
    @Test void fastAudioWaitsForSlowPictureAndRenderSubmission(){
        UUID batch=UUID.randomUUID();var audio=new MediaStartBarrier.Track<>(batch,true,false);
        assertTrue(MediaStartBarrier.ready(List.of(audio,new MediaStartBarrier.Track<>(batch,false,true)),true).isEmpty());
        var ready=List.of(audio,new MediaStartBarrier.Track<>(batch,true,true));
        assertTrue(MediaStartBarrier.ready(ready,false).isEmpty());assertEquals(Set.of(batch),MediaStartBarrier.ready(ready,true));
    }
    @Test void unrelatedAudioIsNotDelayedByAnotherBatch(){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        assertEquals(Set.of(a),MediaStartBarrier.ready(List.of(new MediaStartBarrier.Track<>(a,true,false),new MediaStartBarrier.Track<>(b,false,true)),false));
    }
    @Test void slowAudioAlsoHoldsReadyVideoAndQueuedTracksAreNotImplicitlyAdded(){
        UUID batch=UUID.randomUUID();assertTrue(MediaStartBarrier.ready(List.of(new MediaStartBarrier.Track<>(batch,false,false),new MediaStartBarrier.Track<>(batch,true,true)),true).isEmpty());
        assertEquals(Set.of(batch),MediaStartBarrier.ready(List.of(new MediaStartBarrier.Track<>(batch,true,false)),false));
    }
    @Test void pausedOrUnloadedExplicitGroupDoesNotHoldIndependentBgmFromTheSameBatch(){
        UUID batch=UUID.randomUUID();
        var audio=entry("rule",batch,"audio","main","pair","replace","restart");
        var picture=entry("rule",batch,"image","main","pair","replace","restart");
        var bgm=entry("rule",batch,"audio","bgm","","replace","ignore");
        var bgmScope=MediaStartBarrier.scope(bgm);var pairScope=MediaStartBarrier.scope(audio);
        assertEquals(pairScope,MediaStartBarrier.scope(picture));assertNotEquals(pairScope,bgmScope);
        // The client marks paused or not-yet-loaded tracks unready before asking this real barrier.
        assertEquals(Set.of(bgmScope),MediaStartBarrier.ready(List.of(track(audio,false),track(picture,true),track(bgm,true)),true));
        assertEquals(Set.of(bgmScope),MediaStartBarrier.ready(List.of(track(audio,true),track(picture,false),track(bgm,true)),true));
        assertEquals(Set.of(bgmScope),MediaStartBarrier.ready(List.of(track(audio,true),track(picture,true),track(bgm,true)),false));
        assertEquals(Set.of(bgmScope,pairScope),MediaStartBarrier.ready(List.of(track(audio,true),track(picture,true),track(bgm,true)),true));
    }
    @Test void initialDecodeFailureTerminatesOnlyItsActualExplicitGroup(){
        UUID batch=UUID.randomUUID();
        var audio=entry("rule",batch,"audio","main","pair","replace","restart");
        var picture=entry("rule",batch,"image","main","pair","replace","restart");
        var candidates=List.of(audio,picture,
                entry("rule",batch,"audio","bgm","","replace","ignore"),
                entry("rule",batch,"audio","main","other-pair","replace","restart"),
                entry("rule",batch,"audio","other-channel","pair","replace","restart"),
                entry("rule",batch,"audio","main","pair","overlay","restart"),
                entry("rule",batch,"audio","main","pair","replace","ignore"),
                entry("other-rule",batch,"audio","main","pair","replace","restart"),
                entry("rule",UUID.randomUUID(),"audio","main","pair","replace","restart"));
        assertEquals(List.of(audio,picture),candidates.stream().filter(e->MediaStartBarrier.affectedByFailure(picture,false,e,false)).toList());
        assertFalse(MediaStartBarrier.affectedByFailure(picture,false,audio,true),"already started media is not a pending barrier companion");
        assertEquals(List.of(picture),candidates.stream().filter(e->MediaStartBarrier.affectedByFailure(picture,true,e,false)).toList());
        assertTrue(MediaStartBarrier.affectedByFailure(picture,true,picture,true),"the failed playback itself always closes");
    }
    @Test void legacyTracksKeepBatchSemanticsWithoutAdoptingNewExplicitGroups(){
        UUID batch=UUID.randomUUID();
        var audio=entry("rule",batch,"audio","main","","replace","restart");
        var picture=entry("rule",batch,"image","other-channel","","overlay","ignore");
        var explicit=entry("rule",batch,"audio","main","pair","replace","restart");
        assertEquals(MediaStartBarrier.scope(audio),MediaStartBarrier.scope(picture));
        assertEquals(Set.of(MediaStartBarrier.scope(explicit)),MediaStartBarrier.ready(List.of(track(audio,true),track(picture,false),track(explicit,true)),true));
        assertTrue(MediaStartBarrier.affectedByFailure(picture,false,audio,false));
        assertFalse(MediaStartBarrier.affectedByFailure(picture,false,explicit,false));
        assertFalse(MediaStartBarrier.affectedByFailure(picture,false,entry("other-rule",batch,"audio","main","","replace","restart"),false));
        assertFalse(MediaStartBarrier.affectedByFailure(picture,false,entry("rule",UUID.randomUUID(),"audio","main","","replace","restart"),false));
    }
}
