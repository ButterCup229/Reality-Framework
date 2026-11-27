package com.reality.common.creator.media;

import com.reality.core.creator.media.*;
import java.util.*;
import java.util.function.DoubleFunction;

/** One reusable parameter view; callers consume it synchronously and never retain snapshots. */
final class AudioParameterTimeline implements DoubleFunction<Map<String,Double>> {
    private final AudioEffectChain.Effect effect;
    private final Map<String,Double> values;
    private final double offset;
    AudioParameterTimeline(AudioEffectChain.Effect effect){this(effect,0);}
    AudioParameterTimeline(AudioEffectChain.Effect effect,double offset){this.offset=offset;this.effect=effect;values=effect.automation().isEmpty()?effect.parameters():new HashMap<>(effect.parameters());}
    public Map<String,Double> apply(double seconds){effect.automation().forEach((key,points)->values.put(key,AudioAutomation.value(points,seconds+offset)));return values;}
}
