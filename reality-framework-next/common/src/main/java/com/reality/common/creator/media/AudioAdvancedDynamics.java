package com.reality.common.creator.media;

import com.reality.core.creator.media.AudioEffectChain;
import java.util.*;
import java.util.function.IntToDoubleFunction;

/** Split-band de-essing, independently controlled three-band dynamics and external sidechains. */
final class AudioAdvancedDynamics {
    static final class Envelope {
        final double detectorRelease;
        Envelope(double rate){detectorRelease=AudioDynamics.coefficient(20,rate);}
        double level,reduction;
        double gain(double detector,double threshold,double ratio,double knee,double attack,double release,double maxReduction){
            level=Math.max(Math.abs(detector),level*detectorRelease);
            double over=20*Math.log10(Math.max(1e-12,level))-threshold,slope=1/ratio-1;
            double target=over<=-knee*.5?0:over>=knee*.5?over*slope:slope*(over+knee*.5)*(over+knee*.5)/(2*knee);
            target=Math.max(-maxReduction,target);double k=target<reduction?attack:release;reduction=k*reduction+(1-k)*target;
            return AudioDynamics.amplitude(reduction);
        }
    }
    static AudioStage sidechain(AudioEffectChain.Effect effect,double rate,IntToDoubleFunction source,double offset){
        return sidechain(effect,rate,source,offset,null);
    }
    static AudioStage sidechain(AudioEffectChain.Effect effect,double rate,IntToDoubleFunction source,double offset,java.util.function.DoubleSupplier clock){
        return new AudioStage(){
            final AudioParameterTimeline timeline=new AudioParameterTimeline(effect,offset);final Envelope detector=new Envelope(rate);
            final Map<String,Double> p=effect.parameters();final int selected=p.get("detector").intValue();
            final double attack=AudioDynamics.coefficient(p.get("attackMs"),rate),release=AudioDynamics.coefficient(p.get("releaseMs"),rate),mix=p.get("mix");long sample;
            Map<String,Double> current=p;double external;
            public double apply(double input){
                if(clock!=null||(sample&31)==0){current=timeline.apply(clock==null?sample/rate:clock.getAsDouble());external=selected==0?0:source.applyAsDouble(selected);}sample++;
                double gain=detector.gain(selected==0?input:external,current.get("thresholdDb"),current.get("ratio"),p.get("kneeDb"),attack,release,120);
                return input*(1-mix+mix*gain*AudioDynamics.amplitude(current.get("makeupDb")));
            }
        };
    }
    static AudioStage deesser(AudioEffectChain.Effect effect,double rate,double offset){
        return new AudioStage(){
            final AudioParameterTimeline timeline=new AudioParameterTimeline(effect,offset);final Envelope detector=new Envelope(rate);final Map<String,Double> p=effect.parameters();
            final AudioStage low=AudioBiquad.create(new AudioEffectChain.Effect("lowpass2",Map.of("frequencyHz",p.get("frequencyHz"))),rate);
            final double attack=AudioDynamics.coefficient(p.get("attackMs"),rate),release=AudioDynamics.coefficient(p.get("releaseMs"),rate),mix=p.get("mix");long sample;Map<String,Double> current=p;
            public double apply(double input){
                if((sample&31)==0)current=timeline.apply(sample/rate);sample++;
                double lower=low.apply(input),high=input-lower;
                double gain=detector.gain(high,current.get("thresholdDb"),p.get("ratio"),3,attack,release,current.get("maxReductionDb"));
                return input+mix*high*(gain-1);
            }
        };
    }
    static AudioStage multiband(AudioEffectChain.Effect effect,double rate){
        return new AudioStage(){
            final Map<String,Double> p=effect.parameters();
            final AudioStage low=AudioBiquad.create(new AudioEffectChain.Effect("lowpass2",Map.of("frequencyHz",p.get("lowSplitHz"))),rate),high=AudioBiquad.create(new AudioEffectChain.Effect("lowpass2",Map.of("frequencyHz",p.get("highSplitHz"))),rate);
            final Envelope[] envelope={new Envelope(rate),new Envelope(rate),new Envelope(rate)};
            final double[] threshold={p.get("lowThresholdDb"),p.get("midThresholdDb"),p.get("highThresholdDb")},ratio={p.get("lowRatio"),p.get("midRatio"),p.get("highRatio")};
            final double attack=AudioDynamics.coefficient(p.get("attackMs"),rate),release=AudioDynamics.coefficient(p.get("releaseMs"),rate),makeup=AudioDynamics.amplitude(p.get("makeupDb")),mix=p.get("mix");
            public double apply(double input){
                // Complementary subtraction gives exact reconstruction at unity gain.
                double l=low.apply(input),upper=high.apply(input),m=upper-l,h=input-upper;
                double y=l*envelope[0].gain(l,threshold[0],ratio[0],6,attack,release,120)+m*envelope[1].gain(m,threshold[1],ratio[1],6,attack,release,120)+h*envelope[2].gain(h,threshold[2],ratio[2],6,attack,release,120);
                return input*(1-mix)+y*makeup*mix;
            }
        };
    }
    private AudioAdvancedDynamics(){}
}
