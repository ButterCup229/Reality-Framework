package com.reality.neoforge.client.refresh;

import net.minecraft.core.SectionPos;

import java.util.ArrayList;
import java.util.Collection;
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

    record View(double x, double y, double z, Predicate<SectionPos> visibility,
                com.reality.neoforge.creator.building.BuildingUpdateOrder order,java.util.function.ToIntFunction<SectionPos> priority) {
        View(double x, double y, double z) { this(x, y, z, null); }
        View(double x,double y,double z,Predicate<SectionPos> visibility){this(x,y,z,visibility,com.reality.neoforge.creator.building.BuildingUpdateOrder.NEAR_FIRST,s->0);}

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

    // 仅在有界候选窗口内按可见性／距离挑选，保留 FIFO 名额让持续新增近处工作时远处仍能完成。
    // 这里选择刷新任务，不直接构建模型或等待 GPU；调用者持有队列并负责移除。
    private record Candidate(SectionPos section, boolean waiting, boolean foreground, double distance,int priority) {}
    private record Ranked(Candidate oldest, List<Candidate> rows) {}

    static List<SectionPos> select(Collection<SectionPos> queued, Set<SectionPos> waitingForMesh,
                                   int budget, int backgroundBudget, View view, boolean oldestFirst) {
        if (budget <= 0 || queued.isEmpty()) return List.of();
        return List.copyOf(limited(rank(queued, waitingForMesh, view), budget, backgroundBudget, view, oldestFirst));
    }

    private static Ranked rank(Collection<SectionPos> queued, Set<SectionPos> waitingForMesh, View view) {
        var window = new ArrayList<Candidate>(LOOK_AHEAD);
        var iterator = queued.iterator();
        while (iterator.hasNext() && window.size() < LOOK_AHEAD) {
            var section = iterator.next();
            boolean waiting = waitingForMesh.contains(section);
            // Evaluate visibility once per candidate, never repeatedly inside the comparator.
            window.add(new Candidate(section, waiting,
                    !waiting && view.hasVisibility() && view.visible(section), view.distanceSquared(section),view.priority().applyAsInt(section)));
        }
        var oldest = window.getFirst();
        window.sort((a,b) -> {
            int order = Boolean.compare(a.waiting(), b.waiting());
            if (order == 0) order = Integer.compare(a.priority(), b.priority());
            if (order == 0) order = Boolean.compare(b.foreground(), a.foreground());
            return order != 0 ? order : view.order().compareDistances(a.section(),a.distance(),b.section(),b.distance());
        });
        return new Ranked(oldest, window);
    }

    private static Set<SectionPos> limited(Ranked ranked, int budget, int backgroundBudget, View view, boolean oldestFirst) {
        if (budget <= 0) return Set.of();
        int count = Math.min(budget, LOOK_AHEAD);
        int backgroundLimit = view.hasVisibility() ? Math.min(count, Math.max(1, backgroundBudget)) : count;
        var selected = new LinkedHashSet<SectionPos>();
        int background = 0;
        // Every fourth single-slot batch, or one slot in every larger batch, is FIFO.
        if (oldestFirst || count > 1) {
            var oldest = ranked.oldest();
            selected.add(oldest.section());
            if (!oldest.foreground()) background++;
        }
        // Poll first-build waiters via the fairness slot. Do not let an unfinished
        // near section consume every priority slot and starve ready far sections.
        for (var candidate : ranked.rows()) {
            if (selected.size() >= count) break;
            if (selected.contains(candidate.section())) continue;
            if (!candidate.foreground() && background >= backgroundLimit) continue;
            selected.add(candidate.section());
            if (!candidate.foreground()) background++;
        }
        return selected;
    }

    /** The live queue supplies unique candidates. Admitted sections bypass the
     * ordinary quota, retaining the same age, visibility and layer ordering. */
    static List<SectionPos> forDispatch(List<SectionPos> queued, Set<SectionPos> waiting, int budget,
                                        int backgroundBudget, View view, boolean oldestFirst, Set<SectionPos> admitted) {
        if (queued.isEmpty()) return List.of();
        if (view == null) {
            if (queued.size() <= budget) return queued;
            var result = new ArrayList<SectionPos>();
            for (int i=0; i<queued.size(); i++)
                if (i<budget || admitted.contains(queued.get(i))) result.add(queued.get(i));
            return result;
        }
        if (admitted.isEmpty()) return select(queued, waiting, budget, backgroundBudget, view, oldestFirst);
        var ranked = rank(queued, waiting, view);
        int buildingCount = 0;
        for (var row : ranked.rows()) if (admitted.contains(row.section())) buildingCount++;
        if (buildingCount == 0) return List.copyOf(limited(ranked, budget, backgroundBudget, view, oldestFirst));
        boolean allBuilding = buildingCount == ranked.rows().size();
        var ordinary = allBuilding ? Set.<SectionPos>of() : limited(ranked, budget, backgroundBudget, view, oldestFirst);
        var result = new ArrayList<SectionPos>(ranked.rows().size());
        var oldest = ranked.oldest();
        if (allBuilding || admitted.contains(oldest.section()) || ordinary.contains(oldest.section())) result.add(oldest.section());
        for (var row : ranked.rows()) {
            if (row != oldest && (allBuilding || admitted.contains(row.section()) || ordinary.contains(row.section()))) result.add(row.section());
        }
        return result;
    }
}
