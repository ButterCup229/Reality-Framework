package com.reality.neoforge.client.state;

import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Conflict resolution is presentation-only; a tied conflict cannot fall through to a weaker rule. */
public final class PlayerViewSelection {
    private PlayerViewSelection() {}

    public static Map<String, Entry> select(List<Entry> entries, Predicate<Entry> eligible) {
        var best = new LinkedHashMap<String, Entry>();
        var conflicts = new HashSet<String>();
        for (var candidate : entries) {
            if (!eligible.test(candidate)) continue;
            var previous = best.get(candidate.key());
            if (previous == null || candidate.priority() > previous.priority()) {
                best.put(candidate.key(), candidate);
                conflicts.remove(candidate.key());
            } else if (candidate.priority() == previous.priority() && !sameResult(candidate, previous)) {
                conflicts.add(candidate.key());
            }
        }
        conflicts.forEach(best::remove);
        return Map.copyOf(best);
    }

    private static boolean sameResult(Entry a, Entry b) {
        if (a.enabled() != b.enabled()) return false;
        if (!a.enabled()) return true;
        if (a.kind().equals("skin")) return java.util.Objects.equals(a.skinSource(), b.skinSource())&&java.util.Objects.equals(a.skinAsset(),b.skinAsset())&&java.util.Objects.equals(a.skinModel(),b.skinModel())&&java.util.Objects.equals(a.ysm(),b.ysm())&&java.util.Objects.equals(a.skinPlayer(),b.skinPlayer());
        if (a.color() != b.color()) return false;
        return a.kind().equals("glow") || a.label().equals(b.label()) && Double.compare(a.value(), b.value()) == 0;
    }
}
