package com.reality.core.creator.media;

import java.util.*;

/** Immutable, data-only DSP description. Null at the action level means no takeover;
 * an empty chain explicitly restores unprocessed audio at that priority. */
public record AudioEffectChain(int version, List<Effect> effects) {
    public static final int MAX_EFFECTS = 16;
    public static final AudioEffectChain EMPTY = new AudioEffectChain(1, List.of());
    public AudioEffectChain {
        if ((version < 1 || version > 3) || effects == null || effects.size() > (version == 1 ? 8 : MAX_EFFECTS))
            throw new IllegalArgumentException("音效版本无效，或超过效果数量限制");
        effects = List.copyOf(effects);
        for (var effect : effects) if (Math.max(AudioEffectTypes.requiredVersion(effect.type()),effect.automation().isEmpty()?1:3) > version)
            throw new IllegalArgumentException("音效链版本不支持这些功能");
        if(effects.stream().filter(e->e.type().equals("convolution")).count()>1)throw new IllegalArgumentException("每条链最多一个 IR 卷积");
        if(effects.stream().filter(e->Set.of("spectral_voice","spectral_denoise","dereverb").contains(e.type())).count()>3)throw new IllegalArgumentException("每条链最多三段频谱处理");
        if(effects.stream().flatMap(e->e.automation().values().stream()).mapToInt(List::size).sum()>64)throw new IllegalArgumentException("每条链最多 64 个关键帧");
        if (effects.stream().filter(e -> e.type().equals("reverb")).count() > 2)
            throw new IllegalArgumentException("每条音效链最多 2 个混响");
        double delay = effects.stream().filter(e -> e.type().equals("echo"))
                .mapToDouble(e -> e.parameters().get("delayMs")).sum();
        if (delay > 1000) throw new IllegalArgumentException("单条音效链的回声延迟合计不能超过 1000 毫秒");
    }

    public record Effect(String type, Map<String, Double> parameters,AudioImpulse impulse,Map<String,List<AudioAutomation.Point>> automation) {
        public Effect(String type,Map<String,Double> parameters){this(type,parameters,null,Map.of());}
        public Effect {
            if (type == null || parameters == null) throw new IllegalArgumentException("语音音效缺少类型或参数");
            parameters = AudioEffectTypes.normalize(type, parameters);
            if(type.equals("convolution")){if(impulse==null)impulse=AudioImpulse.identity();}
            else if(impulse!=null)throw new IllegalArgumentException("只有卷积效果接受 IR");
            automation=AudioAutomation.validate(type,automation);
        }
    }
}
