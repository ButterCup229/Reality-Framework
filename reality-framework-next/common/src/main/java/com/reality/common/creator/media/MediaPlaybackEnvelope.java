package com.reality.common.creator.media;

/** One fade-in per play, not per BGM loop. A finite track fades before its natural end. */
public final class MediaPlaybackEnvelope {
    public static double gain(double lifetime,double position,double duration,boolean loop,double fadeIn,double fadeOut){
        double in=fadeIn<=0?1:Math.min(1,Math.max(0,lifetime/fadeIn));
        double out=loop||fadeOut<=0?1:Math.min(1,Math.max(0,(duration-position)/fadeOut));
        return Math.min(in,out);
    }
    public static long pcmOffset(double seconds,long audioLength,int rate){
        if(!Double.isFinite(seconds)||seconds<=0)return 0;
        return Math.min(audioLength&~1L,(long)(seconds*rate)*2)&~1L;
    }
    private MediaPlaybackEnvelope(){}
}
