package com.reality.common.creator.media;

import java.util.Map;
import com.reality.common.creator.media.dsp.OnlineWpe;

/** WPE operates on delayed complex spectra, not a renamed volume gate. */
final class AudioDereverb extends AudioSpectralStage {
    private final OnlineWpe predictor;private final double strength;
    AudioDereverb(Map<String,Double> p,double rate){super(1024,256,rate);predictor=new OnlineWpe(bins,p.get("taps").intValue(),p.get("delayFrames").intValue(),p.get("alpha"));strength=p.get("strength");}
    protected void spectrum(){predictor.process(real,imag,strength);}
}
