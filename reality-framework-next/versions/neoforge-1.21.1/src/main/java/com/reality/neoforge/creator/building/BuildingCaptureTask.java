package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingCaptureBuffer;
import com.reality.common.creator.building.BuildingScene;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import net.minecraft.core.SectionPos;
import com.reality.core.rule.model.RuleSet;

/** A server-thread scan stages immutable card data. The service commits only after all scans finish. */
final class BuildingCaptureTask {
    record Scan(String card, boolean empty, boolean replace, boolean baseline) {}
    @FunctionalInterface interface Finish { String finish(BuildingScene.Recording data) throws Exception; }

    final UUID player;
    final String scene, dimension;
    final long expected;
    final boolean creativeRequired;
    final Finish finish;
    final long total, totalSections;
    private long completedScanSections;
    long visited;
    long scanNanos, packedSections, copiedPackedSections;
    BuildingScene.Recording data;
    private final List<Scan> scans;
    private final Map<BlockState, BuildingScene.Cell> palette = new IdentityHashMap<>();
    private final BuildingScene.Cell air = new BuildingScene.Cell("minecraft:air");
    private int scanIndex;
    private long completedBytes;
    private RuleSet captureRules;
    private Set<SectionPos> instanceSections = Set.of();
    private BuildingCaptureBuffer buffer;

    BuildingCaptureTask(ServerPlayer player, BuildingScene.Recording data, long expected, List<Scan> scans,
                        Finish finish, boolean creativeRequired) {
        this.player = player.getUUID();
        this.scene = data.config().id();
        this.dimension = data.config().dimension();
        this.data = data;
        this.expected = expected;
        this.scans = List.copyOf(scans);
        this.finish = finish;
        this.creativeRequired = creativeRequired;
        long size = 0, sections = 0;
        for (var scan : scans) {
            var box = data.config().boxFor(scan.card());
            long volume = box.volume();
            sections += Math.min(Long.MAX_VALUE - sections, box.sectionCount());
            size = Long.MAX_VALUE - size < volume ? Long.MAX_VALUE : size + volume;
        }
        total = size;
        totalSections = sections;
    }

    long completedSections() { return completedScanSections + (buffer == null ? 0 : buffer.completedSections()); }

    String commit() throws Exception {
        return finish.finish(data) + " · " + completedSections() + " / " + totalSections + " 切片";
    }

    boolean advance(ServerPlayer player, int budget, long deadline, Collection<BuildingCaptureTask> active, long byteLimit) {
        var rules = BuildingSceneService.publishedBuildingRules();
        // Only the immutable rule directory survives a yield. Chunks, native backing ownership and tag decisions remain turn-local.
        if (rules != captureRules) {
            instanceSections = BuildingWorldCaptureReader.instanceSections(player.serverLevel(), rules);
            captureRules = rules;
        }
        var reader = new BuildingWorldCaptureReader(player, data.config().flow() == null, state ->
                palette.computeIfAbsent(state, s -> new BuildingScene.Cell(BlockStateParser.serialize(s))), rules, instanceSections);
        boolean checkTime = false;
        while (scanIndex < scans.size() && budget > 0) {
            if (checkTime && System.nanoTime() >= deadline) break;
            var scan = scans.get(scanIndex);
            if (buffer == null) buffer = new BuildingCaptureBuffer(data.config().boxFor(scan.card()));
            var existing = scan.baseline() ? data.original()
                    : scan.card().equals("base") ? data.base() : data.states().getOrDefault(scan.card(), Map.of());
            int bulk = 0;
            if (buffer.atSectionStart()) {
                int saved = scan.replace() ? 0 : buffer.existingInSection(existing);
                if (saved == 4096) bulk = buffer.acceptUniform(null, null);
                else if (saved == 0) bulk = reader.takeSection(buffer, scan.empty() ? air : null);
            }
            if (bulk > 0) visited += bulk;
            else {
                var point = buffer.position();
                BuildingScene.Cell cell = null;
                if (scan.replace() || !existing.containsKey(point.key())) cell = reader.read(point);
                buffer.accept(cell, cell != null && scan.empty() ? air : cell);
                visited++;
            }
            // A bulk operation is one unit of work; its real cost is still charged to the shared deadline.
            budget--;
            checkTime = bulk > 0 || (visited & 63) == 0;
            if (checkTime || buffer.complete()) {
                long staged = retainedBytes();
                for (var other : active) if (other != this) staged += other.retainedBytes();
                if (staged > byteLimit) throw new IllegalStateException("建筑导入暂存内存不足，请等待其他导入结束或分次导入；原卡片未改变");
            }
            if (buffer.complete()) {
                completedBytes += buffer.retainedBytes();
                completedScanSections += buffer.completedSections();
                packedSections += buffer.packedSections();
                copiedPackedSections += buffer.copiedPackedSections();
                data = buffer.finish(data, scan.card()).markInitialized(scan.card());
                buffer = null;
                scanIndex++;
            }
        }
        return scanIndex == scans.size();
    }

    private long retainedBytes() {
        return completedBytes + (buffer == null ? 0 : buffer.retainedBytes());
    }
}
