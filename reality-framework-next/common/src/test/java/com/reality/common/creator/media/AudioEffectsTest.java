package com.reality.common.creator.media;

import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.media.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AudioEffectsTest {
    static AudioEffectChain chain(String type,Map<String,Double> p){return new AudioEffectChain(1,List.of(new AudioEffectChain.Effect(type,p)));}
    static short[] tone(int rate,double hz){var data=new short[rate];for(int i=0;i<data.length;i++)data[i]=(short)(12000*Math.sin(2*Math.PI*hz*i/rate));return data;}
    static double rms(short[] data){double sum=0;for(int i=1000;i<data.length;i++)sum+=(double)data[i]*data[i];return Math.sqrt(sum/(data.length-1000));}
    @Test void filtersAttenuateTheIntendedBandsAtBothPlaybackRates(){
        for(int rate:new int[]{22050,48000}){
            var low=new AudioEffectProcessor(chain("lowpass",Map.of("cutoffHz",800d)),rate);
            var highTone=tone(rate,8000);assertTrue(rms(low.process(highTone))<rms(highTone)*.2);
            var high=new AudioEffectProcessor(chain("highpass",Map.of("cutoffHz",1000d)),rate);
            var bass=tone(rate,100);assertTrue(rms(high.process(bass))<rms(bass)*.15);
        }
    }
    @Test void echoUsesSampleTimeAcrossPacketsAndDoesNotMutateInput(){
        var dsp=new AudioEffectProcessor(chain("echo",Map.of("delayMs",10d,"feedback",.5,"mix",1d)),48000);
        short[] first=new short[240];first[0]=10000;var saved=first.clone();assertArrayEquals(new short[240],dsp.process(first));
        var next=dsp.process(new short[500]);assertEquals(10000,next[240]);assertArrayEquals(saved,first);
        var independent=new AudioEffectProcessor(chain("echo",Map.of()),48000);assertArrayEquals(new short[960],independent.process(new short[960]));
    }
    @Test void packetPartitioningDoesNotChangeDspResult(){
        var chain=new AudioEffectChain(1,List.of(new AudioEffectChain.Effect("lowpass",Map.of()),new AudioEffectChain.Effect("echo",Map.of()),new AudioEffectChain.Effect("tremolo",Map.of()),new AudioEffectChain.Effect("distortion",Map.of())));
        var settings=new AudioEffectSettings(1.5,3,chain);var input=tone(22050,440);var whole=new AudioPcmProcessor(settings,22050).process(input);
        var split=new AudioPcmProcessor(settings,22050);var result=new short[input.length];
        for(int at=0;at<input.length;at+=777){var part=split.process(Arrays.copyOfRange(input,at,Math.min(input.length,at+777)));System.arraycopy(part,0,result,at,part.length);}
        assertArrayEquals(whole,result);
        assertSame(input,new AudioPcmProcessor(AudioEffectSettings.DEFAULT,22050).process(input));
        byte[] bytes={1,2,3,4};assertSame(bytes,new AudioPcmProcessor(AudioEffectSettings.DEFAULT,22050).processLittleEndian16(bytes));
    }
    @Test void codecRejectsUnknownDuplicateAndCoercedFields(){
        var json=CreatorJson.JSON;var valid=chain("echo",Map.of());assertEquals(valid,json.fromJson(json.toJson(valid),AudioEffectChain.class));
        for(String bad:List.of("{\"version\":1,\"effects\":[],\"script\":\"x\"}","{\"version\":\"1\",\"effects\":[]}","{\"version\":1,\"version\":1,\"effects\":[]}","{\"version\":1,\"effects\":[{\"type\":\"echo\",\"parameters\":{\"mix\":\".5\"}}]}"))assertThrows(RuntimeException.class,()->json.fromJson(bad,AudioEffectChain.class),bad);
        String profile="{\"gain\":1,\"pitch\":0,\"chain\":{\"version\":1,\"effects\":[]}}";
        assertEquals(AudioEffectSettings.DEFAULT,json.fromJson(profile,AudioEffectSettings.class));
        for(String bad:List.of(profile.replace("\"gain\":1","\"gain\":\"1\""),profile.replace("\"gain\":1","\"gain\":1,\"gain\":1"),profile.replace("\"gain\":1","\"unknown\":1")))assertThrows(RuntimeException.class,()->json.fromJson(bad,AudioEffectSettings.class));
    }
    static CanvasMediaAction bus(double gain,int priority,String mode,double seconds){return new CanvasMediaAction("game_sound","","",mode,"bus",0,false,0,0,100,100,1,"cover",seconds,null,null,"","restart",0,0,null,new CanvasGameSoundEffect(false,priority,new AudioEffectSettings(gain,0,AudioEffectChain.EMPTY)));}
    @Test void gameLeasesRenewWithoutStealingPriorityAndRestoreOnStopExpiryClear(){
        var state=new GameSoundControlState();var old=bus(.5,1,"replace",10);var recent=bus(.2,1,"replace",1);
        state.apply("old",old);state.apply("recent",recent);state.apply("old",old);assertEquals(.2,state.current().gain());
        state.advance(1);assertEquals(.5,state.current().gain());state.apply("recent",recent);state.apply("recent",bus(1,1,"stop",1));assertEquals(.5,state.current().gain());
        state.stopSource("old");assertTrue(state.current().bypass());state.apply("old",old);state.clear();assertTrue(state.current().bypass());
    }
    static CanvasMediaAction categories(double gain,int priority,String... categories){
        var json=CreatorJson.JSON.toJsonTree(bus(gain,priority,"replace",10)).getAsJsonObject();
        json.getAsJsonObject("gameSound").add("categories",CreatorJson.JSON.toJsonTree(List.of(categories)));
        return CreatorJson.JSON.fromJson(json,CanvasMediaAction.class);
    }
    @Test void categorySelectionPriorityAndExplicitDryOverrideAreIndependent(){
        var state=new GameSoundControlState();state.apply("music",categories(.3,1,"music","record"));
        state.apply("voice",categories(.5,4,"voice_chat"));
        assertEquals(.3,state.current("music").gain());assertEquals(.5,state.current("voice_chat").gain());
        assertTrue(state.current("ambient").bypass());assertTrue(state.current("voice").bypass());
        var snapshot=state.snapshot();state.apply("dry",categories(1,10,"music"));
        assertTrue(state.current("music").bypass());assertFalse(state.snapshot().containsKey("music"));assertEquals(.3,state.current("record").gain());
        state.stopSource("dry");assertEquals(.3,state.current("music").gain());state.clear();assertTrue(state.snapshot().isEmpty());assertEquals(.3,snapshot.get("music").gain());
        for(var invalid:List.of(new String[]{},new String[]{"music","music"},new String[]{"typo"}))assertThrows(RuntimeException.class,()->categories(1,0,invalid));
    }
    @Test void speakingAndListeningChooseTheirOwnHighestPriorityOverlay(){
        var state=new GameSoundControlState();state.apply("both",categories(.5,1,"voice_chat"));
        var json=CreatorJson.JSON.toJsonTree(categories(.2,10,"voice_chat")).getAsJsonObject();json.getAsJsonObject("gameSound").addProperty("voiceDirection","send");
        var send=CreatorJson.JSON.fromJson(json,CanvasMediaAction.class);state.apply("mic",send);
        assertEquals(.2,state.current("voice_chat_send").gain());assertEquals(.5,state.current("voice_chat_receive").gain());
        assertEquals("send",send.gameSoundPriority(25).gameSound().voiceDirection());
        state.stopSource("mic");assertEquals(.5,state.current("voice_chat_send").gain());
    }
}
