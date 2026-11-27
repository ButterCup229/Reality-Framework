package com.reality.common.creator.media.dsp;

/** Mono Java adaptation of nara_wpe.wpe.OnlineWPE (MIT).
 * Copyright (c) 2018 Communications Engineering Group, Paderborn University.
 * Full notice: META-INF/licenses/Nara-WPE-MIT.txt.
 * Changes: fixed mono dimensions, reusable primitive arrays, silence and finite-state guards.
 * The delayed complex prediction / Kalman gain / inverse covariance recurrence is retained. */
public final class OnlineWpe {
    private final int bins,taps,length;
    private final double alpha;
    private final double[][] historyR,historyI,pR,pI,gR,gI;
    private final double[] power,xR,xI,nR,nI,rowR,rowI,kR,kI;
    private int head;
    public OnlineWpe(int bins,int taps,int delay,double alpha){
        if(bins<1||bins>2049||taps<2||taps>8||delay<1||delay>8||!Double.isFinite(alpha)||alpha<.9||alpha>.9999)throw new IllegalArgumentException("WPE dimensions");
        this.bins=bins;this.taps=taps;this.alpha=alpha;length=taps+delay+1;
        historyR=new double[length][bins];historyI=new double[length][bins];pR=new double[bins][taps*taps];pI=new double[bins][taps*taps];gR=new double[bins][taps];gI=new double[bins][taps];power=new double[bins];
        xR=new double[taps];xI=new double[taps];nR=new double[taps];nI=new double[taps];rowR=new double[taps];rowI=new double[taps];kR=new double[taps];kI=new double[taps];
        for(int f=0;f<bins;f++)reset(f);
    }
    private void reset(int f){java.util.Arrays.fill(pR[f],0);java.util.Arrays.fill(pI[f],0);java.util.Arrays.fill(gR[f],0);java.util.Arrays.fill(gI[f],0);for(int i=0;i<taps;i++)pR[f][i*taps+i]=1;}
    public void process(double[] real,double[] imag,double strength){
        if(real.length<bins||imag.length<bins||!Double.isFinite(strength)||strength<0||strength>1)throw new IllegalArgumentException("WPE frame");
        double maxPower=0;
        for(int f=0;f<bins;f++){
            double sum=real[f]*real[f]+imag[f]*imag[f];
            for(int t=1;t<length;t++){int h=(head+t)%length;sum+=historyR[h][f]*historyR[h][f]+historyI[h][f]*historyI[h][f];}
            power[f]=sum/length;maxPower=Math.max(maxPower,power[f]);
        }
        for(int f=0;f<bins;f++){
            for(int i=0;i<taps;i++){int h=(head+i)%length;xR[i]=historyR[h][f];xI[i]=historyI[h][f];}
            double observedR=real[f],observedI=imag[f],predR=observedR,predI=observedI;
            for(int i=0;i<taps;i++){predR-=gR[f][i]*xR[i]+gI[f][i]*xI[i];predI-=gR[f][i]*xI[i]-gI[f][i]*xR[i];}
            historyR[head][f]=observedR;historyI[head][f]=observedI;
            if(power[f]<1e-18)continue; // Do not inflate inverse covariance during digital silence.
            if(!Double.isFinite(predR)||!Double.isFinite(predI)||Math.hypot(predR,predI)>8*(Math.hypot(observedR,observedI)+Math.sqrt(power[f]))){reset(f);continue;}
            for(int i=0;i<taps;i++){
                nR[i]=nI[i]=rowR[i]=rowI[i]=0;
                for(int j=0;j<taps;j++){
                    int a=i*taps+j,b=j*taps+i;
                    nR[i]+=pR[f][a]*xR[j]-pI[f][a]*xI[j];nI[i]+=pR[f][a]*xI[j]+pI[f][a]*xR[j];
                    rowR[i]+=xR[j]*pR[f][b]+xI[j]*pI[f][b];rowI[i]+=xR[j]*pI[f][b]-xI[j]*pR[f][b];
                }
            }
            double denominator=alpha*power[f];for(int i=0;i<taps;i++)denominator+=xR[i]*nR[i]+xI[i]*nI[i];
            denominator=Math.max(Math.max(maxPower*1e-10,1e-18),denominator);
            for(int i=0;i<taps;i++){kR[i]=nR[i]/denominator;kI[i]=nI[i]/denominator;}
            boolean valid=true;
            for(int i=0;i<taps;i++)for(int j=0;j<taps;j++){
                int at=i*taps+j;pR[f][at]=(pR[f][at]-kR[i]*rowR[j]+kI[i]*rowI[j])/alpha;pI[f][at]=(pI[f][at]-kR[i]*rowI[j]-kI[i]*rowR[j])/alpha;
                valid&=Double.isFinite(pR[f][at])&&Double.isFinite(pI[f][at])&&Math.abs(pR[f][at])<1e12&&Math.abs(pI[f][at])<1e12;
            }
            for(int i=0;i<taps;i++){gR[f][i]+=kR[i]*predR+kI[i]*predI;gI[f][i]+=kI[i]*predR-kR[i]*predI;}
            if(!valid){reset(f);continue;}
            real[f]=observedR+(predR-observedR)*strength;imag[f]=observedI+(predI-observedI)*strength;
        }
        head=(head+1)%length;
    }
}
