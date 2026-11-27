package com.reality.core.creator.media;

import java.util.Objects;

/** Portable parameters shared by playback and communication; never contains executable code. */
public record AudioEffectSettings(double gain, double pitch, AudioEffectChain chain) {
    public static final AudioEffectSettings DEFAULT = new AudioEffectSettings(1, 0, AudioEffectChain.EMPTY);
    public AudioEffectSettings {
        Objects.requireNonNull(chain);
        if (!Double.isFinite(gain) || gain < 0 || gain > 4 || !Double.isFinite(pitch) || Math.abs(pitch) > 12)
            throw new IllegalArgumentException("音效增益为 0–4，变调为 -12 至 12 半音");
    }
    /** External media detectors run at playback time, after the buffered PCM chain. */
    public void validateMediaStream(){
        boolean external=false;
        for(var effect:chain.effects()){
            boolean current=effect.type().equals("sidechain_compressor")&&effect.parameters().get("detector")>0;
            if(external&&!current)throw new IllegalArgumentException("媒体的外部侧链须放在音效链末尾，避免预读声音提前触发");
            external|=current;
        }
    }
    public boolean bypass() { return gain == 1 && pitch == 0 && chain.effects().isEmpty(); }
    /** Global game sounds use native OpenAL filters, so static and streaming sounds can
     * change immediately without decoding them again. Reject unsupported processors. */
    public void validateGameBus() {
        if (pitch != 0 || chain.effects().stream().anyMatch(e -> !e.type().equals("lowpass") && !e.type().equals("highpass")))
            throw new IllegalArgumentException("游戏声音总线支持增益、低通和高通；变调、回声等用于音频／BGM／视频或语音");
        if (chain.effects().stream().map(AudioEffectChain.Effect::type).distinct().count() != chain.effects().size())
            throw new IllegalArgumentException("游戏声音总线的低通和高通各可设置一次");
    }
}
