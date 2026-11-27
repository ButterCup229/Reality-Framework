package com.reality.common.creator.media;

import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.LongSupplier;

/** Client-local level telemetry only; no samples, disk, network or forced microphone capture.
 * Publishers must have passed the existing send/receive permission and gain checks. */
public final class AudioSidechainBus {
    public static final int MICROPHONE=1,VOICE_RECEIVE=2,MEDIA=3;
    private record Level(long time,double peak){}
    private final AtomicReferenceArray<Level> levels=new AtomicReferenceArray<>(4);
    private final LongSupplier clock;
    public AudioSidechainBus(){this(System::nanoTime);}
    public AudioSidechainBus(LongSupplier clock){this.clock=java.util.Objects.requireNonNull(clock);}
    public void publish(int source,short[] permittedAudio){
        if(source<1||source>3)throw new IllegalArgumentException("sidechain source");
        double sum=0;for(short s:permittedAudio)sum+=(double)s*s;
        double rms=permittedAudio.length==0?0:Math.sqrt(sum/permittedAudio.length)/32768;
        long now=clock.getAsLong();double value=rms;
        levels.updateAndGet(source,old->new Level(now,old!=null&&now-old.time()<50_000_000?Math.max(old.peak(),value):value));
    }
    public double level(int source){if(source<1||source>3)return 0;var value=levels.get(source);return value==null||clock.getAsLong()-value.time()>200_000_000?0:value.peak();}
    /** The media playback owner publishes one aggregate level, including explicit silence. */
    public void mediaLevel(double rms){levels.set(MEDIA,new Level(clock.getAsLong(),Double.isFinite(rms)?Math.max(0,Math.min(1,rms)):0));}
    public void clear(){for(int i=1;i<=3;i++)levels.set(i,null);}
}
