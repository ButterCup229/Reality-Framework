package com.reality.common.creator.media;

import com.reality.core.creator.media.AudioEffectChain;

/** Per-channel PCM DSP. Elementary filters/delay/modulation are local; the plate
 * reverb uses the licensed JSyn adaptation in the dsp package. No world access,
 * file IO or shared sample history occurs during processing.
 * The owner serializes calls; separate instances are required for each channel. */
public final class AudioEffectProcessor {
    private final AudioStage[] stages;
    public AudioEffectProcessor(AudioEffectChain chain, double sampleRate) {
        this(chain, AudioEffectChain.EMPTY, sampleRate);
    }
    /** Two independently validated policy layers, sharing floating-point headroom.
     * This does not merge policy identities or relax either chain's resource budget. */
    public AudioEffectProcessor(AudioEffectChain first, AudioEffectChain second, double sampleRate) {
        this(first,second,sampleRate,source->0);
    }
    /** Level supplier is client-local and already permission-filtered; absent sources are silence. */
    public AudioEffectProcessor(AudioEffectChain first, AudioEffectChain second, double sampleRate,java.util.function.IntToDoubleFunction sidechain) {
        this(first,second,sampleRate,sidechain,0);
    }
    /** Absolute media position; each stage subtracts upstream algorithm latency from its clock. */
    public AudioEffectProcessor(AudioEffectChain first, AudioEffectChain second, double sampleRate,java.util.function.IntToDoubleFunction sidechain,double startSeconds) {
        if(!Double.isFinite(startSeconds)||startSeconds<0)throw new IllegalArgumentException("Invalid start time");
        if (!Double.isFinite(sampleRate) || sampleRate < 8000 || sampleRate > 192000) throw new IllegalArgumentException("Unsupported sample rate");
        var list=new java.util.ArrayList<AudioStage>();double offset=startSeconds;
        for(var effect:java.util.stream.Stream.concat(first.effects().stream(),second.effects().stream()).toList()){
            var stage=stage(effect,sampleRate,sidechain,offset);list.add(stage);offset-=stage.latencyFrames()/sampleRate;
        }
        stages=list.toArray(AudioStage[]::new);
    }
    public int latencyFrames(){return java.util.Arrays.stream(stages).mapToInt(AudioStage::latencyFrames).sum();}
    public short[] process(short[] input) {
        return process(input,1);
    }
    /** Apply output gain before the one PCM quantization, preserving headroom between stages. */
    public short[] process(short[] input,double outputGain) {
        if(!Double.isFinite(outputGain)||outputGain<0||outputGain>4)throw new IllegalArgumentException("Invalid audio gain");
        return render(input,outputGain);
    }
    public short[] process(short[] input,double gain,double overlayGain) {
        if(!Double.isFinite(gain)||gain<0||gain>4||!Double.isFinite(overlayGain)||overlayGain<0||overlayGain>4)
            throw new IllegalArgumentException("Invalid audio gain");
        return render(input,gain*overlayGain);
    }
    private short[] render(short[] input,double outputGain) {
        if (stages.length == 0 && outputGain == 1) return input;
        var output = new short[input.length];
        for (int i = 0; i < input.length; i++) {
            double sample = input[i] / 32768d;
            for (var stage : stages) sample = stage.apply(sample);
            output[i] = (short)Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample * outputGain * 32768)));
        }
        return output;
    }
    private static AudioStage stage(AudioEffectChain.Effect effect, double sampleRate,java.util.function.IntToDoubleFunction sidechain,double startSeconds) {
        var p = effect.parameters();
        if(p.getOrDefault("mix",1d)==0)return input -> input;
        return switch (effect.type()) {
            case "gain_db" -> {
                var curve=effect.automation().get("gainDb");
                if(curve==null){double gain=AudioDynamics.amplitude(p.get("gainDb"));yield input->input*gain;}
                yield new AudioStage(){long sample;public double apply(double input){return input*AudioDynamics.amplitude(com.reality.core.creator.media.AudioAutomation.value(curve,startSeconds+sample++/sampleRate));}};
            }
            case "spectral_voice" -> new AudioSpectralVoice(sampleRate,new AudioParameterTimeline(effect,startSeconds));
            case "spectral_denoise" -> new AudioSpectralDenoise(p,sampleRate);
            case "dereverb" -> new AudioDereverb(p,sampleRate);
            case "convolution" -> new AudioConvolution(effect,sampleRate);
            case "deesser" -> AudioAdvancedDynamics.deesser(effect,sampleRate,startSeconds);
            case "multiband_compressor" -> AudioAdvancedDynamics.multiband(effect,sampleRate);
            case "sidechain_compressor" -> AudioAdvancedDynamics.sidechain(effect,sampleRate,sidechain,startSeconds);
            case "lowpass2", "highpass2", "peaking_eq", "low_shelf", "high_shelf", "notch" -> AudioBiquad.create(effect,sampleRate,startSeconds);
            case "compressor", "noise_gate", "limiter" -> AudioDynamics.create(effect,sampleRate);
            case "chorus", "flanger" -> AudioSpatialEffects.modulated(effect,sampleRate);
            case "reverb" -> AudioSpatialEffects.reverb(effect,sampleRate);
            case "bitcrusher" -> new AudioStage() {
                final double levels=Math.pow(2,p.get("bits")-1),mix=p.get("mix");
                final int hold=p.get("holdSamples").intValue();int left;double held;
                public double apply(double input){if(left--<=0){held=Math.rint(input*levels)/levels;left=hold-1;}return input*(1-mix)+held*mix;}
            };
            case "ringmod" -> new AudioStage() {
                final double step=2*Math.PI*p.get("frequencyHz")/sampleRate,mix=p.get("mix");double phase;
                public double apply(double input){double output=input*(1-mix+mix*Math.cos(phase));phase+=step;if(phase>=2*Math.PI)phase-=2*Math.PI;return output;}
            };
            case "lowpass", "highpass" -> new AudioStage() {
                final double alpha = 1 - Math.exp(-2 * Math.PI * Math.min(p.get("cutoffHz"),sampleRate*.45) / sampleRate);
                final boolean high = effect.type().equals("highpass");
                double low;
                public double apply(double input) { low += alpha * (input - low); return high ? input - low : low; }
            };
            case "echo" -> new AudioStage() {
                // Domain validation bounds total delay storage to one second per channel.
                final float[] delay = new float[(int)Math.round(p.get("delayMs") * sampleRate / 1000)];
                final double feedback = p.get("feedback"), mix = p.get("mix");
                int cursor;
                public double apply(double input) {
                    double old = delay[cursor]; delay[cursor] = (float)(input + feedback * old);
                    cursor = (cursor + 1) % delay.length; return input * (1 - mix) + old * mix;
                }
            };
            case "tremolo" -> new AudioStage() {
                final double step = 2 * Math.PI * p.get("rateHz") / sampleRate, depth = p.get("depth");
                double phase;
                public double apply(double input) {
                    double output = input * (1 - depth * .5 * (1 - Math.cos(phase)));
                    phase += step; if (phase >= 2 * Math.PI) phase -= 2 * Math.PI; return output;
                }
            };
            case "distortion" -> new AudioStage() {
                final double drive = p.get("drive"), mix = p.get("mix"), scale = Math.tanh(drive);
                public double apply(double input) { return input * (1 - mix) + Math.tanh(input * drive) / scale * mix; }
            };
            default -> throw new IllegalArgumentException("Unknown validated effect");
        };
    }
}
