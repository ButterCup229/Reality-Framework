package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;

/** Two independent native layer passes for a single output column. World-dependent
 * mod callbacks stay on the owner thread. The two results are published together. */
final class BuildingLiveLightRepair implements LightChunkGetter {
    final ChunkPos target;
    private final ClientLevel level;
    private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
    private final BuildingLightVolume.Result result = new BuildingLightVolume.Result();
    private DataLayer[] skyBefore;

    private BuildingLiveLightRepair(ClientLevel level, ChunkPos target) {
        this.level = level;
        this.target = target;
    }

    static BuildingLiveLightRepair capture(ClientLevel level, ChunkPos target) {
        var repair = new BuildingLiveLightRepair(level, target);
        var engine = level.getLightEngine();
        for (int x = target.x-1; x <= target.x+1; x++) for (int z = target.z-1; z <= target.z+1; z++) {
            var chunk = level.getChunkSource().getChunk(x,z,false);
            if (chunk == null || !engine.lightOnInSection(SectionPos.of(chunk.getPos(),engine.getMinLightSection()))) return null;
            repair.chunks.put(chunk.getPos().toLong(),chunk);
        }
        return repair;
    }

    @Override public LightChunk getChunkForLighting(int x,int z) { return chunks.get(ChunkPos.asLong(x,z)); }
    @Override public BlockGetter getLevel() { return level; }

    boolean reads(int x,int z) { return Math.abs(x-target.x)<=1 && Math.abs(z-target.z)<=1; }

    boolean current(ClientLevel world) {
        if (level != world || skyBefore == null) return false;
        var engine = level.getLightEngine();
        for (var chunk : chunks.values()) {
            var cp = chunk.getPos();
            if (level.getChunkSource().getChunk(cp.x,cp.z,false) != chunk
                    || !engine.lightOnInSection(SectionPos.of(cp,engine.getMinLightSection()))) return false;
        }
        var sky = engine.getLayerListener(LightLayer.SKY);
        for (int i=0; i<skyBefore.length; i++) {
            var at = SectionPos.of(target,engine.getMinLightSection()+i);
            if (!BuildingLightVolume.equal(sky.getDataLayerData(at),skyBefore[i])) return false;
        }
        return true;
    }

    boolean solve(LightLayer layer) {
        var live = level.getLightEngine();
        boolean sky = layer == LightLayer.SKY;
        var fresh = new LevelLightEngine(this, !sky, sky);
        for (var chunk : chunks.values()) for (int i=0; i<chunk.getSectionsCount(); i++) {
            if (!chunk.getSection(i).hasOnlyAir())
                fresh.updateSectionStatus(SectionPos.of(chunk.getPos(),level.getSectionYFromSectionIndex(i)),false);
        }
        fresh.runLightUpdates();
        for (var chunk : chunks.values()) fresh.propagateLightSources(chunk.getPos());
        do { fresh.runLightUpdates(); } while (fresh.hasLightWork());

        int channel = sky ? 1 : 0;
        var current = live.getLayerListener(layer);
        var source = fresh.getLayerListener(layer);
        if (sky) skyBefore = new DataLayer[live.getLightSectionCount()];
        for (int y=live.getMinLightSection(); y<live.getMaxLightSection(); y++) {
            var at = SectionPos.of(target,y);
            var old = current.getDataLayerData(at);
            if (sky && old != null) skyBefore[y-live.getMinLightSection()] = old.copy();
            var next = source.getDataLayerData(at);
            if (BuildingLightVolume.equal(old,next)) continue;
            if (old == null) return false;
            if (next == null) next=effective(source,at);
            if (!BuildingLightVolume.equal(old,next)) {
                result.changes.add(new BuildingLightVolume.Change(channel,at,next));
                BuildingLightVolume.dirtyFaces(result.dirty.get(channel),at,old,next);
            }
        }
        return true;
    }

    void publish() {
        var live = level.getLightEngine();
        for (var change : result.changes)
            live.queueSectionData(BuildingLightVolume.LAYERS[change.layer()],change.at(),change.value());
        if (!result.changes.isEmpty()) live.runLightUpdates();
        for (int c=0;c<2;c++) for (long section : result.dirty.get(c))
            level.getChunkSource().onLightUpdate(BuildingLightVolume.LAYERS[c],SectionPos.of(section));
    }

    private static DataLayer effective(LayerLightEventListener source,SectionPos section){
        var pos=new BlockPos.MutableBlockPos();
        var data=new DataLayer();
        for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
            data.set(x,y,z,source.getLightValue(pos.set(section.minBlockX()+x,section.minBlockY()+y,section.minBlockZ()+z)));
        return data;
    }
}
