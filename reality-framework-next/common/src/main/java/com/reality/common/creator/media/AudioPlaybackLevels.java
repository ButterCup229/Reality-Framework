package com.reality.common.creator.media;

/** Bounded 20 ms RMS bins, filled by the decoder and queried by the playback owner.
 * Future decoded samples never publish a live level. No PCM is retained. */
public final class AudioPlaybackLevels {
    private final int binFrames;
    private final float[] levels;
    private long frames;
    private int count;
    private double sum;
    public AudioPlaybackLevels(int rate,double seconds){
        if(rate<8000||rate>192000||!Double.isFinite(seconds)||seconds<0||seconds>181)throw new IllegalArgumentException("Invalid level bounds");
        binFrames=Math.max(1,rate/50);levels=new float[(int)Math.ceil(seconds*rate/binFrames)+1];
    }
    public synchronized void append(byte[] pcm){
        if((pcm.length&1)!=0)throw new IllegalArgumentException("Incomplete PCM16");
        for(int i=0;i<pcm.length;i+=2){double s=(short)((pcm[i]&255)|(pcm[i+1]<<8))/32768d;sum+=s*s;count++;
            int bin=(int)(frames++/binFrames);
            if(count==binFrames){if(bin<levels.length)levels[bin]=(float)Math.sqrt(sum/count);count=0;sum=0;}
        }
        int bin=(int)(frames/binFrames);if(count>0&&bin<levels.length)levels[bin]=(float)Math.sqrt(sum/count);
    }
    public synchronized double at(double seconds){
        if(!Double.isFinite(seconds)||seconds<0)return 0;
        int bin=(int)(seconds*50);return bin>=levels.length||bin*binFrames>=frames?0:levels[bin];
    }
}
