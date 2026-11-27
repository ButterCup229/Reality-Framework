package com.reality.common.creator.media;

import com.reality.core.creator.media.AudioEffectChain;

/** Feed-forward mono dynamics. No lookahead queue, threads or device access.
 * Compressor uses a soft knee; limiter is a sample-peak limiter, not a true-peak meter. */
final class AudioDynamics {
    static double coefficient(double ms,double rate){return Math.exp(-1000/(ms*rate));}
    static double amplitude(double db){return Math.pow(10,db/20);}
    static AudioStage create(AudioEffectChain.Effect effect,double rate) {
        var p=effect.parameters();
        return switch(effect.type()) {
            case "compressor" -> new AudioStage() {
                final double attack=coefficient(p.get("attackMs"),rate),release=coefficient(p.get("releaseMs"),rate);
                final double threshold=p.get("thresholdDb"),knee=p.get("kneeDb"),slope=1/p.get("ratio")-1;
                final double makeup=amplitude(p.get("makeupDb")),mix=p.get("mix");
                double envelope,reduction;
                public double apply(double input) {
                    double peak=Math.abs(input);
                    // Fast peak observation, smooth reduction rather than zero-crossing gating.
                    envelope=Math.max(peak,envelope*release);
                    double over=20*Math.log10(Math.max(envelope,1e-12))-threshold;
                    double target=over<=-knee*.5?0:over>=knee*.5?over*slope:slope*(over+knee*.5)*(over+knee*.5)/(2*knee);
                    double k=target<reduction?attack:release;
                    reduction=k*reduction+(1-k)*target;
                    return input*(1-mix+mix*amplitude(reduction)*makeup);
                }
            };
            case "noise_gate" -> new AudioStage() {
                final double threshold=amplitude(p.get("thresholdDb")),floor=amplitude(p.get("floorDb"));
                final double attack=coefficient(p.get("attackMs"),rate),release=coefficient(p.get("releaseMs"),rate);
                final double detectorRelease=coefficient(20,rate);
                double envelope,gain=floor; boolean open;
                public double apply(double input) {
                    envelope=Math.max(Math.abs(input),envelope*detectorRelease);
                    // 3 dB hysteresis avoids chatter near the boundary.
                    if(envelope>=threshold)open=true;else if(envelope<threshold*.7071067811865476)open=false;
                    double target=open?1:floor,k=target>gain?attack:release;
                    gain=k*gain+(1-k)*target; return input*gain;
                }
            };
            case "limiter" -> new AudioStage() {
                final double ceiling=amplitude(p.get("ceilingDb")),release=coefficient(p.get("releaseMs"),rate);
                double gain=1;
                public double apply(double input) {
                    double target=Math.min(1,ceiling/Math.max(1e-12,Math.abs(input)));
                    gain=target<gain?target:release*gain+(1-release)*target; return input*gain;
                }
            };
            default -> throw new IllegalArgumentException("Unknown dynamics");
        };
    }
    private AudioDynamics(){}
}
