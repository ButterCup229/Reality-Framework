package com.reality.common.creator.media;

import com.reality.core.creator.media.AudioEffectChain;

/** Bounded modulation delays and a wrapper around the licensed JSyn plate tank.
 * It is not a convolution/IR loader and does not replace positional game acoustics. */
final class AudioSpatialEffects {
    static AudioStage modulated(AudioEffectChain.Effect effect,double rate) {
        var p=effect.parameters();
        return new AudioStage() {
            final boolean chorus=effect.type().equals("chorus");
            final double base=p.get("delayMs")*rate/1000,depth=p.get("depthMs")*rate/1000;
            final double step=2*Math.PI*p.get("rateHz")/rate,feedback=p.get("feedback"),mix=p.get("mix");
            final double[] history=new double[(int)Math.ceil(base+2*depth)+4];
            int cursor; double phase;
            public double apply(double input) {
                double offset=chorus?base+depth*Math.sin(phase):base+depth*(1+Math.sin(phase));
                double pos=cursor-Math.max(1,offset);
                if(pos<0)pos+=history.length;
                int lower=(int)pos; double fraction=pos-lower;
                double delayed=history[lower]+(history[(lower+1)%history.length]-history[lower])*fraction;
                history[cursor]=input+delayed*feedback;
                if(++cursor==history.length)cursor=0;
                phase+=step;if(phase>=2*Math.PI)phase-=2*Math.PI;
                return input*(1-mix)+delayed*mix;
            }
        };
    }
    static AudioStage reverb(AudioEffectChain.Effect effect,double rate) {
        var p=effect.parameters();
        var tank=new com.reality.common.creator.media.dsp.JsynPlateReverb(.2+1.3*p.get("roomSize"),rate,
                p.get("decaySeconds"),Math.exp(-2*Math.PI*Math.min(p.get("dampingHz"),rate*.45)/rate));
        return new AudioStage() {
            final double[] pre=new double[(int)Math.round(p.get("preDelayMs")*rate/1000)];
            final double mix=p.get("mix");int cursor;
            public double apply(double input) {
                double delayed=input;
                if(pre.length>0){delayed=pre[cursor];pre[cursor]=input;if(++cursor==pre.length)cursor=0;}
                return input*(1-mix)+tank.apply(delayed)*mix;
            }
        };
    }
    private AudioSpatialEffects(){}
}
