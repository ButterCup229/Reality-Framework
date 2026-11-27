package com.reality.common.creator.effect;

import com.reality.core.creator.trigger.CanvasEventProgram.Effect;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/** The same authored output reached through several paths executes once. */
final class CanvasEffectSelection {
    private CanvasEffectSelection() {}

    static List<Effect> unique(List<Effect> collected) {
        var outputs = new LinkedHashMap<String, Effect>();
        int anonymous = 0;
        for (var effect : collected) {
            String identity = effect.sourceId() == null ? "anonymous:" + anonymous++ : "card:" + effect.sourceId();
            var previous = outputs.get(identity);
            if (previous != null && !sameContent(previous, effect))
                throw new IllegalArgumentException("同一效果卡存在不一致内容");
            if (previous == null || previous.priority() < effect.priority()) outputs.put(identity, effect);
        }
        return List.copyOf(outputs.values());
    }

    private static boolean sameContent(Effect a, Effect b) {
        return a.operation().equals(b.operation()) && a.subject().equals(b.subject())
                && Objects.equals(a.variable(), b.variable()) && Double.compare(a.value(), b.value()) == 0
                && Objects.equals(a.grantSource(), b.grantSource()) && Objects.equals(a.status(), b.status())
                && Objects.equals(a.rotation(), b.rotation()) && Objects.equals(a.nativeStatus(), b.nativeStatus()) && Objects.equals(a.worldAction(), b.worldAction())
                && Objects.equals(a.displayAction(), b.displayAction()) && Objects.equals(a.behaviorAction(), b.behaviorAction())
                && Objects.equals(a.mediaAction(), b.mediaAction()) && Objects.equals(a.recipients(), b.recipients())
                && Objects.equals(a.attributeDuration(), b.attributeDuration())
                && Objects.equals(a.inventoryAction(), b.inventoryAction())
                && a.timingValue() == b.timingValue();
    }
}
