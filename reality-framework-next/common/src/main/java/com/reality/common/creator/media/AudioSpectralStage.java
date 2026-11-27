package com.reality.common.creator.media;

import com.reality.common.creator.media.dsp.AudioFft;

/** Causal Hann weighted overlap-add. Frames share an exact sample clock across packets.
 * The N-frame delay is explicit; finite playback compensates it, live speech cannot. */
abstract class AudioSpectralStage implements AudioStage {
    protected final int size,hop,bins;
    protected final double rate;
    private final AudioFft fft;
    private final double[] input,output,window;
    protected final double[] real,imag;
    private int cursor,pending;
    AudioSpectralStage(int size,int hop,double rate){
        this.size=size;this.hop=hop;this.rate=rate;bins=size/2+1;fft=new AudioFft(size);
        input=new double[size];output=new double[size];window=new double[size];real=new double[size];imag=new double[size];
        for(int i=0;i<size;i++)window[i]=.5-.5*Math.cos(2*Math.PI*i/size);
    }
    public final int latencyFrames(){return size;}
    public final double apply(double value){
        double result=output[cursor];output[cursor]=0;input[cursor]=value;cursor=(cursor+1)%size;
        if(++pending==hop){
            pending=0;
            for(int i=0;i<size;i++){real[i]=input[(cursor+i)%size]*window[i];imag[i]=0;}
            fft.forward(real,imag);spectrum();imag[0]=0;imag[size/2]=0;
            for(int i=1;i<size/2;i++){real[size-i]=real[i];imag[size-i]=-imag[i];}
            fft.inverse(real,imag);double scale=8d*hop/(3*size);
            for(int i=0;i<size;i++)output[(cursor+i)%size]+=real[i]*window[i]*scale;
        }
        return result;
    }
    protected abstract void spectrum();
}
