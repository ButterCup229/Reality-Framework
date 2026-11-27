package com.reality.neoforge.compat.voice;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class VoiceAudioProcessorTest {
    @Test void spectralLatencyHistoryIsPerSpeakerAndMuteStillClearsIt(){
        var chain=new com.reality.core.creator.media.AudioEffectChain(3,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("spectral_voice",java.util.Map.of("pitchSemitones",-3d))));
        var active=new ClientVoiceState.State(true,true,1,1,0,0,chain,chain);ClientVoiceState.set(active);
        var dsp=new VoiceAudioProcessor(()->0L);var a=UUID.randomUUID();var b=UUID.randomUUID();var packet=tone(9600);
        dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,packet);assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,b,new short[960]));
        ClientVoiceState.set(new ClientVoiceState.State(false,false,1,1,0,0,chain,chain));assertArrayEquals(new short[960],dsp.input(tone(960)));
        assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,tone(960)));
        ClientVoiceState.set(active);assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,new short[960]));
        dsp.clear();assertEquals(0,com.reality.neoforge.client.media.ClientAudioSidechains.BUS.level(1));
    }
    @Test void extendedEffectsKeepHeadroomAndCannotCrossSpeakersOrMute(){
        var chain=new com.reality.core.creator.media.AudioEffectChain(2,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("gain_db",java.util.Map.of("gainDb",12d))));
        ClientVoiceState.set(new ClientVoiceState.State(true,true,.1,.1,0,0,chain,chain));
        var dsp=new VoiceAudioProcessor(()->0L);short[] input={20000};short expected=(short)Math.round(20000*Math.pow(10,.6)*.1);
        assertArrayEquals(new short[]{expected},dsp.input(input));assertArrayEquals(new short[]{expected},dsp.output(VoiceAudioProcessor.Channel.ENTITY,UUID.randomUUID(),input));
        var room=new com.reality.core.creator.media.AudioEffectChain(2,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("reverb",java.util.Map.of())));
        ClientVoiceState.set(new ClientVoiceState.State(true,true,1,1,0,0,room,room));
        dsp.output(VoiceAudioProcessor.Channel.ENTITY,UUID.randomUUID(),tone(9600));
        assertArrayEquals(new short[960],dsp.output(VoiceAudioProcessor.Channel.ENTITY,UUID.randomUUID(),new short[960]));
        ClientVoiceState.set(new ClientVoiceState.State(false,false,1,1,0,0,room,room));assertArrayEquals(new short[1],dsp.input(input));
    }
    @Test void microphoneAndListeningBusHaveIndependentDspAndCannotUnmute(){
        var chain=new com.reality.core.creator.media.AudioEffectChain(1,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("lowpass",java.util.Map.of("cutoffHz",850d))));
        var send=new java.util.concurrent.atomic.AtomicReference<>(new com.reality.core.creator.media.AudioEffectSettings(1,0,chain));
        var receive=new java.util.concurrent.atomic.AtomicReference<>(com.reality.core.creator.media.AudioEffectSettings.DEFAULT);
        var dsp=new VoiceAudioProcessor(()->0L,receive::get,send::get);short[] packet={10000,0,0};var original=packet.clone();var speaker=UUID.randomUUID();
        var mic=dsp.input(packet);assertFalse(Arrays.equals(packet,mic));assertArrayEquals(original,packet);assertSame(packet,dsp.output(VoiceAudioProcessor.Channel.STATIC,speaker,packet));
        receive.set(send.get());assertArrayEquals(new short[3],dsp.output(VoiceAudioProcessor.Channel.STATIC,speaker,new short[3]));
        assertFalse(Arrays.equals(new short[3],dsp.input(new short[3])));
        ClientVoiceState.set(new ClientVoiceState.State(false,true,1,1));assertArrayEquals(new short[3],dsp.input(packet));
        send.set(com.reality.core.creator.media.AudioEffectSettings.DEFAULT);assertArrayEquals(new short[3],dsp.input(packet));
    }
    @Test void listeningBusStacksWithPolicyAndDoesNotTouchMicrophoneOrUnmute(){
        var bus=new java.util.concurrent.atomic.AtomicReference<>(com.reality.core.creator.media.AudioEffectSettings.DEFAULT);
        var dsp=new VoiceAudioProcessor(System::nanoTime,bus::get);var id=UUID.randomUUID();short[] input={1000,-2000};
        ClientVoiceState.set(new ClientVoiceState.State(true,true,1,.5,0,0));
        bus.set(new com.reality.core.creator.media.AudioEffectSettings(.5,0,com.reality.core.creator.media.AudioEffectChain.EMPTY));
        assertArrayEquals(new short[]{250,-500},dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,input));assertSame(input,dsp.input(input));
        ClientVoiceState.set(new ClientVoiceState.State(true,false,1,1,0,0));
        assertArrayEquals(new short[2],dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,input));
        ClientVoiceState.clear();bus.set(com.reality.core.creator.media.AudioEffectSettings.DEFAULT);assertSame(input,dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,input));
    }
    @Test void receiveBusChangesClearOnlyIncomingHistory(){
        var empty=com.reality.core.creator.media.AudioEffectChain.EMPTY;
        var echo=new com.reality.core.creator.media.AudioEffectChain(1,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("echo",java.util.Map.of("delayMs",10d,"mix",1d))));
        ClientVoiceState.set(new ClientVoiceState.State(true,true,1,1,0,0,echo,echo));
        var bus=new java.util.concurrent.atomic.AtomicReference<>(com.reality.core.creator.media.AudioEffectSettings.DEFAULT);
        var dsp=new VoiceAudioProcessor(()->0L,bus::get);var id=UUID.randomUUID();short[] packet=new short[240];packet[0]=10000;
        dsp.input(packet);dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,packet);
        bus.set(new com.reality.core.creator.media.AudioEffectSettings(.5,0,empty));
        assertArrayEquals(new short[600],dsp.output(VoiceAudioProcessor.Channel.ENTITY,id,new short[600]));assertEquals(10000,dsp.input(new short[600])[240]);
    }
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
    @Test void echoWithoutPitchHasIndependentHistoryAndResetBoundaries(){
        var echo=new com.reality.core.creator.media.AudioEffectChain(1,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("echo",java.util.Map.of("delayMs",10d,"mix",1d))));
        var empty=com.reality.core.creator.media.AudioEffectChain.EMPTY;
        var active=new ClientVoiceState.State(true,true,1,1,0,0,empty,echo);ClientVoiceState.set(active);
        var time=new AtomicLong();var dsp=new VoiceAudioProcessor(time::get);var a=UUID.randomUUID();var b=UUID.randomUUID();short[] packet=new short[240];packet[0]=10000;
        assertArrayEquals(new short[240],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,packet));
        assertArrayEquals(new short[600],dsp.output(VoiceAudioProcessor.Channel.ENTITY,b,new short[600]));
        assertEquals(10000,dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,new short[600])[240]);
        ClientVoiceState.set(new ClientVoiceState.State(true,false,1,1,0,0,empty,echo));dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,packet);
        ClientVoiceState.set(active);assertArrayEquals(new short[600],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,new short[600]));
        dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,packet);time.set(300_000_000);assertArrayEquals(new short[600],dsp.output(VoiceAudioProcessor.Channel.ENTITY,a,new short[600]));
        assertSame(packet,dsp.input(packet));
    }
}
