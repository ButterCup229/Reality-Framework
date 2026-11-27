package com.reality.common.creator.schema;

import com.reality.core.creator.content.*;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.rule.ExternalRule;

/** Screen animation layouts and SceneEntry cues require readers that preserve their playback semantics. */
public final class AnimationLayoutSchema {
    public static boolean program(CanvasEventProgram p) {
        return p != null && p.nodes().stream().anyMatch(n -> {
            var media = n.effect() == null ? null : n.effect().mediaAction();
            return media != null && (media.animation() != null || media.scene() != null);
        });
    }
    public static boolean block(BlockBlueprint b){return b!=null&&b.events().stream().anyMatch(e->program(e.program()));}
    public static boolean item(ItemBlueprint i){return i!=null&&(i.events().stream().anyMatch(AnimationLayoutSchema::program)||i.placements().values().stream().anyMatch(AnimationLayoutSchema::block));}
    public static boolean entity(EntityBlueprint e){return e!=null&&e.events().stream().anyMatch(n->program(n.program()));}
    public static boolean rule(ExternalRule r){return r!=null&&(item(r.program())||r.eventPrograms().stream().anyMatch(AnimationLayoutSchema::program));}
    private AnimationLayoutSchema(){}
}
