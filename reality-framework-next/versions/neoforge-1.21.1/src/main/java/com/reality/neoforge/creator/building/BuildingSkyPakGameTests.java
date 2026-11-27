package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.neoforge.client.render.block.SkyLightGeometry;
import com.reality.neoforge.client.render.block.SkyLightPak;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality_block_ring_qa")
@PrefixGameTestTemplate(false)
public final class BuildingSkyPakGameTests {
    private static final ChunkPos CENTER = new ChunkPos(0, 0);

    private static final class Area implements com.reality.neoforge.client.render.block.PreparedSkyLight.Inputs, BlockGetter {
        final Map<Long, ProtoChunk> chunks = new HashMap<>();

        Area(Registry<Biome> registry) {
            for (int x = -2; x <= 3; x++) for (int z = -2; z <= 2; z++) {
                var cp = new ChunkPos(x,z);
                chunks.put(cp.toLong(), new ProtoChunk(cp, UpgradeData.EMPTY, this, registry, null));
            }
        }
        void put(int x, int y, int z, Block block) {
            chunks.get(ChunkPos.asLong(x>>4,z>>4)).setBlockState(new BlockPos(x,y,z),block.defaultBlockState(),false);
        }
        void shaft(int x, Block cap) {
            for (int y = 0; y <= 48; y++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (dx != 0 || dz != 0) put(x+dx,y,3+dz,Blocks.STONE);
            put(x,0,3,Blocks.STONE);
            put(x,48,3,cap);
        }
        LevelLightEngine solve() {
            chunks.values().forEach(ProtoChunk::initializeLightSources);
            var engine = new LevelLightEngine(this,false,true);
            var sky = engine.getLayerListener(LightLayer.SKY);
            for (var c : chunks.values()) for (int i = 0; i < c.getSectionsCount(); i++)
                if (!c.getSection(i).hasOnlyAir()) sky.updateSectionStatus(SectionPos.of(c.getPos(),i),false);
            sky.runLightUpdates();
            for (var c : chunks.values()) sky.propagateLightSources(c.getPos());
            do { sky.runLightUpdates(); } while (sky.hasLightWork());
            return engine;
        }
        Map<Long,String> keys() {
            var result = new HashMap<Long,String>();
            chunks.forEach((key,c) -> result.put(key,SkyLightGeometry.of(c,c.getSkyLightSources())));
            return result;
        }
        public int getMinBuildHeight() { return 0; }
        public int getHeight() { return 64; }
        public LightChunk getChunkForLighting(int x,int z) { return chunks.get(ChunkPos.asLong(x,z)); }
        public BlockGetter getLevel() { return this; }
        public BlockState getBlockState(BlockPos p) {
            var c = chunks.get(ChunkPos.asLong(p.getX()>>4,p.getZ()>>4));
            return c == null ? Blocks.AIR.defaultBlockState() : c.getBlockState(p);
        }
        public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        public BlockEntity getBlockEntity(BlockPos p) { return null; }
    }

    @GameTest(template="empty",timeoutTicks=800)
    public static void portableZeroWithHigherPriorityOpeningAndClosure(GameTestHelper helper) throws Exception {
        var area=new Area(helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME));
        var stone=new com.reality.common.creator.building.BuildingScene.Cell("minecraft:stone");
        var air=new com.reality.common.creator.building.BuildingScene.Cell("minecraft:air");
        var authored=new HashMap<String,com.reality.common.creator.building.BuildingScene.Cell>();
        for(int x=-16;x<48;x++)for(int z=-16;z<32;z++){
            int top=49+Math.floorMod(x+z,5);
            area.put(x,top,z,Blocks.STONE);
            authored.put(x+","+top+","+z,stone);
        }
        for(int sx=0;sx<2;sx++){
            area.put(sx*16,16,0,Blocks.STONE);
            authored.put((sx*16)+",16,0",stone);
            authored.put((sx*16)+",0,0",air);
        }
        for(int x=-32;x<-16;x++)for(int y=16;y<32;y++)for(int z=0;z<16;z++)
            if(x==-32||x==-17||y==16||y==31||z==0||z==15){
                authored.put(x+","+y+","+z,stone);area.put(x,y,z,Blocks.STONE);
            }
        var box=new com.reality.common.creator.building.BuildingScene.Box(
                new com.reality.common.creator.building.BuildingScene.Pos(-32,0,-16),
                new com.reality.common.creator.building.BuildingScene.Pos(47,60,31));
        var cfg=new com.reality.common.creator.building.BuildingScene.Config(UUID.randomUUID().toString(),"Sky fixture","minecraft:overworld",box,-2000,
                List.of(),new com.reality.common.creator.building.BuildingScene.Flow(List.of(),List.of()),true);
        var data=new com.reality.common.creator.building.BuildingScene.Recording(cfg,authored,authored,Map.of());
        var entry=new com.reality.common.creator.building.BuildingSceneStore.Entry(1,data,data,true,null);
        var writer=new BuildingDarkSkyPresets();var frames=writer.prepare(entry);
        var loaded=new BuildingDarkSkyPresets();loaded.loaded(entry,frames);
        long center=SectionPos.asLong(0,1,0),room=SectionPos.asLong(-2,1,0);
        if((loaded.flags(data,"base",center)&PortableDarkSky.ROOF)==0 ||
                (loaded.flags(data,"base",room)&PortableDarkSky.SHELL)==0)throw new AssertionError("Missing portable PAK certificates");
        var targets=new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for(int x=-2;x<3;x++)for(int z=-1;z<2;z++)targets.add(ChunkPos.asLong(x,z));
        var rows=new LinkedHashMap<String,Object>();
        for(int stage=0;stage<3;stage++){
            // The next section begins 16 blocks away, beyond lateral SKY from this shaft.
            boolean open=stage==1;int sx=0,sz=5;
            area.put(sx,49+Math.floorMod(sx+sz,5),sz,open?Blocks.AIR:Blocks.STONE);
            area.put(-29,23,0,open?Blocks.AIR:Blocks.STONE);
            area.chunks.values().forEach(ProtoChunk::initializeLightSources);
            var row=PortableSkyCheckSmoke.check(area,area.chunks,targets,k->loaded.flags(data,"base",k),open);
            if((int)row.get("dark")<1 || open && (int)row.get("invalidated")<2)
                throw new AssertionError("Missing independent dark region or invalidation at stage "+stage+": "+row);
            var reference=area.solve();
            int deep=light(reference,sx,8,sz), side=light(reference,-29,23,1);
            if(deep!=(open?15:0) || (side>0)!=open)
                throw new AssertionError("Invalid skylight path fixture "+stage+" shaft="+deep+" side="+side);
            rows.put(List.of("closed","openShaftAndSide","closedAgain").get(stage),row);
        }
        String report=System.getenv("RF_BLOCK_ONLY_REPORT");
        if(report!=null)Files.writeString(Files.createDirectories(Path.of(report)).resolve("portable-sky-only.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(rows));
        helper.succeed();
    }
    private static int light(LevelLightEngine engine,int x,int y,int z) {
        return engine.getLayerListener(LightLayer.SKY).getLightValue(new BlockPos(x,y,z));
    }

    @GameTest(template="empty",timeoutTicks=800)
    public static void directSkyAndSideWindow(GameTestHelper helper) throws Exception {
        var area = new Area(helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME));
        area.shaft(2,Blocks.GLASS); area.shaft(6,Blocks.WATER); area.put(6,47,3,Blocks.WATER);
        area.shaft(10,Blocks.STONE); area.shaft(14,Blocks.TINTED_GLASS);
        // A sideways tunnel crosses from chunk 1 into chunk 0. Its roof stays intact.
        for (int x = 11; x <= 17; x++) {
            for (int z = 7; z <= 9; z++) {
                area.put(x,15,z,Blocks.STONE); area.put(x,17,z,Blocks.STONE);
                if (z != 8 || x == 11) area.put(x,16,z,Blocks.STONE);
            }
        }
        var nativeSky = area.solve();
        var readings = new LinkedHashMap<String,Object>();
        readings.put("ordinaryGlassDeep",light(nativeSky,2,8,3));
        readings.put("tintedGlassDeep",light(nativeSky,14,8,3));
        readings.put("stoneDeep",light(nativeSky,10,8,3));
        readings.put("twoWaterAndAir",List.of(light(nativeSky,6,48,3),light(nativeSky,6,47,3),light(nativeSky,6,46,3)));
        readings.put("sideEntranceToInside",List.of(light(nativeSky,18,16,8),light(nativeSky,17,16,8),light(nativeSky,16,16,8),light(nativeSky,15,16,8)));
        if (!readings.get("ordinaryGlassDeep").equals(15) || !readings.get("tintedGlassDeep").equals(0)
                || !readings.get("stoneDeep").equals(0) || !readings.get("twoWaterAndAir").equals(List.of(14,13,12))
                || !readings.get("sideEntranceToInside").equals(List.of(15,14,13,12))) throw new AssertionError(readings);
        int low = nativeSky.getMinLightSection(), count = nativeSky.getLightSectionCount();
        var targetColumns = List.of(CENTER, new ChunkPos(-1,-1));
        var folder = System.getenv("RF_BLOCK_ONLY_REPORT") == null ? Files.createTempDirectory("rf-sky-proof")
                : Files.createDirectories(Path.of(System.getenv("RF_BLOCK_ONLY_REPORT")));
        Path file = folder.resolve("sky-fixture.pak");
        SkyLightPak.write(file,"test:sky",low,count,area.keys(),targetColumns,nativeSky.getLayerListener(LightLayer.SKY));
        var pak = SkyLightPak.read(file,"test:sky",low,count);
        if (!pak.matches(CENTER.toLong(),area.keys()::get)) throw new AssertionError("Unchanged column missed");
        if (SkyLightPak.replayWasFaster(file)) throw new AssertionError("New pack lacks measured costs");
        SkyLightPak.recordTimings(file, 10, 2);
        if (!SkyLightPak.replayWasFaster(file)) throw new AssertionError("Bound timing decision lost");
        var copy = pak.copy(CENTER.toLong(), 1 - low);
        int initial = copy.get(15,0,8);
        copy.set(15,0,8,0);
        if (initial != 12 || pak.copy(CENTER.toLong(),1-low).get(15,0,8) != initial)
            throw new AssertionError("A receiver mutated the shared sky frame");
        boolean rejected = false;
        try { SkyLightPak.read(file,"test:other",low,count); }
        catch (java.io.IOException expected) { rejected = true; }
        if (!rejected) throw new AssertionError("Wrong dimension accepted");
        int entrance = area.chunks.get(ChunkPos.asLong(1,0)).getSkyLightSources().getLowestSourceY(0,8);
        area.put(16,16,8,Blocks.STONE);
        var closedWindow = area.solve();
        int after = area.chunks.get(ChunkPos.asLong(1,0)).getSkyLightSources().getLowestSourceY(0,8);
        var changed = area.keys();
        if (after != entrance || light(closedWindow,15,16,8) != 0 || pak.matches(CENTER.toLong(),changed::get))
            throw new AssertionError("Same vertical entrance, changed neighbor window must miss");
        if (!pak.matches(ChunkPos.asLong(-1,-1),changed::get)) throw new AssertionError("Distant column missed");
        area.put(16,16,8,Blocks.AIR); area.put(2,48,3,Blocks.STONE);
        var roof = area.solve();
        if (light(roof,2,8,3) != 0 || pak.matches(CENTER.toLong(),area.keys()::get))
            throw new AssertionError("Changed roof must invalidate light down the whole shaft");
        area.put(2,48,3,Blocks.GLASS); area.solve();
        if (!pak.matches(CENTER.toLong(),area.keys()::get)) throw new AssertionError("Restored geometry missed");
        readings.put("sameTopSideWindowClosed",light(closedWindow,15,16,8));
        readings.put("roofClosedDeep",light(roof,2,8,3));
        Files.writeString(folder.resolve("sky-rules.json"),new GsonBuilder().setPrettyPrinting().create().toJson(readings));
        helper.succeed();
    }
}
