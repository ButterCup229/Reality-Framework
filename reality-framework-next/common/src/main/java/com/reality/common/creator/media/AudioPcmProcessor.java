package com.reality.common.creator.media;

import com.reality.core.creator.media.AudioEffectSettings;

/** One mono stream; processing is confined to its decoder/audio thread. Bypass is zero-copy.
 * Filters preserve frame count and pitch shifting uses bounded history, never a growing queue. */
public final class AudioPcmProcessor {
    private final AudioEffectSettings settings;
    private final PcmPitchShifter pitch;
    private final AudioEffectProcessor effects;
    public AudioPcmProcessor(AudioEffectSettings settings, double sampleRate) {
        this(settings,sampleRate,source->0);
    }
    public AudioPcmProcessor(AudioEffectSettings settings,double sampleRate,java.util.function.IntToDoubleFunction sidechain) {
        this(settings,sampleRate,sidechain,0);
    }
    public AudioPcmProcessor(AudioEffectSettings settings,double sampleRate,java.util.function.IntToDoubleFunction sidechain,double startSeconds) {
        this.settings = java.util.Objects.requireNonNull(settings);
        pitch = settings.pitch() == 0 ? null : new PcmPitchShifter(sampleRate);
        effects = settings.chain().effects().isEmpty() ? null : new AudioEffectProcessor(settings.chain(),com.reality.core.creator.media.AudioEffectChain.EMPTY,sampleRate,sidechain,startSeconds);
    }
    public int latencyFrames(){return effects==null?0:effects.latencyFrames();}
    public short[] process(short[] samples) {
        if(settings.gain()==0)return new short[samples.length];
        var output=pitch==null?samples:pitch.process(samples,settings.pitch());
        // Version 1 keeps its established clipping/rounding behavior; v2 retains
        // floating-point headroom across the effect chain and final gain.
        if(effects!=null&&settings.chain().version()>=2)return effects.process(output,settings.gain());
        if(effects!=null)output=effects.process(output);
        return gain(output,settings.gain());
    }
    public byte[] processLittleEndian16(byte[] bytes) {
        if(settings.bypass())return bytes;
        if((bytes.length&1)!=0)throw new IllegalArgumentException("Incomplete PCM sample");
        var samples=new short[bytes.length/2];
        for(int i=0;i<samples.length;i++)samples[i]=(short)((bytes[i*2]&255)|(bytes[i*2+1]<<8));
        var output=process(samples);var result=new byte[bytes.length];
        for(int i=0;i<output.length;i++){result[i*2]=(byte)output[i];result[i*2+1]=(byte)(output[i]>>>8);}
        return result;
    }
    public static short[] gain(short[] samples,double gain) {
        if(!Double.isFinite(gain)||gain<0||gain>4)throw new IllegalArgumentException("Invalid audio gain");
        if(gain==1)return samples;
        var copy=new short[samples.length];
        for(int i=0;i<samples.length;i++)copy[i]=(short)Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,Math.round(samples[i]*gain)));
        return copy;
    }
}
