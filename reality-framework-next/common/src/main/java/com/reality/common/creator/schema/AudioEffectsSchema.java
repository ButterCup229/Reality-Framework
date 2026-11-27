package com.reality.common.creator.schema;

import com.reality.core.creator.content.*;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.rule.ExternalRule;

/** A stored DSP overlay is executable policy, including explicit empty-chain restoration.
 * Gate it by format so an older reader cannot silently discard its meaning. */
public final class AudioEffectsSchema {
    public static boolean program(CanvasEventProgram p) {
        return p != null && p.nodes().stream().anyMatch(n -> {
            var media = n.effect() == null ? null : n.effect().mediaAction();
            var voice = media == null ? null : media.voice();
            return media != null && (media.audioEffects() != null || media.gameSound() != null)
                    || voice != null && (voice.inputEffects() != null || voice.outputEffects() != null);
        });
    }
    public static boolean block(BlockBlueprint b){return b!=null&&b.events().stream().anyMatch(e->program(e.program()));}
    public static boolean item(ItemBlueprint i){return i!=null&&(i.events().stream().anyMatch(AudioEffectsSchema::program)||i.placements().values().stream().anyMatch(AudioEffectsSchema::block));}
    public static boolean entity(EntityBlueprint e){return e!=null&&e.events().stream().anyMatch(n->program(n.program()));}
    public static boolean rule(ExternalRule r){return r!=null&&(item(r.program())||r.eventPrograms().stream().anyMatch(AudioEffectsSchema::program));}
    private AudioEffectsSchema(){}
}
