package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.client.render.block.SkyLightGeometry;
import com.reality.neoforge.client.render.block.SkyLightPak;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Use a fresh, native SKY-only solve for the offline bake. Time a later disk read,
 * input proof, remaining native work and actual publication to a separate engine.
 * The receiving engine never supplies its own reference values. */
final class OuterGodSkyPakComparison {
    private record Pass(LevelLightEngine engine, Map<String, Object> times) {}

    private static LevelLightEngine topology(OuterGodSkyOnlyComparison.Inputs input, Set<Long> columns) {
        var engine = new LevelLightEngine(input, false, true);
        var sky = engine.getLayerListener(LightLayer.SKY);
        for (long key : columns) {
            var chunk = input.columns.get(key).chunk();
            for (int i = 0; i < chunk.getSectionsCount(); i++) {
                if (!chunk.getSection(i).hasOnlyAir())
                    sky.updateSectionStatus(SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(i)), false);
            }
        }
        sky.runLightUpdates();
        return engine;
    }

    private static Pass solve(OuterGodSkyOnlyComparison.Inputs input, Set<Long> columns) {
        long start = System.nanoTime();
        var engine = topology(input, columns);
        var sky = engine.getLayerListener(LightLayer.SKY);
        long ready = System.nanoTime();
        for (long key : columns) sky.propagateLightSources(new ChunkPos(key));
        long seeded = System.nanoTime();
        int work = 0;
        do { work += sky.runLightUpdates(); } while (sky.hasLightWork());
        long end = System.nanoTime();
        return new Pass(engine, Map.of("totalMs", ms(end - start), "topologyMs", ms(ready - start),
                "directAndQueueMs", ms(seeded - ready), "nativeDrainMs", ms(end - seeded),
                "nativeInputColumns", columns.size(), "propagationEntries", work));
    }

    private static Map<Long, String> keys(OuterGodSkyOnlyComparison.Inputs input) {
        var result = new HashMap<Long, String>();
        for (var c : input.columns.values())
            result.put(c.chunk().getPos().toLong(), SkyLightGeometry.of(c.chunk(), c.sources()));
        return result;
    }

    private static Set<Long> halo(Set<Long> output) {
        var result = new HashSet<Long>();
        for (long column : output) {
            int x = ChunkPos.getX(column), z = ChunkPos.getZ(column);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                result.add(ChunkPos.asLong(x + dx, z + dz));
        }
        return result;
    }

    private static Pass replay(Path file, String dimension, OuterGodSkyOnlyComparison.Inputs input,
                               List<ChunkPos> targets, int low, int count) throws IOException {
        long start = System.nanoTime();
        var pak = SkyLightPak.read(file, dimension, low, count);
        long loaded = System.nanoTime();
        var current = keys(input);
        var missing = new HashSet<Long>();
        for (var target : targets)
            if (!pak.matches(target.toLong(), current::get)) missing.add(target.toLong());
        long checked = System.nanoTime();
        var fresh = missing.isEmpty() ? null : solve(input, halo(missing));
        long solved = System.nanoTime();
        var receiver = topology(input, input.columns.keySet());
        var listener = receiver.getLayerListener(LightLayer.SKY);
        int mounted = 0;
        for (var cp : targets) {
            receiver.setLightEnabled(cp, true);
            boolean hit = !missing.contains(cp.toLong());
            for (int i = 0; i < count; i++) {
                var at = SectionPos.of(cp, low + i);
                var data = hit ? pak.copy(cp.toLong(), i)
                        : fresh.engine.getLayerListener(LightLayer.SKY).getDataLayerData(at);
                if (data != null) {
                    receiver.queueSectionData(LightLayer.SKY, at, hit ? data : data.copy());
                    if (hit) mounted++;
                }
            }
        }
        do { listener.runLightUpdates(); } while (listener.hasLightWork());
        long end = System.nanoTime();
        var times = new LinkedHashMap<String,Object>();
        times.put("readAndInflateMs", ms(loaded-start)); times.put("verifyMs",ms(checked-loaded));
        times.put("remainingNativeMs",ms(solved-checked)); times.put("installAndPublishMs",ms(end-solved));
        times.put("totalMs",ms(end-start)); times.put("hitColumns",targets.size()-missing.size());
        times.put("liveOutputColumns",missing.size()); times.put("mountedSkyLayers",mounted);
        if (fresh != null) times.put("live",fresh.times);
        return new Pass(receiver, times);
    }

    private static double ms(long nanos) { return nanos / 1e6; }

    static void check(ClientLevel level, BuildingScene.Box box, int trial, Path folder) throws IOException {
        if (trial < 0) return;
        var targets = new ArrayList<ChunkPos>();
        var input = OuterGodSkyOnlyComparison.collect(level, box, targets);
        input.columns.values().forEach(c -> c.sources().fillFrom(c.chunk()));
        var path = folder.resolve("sky-" + trial + ".pak");
        var dimension = level.dimension().location().toString();
        long begin = System.nanoTime();
        var baseline = solve(input, input.columns.keySet());
        int low = baseline.engine.getMinLightSection(), count = baseline.engine.getLightSectionCount();
        var sky = baseline.engine.getLayerListener(LightLayer.SKY);
        SkyLightPak.write(path, dimension, low, count, keys(input), targets, sky);
        double cook = ms(System.nanoTime()-begin);
        var results = new ArrayList<Map<String,Object>>();
        long cells = 0, implicit = 0, mismatches = 0, topology = 0;
        double fastestNative = Double.POSITIVE_INFINITY, slowestReplay = 0;
        for (int round = 0; round < 2; round++) {
            Pass nativePass = null, packed = null;
            for (int step = 0; step < 2; step++) {
                if ((round+step)%2 == 0) {
                    nativePass = solve(input,input.columns.keySet());
                    results.add(Map.of("round",round,"mode","native","times",nativePass.times));
                } else {
                    packed = replay(path,dimension,input,targets,low,count);
                    results.add(Map.of("round",round,"mode","pak","times",packed.times));
                }
            }
            var a = nativePass.engine.getLayerListener(LightLayer.SKY);
            var b = packed.engine.getLayerListener(LightLayer.SKY);
            fastestNative = Math.min(fastestNative, (double) nativePass.times.get("totalMs"));
            slowestReplay = Math.max(slowestReplay, (double) packed.times.get("totalMs"));
            var pos = new BlockPos.MutableBlockPos();
            for (var cp : targets) for (int i = 0; i < count; i++) {
                var at = SectionPos.of(cp, low+i);
                var left = a.getDataLayerData(at); var right = b.getDataLayerData(at);
                if ((left == null) != (right == null)) { topology++; continue; }
                if (left != null) {
                    cells += 4096;
                    mismatches += OuterGodBlockOnlyComparison.differences(left,right);
                } else {
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        pos.set(at.minBlockX()+x,at.minBlockY(),at.minBlockZ()+z);
                        implicit++;
                        if (a.getLightValue(pos) != b.getLightValue(pos)) mismatches++;
                    }
                }
            }
        }
        var record = new LinkedHashMap<String,Object>();
        record.put("targetColumns",targets.size()); record.put("block",false); record.put("placementsDuringTiming",0);
        record.put("cookAndWriteMs",cook); record.put("pakBytes",Files.size(path)); record.put("runs",results);
        record.put("explicitCellsBothRounds",cells); record.put("implicitRaysBothRounds",implicit);
        record.put("differentBrightness",mismatches); record.put("differentTopology",topology);
        if (mismatches == 0 && topology == 0) {
            SkyLightPak.recordTimings(path, fastestNative, slowestReplay);
            record.put("selectedReplay", SkyLightPak.replayWasFaster(path));
        }
        Files.writeString(folder.resolve("sky-pak-only-"+trial+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(record));
        if (mismatches != 0 || topology != 0) throw new AssertionError("Sky PAK reference mismatch " + mismatches + "/" + topology);
    }
}
