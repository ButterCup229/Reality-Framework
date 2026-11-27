package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.storage.BuildingPreparedPak;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

/** Isolated benchmark. Save observed native light; never install probe data into the world. */
final class OuterGodLightProbeSmoke {
    private static final String MODE = System.getenv("RF_OUTER_GOD_LIGHT_PROBE");
    private static final boolean HALO = "halo-bake".equals(MODE) || "halo-compare".equals(MODE);
    private static List<SectionPos> samples = List.of();
    private static long[] settledColumns;
    static boolean exterior() { return "1".equals(System.getenv("RF_ISOLATION_EXTERIOR")); }
    static void select(Collection<SectionPos> covered) {
        if ("settled".equals(MODE)) {
            var columns = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
            for (var section : covered) for (int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++)
                columns.add(net.minecraft.world.level.ChunkPos.asLong(section.x()+dx,section.z()+dz));
            settledColumns=columns.toLongArray();
            Arrays.sort(settledColumns);
            return;
        }
        if (covered.isEmpty() || !HALO && !("bake".equals(MODE) || "compare".equals(MODE))) return;
        if (OuterGodRuntimeLightSmoke.ENABLED) throw new IllegalStateException("Run the runtime-light and PAK comparisons separately");
        int requested=Integer.parseInt(System.getenv().getOrDefault("RF_OUTER_GOD_LIGHT_SAMPLE","96"));
        samples = covered.stream().sorted(Comparator.comparingLong(p -> mix(p.asLong())))
                .limit(Math.clamp(requested,1,covered.size())).toList();
    }
    private static long mix(long v) {
        v = (v ^ (v >>> 30)) * 0xbf58476d1ce4e5b9L;
        v = (v ^ (v >>> 27)) * 0x94d049bb133111ebL;
        return v ^ (v >>> 31);
    }
    static void capture(ClientLevel level, Path report, int trial, boolean settled) throws IOException {
        if (settled && settledColumns != null) {
            // Outside the visible-time window. Normalize implicit, uniform and dense nibbles
            // independently of the representation chosen by the native allocator.
            var engine=level.getLightEngine();
            var filled=new byte[16][2048];
            for(int i=0;i<16;i++)Arrays.fill(filled[i],(byte)(17*i));
            try(var out=new DataOutputStream(new BufferedOutputStream(new java.util.zip.GZIPOutputStream(
                    Files.newOutputStream(report.resolve("settled-"+trial+".bin.gz")))))){
                var keys=new long[settledColumns.length*engine.getLightSectionCount()];
                int n=0;
                for(long column:settledColumns)for(int y=engine.getMinLightSection();y<engine.getMaxLightSection();y++)
                    keys[n++]=SectionPos.asLong(net.minecraft.world.level.ChunkPos.getX(column),y,net.minecraft.world.level.ChunkPos.getZ(column));
                Arrays.sort(keys);
                out.writeInt(0x52465331);out.writeInt(n);
                var layers=List.of(LightLayer.BLOCK,LightLayer.SKY);
                for(long key:keys){
                    out.writeLong(key);
                    for(var layer:layers){
                        var d=engine.getLayerListener(layer).getDataLayerData(SectionPos.of(key));
                        if(d==null){out.writeByte(16);continue;}
                        int first=d.get(0,0,0);
                        if(d.isDefinitelyHomogenous()||Arrays.equals(filled[first],d.getData()))out.writeByte(first);
                        else {out.writeByte(17);out.write(d.getData());}
                    }
                }
            }
            OuterGodIndependentLightSmoke.check(level, report, trial);
            return;
        }
        if (samples.isEmpty() || (!settled && !"compare".equals(MODE) && !"halo-compare".equals(MODE))) return;
        long start = System.nanoTime();
        String name = "light-" + trial + (settled ? "-settled" : "-data");
        Map<String,byte[]> contents = new HashMap<>();
        List<String> rows = new ArrayList<>();
        rows.add("sx,sy,sz,geometry,skySources,faces,blockLight,skyLight,dynamic,halo,haloSafe");
        Map<SectionPos,Signature> neighbors=new HashMap<>();
        var pos = new BlockPos.MutableBlockPos();
        for (var s : samples) {
            if (s.y() < level.getMinSection() || s.y() >= level.getMaxSection()) continue;
            boolean loaded = true;
            for (var d : Direction.values()) {
                if (level.getChunkSource().getChunkNow(s.x()+d.getStepX(),s.z()+d.getStepZ()) == null) loaded = false;
            }
            if (!loaded) continue;
            var shape = new ByteArrayOutputStream();
            var geom = new DataOutputStream(shape);
            var sources = new ByteArrayOutputStream();
            var heights = new DataOutputStream(sources);
            var faces = new ByteArrayOutputStream();
            var edge = new DataOutputStream(faces);
            var palette = new IdentityHashMap<BlockState,Integer>();
            var block = new byte[2048];
            var sky = new byte[2048];
            var chunk = level.getChunkSource().getChunkNow(s.x(),s.z());
            if (chunk == null) continue;
            boolean dynamic = false;
            for (int x=0;x<16;x++) for (int z=0;z<16;z++) {
                heights.writeInt(chunk.getSkyLightSources().getLowestSourceY(x,z));
                for (int y=0;y<16;y++) {
                    pos.set(s.minBlockX()+x,s.minBlockY()+y,s.minBlockZ()+z);
                    var state = level.getBlockState(pos);
                    dynamic |= state.getBlock().hasDynamicShape() || state.getBlock().hasDynamicLightEmission(state);
                    writeState(geom,palette,state);
                    int i=(x<<8)|(z<<4)|y;
                    block[i>>1] |= (byte)(level.getBrightness(LightLayer.BLOCK,pos)<<((i&1)*4));
                    sky[i>>1] |= (byte)(level.getBrightness(LightLayer.SKY,pos)<<((i&1)*4));
                }
            }
            palette.clear();
            for (var d:Direction.values()) for (int u=0;u<16;u++) for (int v=0;v<16;v++) {
                int x=d.getStepX(),y=d.getStepY(),z=d.getStepZ();
                pos.set(s.minBlockX()+(x==0?u:x<0?-1:16),
                        s.minBlockY()+(y==0?(x==0?v:u):y<0?-1:16),
                        s.minBlockZ()+(z==0?v:z<0?-1:16));
                var state=level.getBlockState(pos);
                dynamic |= state.getBlock().hasDynamicShape() || state.getBlock().hasDynamicLightEmission(state);
                writeState(edge,palette,state);
                edge.writeByte(level.getBrightness(LightLayer.BLOCK,pos)|(level.getBrightness(LightLayer.SKY,pos)<<4));
            }
            var halo=HALO ? halo(level,s,neighbors) : new Signature("",false);
            rows.add(s.x()+","+s.y()+","+s.z()+","+BuildingPreparedPak.hash(shape.toByteArray())+","
                    +BuildingPreparedPak.hash(sources.toByteArray())+","+BuildingPreparedPak.hash(faces.toByteArray())
                    +","+store(contents,block)+","+store(contents,sky)+","+dynamic+","+halo.hash()+","+halo.safe());
        }
        if(contents.isEmpty()) throw new IOException("No loaded light samples");
        Path pak=report.resolve(name+".pak");
        BuildingPreparedPak.write(pak,contents);
        try (var reader=new BuildingPreparedPak(pak)) {
            var actual=reader.read(contents.keySet());
            for (var e:contents.entrySet()) if(!Arrays.equals(actual.get(e.getKey()),e.getValue()))
                throw new IOException("Light PAK round trip differs");
        }
        Files.write(report.resolve(name+".csv"),rows);
        com.reality.neoforge.RealityMod.LOGGER.info("OUTER_GOD_LIGHT_PROBE {} sections={} uniqueFrames={} bytes={} totalMs={}",name,rows.size()-1,contents.size(),Files.size(pak),(System.nanoTime()-start)/1e6);
    }
    private static void writeState(DataOutputStream out, IdentityHashMap<BlockState,Integer> palette, BlockState state) throws IOException {
        Integer index=palette.get(state);
        if(index==null){
            index=palette.size();palette.put(state,index);
            out.writeShort(-1);out.writeUTF(BlockStateParser.serialize(state));
        }
        out.writeShort(index);
    }
    private static String store(Map<String,byte[]> contents,byte[] raw) throws IOException {
        var output = new ByteArrayOutputStream();
        try(var compressor = new DeflaterOutputStream(output)){compressor.write(raw);}
        byte[] frame = output.toByteArray();
        String hash = BuildingPreparedPak.hash(frame);
        contents.putIfAbsent(hash,frame);
        return hash;
    }
    private record Signature(String hash, boolean safe) {}

    /** A shadow candidate for independent 16³ interiors with one full section of geometric
     * overlap and direct-sky sources on every column. No live light array is installed. */
    private static Signature halo(ClientLevel world, SectionPos center, Map<SectionPos,Signature> cache) throws IOException {
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);
        out.writeUTF(world.dimension().location().toString());
        out.writeBoolean(world.dimensionType().hasSkyLight());
        boolean safe=true;
        for (int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) for(int dy=-1;dy<=1;dy++) {
            var s=SectionPos.of(center.x()+dx,center.y()+dy,center.z()+dz);
            var part=cache.get(s);
            if(part==null){part=signature(world,s);cache.put(s,part);}
            out.writeUTF(part.hash());
            safe &= part.safe();
        }
        return new Signature(BuildingPreparedPak.hash(bytes.toByteArray()),safe);
    }
    private static Signature signature(ClientLevel world, SectionPos s) throws IOException {
        var chunk=world.getChunkSource().getChunkNow(s.x(),s.z());
        if(chunk==null || s.y()<world.getMinSection() || s.y()>=world.getMaxSection()) return new Signature("missing",false);
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);
        var section=chunk.getSection(world.getSectionIndexFromSectionY(s.y()));
        var states=section.getStates();
        var first=states.get(0,0,0);
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)out.writeInt(chunk.getSkyLightSources().getLowestSourceY(x,z));
        boolean uniform=!states.maybeHas(v->v!=first);
        out.writeBoolean(uniform);
        boolean safe;
        if(uniform){
            out.writeUTF(BlockStateParser.serialize(first));
            safe=staticVanilla(first);
        }else{
            var palette=new IdentityHashMap<BlockState,Integer>();
            for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=0;y<16;y++)writeState(out,palette,states.get(x,y,z));
            safe=palette.keySet().stream().allMatch(OuterGodLightProbeSmoke::staticVanilla);
        }
        return new Signature(BuildingPreparedPak.hash(bytes.toByteArray()),safe);
    }
    private static boolean staticVanilla(BlockState state){
        var block=state.getBlock();
        return !state.hasBlockEntity() && !block.hasDynamicShape() && !block.hasDynamicLightEmission(state)
                && net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft");
    }
    private OuterGodLightProbeSmoke() {}
}
