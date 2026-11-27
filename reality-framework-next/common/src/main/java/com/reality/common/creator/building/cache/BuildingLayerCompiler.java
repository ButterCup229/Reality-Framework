package com.reality.common.creator.building.cache;

import com.reality.common.diagnostics.PipelineMetrics;
import com.reality.common.creator.building.BuildingScene;
import java.io.IOException;
import java.util.*;

/** Runs on immutable recording slices only, never on a live Minecraft world. */
public final class BuildingLayerCompiler {
    public record Content(String hash, byte[] bytes) {
        public Content { bytes = bytes.clone(); }
        @Override public byte[] bytes() { return bytes.clone(); }
        public int size() { return bytes.length; }
    }
    public record Compiled(BuildingSectionManifest manifest, List<Content> contents, BitSet coverage, Set<String> palette) {
        public Compiled { contents = List.copyOf(contents); coverage = (BitSet) coverage.clone(); palette = Set.copyOf(palette); }
        @Override public BitSet coverage() { return (BitSet) coverage.clone(); }
        public long estimatedBytes() { return 1024L + contents.stream().mapToLong(c -> 128L + c.size() * 2L).sum() + palette.stream().mapToLong(s -> 128L + s.length() * 2L).sum(); }
    }
    private BuildingLayerCompiler() {}

    // 输入是按优先级排列的不可变切片，可以后台计算；不能在这里访问活动世界或功能方块数据。
    // managed 位表示被覆盖的坐标，显式空气同样占位；不能把空气当“缺失”再透出低层建筑。
    public static Compiled compile(List<BuildingScene.ProjectionSlice> sources) throws IOException {
        try (var metric = PipelineMetrics.begin(PipelineMetrics.Stage.LAYER_COMPILE)) {
        if (sources.isEmpty() || sources.size() > BuildingSectionManifest.MAX_LAYERS) throw new IOException("Invalid layer count");
        if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled manifest");
        var prepared=sources.getFirst().prepared();
        if(prepared!=null)return prepared;
        var occupied = new BitSet(4096); var blobs = new ArrayList<BuildingCacheBlob>();
        var contents = new ArrayList<Content>(); var palette = new HashSet<String>();
        for (var source : sources) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled manifest");
            var names = new String[4096]; var managed = new BitSet(4096);
            source.visit((pos, cell) -> {
                int index = ((pos.x() & 15) << 8) | ((pos.z() & 15) << 4) | (pos.y() & 15);
                // Do not disclose hidden lower-priority cells, even though their card is selected.
                if (!occupied.get(index)) { names[index] = cell.block(); managed.set(index); occupied.set(index); palette.add(cell.block()); }
            });
            if (managed.isEmpty()) continue;
            if (palette.size() > 256) throw new IOException("Complex palette uses native synchronization");
            var blob = new BuildingCacheBlob(names, managed); var packed = blob.encode();
            blobs.add(blob); contents.add(new Content(BuildingCacheBlob.hash(packed), packed));
        }
        if (blobs.isEmpty()) throw new IOException("Empty projection");
        String resultHash;
        if (blobs.size() == 1) {
            // Single layer composition is mathematically identical to the layer itself.
            // Eliminates redundant compose() allocation, re-encoding and re-hashing.
            resultHash = contents.getFirst().hash();
        } else {
            var result = BuildingSectionManifest.compose(blobs).encode();
            resultHash = BuildingCacheBlob.hash(result);
        }
        var compiled = new Compiled(new BuildingSectionManifest(resultHash, contents.stream().map(Content::hash).toList()), contents, occupied, palette);
        if (PipelineMetrics.ENABLED) metric.units(sources.size()).bytes(contents.stream().mapToLong(Content::size).sum());
        return compiled;
        }
    }
}
