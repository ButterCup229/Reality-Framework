package com.reality.neoforge.client.media;

import com.reality.core.creator.media.*;
import org.junit.jupiter.api.Test;
import org.lwjgl.openal.*;
import java.nio.ByteBuffer;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** A native loopback device renders no sound to the user's speakers and needs no game/world. */
class GameSoundFilterTest {
    private static final class Device implements AutoCloseable {
        final long device,context;
        Device(){
            device=SOFTLoopback.alcLoopbackOpenDeviceSOFT((ByteBuffer)null);assertNotEquals(0,device);
            var caps=ALC.createCapabilities(device);
            context=ALC10.alcCreateContext(device,new int[]{ALC10.ALC_FREQUENCY,48000,
                    SOFTLoopback.ALC_FORMAT_CHANNELS_SOFT,SOFTLoopback.ALC_STEREO_SOFT,
                    SOFTLoopback.ALC_FORMAT_TYPE_SOFT,SOFTLoopback.ALC_FLOAT_SOFT,0});
            assertNotEquals(0,context);assertTrue(ALC10.alcMakeContextCurrent(context));AL.createCapabilities(caps);
            assertTrue(AL.getCapabilities().ALC_EXT_EFX);
        }
        public void close(){ALC10.alcMakeContextCurrent(0);ALC10.alcDestroyContext(context);ALC10.alcCloseDevice(device);}
    }
    static int owned(GameSoundFilter owner)throws Exception{var field=GameSoundFilter.class.getDeclaredField("filter");field.setAccessible(true);return field.getInt(owner);}
    static AudioEffectSettings low(){return new AudioEffectSettings(.5,0,new AudioEffectChain(1,List.of(new AudioEffectChain.Effect("lowpass",Map.of("cutoffHz",850d)))));}
    static void external(int source,int filter,float gain,float hf){
        EXTEfx.alFilteri(filter,EXTEfx.AL_FILTER_TYPE,EXTEfx.AL_FILTER_LOWPASS);
        EXTEfx.alFilterf(filter,EXTEfx.AL_LOWPASS_GAIN,gain);EXTEfx.alFilterf(filter,EXTEfx.AL_LOWPASS_GAINHF,hf);
        AL10.alSourcei(source,EXTEfx.AL_DIRECT_FILTER,filter);GameSoundFilter.environment(source,gain,hf);
    }
    @Test void nativeCompositionRestoresLatestEnvironmentAndDoesNotModifyForeignFilter()throws Exception{
        try(var device=new Device()){
            int source=AL10.alGenSources(),foreign=EXTEfx.alGenFilters();var owner=new GameSoundFilter(source);
            try{
                external(source,foreign,.8f,.6f);assertEquals(0,owned(owner));
                owner.update(.7f,low());int ours=owned(owner);assertNotEquals(0,ours);assertNotEquals(foreign,ours);
                assertEquals(.35f,AL10.alGetSourcef(source,AL10.AL_GAIN),1e-6);
                assertEquals(.8f,EXTEfx.alGetFilterf(ours,EXTEfx.AL_LOWPASS_GAIN),1e-6);
                assertTrue(EXTEfx.alGetFilterf(ours,EXTEfx.AL_LOWPASS_GAINHF)<.6f);
                assertEquals(.6f,EXTEfx.alGetFilterf(foreign,EXTEfx.AL_LOWPASS_GAINHF),1e-6);
                external(source,foreign,.4f,.3f);owner.update(.7f,AudioEffectSettings.DEFAULT);
                assertEquals(.4f,EXTEfx.alGetFilterf(owned(owner),EXTEfx.AL_LOWPASS_GAIN),1e-6);
                assertEquals(.3f,EXTEfx.alGetFilterf(owned(owner),EXTEfx.AL_LOWPASS_GAINHF),1e-6);
                assertEquals(.7f,AL10.alGetSourcef(source,AL10.AL_GAIN),1e-6);
                external(source,foreign,.9f,.7f);assertEquals(0,owned(owner));
                assertEquals(AL10.AL_NO_ERROR,AL10.alGetError());
            }finally{owner.release();AL10.alDeleteSources(source);EXTEfx.alDeleteFilters(foreign);}
            assertEquals(AL10.AL_NO_ERROR,AL10.alGetError());
        }
    }
    @Test void absentEffectLeavesExternalSourceAndOtherContextAlone()throws Exception{
        try(var device=new Device()){
            var originalCaps=AL.getCapabilities();int source=AL10.alGenSources();var owner=new GameSoundFilter(source);
            try{
                owner.update(1,low());int ours=owned(owner);float before=EXTEfx.alGetFilterf(ours,EXTEfx.AL_LOWPASS_GAINHF);
                try(var other=new Device()){
                    int otherSource=AL10.alGenSources();GameSoundFilter.environment(otherSource,.1f,.1f);AL10.alDeleteSources(otherSource);
                }
                ALC10.alcMakeContextCurrent(device.context);AL.setCurrentProcess(originalCaps);
                assertEquals(before,EXTEfx.alGetFilterf(ours,EXTEfx.AL_LOWPASS_GAINHF));
                owner.update(1,AudioEffectSettings.DEFAULT);assertEquals(0,owned(owner));assertEquals(AL10.AL_NO_ERROR,AL10.alGetError());
            }finally{owner.release();AL10.alDeleteSources(source);}
        }
    }
}
