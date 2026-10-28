package com.reality.neoforge.client.media;

import com.reality.common.creator.media.MediaPackage;
import com.reality.common.creator.media.MediaPlaybackEnvelope;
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
    private final long offset;private float envelope=1;
    MediaPcmSound(MediaPackage media,double volume){this(media,volume,0);}
    MediaPcmSound(MediaPackage media,double volume,double seconds){super(ResourceLocation.fromNamespaceAndPath("reality","screen_media"),SoundSource.MASTER,RandomSource.create());this.media=media;this.offset=MediaPlaybackEnvelope.pcmOffset(seconds,media.audioLength,MediaPackage.RATE);this.volume=(float)volume;relative=true;attenuation=Attenuation.NONE;
        sound=new Sound(location,ConstantFloat.of(1),ConstantFloat.of(1),1,Sound.Type.FILE,true,false,16);}
    // MASTER only supplies the engine listener gain. No vanilla category slider is borrowed.
    @Override public float getVolume(){return super.getVolume()*envelope*(float)ClientMediaSettings.getInstance().volume();}
    void gain(double value){envelope=(float)Math.max(0,Math.min(1,value));}
    @Override public boolean canStartSilent(){return true;}
    @Override public void tick(){} // The sound engine refreshes getVolume() without restarting this stream.
    @Override public boolean isStopped(){return false;} // PCM EOF and the playback queue own its lifetime.
    @Override public WeighedSoundEvents resolve(SoundManager manager){var events=new WeighedSoundEvents(location,null);events.addSound(sound);return events;}
    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers,Sound sound,boolean looping){
        var input=media.audio();try{input.skipNBytes(offset);return CompletableFuture.completedFuture(new Pcm(input));}
        catch(IOException error){try{input.close();}catch(IOException suppressed){error.addSuppressed(suppressed);}return CompletableFuture.failedFuture(error);}
    }
    private static final class Pcm implements AudioStream{
        private final InputStream input;private boolean closed;
        Pcm(InputStream input){this.input=input;}
        public AudioFormat getFormat(){return new AudioFormat(MediaPackage.RATE,16,1,true,false);}
        // SoundBuffer copies to OpenAL but does not memFree its input. Use a GC-owned
        // direct buffer, like vanilla's PCM path, rather than leaking native mallocs.
        public ByteBuffer read(int requested)throws IOException{if(closed)return null;byte[] bytes=input.readNBytes(Math.min(1024*1024,Math.max(2,requested&~1)));if(bytes.length==0)return null;return ByteBuffer.allocateDirect(bytes.length).put(bytes).flip();}
        public void close()throws IOException{closed=true;input.close();}
    }
}
