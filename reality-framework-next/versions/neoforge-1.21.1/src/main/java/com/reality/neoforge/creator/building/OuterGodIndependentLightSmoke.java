package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiConsumer;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;

/** Post-presentation audit. Calculate vanilla light from the final blocks and freshly
 * scanned sky entrances, without loading chunks or writing to the live engine. */
public final class OuterGodIndependentLightSmoke {
    private record Point(LightLayer layer, BlockPos pos) {}
    private record Column(LevelChunk chunk,ChunkSkyLightSources sky,Long2ObjectMap<DataLayer> baked,Long2ObjectMap<BlockLightMask> masks,long[] omissions) implements LightChunk {
        public BlockState getBlockState(BlockPos pos) { return chunk.getBlockState(pos); }
        public FluidState getFluidState(BlockPos pos) { return chunk.getFluidState(pos); }
        public BlockEntity getBlockEntity(BlockPos pos) { return chunk.getBlockEntity(pos); }
        public ChunkSkyLightSources getSkyLightSources() { return sky; }
        public int getHeight() { return chunk.getHeight(); }
        public int getMinBuildHeight() { return chunk.getMinBuildHeight(); }
        public void findBlockLightSources(BiConsumer<BlockPos,BlockState> visit) {
            if(baked.isEmpty()&&masks.isEmpty()){chunk.findBlockLightSources(visit);return;}
            var cp=chunk.getPos();var pos=new BlockPos.MutableBlockPos();
            for(int i=0;i<chunk.getSectionsCount();i++){
                int sy=chunk.getSectionYFromSectionIndex(i);
                long key=SectionPos.asLong(cp.x,sy,cp.z);if(baked.containsKey(key))continue;
                var mask=masks.get(key);
                var section=chunk.getSection(i);
                if(!section.maybeHas(s->s.hasDynamicLightEmission()||s.getLightEmission(EmptyBlockGetter.INSTANCE,BlockPos.ZERO)!=0))continue;
                if(omissions!=null&&mask!=null)omissions[0]+=mask.count();
                for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int live=mask==null?65535:mask.liveX(y,z);live!=0;live&=live-1){
                    int x=Integer.numberOfTrailingZeros(live);
                    var state=section.getBlockState(x,y,z);
                    pos.set(cp.getMinBlockX()+x,(sy<<4)+y,cp.getMinBlockZ()+z);
                    if(state.getLightEmission(chunk,pos)!=0)visit.accept(pos,state);
                }
            }
        }
    }

    static void check(ClientLevel level, Path report, int trial) throws IOException {
        if (trial < 0 || !"1".equals(System.getenv("RF_REGION_RELIGHT_AUDIT"))) return;
        var points = new ArrayList<Point>();
        var targets = new TreeSet<Long>();
        var source = report.getParent().resolve("1".equals(System.getenv("RF_REGION_RELIGHT_WITNESSES"))
                ? "light-audit-extended.csv" : "light-audit-points.csv");
        try (var reader = Files.newBufferedReader(source)) {
            reader.readLine();
            String line;
            while ((line = reader.readLine()) != null) {
                var v = line.split(",");
                if (Integer.parseInt(v[0]) != trial) continue;
                var pos = new BlockPos(Integer.parseInt(v[2]), Integer.parseInt(v[3]), Integer.parseInt(v[4]));
                points.add(new Point(LightLayer.valueOf(v[1]), pos));
                targets.add(new ChunkPos(pos).toLong());
            }
        }
        if (points.isEmpty()) throw new AssertionError("No cells to audit");
        var footprint = new TreeSet<Long>();
        for (var key : targets) {
            var cp = new ChunkPos(key);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                footprint.add(ChunkPos.asLong(cp.x + dx, cp.z + dz));
        }
        var reference=fromCurrentBlocks(level,footprint);
        writeAudit(level,report,trial,points,targets,footprint.size(),reference);
    }

    public record Reference(LevelLightEngine engine,int entranceDifferences) {}
    /** Live, read-only comparator for the two isolated audit modes. */
    public static Reference fromCurrentBlocks(ClientLevel level,Set<Long> footprint){
        return fromCurrentBlocks(level,footprint,true);
    }
    static Reference fromCurrentBlocks(ClientLevel level,Set<Long> footprint,boolean includeSky){
        return fromCurrentBlocks(level,footprint,includeSky,it.unimi.dsi.fastutil.longs.Long2ObjectMaps.emptyMap(),null);
    }
    static Reference fromCurrentBlocks(ClientLevel level,Set<Long> footprint,boolean includeSky,
            it.unimi.dsi.fastutil.longs.Long2ObjectMap<DataLayer> baked,Map<String,Double> stages){
        return fromCurrentBlocks(level,footprint,includeSky,baked,Long2ObjectMaps.emptyMap(),Long2ObjectMaps.emptyMap(),stages);
    }
    static Reference fromCurrentBlocks(ClientLevel level,Set<Long> footprint,boolean includeSky,
            Long2ObjectMap<DataLayer> baked,Long2ObjectMap<BlockLightMask> masks,Long2ObjectMap<DataLayer> mixed,Map<String,Double> stages){
        long start=System.nanoTime();long[] omissions=stages==null?null:new long[1];
        var columns = new LinkedHashMap<Long, Column>();
        int skyEntranceDifferences = 0;
        for (var key : footprint) {
            var cp = new ChunkPos(key);
            var chunk = level.getChunkSource().getChunk(cp.x, cp.z, false);
            if (chunk == null) throw new AssertionError("Missing light audit border " + cp);
            var sky = includeSky?new ChunkSkyLightSources(level):null;
            if(includeSky){
                sky.fillFrom(chunk);
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                    if (sky.getLowestSourceY(x, z) != chunk.getSkyLightSources().getLowestSourceY(x, z))
                        skyEntranceDifferences++;
            }
            columns.put(key, new Column(chunk,sky,baked,masks,omissions));
        }
        var fresh = new LevelLightEngine(new LightChunkGetter() {
            public LightChunk getChunkForLighting(int x, int z) { return columns.get(ChunkPos.asLong(x, z)); }
            public BlockGetter getLevel() { return level; }
        }, true, includeSky&&level.dimensionType().hasSkyLight());
        for (var col : columns.values()) {
            var chunk = col.chunk();
            for (int i = 0; i < chunk.getSectionsCount(); i++) if (!chunk.getSection(i).hasOnlyAir())
                fresh.updateSectionStatus(SectionPos.of(chunk.getPos(), level.getSectionYFromSectionIndex(i)), false);
        }
        fresh.runLightUpdates();
        long allocated=System.nanoTime();
        int checks=(!baked.isEmpty()||!masks.isEmpty())?PreparedBlockLightPropagation.seedForLiveNeighbors(fresh,baked,masks,mixed):0;
        long boundaries=System.nanoTime();
        for (var col : columns.values()) fresh.propagateLightSources(col.chunk().getPos());
        do { fresh.runLightUpdates(); } while (fresh.hasLightWork());
        if(stages!=null){
            long end=System.nanoTime();stages.put("omittedMixedEmitterLookups",(double)omissions[0]);stages.put("boundaryChecks",(double)checks);stages.put("topologyMs",(allocated-start)/1e6);
            stages.put("boundaryInputMs",(boundaries-allocated)/1e6);stages.put("nativePropagationMs",(end-boundaries)/1e6);
            stages.put("solverMs",(end-start)/1e6);
        }
        return new Reference(fresh,skyEntranceDifferences);
    }

    private static void writeAudit(ClientLevel level,Path report,int trial,List<Point> points,Set<Long> targets,
                                   int columnCount,Reference reference)throws IOException{
        var fresh=reference.engine();
        int[] counts = new int[2], different = new int[2];
        var examples = new ArrayList<String>();
        try (var out = new BufferedOutputStream(Files.newOutputStream(report.resolve("independent-light-" + trial + ".bin")))) {
            for (var p : points) {
                int channel = p.layer == LightLayer.BLOCK ? 0 : 1;
                int live = level.getBrightness(p.layer, p.pos);
                int expected = fresh.getLayerListener(p.layer).getLightValue(p.pos);
                counts[channel]++;
                if (live != expected) {
                    different[channel]++;
                    if (different[channel] <= 6) examples.add(p.layer + " " + p.pos + " " + live + "/" + expected + " " + level.getBlockState(p.pos));
                }
                out.write((live << 4) | expected);
            }
        }
        // Also check previously unselected heights and both sides of seams.
        // This deterministic sample is independent of the positions that first regressed.
        long surveyCells=0;
        long[] surveyDifferent=new long[2];
        var probe=new BlockPos.MutableBlockPos();
        var origins=new ArrayList<String>();
        for(long key:targets){
            var cp=new ChunkPos(key);
            long b0=surveyDifferent[0],s0=surveyDifferent[1];
            for(int y=level.getMinBuildHeight();y<level.getMaxBuildHeight();y++)
                for(int z=0;z<16;z+=3)for(int x=0;x<16;x+=3){
                    probe.set(cp.getMinBlockX()+x,y,cp.getMinBlockZ()+z);
                    if(level.getBrightness(LightLayer.BLOCK,probe)!=fresh.getLayerListener(LightLayer.BLOCK).getLightValue(probe))surveyDifferent[0]++;
                    if(level.getBrightness(LightLayer.SKY,probe)!=fresh.getLayerListener(LightLayer.SKY).getLightValue(probe))surveyDifferent[1]++;
                    surveyCells++;
                }
            if(surveyDifferent[0]!=b0||surveyDifferent[1]!=s0)origins.add(cp+" writer="
                +com.reality.neoforge.client.render.block.SpatialBuildingLight.auditWriter(key)
                +" block="+(surveyDifferent[0]-b0)+" sky="+(surveyDifferent[1]-s0));
        }
        var json = new GsonBuilder().setPrettyPrinting().create();
        Files.writeString(report.resolve("independent-light-" + trial + ".json"), json.toJson(Map.of(
            "checkedBlockSky", counts, "differentBlockSky", different, "columns", columnCount, "examplesLiveFresh", examples,
            "skyEntranceDifferences",reference.entranceDifferences(),"surveyPerChannel",surveyCells,"surveyDifferentBlockSky",surveyDifferent,
            "columnDifferences",origins)));
    }
    private OuterGodIndependentLightSmoke() {}
}
