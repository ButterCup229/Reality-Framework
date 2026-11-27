/* 
 * Free FFT and convolution (Java)
 * 
 * Copyright (c) 2020 Project Nayuki. (MIT License)
 * https://www.nayuki.io/page/free-small-fft-in-multiple-languages
 * 
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to
 * use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
 * the Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 * - The above copyright notice and this permission notice shall be included in
 *   all copies or substantial portions of the Software.
 * - The Software is provided "as is", without warranty of any kind, express or
 *   implied, including but not limited to the warranties of merchantability,
 *   fitness for a particular purpose and noninfringement. In no event shall the
 *   authors or copyright holders be liable for any claim, damages or other
 *   liability, whether in an action of contract, tort or otherwise, arising from,
 *   out of or in connection with the Software or the use or other dealings in the
 *   Software.
 */


package com.reality.common.creator.media.dsp;

/** Adapted from Project Nayuki's radix-2 FFT (MIT): fixed-size reusable tables,
 * no callback allocation, normalized inverse; Bluestein/convolution helpers removed. */
public final class AudioFft {
    private final int n,levels;
    private final double[] cosTable,sinTable;
    public AudioFft(int n){
        if(n<2||n>16384||Integer.bitCount(n)!=1)throw new IllegalArgumentException("FFT size");
        this.n=n;levels=Integer.numberOfTrailingZeros(n);
        cosTable=new double[n/2];sinTable=new double[n/2];
        for(int i=0;i<n/2;i++){cosTable[i]=Math.cos(2*Math.PI*i/n);sinTable[i]=Math.sin(2*Math.PI*i/n);}
    }
    public void forward(double[] real,double[] imag){
        if(real.length!=n||imag.length!=n)throw new IllegalArgumentException("FFT lengths");
        for(int i=0;i<n;i++){
            int j=Integer.reverse(i) >>> (32-levels);
            if(j>i){double t=real[i];real[i]=real[j];real[j]=t;t=imag[i];imag[i]=imag[j];imag[j]=t;}
        }
        for(int size=2;size<=n;size*=2){
            int half=size/2,step=n/size;
            for(int i=0;i<n;i+=size)for(int j=i,k=0;j<i+half;j++,k+=step){
                int l=j+half;double tr=real[l]*cosTable[k]+imag[l]*sinTable[k];
                double ti=-real[l]*sinTable[k]+imag[l]*cosTable[k];
                real[l]=real[j]-tr;imag[l]=imag[j]-ti;real[j]+=tr;imag[j]+=ti;
            }
        }
    }
    public void inverse(double[] real,double[] imag){
        forward(imag,real);
        for(int i=0;i<n;i++){real[i]/=n;imag[i]/=n;}
    }
}

