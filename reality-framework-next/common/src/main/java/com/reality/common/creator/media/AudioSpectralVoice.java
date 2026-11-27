package com.reality.common.creator.media;

import java.util.*;
import java.util.function.DoubleFunction;

/** Phase-vocoder pitch mapping and smooth log-envelope formant correction.
 * Signalsmith's separation of pitch and spectral envelope informed the design;
 * this is an independent Java processor, not the Signalsmith C++ engine. */
final class AudioSpectralVoice extends AudioSpectralStage {
    private final double[] previous,phase,magnitude,frequency,envelope,mapped,weightedFrequency,dryR,dryI,logPrefix;
    private final DoubleFunction<Map<String,Double>> parameters;
    private long frame;
    AudioSpectralVoice(double rate,DoubleFunction<Map<String,Double>> parameters){
        super(2048,256,rate);this.parameters=parameters;
        previous=new double[bins];phase=new double[bins];magnitude=new double[bins];frequency=new double[bins];envelope=new double[bins];mapped=new double[bins];weightedFrequency=new double[bins];dryR=new double[bins];dryI=new double[bins];logPrefix=new double[bins+1];
    }
    protected void spectrum(){
        var p=parameters.apply(((++frame)*hop-size/2d)/rate);
        double ratio=Math.pow(2,p.get("pitchSemitones")/12),formant=Math.pow(2,p.get("formantSemitones")/12),mix=p.get("mix");
        boolean preserve=p.get("preserveFormants")==1;
        for(int k=0;k<bins;k++){
            dryR[k]=real[k];dryI[k]=imag[k];magnitude[k]=Math.hypot(real[k],imag[k]);
            logPrefix[k+1]=logPrefix[k]+Math.log(Math.max(1e-9,magnitude[k]));
            double angle=Math.atan2(imag[k],real[k]),expected=2*Math.PI*k*hop/size;
            double delta=Math.IEEEremainder(angle-previous[k]-expected,2*Math.PI);previous[k]=angle;
            frequency[k]=k+delta*size/(2*Math.PI*hop);
        }
        int radius=Math.max(2,(int)Math.round(p.get("smoothingHz")*size/rate));
        for(int k=0;k<bins;k++){int from=Math.max(0,k-radius),to=Math.min(bins-1,k+radius);envelope[k]=Math.exp((logPrefix[to+1]-logPrefix[from])/(to-from+1));}
        Arrays.fill(mapped,0);Arrays.fill(weightedFrequency,0);
        for(int k=0;k<bins;k++){
            double target=k*ratio;if(target>bins-1)continue;int low=(int)target;double part=target-low;
            for(int j=low;j<=Math.min(bins-1,low+1);j++){
                double weight=j==low?1-part:part,desired=j/(formant*(preserve?1:ratio));
                double correction=Math.max(.05,Math.min(20,interpolate(envelope,desired)/Math.max(1e-9,envelope[k])));
                double energy=magnitude[k]*weight*correction;mapped[j]+=energy;weightedFrequency[j]+=energy*frequency[k]*ratio;
            }
        }
        for(int k=0;k<bins;k++){
            phase[k]+=2*Math.PI*hop/size*(mapped[k]>1e-12?weightedFrequency[k]/mapped[k]:k);phase[k]=Math.IEEEremainder(phase[k],2*Math.PI);
            // At unity mapping retain phase; formant-only EQ must not smear timing.
            double angle=Math.abs(ratio-1)<1e-12?Math.atan2(dryI[k],dryR[k]):phase[k];
            real[k]=dryR[k]*(1-mix)+mapped[k]*Math.cos(angle)*mix;imag[k]=dryI[k]*(1-mix)+mapped[k]*Math.sin(angle)*mix;
        }
    }
    private static double interpolate(double[] v,double at){at=Math.max(0,Math.min(v.length-1,at));int i=(int)at;return i==v.length-1?v[i]:v[i]+(v[i+1]-v[i])*(at-i);}
}
