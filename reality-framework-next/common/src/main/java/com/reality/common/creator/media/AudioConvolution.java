package com.reality.common.creator.media;

import com.reality.common.creator.media.dsp.AudioFft;
import com.reality.core.creator.media.AudioEffectChain;
import java.util.*;

/** Uniform partitioned FFT overlap-add: arbitrary finite user IR, bounded memory,
 * one 512-frame scheduling delay. No per-sample O(IR length) convolution. */
final class AudioConvolution implements AudioStage {
    private static final int BLOCK=512,SIZE=BLOCK*2;
    private final AudioFft fft=new AudioFft(SIZE);
    private final double[][] irR,irI,historyR,historyI;
    private final double[] input=new double[BLOCK],output=new double[BLOCK],overlap=new double[BLOCK],sumR=new double[SIZE],sumI=new double[SIZE],dry=new double[BLOCK],pre;
    private final double mix;private int at,head,preAt;
    AudioConvolution(AudioEffectChain.Effect effect,double rate){
        var p=effect.parameters();var ir=effect.impulse();byte[] bytes=Base64.getDecoder().decode(ir.pcm16());
        double[] source=new double[bytes.length/2];double energy=0;
        for(int i=0;i<source.length;i++){source[i]=(short)((bytes[2*i]&255)|(bytes[2*i+1]<<8))/32768d;energy+=source[i]*source[i];}
        double gain=p.get("normalize")==1&&energy>1e-15?1/Math.sqrt(energy):1;
        int frames=source.length==1?1:Math.max(1,(int)Math.ceil(source.length*rate/ir.sampleRate()));
        int count=(frames+BLOCK-1)/BLOCK;irR=new double[count][SIZE];irI=new double[count][SIZE];historyR=new double[count][SIZE];historyI=new double[count][SIZE];
        for(int i=0;i<frames;i++){
            double pos=i*ir.sampleRate()/rate;int lower=Math.min(source.length-1,(int)pos);double value=source[lower];
            if(lower+1<source.length)value+=(source[lower+1]-value)*(pos-lower);
            irR[i/BLOCK][i%BLOCK]=value*gain*(source.length==1?1:ir.sampleRate()/rate);
        }
        for(int i=0;i<count;i++)fft.forward(irR[i],irI[i]);
        mix=p.get("mix");pre=new double[(int)Math.round(rate*p.get("preDelayMs")/1000)];
    }
    public int latencyFrames(){return BLOCK;}
    public double apply(double sample){
        double result=output[at]*mix+dry[at]*(1-mix);dry[at]=sample;
        double value=sample;if(pre.length>0){value=pre[preAt];pre[preAt]=sample;if(++preAt==pre.length)preAt=0;}
        input[at]=value;
        if(++at==BLOCK){
            at=0;Arrays.fill(historyR[head],0);Arrays.fill(historyI[head],0);System.arraycopy(input,0,historyR[head],0,BLOCK);fft.forward(historyR[head],historyI[head]);
            Arrays.fill(sumR,0);Arrays.fill(sumI,0);
            for(int p=0;p<irR.length;p++){
                int h=(head-p+irR.length)%irR.length;
                for(int i=0;i<SIZE;i++){sumR[i]+=historyR[h][i]*irR[p][i]-historyI[h][i]*irI[p][i];sumI[i]+=historyR[h][i]*irI[p][i]+historyI[h][i]*irR[p][i];}
            }
            fft.inverse(sumR,sumI);
            for(int i=0;i<BLOCK;i++){output[i]=sumR[i]+overlap[i];overlap[i]=sumR[i+BLOCK];}
            head=(head+1)%irR.length;
        }
        return result;
    }
}
