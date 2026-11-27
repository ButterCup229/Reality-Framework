package com.reality.common.creator.media;

import com.reality.core.creator.media.AudioEffectChain;

/** Independent implementation of the standard RBJ biquad equations (W3C Audio EQ Cookbook).
 * Static coefficients are precomputed; automated coefficients update every 64 samples. State is per stream. */
final class AudioBiquad implements AudioStage {
    private double b0, b1, b2, a1, a2;
    private double z1, z2;

    private AudioBiquad(double b0, double b1, double b2, double a0, double a1, double a2) {
        this.b0=b0/a0; this.b1=b1/a0; this.b2=b2/a0; this.a1=a1/a0; this.a2=a2/a0;
    }
    public double apply(double input) {
        double output=b0*input+z1;
        z1=b1*input-a1*output+z2; z2=b2*input-a2*output;
        // Denormal tails must not turn silent callbacks into unusually expensive work.
        if(Math.abs(z1)<1e-24)z1=0; if(Math.abs(z2)<1e-24)z2=0;
        return output;
    }
    static AudioStage create(AudioEffectChain.Effect effect, double rate) {
        return create(effect,rate,0);
    }
    static AudioStage create(AudioEffectChain.Effect effect,double rate,double offset) {
        int count=effect.parameters().getOrDefault("stages",1d).intValue();
        var filters=new AudioBiquad[count];
        for(int i=0;i<count;i++)filters[i]=one(effect,rate);
        if(effect.automation().isEmpty())return input -> { for(var filter:filters)input=filter.apply(input); return input; };
        return new AudioStage(){
            final AudioParameterTimeline timeline=new AudioParameterTimeline(effect,offset);long sample;
            public double apply(double input){
                if((sample&63)==0){var design=one(effect.type(),timeline.apply(sample/rate),rate);for(var filter:filters){filter.b0=design.b0;filter.b1=design.b1;filter.b2=design.b2;filter.a1=design.a1;filter.a2=design.a2;}}sample++;
                for(var filter:filters)input=filter.apply(input);return input;
            }
        };
    }
    private static AudioBiquad one(AudioEffectChain.Effect effect,double rate) {
        return one(effect.type(),effect.parameters(),rate);
    }
    private static AudioBiquad one(String type,java.util.Map<String,Double> p,double rate) {
        double w=2*Math.PI*Math.min(p.get("frequencyHz"),rate*.45)/rate;
        double c=Math.cos(w), s=Math.sin(w), alpha=s/(2*p.getOrDefault("q",Math.sqrt(.5)));
        double a=Math.pow(10,p.getOrDefault("gainDb",0d)/40);
        if(type.endsWith("_shelf"))alpha=s*.5*Math.sqrt((a+1/a)*(1/p.get("slope")-1)+2);
        double beta=2*Math.sqrt(a)*alpha;
        return switch(type) {
            case "lowpass2" -> new AudioBiquad((1-c)/2,1-c,(1-c)/2,1+alpha,-2*c,1-alpha);
            case "highpass2" -> new AudioBiquad((1+c)/2,-(1+c),(1+c)/2,1+alpha,-2*c,1-alpha);
            case "notch" -> new AudioBiquad(1,-2*c,1,1+alpha,-2*c,1-alpha);
            case "peaking_eq" -> new AudioBiquad(1+alpha*a,-2*c,1-alpha*a,1+alpha/a,-2*c,1-alpha/a);
            case "low_shelf" -> new AudioBiquad(a*((a+1)-(a-1)*c+beta),2*a*((a-1)-(a+1)*c),a*((a+1)-(a-1)*c-beta),
                    (a+1)+(a-1)*c+beta,-2*((a-1)+(a+1)*c),(a+1)+(a-1)*c-beta);
            case "high_shelf" -> new AudioBiquad(a*((a+1)+(a-1)*c+beta),-2*a*((a-1)+(a+1)*c),a*((a+1)+(a-1)*c-beta),
                    (a+1)-(a-1)*c+beta,2*((a-1)-(a+1)*c),(a+1)-(a-1)*c-beta);
            default -> throw new IllegalArgumentException("Unknown biquad");
        };
    }
}
