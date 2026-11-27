package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.storage.BuildingPreparedPak;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.ProtoChunkTicks;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;
import static com.reality.neoforge.creator.building.BuildingBlockLightLayout.*;

/** Isolated post-presentation trial. Cook native BLOCK nibbles from the saved card alone,
 * reopen the RF PAK and independently compare accepted interiors against final live geometry.
 * Never installs speculative arrays in the player world or loads a chunk. */
final class OuterGodBlockBakeSmoke {
    private static final BlockState AIR=Blocks.AIR.defaultBlockState();
    private static final com.google.gson.Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private record Part(PalettedContainer<BlockState> blocks,String signature){}
    private record Row(long section,String neighborhood,String frame,BlockLightMask mask){}
    private final ClientLevel level;
    private final BuildingScene.Recording recording;
    private final Map<String,BlockState> names=new HashMap<>();
    private final Map<BlockState,String> uniform=new IdentityHashMap<>();
    private final Map<Long,String> liveSignatures=new HashMap<>();

    private OuterGodBlockBakeSmoke(ClientLevel level,BuildingScene.Recording recording){
        this.level=level;this.recording=recording;
    }
    static void check(ClientLevel level,BuildingScene.Recording recording,String low,String high,Path report)throws Exception{
        if(!"1".equals(System.getenv("RF_BLOCK_BAKE_TRIAL")))return;
        var test=new OuterGodBlockBakeSmoke(level,recording);
        var findings=new ArrayList<Map<String,Object>>();
        findings.add(test.card(low,high,null,report.resolve("block-low.pak")));
        findings.add(test.card(high,null,BlockLightShell.of(recording.config().boxFor(low)),report.resolve("block-high.pak")));
        Files.writeString(report.resolve("block-interior.json"),JSON.toJson(findings));
    }
    static void switchTo(boolean inside,BuildingScene.Recording recording,String low,String high,Path report){
        var source=System.getenv("RF_BLOCK_BAKE_INPUT");
        com.reality.neoforge.client.render.block.BlockLightPakTrial.disable();
        if(!inside||source==null||source.isBlank())return;
        if(!source.matches("[A-Za-z0-9_-]+"))throw new IllegalArgumentException("Expected an isolated bake run name");
        var blocked=higherRing(recording,high);
        try{com.reality.neoforge.client.render.block.BlockLightPakTrial.begin(report.getParent().resolve(source),low,high,BlockLightShell.of(recording.config().boxFor(low)),BlockLightShell.of(recording.config().boxFor(high)),blocked);}
        catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    private static boolean full(SectionPos s,BuildingScene.Box b){
        return s.minBlockX()>=b.min().x()&&s.maxBlockX()<=b.max().x()
            &&s.minBlockY()>=b.min().y()&&s.maxBlockY()<=b.max().y()
            &&s.minBlockZ()>=b.min().z()&&s.maxBlockZ()<=b.max().z();
    }
    private static boolean intersects(SectionPos s,BuildingScene.Box b){
        return s.maxBlockX()>=b.min().x()&&s.minBlockX()<=b.max().x()
            &&s.maxBlockY()>=b.min().y()&&s.minBlockY()<=b.max().y()
            &&s.maxBlockZ()>=b.min().z()&&s.minBlockZ()<=b.max().z();
    }
    private static long mix(long v){v=(v^(v>>>30))*0xbf58476d1ce4e5b9L;return (v^(v>>>27))*0x94d049bb133111ebL;}
    private static void take(Collection<SectionPos> rows,Set<SectionPos> into,int count){
        rows.stream().sorted(Comparator.comparingLong(v->mix(v.asLong()))).limit(count).forEach(into::add);
    }
    private static int fullCount(int min,int max){return Math.max(0,Math.floorDiv(max-15,16)-Math.ceilDiv(min,16)+1);}
    private Map<String,Object> card(String card,String higher,BlockLightShell otherShell,Path pak)throws Exception{
        long start=System.nanoTime();
        var box=recording.config().boxFor(card);
        var shell=BlockLightShell.of(box);
        var blocked=higherRing(recording,higher);
        var layers=recording.cardProjectionSlices(card,List.of());
        var all=new ArrayList<SectionPos>();var authored=new ArrayList<SectionPos>();var seam=new ArrayList<SectionPos>();
        for(int x=box.min().x()>>4;x<=box.max().x()>>4;x++)
            for(int y=box.min().y()>>4;y<=box.max().y()>>4;y++)
                for(int z=box.min().z()>>4;z<=box.max().z()>>4;z++){
                    var s=SectionPos.of(x,y,z);all.add(s);
                    if(layers.containsKey(new BuildingScene.Pos(x,y,z).key()))authored.add(s);
                    if(blocked.apply(s)!=BlockLightMask.NONE)seam.add(s);
                }
        var samples=new LinkedHashSet<SectionPos>();
        take(all,samples,64);take(authored,samples,80);take(seam,samples,48);
        var covered=new TreeSet<SectionPos>(Comparator.comparingLong(SectionPos::asLong));
        boolean fill=recording.config().emptyCard(card);
        for(var s:all){
            var row=layers.get(new BuildingScene.Pos(s.x(),s.y(),s.z()).key());
            var mask=fill||row==null?null:row.positionMask();
            if(fill||mask!=null&&!mask.isEmpty())covered.add(s);

        }
        var completeGeometry=new ArrayList<SectionPos>();var edges=new ArrayList<Long>();
        for(var s:covered){
            if(shell.core(s)!=BlockLightMask.NONE)completeGeometry.add(s);
            if(shell.realtime(s)!=BlockLightMask.NONE)edges.add(s.asLong());
        }
        var interiorKeys=new HashSet<>(completeGeometry);
        boolean fullBake="1".equals(System.getenv("RF_BLOCK_BAKE_FULL"));
        if(fullBake){samples.clear();samples.addAll(completeGeometry);}
        else take(completeGeometry,samples,48);
        var contributors=new HashMap<Long,Part>();var missing=new HashSet<Long>();
        var candidates=new LinkedHashMap<SectionPos,String>();
        for(var s:samples){
            if(!interiorKeys.contains(s))continue;
            var bytes=new ByteArrayOutputStream(27*32);
            boolean closed=interior(s,n->{
                long key=n.asLong();
                if(missing.contains(key))return false;
                var part=contributors.get(key);
                if(part==null){
                    part=savedPart(n,layers,fill,box);
                    if(part==null){missing.add(key);return false;}
                    contributors.put(key,part);
                }
                bytes.writeBytes(HexFormat.of().parseHex(part.signature));return true;
            });
            if(closed)candidates.put(s,BuildingPreparedPak.hash(bytes.toByteArray()));
        }
        var frozen=new Frozen(level.registryAccess().registryOrThrow(Registries.BIOME),level.getMinBuildHeight(),level.getHeight(),contributors);
        var baked=new LevelLightEngine(frozen,true,false);
        for(var chunk:frozen.chunks.values())for(int i=0;i<chunk.getSectionsCount();i++)if(!chunk.getSection(i).hasOnlyAir())
            baked.updateSectionStatus(SectionPos.of(chunk.getPos(),chunk.getSectionYFromSectionIndex(i)),false);
        baked.runLightUpdates();
        for(var chunk:frozen.chunks.values())baked.propagateLightSources(chunk.getPos());
        do{baked.runLightUpdates();}while(baked.hasLightWork());
        var contents=new HashMap<String,byte[]>();var rows=new ArrayList<Row>();
        for(var entry:candidates.entrySet()){
            var section=entry.getKey();
            var raw=baked.getLayerListener(LightLayer.BLOCK).getDataLayerData(section);
            byte[] frame=raw==null?new byte[1]:pack(raw);
            var key=BuildingPreparedPak.hash(frame);contents.putIfAbsent(key,frame);
            rows.add(new Row(section.asLong(),entry.getValue(),key,shell.core(section)));
        }
        // The outer shell is inside the card, survives a PAK reopen and requests
        // live block light. A higher card's position is resolved only at use time.
        var edgeBytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new java.util.zip.DeflaterOutputStream(edgeBytes))){
            out.writeInt(edges.size());for(long key:edges)out.writeLong(key);
        }
        String edgeKey=BuildingPreparedPak.hash(edgeBytes.toByteArray());contents.put(edgeKey,edgeBytes.toByteArray());
        // Only the cook compares individual blocks. Store the identity already
        // acknowledged by structure placement when it describes this exact geometry.
        var geometry=new HashMap<Long,String>();var matches=new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        contributors.forEach((key,part)->{
            var at=SectionPos.of(key);
            if(!matchesOwned(at,part,box))return;
            matches.add((long)key);
            String receipt=com.reality.neoforge.client.buildingcache.ClientBuildingCache.committedLightInput(level,key);
            if(receipt!=null)geometry.put(key,receipt);
        });
        String indexKey=BuildingBlockLightIndex.write(contents,rows.stream().map(r->
                new BuildingBlockLightIndex.Entry(r.section,r.neighborhood,r.frame,r.mask)).toList(),geometry,shell);
        BuildingPreparedPak.write(pak,contents);
        double cookMs=(System.nanoTime()-start)/1e6;
        var accepted=new ArrayList<Row>();int overlap=0,changed=0;
        long readNs=0,checkStart=System.nanoTime();
        Map<String,byte[]> values;
        try(var file=new BuildingPreparedPak(pak)){
            long t=System.nanoTime();
            try(var in=new DataInputStream(new java.util.zip.InflaterInputStream(new ByteArrayInputStream(file.read(List.of(edgeKey)).get(edgeKey))))){
                if(in.readInt()!=edges.size())throw new AssertionError("Different edge count after reopen");
                for(long expected:edges)if(in.readLong()!=expected)throw new AssertionError("Different edge after reopen");
                if(in.read()!=-1)throw new AssertionError("Trailing edge data");
            }
            var directory=BuildingBlockLightIndex.read(file,indexKey);
            if(!shell.equals(directory.shell()))throw new AssertionError("Different independent BLOCK layer after reopen");
            var saved=directory.entries();readNs+=System.nanoTime()-t;
            for(var row:saved){
                var at=SectionPos.of(row.section());var mask=row.mask().minus(blocked.apply(at));
                if(otherShell!=null)mask=otherShell.allowPrepared(at,mask);
                if(mask==BlockLightMask.NONE){overlap++;continue;}
                for(int x=-1;x<=1&&mask!=BlockLightMask.NONE;x++)for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++){
                    var n=SectionPos.of(at.x()+x,at.y()+y,at.z()+z);
                    if(!matches.contains(n.asLong()))mask=mask.minus(BlockLightMask.influence(at,n));
                }
                if(mask==BlockLightMask.NONE){changed++;continue;}
                accepted.add(new Row(row.section(),row.neighborhood(),row.frame(),mask));
            }
            t=System.nanoTime();
            values=file.read(accepted.stream().map(Row::frame).distinct().toList());readNs+=System.nanoTime()-t;
        }
        double validationMs=(System.nanoTime()-checkStart-readNs)/1e6;
        var footprint=new HashSet<Long>();
        for(var row:accepted){
            var s=SectionPos.of(row.section);for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)
                footprint.add(ChunkPos.asLong(s.x()+x,s.z()+z));
        }
        long liveStart=System.nanoTime();
        var fresh=OuterGodIndependentLightSmoke.fromCurrentBlocks(level,footprint,false).engine().getLayerListener(LightLayer.BLOCK);
        int different=0,lit=0;var pos=new BlockPos.MutableBlockPos();
        for(var row:accepted){
            byte[] frame=values.get(row.frame);var data=frame.length==1?new DataLayer(frame[0]):new DataLayer(frame);
            var s=SectionPos.of(row.section);
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                if(!row.mask.includes((y<<8)|(z<<4)|x))continue;
                int actual=data.get(x,y,z);if(actual>0)lit++;
                if(actual!=fresh.getLightValue(pos.set(s.minBlockX()+x,s.minBlockY()+y,s.minBlockZ()+z)))different++;
            }
        }
        var report=new LinkedHashMap<String,Object>();
        report.put("card",card);report.put("sectionGrid",all.size());
        int nx=fullCount(box.min().x(),box.max().x()),ny=fullCount(box.min().y(),box.max().y()),nz=fullCount(box.min().z(),box.max().z());
        report.put("fullyInsideBoxXYZ",List.of(nx,ny,nz));report.put("ownedInterior",completeGeometry.size());
        report.put("realtimeOuterShell",edges.size());report.put("edgeIndexHash",edgeKey);report.put("actuallyCovered",covered.size());
        report.put("wholeCard",fullBake);report.put("sampled",samples.size());report.put("baked",rows.size());report.put("higherOverlapOrHalo",overlap);
        report.put("stableReceiptSections",geometry.size());
        report.put("geometryMismatchOrUnknown",changed);report.put("accepted",accepted.size());report.put("litCells",lit);
        report.put("geometryCoreCells",completeGeometry.stream().mapToLong(s->shell.core(s).count()).sum());
        report.put("outerLiveCells",covered.stream().mapToLong(s->shell.realtime(s).count()).sum());
        report.put("mixedNativeSections",accepted.stream().filter(r->r.mask!=BlockLightMask.ALL).count());
        report.put("checkedCells",accepted.stream().mapToLong(r->r.mask.count()).sum());report.put("differentCells",different);report.put("pakBytes",Files.size(pak));
        report.put("cookAndWriteMs",cookMs);report.put("pakReadMs",readNs/1e6);report.put("liveValidationMs",validationMs);
        report.put("freshAndAuditMs",(System.nanoTime()-liveStart)/1e6);report.put("indexHash",indexKey);
        if(different!=0)throw new AssertionError("Baked block light differs from fresh geometry "+report);
        if(fullBake&&!accepted.isEmpty()&&"1".equals(System.getenv("RF_BLOCK_ONLY_WHOLE_CARD"))){
            var eligible=new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<BlockLightMask>();for(var row:accepted)eligible.put(row.section,row.mask);
            OuterGodBlockOnlyComparison.run(level,covered,eligible,pak,indexKey,pak.resolveSibling("whole-block-only-"+card+".json"));
        }
        return report;
    }
    private Part savedPart(SectionPos s,Map<String,BuildingScene.ProjectionSlice> layers,boolean clear,BuildingScene.Box box){
        var at=new BuildingScene.Pos(s.x(),s.y(),s.z());var layer=layers.get(at.key());
        var blocks=new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,AIR,PalettedContainer.Strategy.SECTION_STATES);
        if(layer==null)return clear?new Part(blocks,signature(blocks)):null;
        var fixed=layer.uniformCell(at);
        if(fixed!=null){
            var state=resolve(fixed.block());if(!safe(state))return null;
            blocks=new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,state,PalettedContainer.Strategy.SECTION_STATES);
        }else{
            var cells=layer.localCells(at);if(cells==null)return null;
            for(int i=0;i<4096;i++){
                if(cells[i]==null){
                    if(!clear&&box.contains(new BuildingScene.Pos(s.minBlockX()+(i>>>8),s.minBlockY()+(i&15),s.minBlockZ()+((i>>>4)&15))))return null;
                    continue;
                }
                var state=resolve(cells[i].block());if(!safe(state))return null;
                if(state!=AIR)blocks.set(i>>>8,i&15,(i>>>4)&15,state);
            }
        }
        return new Part(blocks,signature(blocks));
    }
    private BlockState resolve(String name){
        return names.computeIfAbsent(name,s->{try{return BlockStateParser.parseForBlock(level.registryAccess().lookupOrThrow(Registries.BLOCK),
            new com.mojang.brigadier.StringReader(s),false).blockState();}catch(Exception e){throw new IllegalArgumentException(s,e);}});
    }
    private static boolean safe(BlockState state){
        var b=state.getBlock();
        return b.getClass().getPackageName().equals("net.minecraft.world.level.block")&&!b.hasDynamicShape()&&!state.hasDynamicLightEmission()&&!state.hasBlockEntity();
    }
    private boolean matchesOwned(SectionPos at,Part part,BuildingScene.Box box){
        var chunk=level.getChunkSource().getChunk(at.x(),at.z(),false);
        if(chunk==null||at.y()<level.getMinSection()||at.y()>=level.getMaxSection())return false;
        if(full(at,box))return part.signature.equals(liveSignatures.computeIfAbsent(at.asLong(),key->live(at)));
        var current=chunk.getSection(level.getSectionIndexFromSectionY(at.y())).getStates();
        for(int y=Math.max(box.min().y(),at.minBlockY());y<=Math.min(box.max().y(),at.maxBlockY());y++)
            for(int z=Math.max(box.min().z(),at.minBlockZ());z<=Math.min(box.max().z(),at.maxBlockZ());z++)
                for(int x=Math.max(box.min().x(),at.minBlockX());x<=Math.min(box.max().x(),at.maxBlockX());x++)
                    if(current.get(x&15,y&15,z&15)!=part.blocks.get(x&15,y&15,z&15))return false;
        return true;
    }
    private String live(SectionPos at){
        var chunk=level.getChunkSource().getChunk(at.x(),at.z(),false);
        if(chunk==null||at.y()<level.getMinSection()||at.y()>=level.getMaxSection())return "";
        var states=chunk.getSection(level.getSectionIndexFromSectionY(at.y())).getStates();
        return signature(states);
    }
    private String signature(PalettedContainer<BlockState> states){
        var first=states.get(0,0,0);
        if(!states.maybeHas(s->s!=first))return uniform(first);
        return BuildingBlockLightFingerprint.of(states,uniform);
    }
    private String uniform(BlockState state){
        return BuildingBlockLightFingerprint.uniform(state,uniform);
    }
    private static byte[] pack(DataLayer layer){
        int first=layer.get(0,0,0);if(layer.isDefinitelyHomogenous())return new byte[]{(byte)first};
        var data=layer.getData();
        for(byte b:data)if(b!=(byte)(first*17))return data.clone();
        return new byte[]{(byte)first};
    }
    private static final class Frozen implements LightChunkGetter,BlockGetter {
        final Map<Long,ProtoChunk> chunks=new HashMap<>();final int min,height;
        Frozen(Registry<Biome> biomes,int min,int height,Map<Long,Part> parts){
            this.min=min;this.height=height;
            var cols=new HashMap<Long,LevelChunkSection[]>();
            for(var entry:parts.entrySet()){
                var s=SectionPos.of(entry.getKey());var col=cols.computeIfAbsent(ChunkPos.asLong(s.x(),s.z()),k->new LevelChunkSection[height/16]);
                var section=new LevelChunkSection(entry.getValue().blocks,new LevelChunkSection(biomes).getBiomes());
                section.recalcBlockCounts();col[s.y()-(min>>4)]=section;
            }
            cols.forEach((k,v)->chunks.put(k,new ProtoChunk(new ChunkPos(k),UpgradeData.EMPTY,v,new ProtoChunkTicks<>(),new ProtoChunkTicks<>(),this,biomes,null)));
        }
        public LightChunk getChunkForLighting(int x,int z){return chunks.get(ChunkPos.asLong(x,z));}
        public BlockGetter getLevel(){return this;}
        public int getHeight(){return height;}
        public int getMinBuildHeight(){return min;}
        public BlockState getBlockState(BlockPos p){var c=getChunkForLighting(p.getX()>>4,p.getZ()>>4);return c==null?AIR:c.getBlockState(p);}
        public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
        public BlockEntity getBlockEntity(BlockPos p){throw new IllegalStateException("Static bake accessed a live entity");}
    }
}
