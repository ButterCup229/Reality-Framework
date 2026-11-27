package com.reality.neoforge.client.render.block;

import com.reality.neoforge.mixin.BuildingSkySourceAccess;
import com.reality.neoforge.creator.building.PortableDarkSky;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;
import net.minecraft.world.level.material.FluidState;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BiConsumer;

/** Frozen inputs for one spatial job. No ClientLevel, live palette, native light engine
 * or block entity is reachable from this object on a worker. Never generates a chunk. */
public final class BuildingLightVolume implements PreparedSkyLight.Inputs, BlockGetter {
    private static final BlockState AIR=Blocks.AIR.defaultBlockState();
    // Only isolated probes may turn off the new path for a paired control.
    private static final boolean PORTABLE_SKY = !Boolean.getBoolean("reality.outerGodBenchmark")
            || !"0".equals(System.getenv("RF_PORTABLE_SKY"));
    static final boolean FREEZE_OPTICS = !Boolean.getBoolean("reality.outerGodBenchmark")
            || !"0".equals(System.getenv("RF_FROZEN_LIGHT_INPUTS"));
    static final LightLayer[] LAYERS={LightLayer.BLOCK,LightLayer.SKY};
    final int min,height,low,count,channels;
    final Long2ObjectOpenHashMap<Column> columns=new Long2ObjectOpenHashMap<>();
    final BlockLightPakTrial trial;
    final ClientBlockLightPresets clientPresets;
    private final Long2ObjectMap<ClientBlockLightPresets.Key> learnable=new Long2ObjectOpenHashMap<>();
    final SkyLightPakTrial skyTrial;
    BuildingLightOptics optics;
    record DirectBlock(Long2ObjectMap<DataLayer> frames,Long2ObjectMap<BlockLightPakTrial.Frame> masks,Long2ObjectMap<DataLayer> changes,LongOpenHashSet dirty,
                       LongOpenHashSet dependencies,int correct){}
    private java.util.concurrent.CompletableFuture<DirectBlock> direct;
    private Long2ObjectMap<DataLayer> baked;
    private Long2ObjectMap<com.reality.neoforge.creator.building.BlockLightMask> mixedMasks;

    BuildingLightVolume(ClientLevel level,ClientBlockLightPresets presets) {
        min=level.getMinBuildHeight();height=level.getHeight();
        low=level.getLightEngine().getMinLightSection();count=level.getLightEngine().getLightSectionCount();
        channels=level.dimensionType().hasSkyLight()?2:1;
        trial=BlockLightPakTrial.active();
        clientPresets=trial==null && BuildingLightCadenceTrial.CLIENT_PRESETS?presets:null;
        skyTrial=SkyLightPakTrial.current();
    }

    static final class NeedsLiveWorld extends RuntimeException {
        final boolean unknownOptics;
        NeedsLiveWorld(){this("live block data");}
        NeedsLiveWorld(String reason){this(reason,false);}
        NeedsLiveWorld(String reason,boolean unknownOptics){
            super(reason,null,false,false);
            this.unknownOptics=unknownOptics;
        }
    }

    // An unfamiliar block can call arbitrary mod code for opacity, shapes or emission.
    // Keep such calls on the owning thread, including custom per-position emitters.
    private static boolean supported(BlockState s) {
        return s.getBlock().getClass().getPackageName().equals("net.minecraft.world.level.block")
                && !s.getBlock().hasDynamicLightEmission(s);
    }

    // NeoForge's default emission reads the immutable block state. A mod that
    // overrides it may depend on machine NBT or neighbors and stays on the owner.
    private static final ClassValue<Boolean> STATE_EMISSION=new ClassValue<>(){
        protected Boolean computeValue(Class<?> type){
            try{return type.getMethod("getLightEmission",BlockState.class,BlockGetter.class,BlockPos.class)
                    .getDeclaringClass()==net.neoforged.neoforge.common.extensions.IBlockExtension.class;}
            catch(ReflectiveOperationException ignored){return false;}
        }
    };

    public static boolean hasStaticPresetOptics(BlockState state){
        var block=state.getBlock();
        return supported(state) && !state.hasBlockEntity() && !block.hasDynamicShape()
                && STATE_EMISSION.get(block.getClass());
    }

    private static BlockState opticalEquivalent(BlockState state){
        var block=state.getBlock();
        if(block.hasDynamicShape()||state.hasDynamicLightEmission()||!STATE_EMISSION.get(block.getClass()))return null;
        int loss=state.getLightBlock(EmptyBlockGetter.INSTANCE,BlockPos.ZERO);
        int emission=state.getLightEmission();
        if(loss==15&&emission==0)return Blocks.STONE.defaultBlockState();
        if(loss<=1&&(!state.canOcclude()||!state.useShapeForLightOcclusion()))
            return emission==0?AIR:Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL,emission);
        // In 1.21.1 an ordinary BlockState with a static shape caches opacity and
        // all relevant face shapes. The NeoForge emission method above is the
        // state-only default. No per-position mod method is reached by this state.
        if(FREEZE_OPTICS && state.getClass()==BlockState.class)return state;
        return null;
    }

    static final class Section {
        final BlockState uniform;
        final PalettedContainer<BlockState> palette;
        final Map<BlockState,BlockState> aliases;
        final boolean mayEmit;
        it.unimi.dsi.fastutil.ints.Int2ObjectMap<BlockState> observed;
        boolean allObserved;
        Section(PalettedContainer<BlockState> source,boolean shellOnly) {
            var first=source.get(0,0,0);
            // SingleValuePalette.copy can share mutable storage with the live palette.
            boolean single=!source.maybeHas(s -> s!=first);
            uniform=single?first:null;
            palette=single?null:source.copy();
            if(shellOnly){aliases=null;mayEmit=false;return;}
            if(single?supported(first):!source.maybeHas(s -> !supported(s)))aliases=null;
            else{
                aliases=new IdentityHashMap<>();
                source.getAll(state->{if(!supported(state))aliases.put(state,opticalEquivalent(state));});
            }
            // Match NeoForge's source-list predicate while on the owner thread.
            mayEmit=source.maybeHas(s -> s.hasDynamicLightEmission()
                    || s.getLightEmission(EmptyBlockGetter.INSTANCE,BlockPos.ZERO)!=0);
        }
        BlockState raw(int x,int y,int z) { return uniform==null?palette.get(x,y,z):uniform; }
        BlockState get(int x,int y,int z) {
            var state=raw(x,y,z);
            if(aliases!=null&&aliases.containsKey(state)){
                var equivalent=aliases.get(state);
                if(equivalent==null && observed!=null)equivalent=observed.get((y<<8)|(z<<4)|x);
                if(equivalent==null)throw new NeedsLiveWorld(state.getBlock().toString(),true);
                return equivalent;
            }
            return state;
        }
    }

    final class Column implements LightChunk {
        final ChunkPos position;
        final Section[] sections;
        final boolean[] nonEmpty;
        final String[] receipts;
        final DataLayer[] importedLight;
        final com.reality.neoforge.client.buildingcache.ClientBuildingCache.StaticLightInput[] staticInputs;
        private final long[] packedSources;
        private ChunkSkyLightSources workerSources;
        final SectionPos[] lightSections;
        final boolean enabled, mayEmit;
        final byte[] skyProof;
        private int[] rays;
        final boolean[][] data;
        final DataLayer[][] old;
        Column(LevelLightEngine engine,LevelChunk chunk,BuildingLightSnapshots snapshots,boolean presetsOnly,boolean output) {
            position=chunk.getPos();
            sections=new Section[chunk.getSectionsCount()];
            nonEmpty=new boolean[sections.length];
            byte[] proofs=null;
            if(PORTABLE_SKY && channels==2 && com.reality.neoforge.client.refresh.ClientBuildingSchedule.hasSkyProofs()){
                for(int i=0;i<sections.length;i++){
                    int flags=com.reality.neoforge.client.refresh.ClientBuildingSchedule.skyProof(
                            SectionPos.asLong(position.x,(min>>4)+i,position.z));
                    if(flags!=0){if(proofs==null)proofs=new byte[sections.length];proofs[i]=(byte)flags;}
                }
            }
            skyProof=proofs;
            staticInputs=clientPresets==null?null:new com.reality.neoforge.client.buildingcache.ClientBuildingCache.StaticLightInput[sections.length];
            importedLight=staticInputs==null?null:new DataLayer[sections.length];
            receipts=trial==null && staticInputs==null?null:new String[sections.length];
            for(int i=0;i<sections.length;i++){
                var section=chunk.getSection(i);
                if(staticInputs!=null){
                    var input=com.reality.neoforge.client.buildingcache.ClientBuildingCache.staticLightInput(
                            net.minecraft.client.Minecraft.getInstance().level,SectionPos.asLong(position.x,(min>>4)+i,position.z));
                    staticInputs[i]=input;
                    if(input!=null){
                        receipts[i]=input.hash();
                        importedLight[i]=com.reality.neoforge.client.buildingcache.ClientBuildingCache.importedBlockLight(input.hash());
                    }
                }else if(receipts!=null)receipts[i]=com.reality.neoforge.client.buildingcache.ClientBuildingCache.committedLightInput(
                        net.minecraft.client.Minecraft.getInstance().level,SectionPos.asLong(position.x,(min>>4)+i,position.z));
                // Only a SHELL proof reads voxel faces. A ROOF proof uses sky
                // sources and BLOCK presets use placement receipts in the halo.
                if(presetsOnly && (!output || proofs==null ||
                        (proofs[i]&PortableDarkSky.SHELL)==0))continue;
                nonEmpty[i]=!section.hasOnlyAir();
                // Preserve noncanonical mod air too.
                if(!section.getStates().maybeHas(s -> s!=AIR))continue;
                sections[i]=new Section(section.getStates(),presetsOnly);
            }
            boolean emitter=false;
            for(var section:sections)if(section!=null&&section.mayEmit){emitter=true;break;}
            mayEmit=emitter;
            // Both maps have this world's minimum Y and bit width. Copy the native
            // packed inputs on the owner. The SKY worker constructs its private map on demand.
            packedSources=channels==2 ? ((BuildingSkySourceAccess)chunk.getSkyLightSources())
                    .reality$packedSources().getRaw().clone() : null;
            enabled=engine.lightOnInSection(SectionPos.of(chunk.getPos(),low));
            lightSections=new SectionPos[count];
            if(!presetsOnly)for(int i=0;i<count;i++)lightSections[i]=SectionPos.of(position,low+i);
            data=new boolean[channels][count];old=new DataLayer[channels][count];
            for(int c=0;c<channels;c++){
                var listener=engine.getLayerListener(LAYERS[c]);
                for(int i=0;i<count;i++){
                    if(presetsOnly){
                        if(!output)continue;
                        int sectionIndex=low+i-(min>>4);
                        if(c==0 && trial==null && (staticInputs==null || sectionIndex<0 || sectionIndex>=staticInputs.length || staticInputs[sectionIndex]==null))continue;
                        if(c==1 && (proofs==null || sectionIndex<0 || sectionIndex>=proofs.length || proofs[sectionIndex]==0))continue;
                        if(lightSections[i]==null)lightSections[i]=SectionPos.of(position,low+i);
                    }
                    var at=lightSections[i];
                    data[c][i]=engine.getDebugSectionType(LAYERS[c],at)==LayerLightSectionStorage.SectionType.LIGHT_AND_DATA;
                    var layer=listener.getDataLayerData(at);
                    old[c][i]=snapshots.freeze(at.asLong(),c,layer);
                }
            }
        }
        public BlockState getBlockState(BlockPos p){
            int index=(p.getY()>>4)-(min>>4);
            if(index<0||index>=sections.length||sections[index]==null)return AIR;
            return sections[index].get(p.getX()&15,p.getY()&15,p.getZ()&15);
        }
        int[] rays(){
            if(rays==null){
                var sources=getSkyLightSources();
                rays=new int[256];
                for(int z=0;z<16;z++)for(int x=0;x<16;x++)rays[x+16*z]=sources.getLowestSourceY(x,z);
            }
            return rays;
        }
        public ChunkSkyLightSources getSkyLightSources(){
            if(workerSources==null){
                var sources=new ChunkSkyLightSources(BuildingLightVolume.this);
                if(packedSources!=null){
                    var words=((BuildingSkySourceAccess)sources).reality$packedSources().getRaw();
                    System.arraycopy(packedSources,0,words,0,words.length);
                }
                workerSources=sources;
            }
            return workerSources;
        }
        public int getMinBuildHeight(){return min;}
        public int getHeight(){return height;}
        public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
        public BlockEntity getBlockEntity(BlockPos p){throw new NeedsLiveWorld();}
        public void findBlockLightSources(BiConsumer<BlockPos,BlockState> found){
            var pos=new BlockPos.MutableBlockPos();
            for(int i=0;i<sections.length;i++){
                var section=sections[i];
                if(section==null||!section.mayEmit)continue;
                long key=SectionPos.asLong(position.x,(min>>4)+i,position.z);
                if(baked!=null&&baked.containsKey(key))continue;
                var mask=mixedMasks==null?null:mixedMasks.get(key);
                for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int live=mask==null?65535:mask.liveX(y,z);live!=0;live&=live-1){
                    int x=Integer.numberOfTrailingZeros(live);
                    var state=section.get(x,y,z);
                    pos.set(position.getMinBlockX()+x,min+16*i+y,position.getMinBlockZ()+z);
                    if(state.getLightEmission(this,pos)>0)found.accept(pos,state);
                }
            }
        }
    }
    public LightChunk getChunkForLighting(int x,int z){return columns.get(ChunkPos.asLong(x,z));}
    public BlockGetter getLevel(){return this;}
    public int getMinBuildHeight(){return min;}
    public int getHeight(){return height;}
    public BlockEntity getBlockEntity(BlockPos p){throw new NeedsLiveWorld();}
    public BlockState getBlockState(BlockPos p){
        var c=columns.get(ChunkPos.asLong(p));
        return c==null?AIR:c.getBlockState(p);
    }
    public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}

    String receipt(int x,int y,int z){
        var c=columns.get(ChunkPos.asLong(x,z));int i=y-(min>>4);
        return c==null||c.receipts==null||i<0||i>=c.receipts.length?null:c.receipts[i];
    }

    /** An unrepresented optical state may consult its live block entity. Only columns
     * within one full horizontal section can depend on it, including at any altitude. */
    LongOpenHashSet liveDependentOutputs(LongOpenHashSet output) {
        var unknown = new LongOpenHashSet();
        for (var row : columns.long2ObjectEntrySet()) {
            for (var section : row.getValue().sections) {
                if (section != null && !section.allObserved && section.aliases != null && section.aliases.containsValue(null)) {
                    unknown.add(row.getLongKey());
                    break;
                }
            }
        }
        var affected = BuildingLightRegion.neighbors(unknown);
        affected.retainAll(output);
        return affected;
    }

    /** Called by the owner only after the preceding solver has completed. Reclassify
     * the retained geometry; an old mask from the larger job must not seed this one. */
    void restrictTo(LongOpenHashSet read) {
        columns.keySet().retainAll(read);
        learnable.clear();
        direct = null;
        baked = null;
        mixedMasks = null;
    }

    record Change(int layer,SectionPos at,DataLayer value){}
    static final class Result {
        final Map<ClientBlockLightPresets.Key,DataLayer> learned=new HashMap<>();
        final List<Change> changes=new ArrayList<>();
        final List<LongOpenHashSet> dirty=List.of(new LongOpenHashSet(),new LongOpenHashSet());
        final LongOpenHashSet bakedDirty=new LongOpenHashSet();
        int bakedSections,seamChecks,batchedSkyColumns;
        int bakedSkyColumns, nativeSkyReadColumns;
        int skyCandidates, darkSections, rejectedSky, skippedSeeds;
        long skippedSeedSlots;
        long skyProofNanos;
    }

    static boolean equal(DataLayer a,DataLayer b){
        if(a==b)return true;
        if(a==null||b==null)return false;
        if(a.isDefinitelyHomogenous()&&b.isDefinitelyHomogenous())return a.get(0,0,0)==b.get(0,0,0);
        if(!a.isDefinitelyHomogenous()&&!b.isDefinitelyHomogenous())return Arrays.equals(a.getData(),b.getData());
        var filled=a.isDefinitelyHomogenous()?a:b;
        byte value=(byte)(filled.get(0,0,0)*17);
        for(byte cell:(filled==a?b:a).getData())if(cell!=value)return false;
        return true;
    }

    private static boolean faceChanged(DataLayer a,DataLayer b,int axis,int edge){
        for(int u=0;u<16;u++)for(int v=0;v<16;v++){
            int x=axis==0?edge:u,y=axis==1?edge:axis==0?u:v,z=axis==2?edge:v;
            if(a.get(x,y,z)!=b.get(x,y,z))return true;
        }
        return false;
    }
    static void dirtyFaces(LongOpenHashSet dirty,SectionPos s,DataLayer a,DataLayer b){
        int x0=faceChanged(a,b,0,0)?-1:0, x1=faceChanged(a,b,0,15)?1:0;
        int y0=faceChanged(a,b,1,0)?-1:0, y1=faceChanged(a,b,1,15)?1:0;
        int z0=faceChanged(a,b,2,0)?-1:0, z1=faceChanged(a,b,2,15)?1:0;
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)
            dirty.add(SectionPos.asLong(s.x()+x,s.y()+y,s.z()+z));
    }

    private com.reality.neoforge.client.buildingcache.ClientBuildingCache.StaticLightInput staticInput(int x,int y,int z){
        var col=columns.get(ChunkPos.asLong(x,z));
        int i=y-(min>>4);
        return col==null||col.staticInputs==null||i<0||i>=col.staticInputs.length?null:col.staticInputs[i];
    }
    private Long2ObjectMap<BlockLightPakTrial.Frame> clientFrames(LongSet output){
        var masks=new Long2ObjectOpenHashMap<BlockLightPakTrial.Frame>();
        for(long k:output){
            var col=columns.get(k);
            for(int i=0;i<col.staticInputs.length;i++){
                if(col.staticInputs[i]==null)continue;
                int y=(min>>4)+i;
                var proof=ClientBlockLightPresets.prove(this::staticInput,col.position.x,y,col.position.z);
                if(proof==null)continue;
                long section=SectionPos.asLong(col.position.x,y,col.position.z);
                var frame=proof.key()==null?new DataLayer(proof.uniform()):clientPresets.read(proof.key());
                if(frame==null && col.importedLight[i]!=null && proof.allowsImportedLayer())
                    frame=col.importedLight[i];
                if(frame==null)learnable.put(section,proof.key());
                else masks.put(section,new BlockLightPakTrial.Frame(com.reality.neoforge.creator.building.BlockLightMask.ALL,frame));
            }
        }
        return masks;
    }
    java.util.concurrent.CompletableFuture<DirectBlock> prepareInterior(LongOpenHashSet output){
        if((trial==null && clientPresets==null)||columns.values().stream().anyMatch(c->!c.enabled))return null;
        var inputsReady=trial==null?java.util.concurrent.CompletableFuture.completedFuture(null):trial.framesReady();
        direct=inputsReady.thenApplyAsync(ignored->{
                var masks=trial==null?clientFrames(output):trial.verified(this,output);
                var frames=new Long2ObjectOpenHashMap<DataLayer>();
                var changes=new Long2ObjectOpenHashMap<DataLayer>();var dirty=new LongOpenHashSet();
                var dependencies=new LongOpenHashSet();int correct=0;
                for(var row:masks.long2ObjectEntrySet()){
                    var at=SectionPos.of(row.getLongKey());
                    var col=columns.get(ChunkPos.asLong(at.x(),at.z()));
                    var old=col.old[0][at.y()-low];var frame=row.getValue();
                    if(frame.mask()==com.reality.neoforge.creator.building.BlockLightMask.ALL)frames.put(row.getLongKey(),frame.data());
                    if(old==null)continue;
                    var ready=frame.mask().apply(old,frame.data());
                    if(equal(old,ready)){correct++;continue;}
                    changes.put(row.getLongKey(),ready);dirtyFaces(dirty,at,old,ready);
                    for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++)
                        dependencies.add(SectionPos.asLong(at.x()+x,at.y()+y,at.z()+z));
                }
                return new DirectBlock(frames,masks,changes,dirty,dependencies,correct);
        },net.minecraft.Util.backgroundExecutor()).exceptionally(error->{
            if(trial==BlockLightPakTrial.active())com.reality.neoforge.RealityMod.LOGGER.warn("Using native lighting after interior validation failed",error);
            return null;
        });
        return direct;
    }
    DirectBlock readyInterior(){return direct==null?null:direct.getNow(null);}

    /** Verify each vertical input once per frozen region. A hit installs the
     * stored layers. Only misses and their own halo require a fresh SKY engine. */
    private LongOpenHashSet installSky(SkyLightPak pak, LongOpenHashSet output, Result result) {
        long start = System.nanoTime();
        var proofs = new Long2ObjectOpenHashMap<String>();
        var missing = new LongOpenHashSet();
        for (long key : output) {
            boolean matches = pak.matches(key, k -> {
                if (!proofs.containsKey(k)) {
                    var input = columns.get(k);
                    proofs.put(k, input == null ? null : SkyLightGeometry.frozen(input));
                }
                return proofs.get(k);
            });
            var col = columns.get(key);
            if (matches) {
                for (int i = 0; i < count; i++) {
                    if ((col.old[1][i] != null) != pak.allocated(key, i)) { matches = false; break; }
                }
            }
            if (!matches) { missing.add(key); continue; }
            result.bakedSkyColumns++;
            for (int i = 0; i < count; i++) {
                var old = col.old[1][i];
                if (pak.same(key, i, old)) continue;
                var at = SectionPos.of(col.position, low + i);
                var value = pak.copy(key, i);
                result.changes.add(new Change(1, at, value));
                dirtyFaces(result.dirty.get(1), at, old, value);
            }
        }
        result.skyProofNanos += System.nanoTime() - start;
        return missing;
    }

    private final PortableSkyReplay.Geometry portableGeometry = new PortableSkyReplay.Geometry(){
        public int[] sources(int x,int z){
            var column=columns.get(ChunkPos.asLong(x,z));return column==null?null:column.rays();
        }
        public int proof(long key){
            var col=columns.get(ChunkPos.asLong(SectionPos.x(key),SectionPos.z(key)));
            int i=SectionPos.y(key)-(min>>4);
            return col!=null && col.skyProof!=null && i>=0 && i<col.skyProof.length?col.skyProof[i]:0;
        }
        public boolean sealed(int x,int y,int z){
            var col=columns.get(ChunkPos.asLong(x,z));int i=y-(min>>4);
            if(i<0||i>=col.sections.length||col.sections[i]==null)return false;
            var part=col.sections[i];
            if(part.uniform!=null)return com.reality.neoforge.creator.building.PortableDarkSky.opaque(part.uniform);
            return com.reality.neoforge.creator.building.PortableDarkSky.sealed((a,b,c)->
                    com.reality.neoforge.creator.building.PortableDarkSky.opaque(part.palette.get(a,b,c)));
        }
    };

    /** Only explicitly certified dark sections qualify for the pre-placement-complete pass.
     * Published topology and the complete frozen source columns are checked again on the owner. */
    Result preparedDark(LongOpenHashSet output) {
        var result = new Result();
        if (channels < 2 || skyTrial != null) return result;
        var zero = new DataLayer();
        for (long key : output) {
            var col = columns.get(key);
            if(col.skyProof==null)continue;
            int cx=col.position.x,cz=col.position.z;
            int ceiling=Integer.MIN_VALUE;
            boolean checkedRoof=false;
            for (int j=0;j<col.skyProof.length;j++){
                int flags=col.skyProof[j],y=(min>>4)+j,i=y-low;
                if(flags==0 || col.old[1][i]==null)continue;
                if(!checkedRoof && (flags&PortableDarkSky.ROOF)!=0){
                    ceiling=PortableDarkSky.darkThrough(cx,cz,portableGeometry);
                    checkedRoof=true;
                }
                if(!PortableSkyReplay.certifiedDark(portableGeometry,flags,cx,y,cz,ceiling))continue;
                result.darkSections++;
                if(equal(col.old[1][i],zero))continue;
                var at=col.lightSections[i];
                result.changes.add(new Change(1,at,zero));
                dirtyFaces(result.dirty.get(1),at,col.old[1][i],zero);
            }
        }
        return result;
    }

    int portableProof(SectionPos at) { return portableGeometry.proof(at.asLong()); }

    boolean sameSkySources(long key, LevelChunk chunk) {
        return channels < 2 || java.util.Arrays.equals(columns.get(key).packedSources,
                ((BuildingSkySourceAccess)chunk.getSkyLightSources()).reality$packedSources().getRaw());
    }

    Result solve(LongOpenHashSet output) {
        var result=new Result();
        for(var col:columns.values())if(!col.enabled)throw new NeedsLiveWorld("unfinished chunk");
        // The dispatcher starts this task only after this batch is classified.
        // The owner can publish the same verified interiors while it runs.
        for(int c=0;c<channels;c++){
            if(Thread.currentThread().isInterrupted())throw new CancellationException();
            var layer=LAYERS[c];
            boolean sky=layer==LightLayer.SKY;
            var solveOutput = output;
            LongOpenHashSet skyInputs = null;
            if (sky && skyTrial != null) {
                var pak = skyTrial.ready();
                if (pak != null) {
                    solveOutput = installSky(pak, output, result);
                    if (solveOutput.isEmpty()) continue;
                    if (solveOutput.size() < output.size()) skyInputs = BuildingLightRegion.neighbors(solveOutput);
                }
            }
            if (sky) result.nativeSkyReadColumns = skyInputs == null ? columns.size() : skyInputs.size();
            if(!sky&&direct!=null){
                var ready=readyInterior();if(ready!=null)baked=ready.frames();
            }
            // A complete column halo is 16 blocks wide. With no emitters in that
            // volume an external block-light source cannot illuminate the output.
            boolean dark=!sky&&columns.values().stream().noneMatch(col->col.mayEmit);
            if(dark){
                var zero=new DataLayer();
                for(var it=output.iterator();it.hasNext();){
                    long key=it.nextLong();var cp=new ChunkPos(key);var col=columns.get(key);
                    for(int i=0;i<count;i++){
                        var old=col.old[c][i];
                        if(old==null||equal(old,zero))continue;
                        var at=SectionPos.of(cp,low+i);
                        result.changes.add(new Change(c,at,new DataLayer()));
                        boolean certified=baked!=null&&baked.containsKey(at.asLong())&&equal(baked.get(at.asLong()),zero);
                        dirtyFaces(certified?result.bakedDirty:result.dirty.get(c),at,old,zero);
                    }
                }
                continue;
            }
            var engine=new LevelLightEngine(this,c==0,c==1);
            var listener=engine.getLayerListener(layer);
            for(var row:columns.long2ObjectEntrySet()){
                if (skyInputs != null && !skyInputs.contains(row.getLongKey())) continue;
                var cp=new ChunkPos(row.getLongKey());var col=row.getValue();
                for(int i=0;i<col.sections.length;i++)if(col.nonEmpty[i])
                    listener.updateSectionStatus(SectionPos.of(cp,(min>>4)+i),false);
            }
            listener.runLightUpdates();
            PortableSkyReplay portable=null;
            if(sky && skyTrial==null && solveOutput.longStream().anyMatch(k->columns.get(k).skyProof!=null)){
                long begin=System.nanoTime();
                portable=PortableSkyReplay.classify(portableGeometry,solveOutput,low,low+count,listener);
                result.skyCandidates=portable.candidates;result.darkSections=portable.dark;result.rejectedSky=portable.rejected;
                result.skyProofNanos+=System.nanoTime()-begin;
            }
            if(!sky&&baked!=null&&!readyInterior().masks().isEmpty()){
                var partial=new Long2ObjectOpenHashMap<DataLayer>();
                mixedMasks=new Long2ObjectOpenHashMap<>();
                for(var row:readyInterior().masks().long2ObjectEntrySet()){
                    var f=row.getValue();
                    if(f.mask()==com.reality.neoforge.creator.building.BlockLightMask.ALL)continue;
                    mixedMasks.put(row.getLongKey(),f.mask());partial.put(row.getLongKey(),f.data());
                }
                result.bakedSections=baked.size()+mixedMasks.size();
                result.seamChecks=com.reality.neoforge.creator.building.PreparedBlockLightPropagation.seedForLiveNeighbors(engine,baked,mixedMasks,partial);
            }
            // Both layers start from committed geometry. A disabled live column
            // is still receiving its chunk payload and cannot supply a baked seam.
            var counts=portable!=null && portable.dark>0?new PreparedSkyLight.Counts():null;
            var directSky=sky&&(PreparedSkyLight.TRIAL || counts!=null)?PreparedSkyLight.attach(this,listener,low,low+count,counts):null;
            for(var row:columns.long2ObjectEntrySet()){
                if (skyInputs != null && !skyInputs.contains(row.getLongKey())) continue;
                var cp=new ChunkPos(row.getLongKey());
                if(portable!=null && !portable.needsInput(row.getLongKey())){
                    result.skippedSeeds++;result.nativeSkyReadColumns--;continue;
                }
                if(directSky==null)listener.propagateLightSources(cp);
                else directSky.seed(cp,portable==null?null:portable.inputSlices(row.getLongKey()));
            }
            if(directSky!=null)result.batchedSkyColumns=result.nativeSkyReadColumns;
            if(counts!=null)result.skippedSeedSlots=counts.skippedSeedSlots;
            do{listener.runLightUpdates();}while(listener.hasLightWork());
            var zero=new DataLayer();var full=new DataLayer(15);
            for(var it=solveOutput.iterator();it.hasNext();){
                long k=it.nextLong();var cp=new ChunkPos(k);var col=columns.get(k);
                for(int i=0;i<count;i++){
                    var at=SectionPos.of(cp,low+i);
                    int mounted=portable==null?-1:portable.value(at.asLong());
                    var old=col.old[c][i];var next=mounted<0?listener.getDataLayerData(at):mounted==0?zero:full;
                    var certified=sky||baked==null||next==null?null:baked.get(at.asLong());
                    if(certified!=null)next=certified;
                    else if(!sky&&next!=null&&direct!=null&&readyInterior()!=null){
                        var mixed=readyInterior().masks().get(at.asLong());
                        if(mixed!=null)next=mixed.mask().apply(next,mixed.data());
                    }
                    if(!sky && next!=null && certified==null && learnable.containsKey(at.asLong()))
                        result.learned.put(learnable.get(at.asLong()),next.copy());
                    if(equal(old,next))continue;
                    if(old==null||next==null)throw new NeedsLiveWorld("layer topology");
                    result.changes.add(new Change(c,at,mounted<0?next:new DataLayer(mounted)));
                    dirtyFaces(certified!=null?result.bakedDirty:result.dirty.get(c),at,old,next);
                }
            }
        }
        return result;
    }
}
