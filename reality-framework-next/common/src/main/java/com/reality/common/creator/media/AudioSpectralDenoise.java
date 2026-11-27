package com.reality.common.creator.media;

import java.util.Map;

/** Minimum-statistics adaptive Wiener suppression with a bounded attenuation floor.
 * No neural model or recording: statistics belong only to this stream and reset with it. */
final class AudioSpectralDenoise extends AudioSpectralStage {
    private final double[] noise,minimum,gain;
    private final double floor,adaptation,smoothing,mix,initial;
    private int frames;
    AudioSpectralDenoise(Map<String,Double> p,double rate){
        super(1024,256,rate);noise=new double[bins];minimum=new double[bins];gain=new double[bins];
        floor=Math.pow(10,-p.get("reductionDb")/20);adaptation=p.get("adaptation");smoothing=Math.exp(-hop/(rate*p.get("smoothMs")/1000));mix=p.get("mix");
        initial=Math.pow(10,p.get("noiseFloorDb")/10)*size*.375;
        java.util.Arrays.fill(noise,initial);java.util.Arrays.fill(minimum,Double.POSITIVE_INFINITY);java.util.Arrays.fill(gain,1);
    }
    protected void spectrum(){
        for(int k=0;k<bins;k++){
            double power=real[k]*real[k]+imag[k]*imag[k];minimum[k]=Math.min(minimum[k],power);
            if(power<noise[k]*2)noise[k]+=.02*adaptation*(power-noise[k]);
            if(frames>0&&frames%Math.max(1,(int)(rate/hop))==0){noise[k]+=.25*adaptation*(Math.max(initial*.1,minimum[k]*1.5)-noise[k]);minimum[k]=power;}
            double target=Math.max(floor,Math.sqrt(Math.max(0,1-noise[k]/Math.max(power,1e-15))));gain[k]=smoothing*gain[k]+(1-smoothing)*target;
            double scale=1-mix+mix*gain[k];real[k]*=scale;imag[k]*=scale;
        }
        frames++;
    }
}
