package com.reality.common.creator.media;

import com.reality.core.creator.media.*;
import java.util.*;
import java.util.function.IntToDoubleFunction;

/** External ducking is an output gain updated by the playback clock, never by decoder read-ahead.
 * One owner per playing sound. Caller freezes this clock when paused; stop discards the owner. */
public final class AudioMediaDynamics {
    private final AudioStage[] stages;
    private double elapsed,gain=1,controlTime;
    public AudioMediaDynamics(AudioEffectSettings settings,IntToDoubleFunction source,double startSeconds){
        settings.validateMediaStream();
        stages=settings.chain().effects().stream().filter(AudioMediaDynamics::external)
                .map(e->AudioAdvancedDynamics.sidechain(e,1000,source,startSeconds,()->controlTime)).toArray(AudioStage[]::new);
    }
    private static boolean external(AudioEffectChain.Effect e){return e.type().equals("sidechain_compressor")&&e.parameters().get("detector")>0;}
    public static AudioEffectSettings buffered(AudioEffectSettings settings){
        settings.validateMediaStream();
        return new AudioEffectSettings(settings.gain(),settings.pitch(),new AudioEffectChain(settings.chain().version(),settings.chain().effects().stream().filter(e->!external(e)).toList()));
    }
    public double update(double seconds){
        if(stages.length==0)return 1;
        // Clamp catch-up after stalls. A stale level must not consume seconds of CPU time.
        int steps=(int)Math.min(100,Math.max(0,Math.floor(seconds*1000)-Math.floor(elapsed*1000)));elapsed=seconds;
        for(int i=0;i<steps;i++){controlTime=seconds-(steps-1-i)/1000d;gain=1;for(var stage:stages)gain=stage.apply(gain);}
        return gain;
    }
}
