package com.reality.neoforge.client.refresh;

import net.minecraft.core.SectionPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Bounded look-ahead rather than sorting the entire dirty set each tick. One oldest
 * entry per batch guarantees progress when nearby edits arrive continuously.
 * Caller owns membership/removal; duplicate notifications never move an entry.
 */
final class SectionRefreshOrder {
    static final int LOOK_AHEAD = 128;

    private SectionRefreshOrder() {}

    record View(double x, double y, double z, Predicate<SectionPos> visibility) {
        View(double x, double y, double z) { this(x, y, z, null); }

        View {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Non-finite camera position");
            }
        }

        double distanceSquared(SectionPos section) {
            // SectionPos coordinates are section indices, NOT world block positions.
            double dx = section.x() * 16.0 + 8 - x;
            double dy = section.y() * 16.0 + 8 - y;
            double dz = section.z() * 16.0 + 8 - z;
            return dx * dx + dy * dy + dz * dz;
        }

        boolean hasVisibility() { return visibility != null; }

        boolean visible(SectionPos section) {
            // The camera's section must stay foreground even at the near clipping plane.
            double minX = section.x() * 16.0, minY = section.y() * 16.0, minZ = section.z() * 16.0;
            return (x >= minX && x < minX + 16 && y >= minY && y < minY + 16 && z >= minZ && z < minZ + 16)
                    || (visibility != null && visibility.test(section));
        }
    }

    static List<SectionPos> select(Collection<SectionPos> queued, Set<SectionPos> waitingForMesh,
                                   int budget, View view, boolean oldestFirst) {
        return select(queued, waitingForMesh, budget, budget, view, oldestFirst);
    }

    private record Candidate(SectionPos section, boolean waiting, boolean foreground, double distance) {}

    static List<SectionPos> select(Collection<SectionPos> queued, Set<SectionPos> waitingForMesh,
                                   int budget, int backgroundBudget, View view, boolean oldestFirst) {
        if (budget <= 0 || queued.isEmpty()) return List.of();
        int count = Math.min(budget, LOOK_AHEAD);
        // Unknown visibility uses the old schedule, not an assumption that everything is offscreen.
        int backgroundLimit = view.hasVisibility() ? Math.min(count, Math.max(1, backgroundBudget)) : count;
        var window = new ArrayList<Candidate>(LOOK_AHEAD);
        var iterator = queued.iterator();
        while (iterator.hasNext() && window.size() < LOOK_AHEAD) {
            var section = iterator.next();
            boolean waiting = waitingForMesh.contains(section);
            // Evaluate visibility once per candidate, never repeatedly inside the comparator.
            window.add(new Candidate(section, waiting,
                    !waiting && view.hasVisibility() && view.visible(section), view.distanceSquared(section)));
        }
        var selected = new LinkedHashSet<SectionPos>();
        int background = 0;
        // Every fourth single-slot batch, or one slot in every larger batch, is FIFO.
        if (oldestFirst || count > 1) {
            var oldest = window.getFirst();
            selected.add(oldest.section());
            if (!oldest.foreground()) background++;
        }
        // Poll first-build waiters via the fairness slot. Do not let an unfinished
        // near section consume every priority slot and starve ready far sections.
        window.sort(Comparator.comparing(Candidate::waiting)
                .thenComparing(candidate -> !candidate.foreground())
                .thenComparingDouble(Candidate::distance));
        for (var candidate : window) {
            if (selected.size() >= count) break;
            if (selected.contains(candidate.section())) continue;
            if (!candidate.foreground() && background >= backgroundLimit) continue;
            selected.add(candidate.section());
            if (!candidate.foreground()) background++;
        }
        return List.copyOf(selected);
    }
}
