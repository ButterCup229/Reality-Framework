package com.reality.neoforge.client.media;

import com.reality.common.creator.media.MediaPackage;
import com.reality.common.creator.media.MediaPlaybackEnvelope;
import com.reality.common.creator.media.AudioPlaybackLevels;
import com.reality.common.creator.media.AudioMediaDynamics;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import javax.sound.sampled.AudioFormat;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

final class MediaPcmSound extends AbstractSoundInstance implements TickableSoundInstance {
    private final MediaPackage media;
    private final com.reality.core.creator.media.AudioEffectSettings effects;
    private final long offset;private float envelope=1;private double duck=1;
    private final AudioPlaybackLevels levels;
    private final AudioMediaDynamics dynamics;
    MediaPcmSound(MediaPackage media,double volume){this(media,volume,0);}
    MediaPcmSound(MediaPackage media,double volume,double seconds){this(media,volume,seconds,null);}
    MediaPcmSound(MediaPackage media,double volume,double seconds,com.reality.core.creator.media.AudioEffectSettings effects){super(ResourceLocation.fromNamespaceAndPath("reality","screen_media"),SoundSource.MASTER,RandomSource.create());this.media=media;this.effects=effects==null?com.reality.core.creator.media.AudioEffectSettings.DEFAULT:effects;this.offset=MediaPlaybackEnvelope.pcmOffset(seconds,media.audioLength,MediaPackage.RATE);this.volume=(float)volume;relative=true;attenuation=Attenuation.NONE;
        levels=new AudioPlaybackLevels(MediaPackage.RATE,media.seconds);
        dynamics=new AudioMediaDynamics(this.effects,ClientAudioSidechains.BUS::level,offset/(MediaPackage.RATE*2d));
        sound=new Sound(location,ConstantFloat.of(1),ConstantFloat.of(1),1,Sound.Type.FILE,true,false,16);}
    // MASTER only supplies the engine listener gain. No vanilla category slider is borrowed.
    @Override public float getVolume(){return super.getVolume()*envelope*(float)(duck*ClientMediaSettings.getInstance().volume());}
    double playbackLevel(double absoluteSeconds,boolean paused){
        double seconds=Math.max(0,absoluteSeconds-offset/(MediaPackage.RATE*2d));
        if(paused)return 0;
        duck=dynamics.update(seconds);
        return levels.at(seconds)*getVolume();
    }
    void gain(double value){envelope=(float)Math.max(0,Math.min(1,value));}
    @Override public boolean canStartSilent(){return true;}
    @Override public void tick(){} // The sound engine refreshes getVolume() without restarting this stream.
    @Override public boolean isStopped(){return false;} // PCM EOF and the playback queue own its lifetime.
    @Override public WeighedSoundEvents resolve(SoundManager manager){var events=new WeighedSoundEvents(location,null);events.addSound(sound);return events;}
    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers,Sound sound,boolean looping){
        var input=media.audio();try{input.skipNBytes(offset);return CompletableFuture.completedFuture(new Pcm(input,effects,levels,offset/(MediaPackage.RATE*2d)));}
        catch(IOException error){try{input.close();}catch(IOException suppressed){error.addSuppressed(suppressed);}return CompletableFuture.failedFuture(error);}
    }
    private static final class Pcm implements AudioStream{
        private final InputStream input;private boolean closed;private final AudioPlaybackLevels levels;
        Pcm(InputStream input,com.reality.core.creator.media.AudioEffectSettings settings,AudioPlaybackLevels levels,double startSeconds){this.levels=levels;this.input=new com.reality.common.creator.media.AudioProcessedPcmStream(input,new com.reality.common.creator.media.AudioPcmProcessor(AudioMediaDynamics.buffered(settings),MediaPackage.RATE,ClientAudioSidechains.BUS::level,startSeconds));}
        public AudioFormat getFormat(){return new AudioFormat(MediaPackage.RATE,16,1,true,false);}
        // SoundBuffer copies to OpenAL but does not memFree its input. Use a GC-owned
        // direct buffer, like vanilla's PCM path, rather than leaking native mallocs.
        public ByteBuffer read(int requested)throws IOException{if(closed)return null;byte[] bytes=input.readNBytes(Math.min(1024*1024,Math.max(2,requested&~1)));if(bytes.length==0)return null;levels.append(bytes);return ByteBuffer.allocateDirect(bytes.length).put(bytes).flip();}
        public void close()throws IOException{closed=true;input.close();}
    }
}
