package com.reality.neoforge.compat.voice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class VoiceAudioProcessorTest {
    @AfterEach void cleanup(){ClientVoiceState.clear();}
    static short[] tone(int n){var data=new short[n];for(int i=0;i<n;i++)data[i]=(short)Math.round(12000*Math.sin(2*Math.PI*440*i/48000));return data;}
    static void shifted(){ClientVoiceState.set(new ClientVoiceState.State(true,true,1,1,-7,5));}
    @Test void defaultsAreZeroCopyAndRequireNoStreamCache(){
        ClientVoiceState.clear();var dsp=new VoiceAudioProcessor();var data=tone(960);
        assertSame(data,dsp.input(data));assertSame(data,dsp.output(VoiceAudioProcessor.Channel.ENTITY,UUID.randomUUID(),data));assertEquals(0,dsp.streams());
    }
    @Test void concurrentSpeakersAndPacketKindsNeverShareHistory(){
        shifted();var dsp=new VoiceAudioProcessor();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,tone(9600));
        assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,b,new short[960]));
        assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.STATIC,a,new short[960]));assertEquals(3,dsp.streams());
    }
    @Test void policyChangeMuteAndFastReconnectEraseOldSamples(){
        shifted();var dsp=new VoiceAudioProcessor();UUID a=UUID.randomUUID();dsp.input(tone(9600));dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,tone(9600));
        ClientVoiceState.set(new ClientVoiceState.State(false,false,1,1,-7,5));
        assertArrayEquals(new short[960],dsp.input(tone(960)));assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,tone(960)));
        shifted();assertArrayEquals(new short[960],dsp.input(new short[960]));
        dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,tone(9600));ClientVoiceState.clear();shifted();
        assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,new short[960]));
    }
    @Test void speakingAgainAfterPauseDoesNotReplayThePreviousTail(){
        shifted();var time=new AtomicLong();var dsp=new VoiceAudioProcessor(time::get);UUID id=UUID.randomUUID();
        dsp.input(tone(9600));dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,tone(9600));time.set(500_000_000L);
        assertArrayEquals(new short[960],dsp.input(new short[960]));assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,new short[960]));
    }
    @Test void cacheIsBoundedAndExpiredStreamsAreReclaimed(){
        shifted();var time=new AtomicLong();var dsp=new VoiceAudioProcessor(time::get);
        for(int i=0;i<VoiceAudioProcessor.MAX_STREAMS+10;i++)dsp.output(VoiceAudioProcessor.Channel.ENTITY,new UUID(0,i),new short[1]);
        assertEquals(VoiceAudioProcessor.MAX_STREAMS,dsp.streams());time.set(3_000_000_000L);
        dsp.output(VoiceAudioProcessor.Channel.STATIC,UUID.randomUUID(),new short[1]);assertEquals(1,dsp.streams());dsp.clear();assertEquals(0,dsp.streams());
    }
    @Test void inputAndOutputPitchAreIndependentAndDoNotMutateInput(){
        shifted();var dsp=new VoiceAudioProcessor();var data=tone(9600);var original=data.clone();
        var input=dsp.input(data);var output=dsp.output(VoiceAudioProcessor.Channel.STATIC,UUID.randomUUID(),data);
        assertEquals(data.length,input.length);assertEquals(data.length,output.length);assertFalse(Arrays.equals(input,output));assertArrayEquals(original,data);
    }
    @Test void unknownStreamsNeverBorrowAnotherPlayersHistory(){
        shifted();var dsp=new VoiceAudioProcessor();var data=tone(960);
        assertSame(data,dsp.output(VoiceAudioProcessor.Channel.ENTITY,null,data));assertEquals(0,dsp.streams());
    }
}
