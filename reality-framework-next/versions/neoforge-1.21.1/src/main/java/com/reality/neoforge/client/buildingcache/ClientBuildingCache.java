package com.reality.neoforge.client.buildingcache;
import com.reality.common.diagnostics.BuildingFlowTrace;

import com.reality.common.creator.building.cache.BoundedControlDrain;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import com.reality.common.creator.building.cache.BuildingSliceHeights;
import com.reality.common.creator.building.cache.BuildingSectionManifest;
import com.reality.common.creator.building.cache.GenerationalPaletteContainer;

import com.reality.common.diagnostics.PipelineMetrics;
import static com.reality.common.diagnostics.PipelineMetrics.Stage.*;
import com.reality.neoforge.network.creator.*;
import com.reality.neoforge.creator.building.BuildingTransferTuning;
import com.reality.neoforge.client.work.BoundedCompositionWork;
import com.reality.neoforge.client.work.ClientWorkAllocation;
import com.reality.neoforge.creator.building.BuildingTransferWorkers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import com.mojang.brigadier.StringReader;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Disk IO/decompression are background work. Only a bounded diff application touches the client world. */
public final class ClientBuildingCache {
    /** Zero drains all ready structural work; network admission is tracked separately. */
    private static final int APPLY_SECTIONS_OVERRIDE=Boolean.getBoolean("reality.outerGodBenchmark")
            ?Math.max(-1,Integer.getInteger("reality.buildingApplySectionsPerTick",-1)):-1;
    /** Count admission precedes structural work; completed sections do not pay again at refresh. */
    public static int applySectionsPerTick(){return APPLY_SECTIONS_OVERRIDE>=0?APPLY_SECTIONS_OVERRIDE:
            com.reality.neoforge.client.refresh.ClientRenderConfig.sections();}
    private record Section(ResourceLocation dimension,long pos){}
    private record Column(ResourceLocation dimension,long pos){}
    /** Same access-order map and eviction policy, with a small coordinate index.
     * A native column packet invalidates just that column, not every cached view.
     * Owner-thread only; the index never supplies an applied-hash proof itself. */
    private static final class AppliedHashes extends LinkedHashMap<Section,String>{
        private final Map<Column,Set<Section>> columns=new HashMap<>();
        AppliedHashes(){super(64,.75f,true);}
        private static Column column(Section key){return new Column(key.dimension,
                net.minecraft.world.level.ChunkPos.asLong(SectionPos.x(key.pos),SectionPos.z(key.pos)));}
        @Override public String put(Section key,String value){
            var old=super.put(key,value);
            if(old==null)columns.computeIfAbsent(column(key),ignored->new HashSet<>()).add(key);return old;
        }
        @Override public String remove(Object key){
            var old=super.remove(key);
            if(old!=null&&key instanceof Section section){var col=column(section);var members=columns.get(col);
                if(members!=null){members.remove(section);if(members.isEmpty())columns.remove(col);}}
            return old;
        }
        @Override public void clear(){super.clear();columns.clear();}
        void invalidateColumn(ResourceLocation dimension,int x,int z){
            var members=columns.remove(new Column(dimension,net.minecraft.world.level.ChunkPos.asLong(x,z)));
            if(members!=null)for(var key:members)super.remove(key);
        }
    }
    static final class Warm {
        final BuildingCacheBlob blob;
        // One resolved reference per blob palette entry; blob already owns the cell indices.
        // No second 4096-reference array remains resident in the warm cache.
        final BlockState[] palette;
        final BlockState uniformState;
        final BitSet managed;
        final ClientSectionReplacement.Prepared preparedSection;
        final ClientSectionDifference.Prepared airSource;
        final BuildingSliceHeights heightIndex;
        final boolean heightIndexLoaded;
        private boolean checkedSkyIndex;
        private boolean checkedBlockOptics;
        private StaticLightInput blockOptics;
        private SparseSectionFill indexedSky;
        final CachePersistenceReceipt persistence=new CachePersistenceReceipt();

        StaticLightInput blockOptics(String hash){
            if(checkedBlockOptics)return blockOptics;
            checkedBlockOptics=true;
            if(blob.cellCount()!=4096 || managed.cardinality()!=4096)return null;
            int low=15,high=0;
            for(var state:palette){
                if(state==null)continue;
                if(!com.reality.neoforge.client.render.block.BuildingLightVolume.hasStaticPresetOptics(state))return null;
                int value=state.getLightEmission();
                low=Math.min(low,value);high=Math.max(high,value);
            }
            return blockOptics=new StaticLightInput(hash,low,high);
        }

        Warm(BuildingCacheBlob blob, BlockState[] states) {
            this(blob, resolvePalette(blob,states), true);
        }
        private static BlockState[] resolvePalette(BuildingCacheBlob blob,BlockState[] states) {
            var palette=new BlockState[blob.palette().size()+1];
            for(int i=blob.nextCell(0);i>=0;i=blob.nextCell(i+1))palette[blob.paletteIndex(i)]=states[i];
            return palette;
        }
        private Warm(BuildingCacheBlob blob, BlockState[] palette, boolean resolved) {
            this(blob,palette,resolved,null,null);
        }
        private Warm(BuildingCacheBlob blob, BlockState[] palette, boolean resolved,byte[] savedIndex,String hash) {
            this(blob, palette, resolved, savedIndex, hash, null);
        }
        private Warm(BuildingCacheBlob blob, BlockState[] palette, boolean resolved,byte[] savedIndex,String hash,
                     BuildingCachePayload offer) {
            this.blob = blob;
            this.palette = palette;
            BlockState uniform = blob.cellCount() == 4096 ? palette[1] : null;
            for (int index = 2; uniform != null && index < palette.length; index++) {
                if (palette[index] != uniform) uniform = null;
            }
            uniformState = uniform;
            managed = new BitSet(4096);
            if (blob.cellCount() == 4096) {
                for (int index = 0; index < 4096; index++) {
                    if (blob.managed(index)) managed.set(index);
                }
            }
            if (offer != null) BuildingFlowTrace.point("C_PLACE_START", offer.sequence(), offer.section(), hash, 0);
            preparedSection = ClientSectionReplacement.Prepared.fromPalette(blob, palette);
            if (offer != null) BuildingFlowTrace.point("C_PLACE_DONE", offer.sequence(), offer.section(), hash,
                    preparedSection == null ? 0 : 4096);
            airSource = !BuildingTransferTuning.PLACEMENT_REFERENCE && preparedSection != null && !preparedSection.clearsToAir()
                    ? ClientSectionDifference.fromAir(blob, palette) : null;
            BuildingSliceHeights index=null;boolean loaded=false;
            if(preparedSection!=null){
                byte[] flags=ClientHeightmapUpdates.predicateFlags(palette);
                if(savedIndex!=null)try{index=BuildingSliceHeights.decode(savedIndex,hash,flags);loaded=true;}catch(java.io.IOException ignored){}
                if(index==null)index=BuildingSliceHeights.create(blob,flags);
            }
            heightIndex=index;heightIndexLoaded=loaded;
        }

        // Only the client owner asks after an actual switch has established canonical air.
        // Keep the proof with this decoded palette and its verified section-height index.
        SparseSectionFill skyFromHeights() {
            if (!checkedSkyIndex) {
                indexedSky = SparseSectionFill.fromHeights(heightIndex, palette);
                checkedSkyIndex = true;
            }
            return indexedSky;
        }
        BlockState state(int index) { return palette[blob.paletteIndex(index)]; }
        boolean batchAir() {
            if(uniformState==null||blob.palette().size()!=1)return false;
            return switch(blob.palette().getFirst()) {case "minecraft:air","minecraft:cave_air","minecraft:void_air" -> true;default -> false;};
        }
        BuildingCacheBlob blob() { return blob; }
        long bytes() {
            return blob.estimatedBytes() + 640 + CachePersistenceReceipt.ESTIMATED_BYTES + palette.length * 8L
                    + (preparedSection == null ? 0 : preparedSection.estimatedBytes())
                    + (heightIndex == null ? 0 : heightIndex.estimatedBytes() + 32)
                    + (airSource == null ? 0 : airSource.estimatedBytes());
        }

        boolean matches(net.minecraft.world.level.chunk.LevelChunkSection section,int index,boolean tainted) {
            // Exact state identity also distinguishes ordinary air from cave/void air.
            return index == 0 && !tainted && uniformState != null
                    && !section.getStates().maybeHas(state -> state != uniformState);
        }
    }
    private static final class Use {
        final BuildingCachePayload message;
        final BuildingSectionManifest manifest;
        final long created=ticks;
        int index;
        String baseline;
        boolean tainted,sectionAttempted,diffRequested,diffDone,lightweight,wroteBlocks;
        long diffAt;
        BitSet differences;
        ClientSectionDifference.Prepared lightInputs;
        SectionWorkBatch.Ticket<Warm,SparseSectionFill> sparseFill;
        SparseSectionFill indexedFill;
        Use(BuildingCachePayload message,String baseline){this(message,baseline,null);}
        Use(BuildingCachePayload message,String baseline,BuildingSectionManifest manifest){
            this.message=message;this.baseline=baseline;this.manifest=manifest;
        }
        // Called during native callbacks too, so the next cell cannot use an old snapshot.
        void invalidate(){
            baseline=null;tainted=true;differences=null;lightInputs=null;indexedFill=null;
            if(sparseFill!=null)sparseFill.cancel();
            sparseFill=null;
        }
    }
    private static final Map<String,BuildingCachePayload> offers=new LinkedHashMap<>();
    // Cold bulk USEs carry their verified-cache bytes, avoiding a per-section NEED round trip.
    // Keep bodies outside offer/use metadata so repeated hashes and old offers cannot pin unbounded data.
    private static final Map<String,byte[]> inline=new HashMap<>();
    private static long inlineBytes;
    private static long seenUseSequence,reportedUseSequence;
    private static boolean receiptsPending;
    private static boolean progressChannel;
    private static boolean admissionChannel;
    private static boolean pipelinedSource;
    private static long admittedSequence;
    private static long admissionTick;
    private static final CacheProgressReceipt progressReceipt=new CacheProgressReceipt();
    private static long progressSent;
    public record ProgressDiagnostics(boolean dedicated,long sent,long watermark){}
    public static ProgressDiagnostics progressDiagnostics(){return new ProgressDiagnostics(progressChannel,progressSent,reportedUseSequence);}
    public record FlowDiagnostics(int uses,int ready,int waitingDiff,int waitingContent,long oldestTicks,int repairs,int controls,int decoderQueued,int decoderActive,int decoderPeak,long preparedLightCells,long runtimeSparseSections,long sparseJobs,long sparseItems,long indexedFills,long indexedHeightColumns){}
    /** Client-thread diagnostic snapshot only, sampled by the opt-in harness. */
    public static FlowDiagnostics flowDiagnostics(){
        int missing=0,diff=0,repairs=0;long oldest=0;
        for(var use:uses.values()){oldest=Math.max(oldest,ticks-use.created);if(!hot.containsKey(use.message.hash()))missing++;else if(use.diffRequested&&(!use.diffDone||use.sparseFill!=null&&!use.sparseFill.ready()))diff++;}
        for(var request:reliable.keySet())if(request.action()==BuildingCacheRequest.FALLBACK)repairs++;
        return new FlowDiagnostics(uses.size(),uses.size()-missing-diff,diff,missing,oldest,repairs,requests.size(),decoder==null?0:decoder.getQueue().size(),decoder==null?0:decoder.getActiveCount(),decoder==null?0:decoder.getLargestPoolSize(),ClientSectionReplacement.preparedLightCells,ClientSectionReplacement.runtimeSparseSections,sparseJobs,sparseItems,indexedFills,ClientHeightmapUpdates.indexedCalibrations());
    }
    private static final Map<String,Warm> hot=new LinkedHashMap<>(64,.75f,true);
    private static final Map<Section,Use> uses=new LinkedHashMap<>();
    private static long orderedTick=Long.MIN_VALUE;
    private record ScheduledUse(Section key,Use use,SectionPos section,com.reality.neoforge.creator.building.BuildingUpdateOrder.ApplicationKey order,int rank){}
    private static final com.reality.common.creator.building.cache.TickWorkBudget applyBudget=new com.reality.common.creator.building.cache.TickWorkBudget();
    private static boolean applicationReady;
    private static long continuationPasses;
    public static long continuationPasses(){return continuationPasses;}
    // Hashes only: this index must not pin decoded sections outside the RAM-cache budget.
    private static final AppliedHashes appliedHashes=new AppliedHashes();
    private static final Map<Section,Long> sequences=new LinkedHashMap<>();
    private static final Map<String,Long> waiting=new LinkedHashMap<>();
    private static final Map<String,Integer> attempts=new HashMap<>();
    private static final Set<String> checking=new HashSet<>();
    private static final Set<String> composing=new HashSet<>();
    private static final Set<String> settled=new HashSet<>(),notified=new HashSet<>();
    // Any offer received during a cleanup pins its content; guard is shared with the deletion worker.
    private static final Set<String> protectedHashes=new HashSet<>();
    private static final GenerationalPaletteContainer<BlockState> paletteContainer=new GenerationalPaletteContainer<>(256);
    private static final ArrayDeque<BuildingCacheRequest> requests=new ArrayDeque<>();
    // Admission can reject legitimate bursts too. Retry important messages until acknowledged,
    // with a bounded queue and staggered deadlines; never turn rejection into a request loop.
    private record Retry(long next,int attempts){}
    private static final Map<BuildingCacheRequest,Retry> reliable=new LinkedHashMap<>();
    private static final Map<String,String> tagged=new LinkedHashMap<>();
    private record StoreKey(String hash,String owner){}
    private record StoreWrite(StoreKey key,byte[] body,BuildingDiskCache target,long generation,BuildingSliceHeights index,CachePersistenceReceipt receipt){
        long bytes(){return (body==null?0:body.length)+(index==null?0:index.estimatedBytes());}
    }
    // Compressed bytes only. A slow disk must neither stall decoded sections nor
    // silently discard a normal burst as soon as the 32-task IO queue fills.
    private static final Map<StoreKey,StoreWrite> pendingStores=new LinkedHashMap<>();
    private static long pendingStoreBytes;
    private static final int MAX_PENDING_STORES=8192;
    private static final long MAX_PENDING_STORE_BYTES=16L*1048576;
    private static ThreadPoolExecutor io,decoder;private static BuildingDiskCache disk;
    // Workers raise one flag for the regular frame pump. No render-thread callback per slice.
    private static final java.util.concurrent.atomic.AtomicBoolean sparseReady = new java.util.concurrent.atomic.AtomicBoolean();
    private static long sparseJobs,sparseItems,indexedFills;
    private static BuildingTransferWorkers decodeAllocation;
    private static BoundedCompositionWork<Warm> composer;
    private static UUID session;private static String scope="",status="尚未连接建筑缓存";
    private static volatile long generation;
    private static long retained,ticks,received,hits,cleanToken,cleanDeadline,deleted,applied,changed,skipped,applyNanos,maxApplyNanos,applyTicks;private static boolean scanning,scanDone;
    private static final class Scan {DirectoryStream<Path> inventory;Iterator<Path> files;volatile boolean closed; synchronized void close(){closed=true;try{if(inventory!=null)inventory.close();}catch(Exception ignored){}}}
    private static Scan scan;
    private static Object level;
    private static BlockPos applyingCell;private static BlockState applyingState;
    private ClientBuildingCache(){}
    private static BuildingCachePayload envelope(BuildingCachePayload p){return new BuildingCachePayload(p.action(),p.session(),p.scope(),p.sequence(),p.dimension(),p.section(),p.hash(),p.owner(),new byte[0]);}
    private static void dropInline(String hash){var old=inline.remove(hash);if(old!=null)inlineBytes-=old.length;}
    public record Diagnostics(long memoryBytes,long receivedBytes,long hits,long deleted,int pendingUses,int pendingDownloads){}
    public static Diagnostics diagnostics(){return new Diagnostics(retained,received,hits,deleted,uses.size(),waiting.size()+checking.size());}
    public record MemoryDiagnostics(int entries,long retainedBytes,long budgetBytes,long resolvedReferenceBytes,long formerReferenceBytes){}
    public static MemoryDiagnostics memoryDiagnostics(){long references=0;for(var warm:hot.values())references+=warm.palette.length*8L;return new MemoryDiagnostics(hot.size(),retained,com.reality.neoforge.client.refresh.ClientRenderConfig.buildingCacheBytes(),references,hot.size()*16384L);}
    private static long airBatches,airUnchanged,airOwnershipOnly,airCleared,airBeforeQueue;
    public record AirDiagnostics(long batches,long unchanged,long ownershipOnly,long cleared,long completedBeforeQueue){}
    public static AirDiagnostics airDiagnostics(){return new AirDiagnostics(airBatches,airUnchanged,airOwnershipOnly,airCleared,airBeforeQueue);}
    private static long heightIndexBuilt,heightIndexLoaded,repeatedBeforeQueue;
    public record IndexDiagnostics(long built,long loaded,long lookupHits,long repeatedBeforeQueue){}
    public static IndexDiagnostics indexDiagnostics(){return new IndexDiagnostics(heightIndexBuilt,heightIndexLoaded,ClientHeightmapUpdates.indexHits(),repeatedBeforeQueue);}
    public record SkySourceDiagnostics(long fullRebuilds,long scannedColumns,long skippedColumns,long dynamicFallbacks){}
    public static SkySourceDiagnostics skySourceDiagnostics(){var d=ClientSkySourceUpdates.diagnostics();return new SkySourceDiagnostics(d.fullRebuilds(),d.scannedColumns(),d.skippedColumns(),d.dynamicFallbacks());}
    private static long persisted,persistBusy,persistFailed;
    public record StorageDiagnostics(int pendingIo,int pendingWrites,long pendingBytes,long completed,long busy,long failed){}
    public static StorageDiagnostics storageDiagnostics(){return new StorageDiagnostics(io==null?0:io.getQueue().size()+io.getActiveCount(),pendingStores.size(),pendingStoreBytes,persisted,persistBusy,persistFailed);}
    public record ApplyDiagnostics(long cells,long changed,long skipped,long ticks,double totalMillis,double maxMillis,long renderNotifications){}
    private static long replacedSections,replacedCells,replacementNanos;
    private static long appliedRenderNotifications;
    public record SectionApplyDiagnostics(long sections,long changed,double millis){}
    public static SectionApplyDiagnostics sectionApplyDiagnostics(){return new SectionApplyDiagnostics(replacedSections,replacedCells,replacementNanos/1e6);}
    public static ApplyDiagnostics applyDiagnostics(){return new ApplyDiagnostics(applied,changed,skipped,applyTicks,applyNanos/1e6,maxApplyNanos/1e6,appliedRenderNotifications);}
    public static String status(){return status+" · 内存 "+(retained/1048576)+" MiB · 下载 "+(received/1024)+" KiB · 命中 "+hits+" · "+ClientWorkAllocation.status();}
    // 世界／连接切换先使代际失效，再取消后台工作和释放索引；回调仍须检查捕获的 generation。
    // 只清内存生命周期，不将磁盘缓存当作无条件可删除的临时文件。
    public static void clear(){
        com.reality.neoforge.client.render.block.SpatialBuildingLight.sessionChanged();
        com.reality.neoforge.creator.building.BuildingCardInventories.clearClient();
        orderedTick=Long.MIN_VALUE;
        sparseReady.set(false);
        sparseJobs=sparseItems=indexedFills=0;
        ClientSectionReplacement.runtimeSparseSections=ClientSectionReplacement.preparedLightCells=0;
        applyBudget.clear();applicationReady=false;continuationPasses=0;
        com.reality.neoforge.client.render.block.BuildingLightBatch.clear();
        ClientHeightmapUpdates.clear();
        ClientSkySourceUpdates.clear();
        heightIndexBuilt=heightIndexLoaded=repeatedBeforeQueue=0;
        airBatches=airUnchanged=airOwnershipOnly=airCleared=airBeforeQueue=0;
        replacedSections=replacedCells=replacementNanos=0;
        persisted=persistBusy=persistFailed=0;
        pendingStores.clear();pendingStoreBytes=0;
        inline.clear();inlineBytes=0;
        seenUseSequence=reportedUseSequence=0;receiptsPending=false;
        progressChannel=false;admissionChannel=false;pipelinedSource=false;admittedSequence=0;admissionTick=-1;progressReceipt.clear();progressSent=0;
        appliedRenderNotifications=0;
        paletteContainer.advanceGeneration();
        generation++;if(composer!=null)composer.close();composer=null;ClientWorkAllocation.reset();
        if(io!=null)io.shutdownNow();io=null;if(decoder!=null)decoder.shutdownNow();decoder=null;disk=null;session=null;importedLight.clear();scope="";offers.clear();hot.clear();uses.clear();sequences.clear();waiting.clear();attempts.clear();checking.clear();settled.clear();notified.clear();requests.clear();reliable.clear();tagged.clear();synchronized(protectedHashes){protectedHashes.clear();}
        if(scan!=null)scan.close();scan=null;scanning=false;scanDone=false;cleanToken=0;level=null;retained=received=hits=deleted=0;status="尚未连接建筑缓存";
        appliedHashes.clear();composing.clear();applyingCell=null;applyingState=null;applied=changed=skipped=applyNanos=maxApplyNanos=applyTicks=0;
    }
    private static boolean queue(int action,long seq,String hash,String owner){
        if(session==null||requests.size()>=4096)return false;var message=new BuildingCacheRequest(action,session,seq,hash,owner);
        // Opportunistic HAVE notices must leave room for correctness-critical repairs.
        // Dense switches can prepare hundreds of distinct hashes per second while controls stay rate limited.
        if(action==BuildingCacheRequest.HAVE&&(requests.size()>=1024||reliable.size()>=1024))return false;
        if(reliable.containsKey(message))return true;
        if(action==BuildingCacheRequest.READY||action==BuildingCacheRequest.HAVE||action==BuildingCacheRequest.FALLBACK){if(reliable.size()>=4096)return false;reliable.put(message,new Retry(Long.MAX_VALUE,0));}
        if(action==BuildingCacheRequest.FALLBACK||action==BuildingCacheRequest.READY)requests.addFirst(message);else requests.add(message);return true;
    }
    private static void rememberSequence(Section section,long sequence){sequences.put(section,sequence);while(sequences.size()>16384)sequences.remove(sequences.keySet().iterator().next());}
    /** Real packets/prediction may change cells after a cached application; never trust that baseline again. */
    // 原版数据包或本地预测改变世界后，旧哈希不再代表当前切片；继续按它做稀疏差分会遗漏需要恢复的格子。
    public static void nativeChanged(BlockPos pos,BlockState next){
        ClientHeightmapUpdates.nativeChanged(pos);
        ClientSkySourceUpdates.invalidate(pos.getX()>>4,pos.getZ()>>4);
        if(appliedHashes.isEmpty()&&uses.isEmpty()||pos.equals(applyingCell)&&next==applyingState)return;
        var mc=Minecraft.getInstance();if(mc.level==null)return;var section=new Section(mc.level.dimension().location(),SectionPos.asLong(pos));
        appliedHashes.remove(section);var use=uses.get(section);if(use!=null)use.invalidate();
    }
    /** Native light/ownership packets can change the coverage mask without changing
     * any block state. Such a slice no longer has proof of the prior complete hash. */
    public static void nativeOwnershipChanged(ResourceLocation dimension,BlockPos pos){
        var section=new Section(dimension,SectionPos.asLong(pos));
        appliedHashes.remove(section);var use=uses.get(section);if(use!=null)use.invalidate();
    }
    public static void unload(int x,int z){
        com.reality.neoforge.client.refresh.ClientBuildingSchedule.unload(x,z);
        ClientHeightmapUpdates.invalidate(x,z);
        ClientSkySourceUpdates.invalidate(x,z);
        var mc=Minecraft.getInstance();if(mc.level==null)return;var dimension=mc.level.dimension().location();
        appliedHashes.invalidateColumn(dimension,x,z);uses.keySet().removeIf(key->inColumn(key,dimension,x,z));
    }
    /** A full vanilla chunk packet replaces palettes without setBlockState callbacks.
     * Even a still-loaded column must lose its old sparse-application baseline. */
    public static void nativeColumnLoaded(int x,int z){
        ClientHeightmapUpdates.invalidate(x,z);
        ClientSkySourceUpdates.invalidate(x,z);
        var mc=Minecraft.getInstance();if(mc.level==null)return;var dimension=mc.level.dimension().location();
        appliedHashes.invalidateColumn(dimension,x,z);
        for(var iterator=uses.entrySet().iterator();iterator.hasNext();){
            var entry=iterator.next();
            if(inColumn(entry.getKey(),dimension,x,z)){iterator.remove();fallback(entry.getValue());}
        }
    }
    private static boolean inColumn(Section key,ResourceLocation dimension,int x,int z){return key.dimension.equals(dimension)&&SectionPos.x(key.pos)==x&&SectionPos.z(key.pos)==z;}
    private static void fallback(Use use){
        if(use.sparseFill!=null)use.sparseFill.cancel();
        queue(BuildingCacheRequest.FALLBACK,use.message.sequence(),use.message.hash(),"");
    }
    public static boolean structurePending(){return !uses.isEmpty()||reliable.keySet().stream().anyMatch(r->r.action()==BuildingCacheRequest.FALLBACK);}
    /** Client-thread query used to reserve frame time for pending structure writes. */
    public static boolean hasPendingSectionUses() { return !uses.isEmpty(); }
    // Immutable frames are collected on the client owner. Workers receive snapshots, never this map.
    private static final Map<String,net.minecraft.world.level.chunk.DataLayer> importedLight=new LinkedHashMap<>(64,.75f,true);
    public static void acceptBlockPreset(com.reality.neoforge.network.creator.BuildingBlockPresetPayload p){
        if(!p.session().equals(session))return;
        importedLight.put(p.hash(),new net.minecraft.world.level.chunk.DataLayer(p.frame()));
        if(importedLight.size()>4096)importedLight.remove(importedLight.keySet().iterator().next());
    }
    public static net.minecraft.world.level.chunk.DataLayer importedBlockLight(String hash){return importedLight.get(hash);}
    public record StaticLightInput(String hash,int minimumEmission,int maximumEmission){}

    /** Only complete, actually applied vanilla geometry can certify an ordinary BLOCK preset. */
    public static StaticLightInput staticLightInput(net.minecraft.client.multiplayer.ClientLevel world,long position){
        String hash=committedLightInput(world,position);
        if(hash==null)return null;
        var warm=hot.get(hash);
        return warm==null?null:warm.blockOptics(hash);
    }
    /** Owner-thread structural receipt for an isolated light-pack trial. Outstanding
     * uses and native edits already invalidate the same proof used by structural diff. */
    public static String committedLightInput(net.minecraft.client.multiplayer.ClientLevel world,long position){
        if(world==null||level!=world||session==null)return null;
        var key=new Section(world.dimension().location(),position);
        return uses.containsKey(key)?null:appliedHashes.get(key);
    }
    public static boolean presentationPending(){return structurePending();}
    private static boolean submit(Runnable action){if(io==null)return false;try{io.execute(PipelineMetrics.queued(action));return true;}catch(RejectedExecutionException e){return false;}}
    private static boolean decoderHeadroom() { return ClientWorkAllocation.compositionLimit() > 1; }
    private static boolean decode(Runnable action) {
        if (decoder == null) return false;
        if (decodeAllocation != null) decodeAllocation.beforeSubmit(decoder, ticks, ClientBuildingCache::decoderHeadroom);
        try {
            decoder.execute(PipelineMetrics.queued(action));
            return true;
        } catch (RejectedExecutionException fullOrClosed) {
            return false;
        }
    }
    /** Capture on the client thread; reuse the bounded decoder, leaving four slots for
     * incoming content. Overload immediately retains the existing synchronous path. */
    private static boolean awaitDifference(Section key,Use use,Warm warm,net.minecraft.world.level.chunk.LevelChunkSection section,
                                           SectionWorkBatch<Warm,SparseSectionFill> batch) {
        if(use.index!=0||use.tainted||warm.preparedSection==null)return false;
        if(!use.diffRequested) {
            use.diffRequested=true;use.diffAt=ticks;
            if (warm.airSource != null && !section.getStates().maybeHas(
                    state -> state != net.minecraft.world.level.block.Blocks.AIR.defaultBlockState())) {
                use.differences = warm.airSource.changed();
                use.lightInputs = warm.airSource;
                use.diffDone = true;
                int count = use.differences.cardinality();
                if (ClientSectionReplacement.sparseFillCandidate(count) && warm.airSource.needsWorld().isEmpty()
                        && com.reality.neoforge.client.refresh.ClientRenderConfig.sectionReplacement()) {
                    use.indexedFill=warm.skyFromHeights();
                    if (use.indexedFill==null && decoder!=null && decoder.getQueue().remainingCapacity()>4)
                        use.sparseFill=batch.add(warm);
                }
                return use.sparseFill != null && !use.sparseFill.ready();
            }
            // A uniform native-air comparison is cheap and already inside the
            // shared apply deadline. Avoid an executor round trip for every clear.
            // Non-air preparation still uses an owned snapshot on the bounded worker.
            if(warm.preparedSection.clearsToAir()||BuildingTransferTuning.inlineDifference()){
                // An exact, still-applied full snapshot already indexed every non-air
                // cell during decode. Clearing to canonical air uses the same positions.
                var previous = use.baseline == null ? null : hot.get(use.baseline);
                if(warm.uniformState == net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
                        && previous != null && previous.airSource != null) {
                    use.differences=previous.airSource.changed();
                    use.diffDone=true;
                    return false;
                }
                use.differences=ClientSectionDifference.between(section.getStates(),warm::state);
                use.diffDone=true;return false;
            }
            if(decoder==null||decoder.getQueue().remainingCapacity()<=4){use.diffDone=true;return false;}
            var snapshot=ClientSectionReplacement.snapshot(section.getStates());var mc=Minecraft.getInstance();var world=mc.level;long run=generation;
            BuildingFlowTrace.point("C_DIFF_QUEUE",use.message.sequence(),key.pos,use.message.hash(),0);
            if(!decode(()->{
                if(run!=generation||Thread.currentThread().isInterrupted())return;
                BuildingFlowTrace.point("C_DIFF_START",use.message.sequence(),key.pos,use.message.hash(),0);
                ClientSectionDifference.Prepared changed=null;try{changed=ClientSectionDifference.prepare(snapshot,warm::state);}catch(RuntimeException ignored){}
                BuildingFlowTrace.point("C_DIFF_DONE",use.message.sequence(),key.pos,use.message.hash(),0);
                var result=changed;
                mc.execute(()->{if(mc.level==world)completeDifference(key,use,world,run,result);});
            }))use.diffDone=true;
        }
        if (use.sparseFill != null && !use.sparseFill.ready()) {
            if (ticks - use.diffAt <= 20) return true;
            use.sparseFill.cancel();
            use.sparseFill = null;
        }
        // A slow worker cannot indefinitely hold window credits or a player switch.
        if(!use.diffDone&&ticks-use.diffAt>20)use.diffDone=true;
        return !use.diffDone;
    }
    private static void completeDifference(Section key,Use use,Object world,long run,ClientSectionDifference.Prepared changed) {
        if(generation!=run||level!=world||uses.get(key)!=use||use.diffDone)return;
        BuildingFlowTrace.point("C_DIFF_COMMIT",use.message.sequence(),key.pos,use.message.hash(),0);
        use.diffDone=true;
        if (!use.tainted && use.index == 0 && changed != null) {
            use.differences = changed.changed();
            use.lightInputs = changed;
        }
        applicationReady=true;
    }
    // 清理期间新到达的内容也要保护；此集合与删除线程共用锁，防止一边下载／应用一边被清理。
    private static void pin(String hash){if(cleanToken!=0&&System.nanoTime()<cleanDeadline)synchronized(protectedHashes){protectedHashes.add(hash);}}
    public static void receive(BuildingCachePayload p){
        receive(p,false);
        if(progressChannel&&(p.action()==BuildingCachePayload.USE||p.action()==BuildingCachePayload.MANIFEST))receiptsPending=true;
    }
    /** Same validation and repair path as inline USE. Every reference retains its own sequence. */
    public static void receiveReferences(com.reality.neoforge.network.creator.BuildingReferenceBatchPayload batch){
        if(session==null||!session.equals(batch.session())||!scope.equals(batch.scope()))return;
        for(var e:batch.entries()){
            var p=new BuildingCachePayload(BuildingCachePayload.USE,batch.session(),batch.scope(),e.sequence(),
                    batch.dimension(),e.section(),e.hash(),batch.owner(),new byte[0]);
            if(e.air()){
                BuildingFlowTrace.point("C_RECEIVE_AIR",e.sequence(),e.section(),e.hash(),0);
                if(finishRepeatedBeforeQueue(p)||finishAirBeforeQueue(p))continue;
            }
            receive(p,e.air());
        }
        if(progressChannel)receiptsPending=true;
    }
    /** A bounded optional envelope, not an unbounded task or an ownership-only assertion.
     * The decoded target and the actual client palette are checked before taking the cheap path. */
    public static void receiveAirBatch(BuildingAirBatchPayload batch){
        if(session==null||!session.equals(batch.session())||!scope.equals(batch.scope()))return;
        airBatches++;byte[] body=batch.data();
        for(var entry:batch.entries()){
            var message=new BuildingCachePayload(BuildingCachePayload.USE,batch.session(),batch.scope(),entry.sequence(),batch.dimension(),entry.section(),batch.hash(),batch.owner(),body);
            BuildingFlowTrace.point("C_RECEIVE_AIR",message.sequence(),message.section(),message.hash(),0);
            if(!finishRepeatedBeforeQueue(message)&&!finishAirBeforeQueue(message))receive(message,true);
            body=new byte[0];
        }
        if(progressChannel)receiptsPending=true;
    }
    private static boolean exactApplied(Section key,String hash){return !uses.containsKey(key)&&hash.equals(appliedHashes.get(key));}
    /** Hash proof is invalidated by native writes/load/unload, not inferred from a
     * cached target alone. Identical content/ownership needs no decoding or Use slot. */
    private static boolean finishRepeatedBeforeQueue(BuildingCachePayload p){
        var key=new Section(p.dimension(),p.section());
        if(!exactApplied(key,p.hash()))return false;
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.level!=level||!mc.level.dimension().location().equals(p.dimension()))return false;
        if(p.sequence()<=sequences.getOrDefault(key,Long.MIN_VALUE))return true;
        rememberSequence(key,p.sequence());seenUseSequence=Math.max(seenUseSequence,p.sequence());
        var warm=hot.get(p.hash());if(warm!=null)skipped+=warm.blob.cellCount();
        repeatedBeforeQueue++;hits++;pin(p.hash());have(p.hash());tag(p);
        BuildingFlowTrace.point("C_DONE",p.sequence(),p.section(),p.hash(),1);
        return true;
    }
    /** No application task is created for proven unchanged air. A pending older
     * write, missing cache/column or mismatching palette retains ordered recovery. */
    private static boolean finishAirBeforeQueue(BuildingCachePayload p){
        var key=new Section(p.dimension(),p.section());
        if(p.sequence()<=sequences.getOrDefault(key,Long.MIN_VALUE))return true;
        var warm=hot.get(p.hash());if(warm==null||!warm.batchAir()||uses.containsKey(key))return false;
        var mc=Minecraft.getInstance();if(mc.level==null||mc.level!=level||!mc.level.dimension().location().equals(p.dimension()))return false;
        var section=SectionPos.of(p.section());var chunk=mc.level.getChunkSource().getChunkNow(section.x(),section.z());
        int index=mc.level.getSectionIndexFromSectionY(section.y());
        if(chunk==null||index<0||index>=chunk.getSections().length||!warm.matches(chunk.getSection(index),0,false))return false;
        boolean changedOwnership=com.reality.neoforge.client.render.block.ClientBuildingScenes.cachedSectionIfChanged(section,warm.managed);
        if(changedOwnership)airOwnershipOnly++;else airUnchanged++;
        airBeforeQueue++;skipped+=4096;hits++;
        rememberSequence(key,p.sequence());rememberApplied(key,p.hash());seenUseSequence=Math.max(seenUseSequence,p.sequence());
        pin(p.hash());have(p.hash());tag(p);
        BuildingFlowTrace.point("C_DONE",p.sequence(),p.section(),p.hash(),2);
        return true;
    }
    static boolean hasUseCapacity(boolean lightweight){
        int limit=lightweight?BuildingAirBatchPayload.MAX_PENDING:BuildingCacheRequest.MAX_PENDING_USES;
        if(pipelinedSource)limit=2*(lightweight?BuildingCacheRequest.AIR_WINDOW:BuildingCacheRequest.STRUCTURE_WINDOW);
        if(uses.size()<limit)return true;
        int count=0;for(var use:uses.values())if(use.lightweight==lightweight&&++count>=limit)return false;
        return true;
    }
    private static void receive(BuildingCachePayload p,boolean lightweight){
        if(p.action()==BuildingCachePayload.USE||p.action()==BuildingCachePayload.MANIFEST)BuildingFlowTrace.point("C_RECEIVE",p.sequence(),p.section(),p.hash(),lightweight?1:0);
        if(p.action()==BuildingCachePayload.HELLO){
            clear();if(!BuildingCacheBlob.validHash(p.scope()))return;session=p.session();scope=p.scope();long run=generation;var mc=Minecraft.getInstance();level=mc.level;
            String address=mc.getCurrentServer()==null?"local":mc.getCurrentServer().ip.toLowerCase(Locale.ROOT);
            String endpoint=BuildingCacheBlob.hash(address.getBytes(StandardCharsets.UTF_8));String world=scope;
            String cacheRoot="reality-cache";
            if(Boolean.getBoolean("reality.outerGodBenchmark")){
                String pair=System.getenv("RF_OUTER_GOD_PAIRED_CACHE");
                if("1".equals(pair)||"2".equals(pair))cacheRoot="reality-cache-client-slices-qa"+("1".equals(pair)?"":"-2");
            }
            Path base=mc.gameDirectory.toPath().resolve(cacheRoot).resolve("buildings-v1");
            io=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),r->{var t=new Thread(r,"Reality-building-cache-disk");t.setDaemon(true);t.setPriority(Thread.NORM_PRIORITY-1);return t;},new ThreadPoolExecutor.AbortPolicy());
            // Received bytes need no filesystem access. Keep their verification/decoding
            // independent of optional disk writes; both queues remain strictly bounded.
            int fixedWriters = BuildingTransferTuning.measuredSectionWriters();
            int decodeWorkers = fixedWriters > 0 ? fixedWriters : BuildingTransferTuning.decodeThreads();
            decodeAllocation = fixedWriters == 0 && decodeWorkers == 1
                    ? new BuildingTransferWorkers(Runtime.getRuntime().availableProcessors()) : null;
            decoder = new ThreadPoolExecutor(decodeWorkers, decodeWorkers, 1, TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(32), task -> {
                        var worker = new Thread(task, "Reality-building-cache-decode");
                        worker.setDaemon(true);
                        worker.setPriority(Thread.NORM_PRIORITY - 1);
                        return worker;
                    }, new ThreadPoolExecutor.AbortPolicy());
            // Disk/tag/cleanup remain ordered on io. Only immutable, already-resolved inputs use these workers.
            composer=new BoundedCompositionWork<>(2,16L*1048576,mc::execute);
            status="后台检查建筑缓存，不阻塞游戏";
            progressChannel=BuildingTransferTuning.directProgress()&&mc.getConnection()!=null&&mc.getConnection().hasChannel(BuildingProgressPayload.TYPE);
            admissionChannel=progressChannel&&mc.getConnection().hasChannel(BuildingAdmissionPayload.TYPE);
            pipelinedSource=admissionChannel&&BuildingCacheRequest.PIPELINED_SOURCE.equals(p.owner());
            submit(()->{BuildingDiskCache opened=null;try{opened=new BuildingDiskCache(base,endpoint,world);}catch(Exception ignored){}var ready=opened;mc.execute(()->{
                if(generation!=run)return;
                disk=ready;status=ready==null?"磁盘缓存不可用，使用内存与原同步":"建筑后台缓存已连接";
                queue(BuildingCacheRequest.READY,0,BuildingCacheRequest.BULK_WINDOW,sourceCapability());
                if(ready!=null&&mc.getConnection()!=null&&mc.getConnection().hasChannel(BuildingCacheInventoryHintPayload.TYPE))
                    submit(()->{try{
                        var hint=ready.inventoryHint();
                        if(hint!=null)mc.execute(()->{if(run==generation)PacketDistributor.sendToServer(new BuildingCacheInventoryHintPayload(session,hint));});
                    }catch(java.io.IOException|java.nio.file.DirectoryIteratorException ignored){/* Inline delivery remains available. */}});
            });});return;
        }
        if(session==null||!session.equals(p.session())||!scope.equals(p.scope()))return;
        if(p.action()==BuildingCachePayload.ACK){
            if(p.section()==BuildingCacheRequest.READY&&p.sequence()==0)reliable.remove(new BuildingCacheRequest(BuildingCacheRequest.READY,session,0,p.hash(),sourceCapability()));
            if(p.section()==BuildingCacheRequest.READY&&BuildingCacheRequest.BULK_WINDOW.equals(p.hash()))progressReceipt.acknowledge(p.sequence());
            if(p.section()==BuildingCacheRequest.READY||p.section()==BuildingCacheRequest.HAVE||p.section()==BuildingCacheRequest.FALLBACK)reliable.remove(new BuildingCacheRequest((int)p.section(),session,p.sequence(),p.hash(),""));return;
        }
        if(p.action()==BuildingCachePayload.CLEAN_START){if(p.sequence()==0){status="清理申请冷却中，每分钟最多一次";return;}if(scan!=null)scan.close();scan=new Scan();cleanToken=p.sequence();cleanDeadline=System.nanoTime()+290_000_000_000L;deleted=0;scanDone=false;synchronized(protectedHashes){protectedHashes.clear();protectedHashes.addAll(checking);protectedHashes.addAll(waiting.keySet());for(var key:pendingStores.keySet())protectedHashes.add(key.hash());for(var use:uses.values()){protectedHashes.add(use.message.hash());if(use.manifest!=null)protectedHashes.addAll(use.manifest.layers());}}status="服务器已批准，后台核对可清理缓存";return;}
        if(p.action()==BuildingCachePayload.CLEAN_REPLY){cleanReply(p);return;}
        var section=new Section(p.dimension(),p.section());
        if(p.action()==BuildingCachePayload.INVALIDATE_COLUMN){int x=net.minecraft.world.level.ChunkPos.getX(p.section()),z=net.minecraft.world.level.ChunkPos.getZ(p.section());appliedHashes.invalidateColumn(p.dimension(),x,z);for(var iterator=uses.keySet().iterator();iterator.hasNext();){var key=iterator.next();if(inColumn(key,p.dimension(),x,z)){rememberSequence(key,p.sequence());iterator.remove();}}return;}
        if(p.action()==BuildingCachePayload.INVALIDATE){if(p.sequence()>=sequences.getOrDefault(section,Long.MIN_VALUE)){appliedHashes.remove(section);rememberSequence(section,p.sequence());var interrupted=uses.remove(section);if(interrupted!=null)fallback(interrupted);}return;}
        if(!BuildingCacheBlob.validHash(p.hash()))return;
        if(p.action()==BuildingCachePayload.USE||p.action()==BuildingCachePayload.MANIFEST)seenUseSequence=Math.max(seenUseSequence,p.sequence());
        if((p.action()==BuildingCachePayload.USE||p.action()==BuildingCachePayload.MANIFEST)&&finishRepeatedBeforeQueue(p))return;
        if(p.action()==BuildingCachePayload.MANIFEST){
            if(p.sequence()<=sequences.getOrDefault(section,Long.MIN_VALUE))return;
            BuildingSectionManifest manifest;try{manifest=BuildingSectionManifest.decode(p.data());if(!manifest.result().equals(p.hash()))throw new java.io.IOException("Mismatched manifest result");}catch(Exception invalid){queue(BuildingCacheRequest.FALLBACK,p.sequence(),p.hash(),"");return;}
            rememberSequence(section,p.sequence());var previous=uses.remove(section);
            // A superseded partial sparse update may own cells absent from this recipe.
            if(previous!=null){appliedHashes.remove(section);fallback(previous);return;}
            for(String hash:manifest.layers())pin(hash);
            var use=new Use(p,appliedHashes.get(section),manifest);uses.put(section,use);applicationReady=true;prepareManifest(use);return;
        }
        if(p.action()==BuildingCachePayload.DATA){if(offers.containsKey(p.hash()))prepare(p,p.data());return;}
        if(p.action()!=BuildingCachePayload.OFFER&&p.action()!=BuildingCachePayload.USE)return;
        if(p.action()==BuildingCachePayload.USE){
            if(!hasUseCapacity(lightweight)&&!uses.containsKey(section)){fallback(new Use(envelope(p),null));return;}
            byte[] body=p.data();
            if(body.length>0&&!hot.containsKey(p.hash())&&!inline.containsKey(p.hash())){
                if(inline.size()>=256||inlineBytes+body.length>16L*1048576){fallback(new Use(envelope(p),null));return;}
                inline.put(p.hash(),body);inlineBytes+=body.length;
            }
            p=envelope(p);
        }
        offers.put(p.hash(),p);while(offers.size()>4096){String oldest=offers.keySet().iterator().next();offers.remove(oldest);dropInline(oldest);settled.remove(oldest);notified.remove(oldest);attempts.remove(oldest);waiting.remove(oldest);tagged.remove(oldest);}pin(p.hash());
        if(p.action()==BuildingCachePayload.USE){if(p.sequence()<=sequences.getOrDefault(section,Long.MIN_VALUE))return;rememberSequence(section,p.sequence());var previous=uses.remove(section);
            // Sparse deltas may touch different cells. Dropping an unfinished older delta
            // would lose edits, so request the current complete section on supersession.
            if(previous!=null){appliedHashes.remove(section);fallback(previous);return;}var use=new Use(p,appliedHashes.get(section));use.lightweight=lightweight;uses.put(section,use);applicationReady=true;}
        var cached=hot.get(p.hash());if(cached!=null){hits++;have(p.hash());tag(p);return;}
        prepare(p,null);
    }
    private static void tag(BuildingCachePayload p){var target=disk;if(target==null||p.owner().isBlank()||p.owner().equals(tagged.get(p.hash())))return;long run=generation;
        // A locally composed result may also be offered as a complete blob for another section.
        // HAVE is valid in RAM, but writing only its owner tag leaves no content after eviction.
        // Capture only the immutable blob, not registry states; use the existing bounded IO worker.
        var memory=hot.get(p.hash());var receipt=memory==null?new CachePersistenceReceipt():memory.persistence;
        var index=memory==null?null:memory.heightIndex;
        var composed=memory!=null&&receipt.needsWrite(target,p.hash(),index!=null)?memory.blob:null;
        if(submit(()->{if(run!=generation||Thread.currentThread().isInterrupted())return;try{storeTaggedContent(target,p.hash(),p.owner(),composed,index,receipt);}catch(Exception ignored){Minecraft.getInstance().execute(()->{if(run==generation)tagged.remove(p.hash(),p.owner());});}})){tagged.put(p.hash(),p.owner());while(tagged.size()>4096)tagged.remove(tagged.keySet().iterator().next());}}
    static void storeTaggedContent(BuildingDiskCache target,String hash,String owner,BuildingCacheBlob composed)throws java.io.IOException{
        storeTaggedContent(target,hash,owner,composed,null,new CachePersistenceReceipt());
    }
    static void storeTaggedContent(BuildingDiskCache target,String hash,String owner,BuildingCacheBlob composed,BuildingSliceHeights index,CachePersistenceReceipt receipt)throws java.io.IOException{
        // Recheck on the IO worker: an earlier queued store may have completed since admission.
        // Unknown/composed content still takes the original verification and atomic write path.
        if(composed!=null&&receipt.needsWrite(target,hash,index!=null)){
            target.put(hash,composed.encode(),index);receipt.stored(target,hash,index!=null);
        }
        target.tag(hash,owner);
    }
    private static void prepare(BuildingCachePayload offer,byte[] supplied){
        if(!checking.add(offer.hash()))return;long run=generation;var mc=Minecraft.getInstance();var world=mc.level;var target=disk;
        if(world==null){checking.remove(offer.hash());return;}
        var registry=world.holderLookup(Registries.BLOCK);
        var activePalette=paletteContainer.snapshot();
        final byte[] body=supplied!=null?supplied:inline.get(offer.hash());
        BuildingFlowTrace.point("C_CONTENT_QUEUE",offer.sequence(),offer.section(),offer.hash(),body==null?1:0);
        var workers = decoder; // Bound to this connection, including disk completions.
        java.util.function.Consumer<BuildingDiskCache.Entry> prepareContent = entry -> {
            if(run!=generation||Thread.currentThread().isInterrupted())return;
            BuildingFlowTrace.point("C_CONTENT_START",offer.sequence(),offer.section(),offer.hash(),0);
            Warm ready=null;byte[] writeBody=body;try{
                byte[] data=body!=null?body:entry==null?null:entry.content();
                if(data!=null){
                    // readEntry already authenticated the owned disk bytes. Inline network bytes still need validation.
                    if(body!=null)BuildingCacheBlob.verify(offer.hash(),data);
                    boolean sourceFile=com.reality.common.creator.building.cache.BuildingSectionInputs.matches(data);
                    byte[] compiled=entry==null?null:entry.compiled();
                    var blob=BuildingCacheBlob.decodeCached(data,compiled);var states=new BlockState[blob.palette().size()+1];
                    if(sourceFile)BuildingFlowTrace.point(compiled==null?"C_INPUT_COMPILE":"C_INPUT_CACHE",
                            offer.sequence(),offer.section(),offer.hash(),0);
                    try(var metric=PipelineMetrics.begin(STATE_RESOLVE)){
                        for(int i=1;i<states.length;i++){
                            String state=blob.palette().get(i-1);var parsed=activePalette.get(state);
                            if(parsed==null){
                                parsed=BlockStateParser.parseForBlock(registry,new StringReader(state),false).blockState();
                                paletteContainer.putIfCurrent(activePalette,state,parsed);
                            }
                            states[i]=parsed;
                        }
                        if(PipelineMetrics.ENABLED)metric.units(blob.cellCount());
                    }
                    if(run!=generation||Thread.currentThread().isInterrupted())return;
                    ready=new Warm(blob,states,true,entry==null?null:entry.heightIndex(),offer.hash(),offer);
                    boolean rebuildOutput=sourceFile&&compiled==null;
                    if(body==null&&!rebuildOutput)ready.persistence.stored(target,offer.hash(),ready.heightIndexLoaded);
                    if(body==null&&(rebuildOutput||ready.heightIndex!=null&&!ready.heightIndexLoaded))writeBody=data;
                }
            }catch(Exception ignored){}
            Warm completed=ready;
            BuildingFlowTrace.point("C_CONTENT_DONE",offer.sequence(),offer.section(),offer.hash(),completed==null?0:1);
            byte[] persistenceBody=writeBody;
            mc.execute(()->{if(generation!=run)return;checking.remove(offer.hash());if(completed==null){
                // A disk lookup can already be in flight when an inline body arrives.
                // Retry that body rather than losing it behind checking/requestMissing.
                if(body==null&&inline.containsKey(offer.hash())){prepare(offer,null);return;}
                dropInline(offer.hash());requestMissing(offer.hash());return;}
                var previous=hot.put(offer.hash(),completed);if(previous!=null)retained-=previous.bytes();retained+=completed.bytes();evict();waiting.remove(offer.hash());attempts.remove(offer.hash());
                BuildingFlowTrace.point("C_CONTENT_COMMIT",offer.sequence(),offer.section(),offer.hash(),0);
                applicationReady=true;
                if(completed.heightIndex!=null){if(completed.heightIndexLoaded)heightIndexLoaded++;else heightIndexBuilt++;}
                dropInline(offer.hash());settled.add(offer.hash());if(body!=null)received+=body.length;else hits++;have(offer.hash());
                // HAVE means verified RAM availability. Optional persistence must not
                // delay USE application or the server's cumulative receive-window credit.
                if(body==null&&persistenceBody!=null)tagged.remove(offer.hash(),offer.owner()); // Upgrade a legacy/damaged local index once.
                boolean saving=persist(offer,persistenceBody,target,run,completed.heightIndex);
                if(!saving){settled.remove(offer.hash());status="内存缓存已校验（磁盘不可用或队列繁忙）";}
                else status="建筑缓存已校验，磁盘在后台存储";
            });
        };
        if (body != null) {
            if (!decode(() -> prepareContent.accept(null))) checking.remove(offer.hash());
            return;
        }
        boolean queued = submit(() -> {
            if (generation != run || Thread.currentThread().isInterrupted()) return;
            BuildingDiskCache.Entry entry = null;
            try {
                if (target != null) entry = target.readEntry(offer.hash());
            } catch (java.io.IOException | RuntimeException ignored) {
                // Use the normal miss/inline retry path on the client.
            }
            var verified = entry;
            if (verified != null) {
                Runnable work = PipelineMetrics.queued(() -> prepareContent.accept(verified));
                try {
                    workers.execute(work);
                    return;
                } catch (RejectedExecutionException fullOrClosed) {
                    // A fixed-writer measurement must not silently recruit the disk
                    // thread as writer N+1. Only that isolated reader can wait here.
                    if (BuildingTransferTuning.measuredSectionWriters() > 0) {
                        try {
                            while (generation == run && !workers.isShutdown())
                                if (workers.getQueue().offer(work, 50, TimeUnit.MILLISECONDS)) return;
                        } catch (InterruptedException stopped) {
                            Thread.currentThread().interrupt();
                        }
                        return;
                    }
                    // Keep both queues bounded. The disk thread owns these bytes and can finish them itself.
                }
            }
            prepareContent.accept(verified);
        });
        if (!queued) checking.remove(offer.hash());
    }
    private static boolean persist(BuildingCachePayload offer,byte[] body,BuildingDiskCache target,long run){
        return persist(offer,body,target,run,null);
    }
    private static boolean persist(BuildingCachePayload offer,byte[] body,BuildingDiskCache target,long run,BuildingSliceHeights index){
        if(target==null||offer.owner().isBlank())return false;
        if(offer.owner().equals(tagged.get(offer.hash())))return true;
        var key=new StoreKey(offer.hash(),offer.owner());
        if(pendingStores.containsKey(key))return true;
        if(body==null)index=null;
        long bytes=(body==null?0:body.length)+(index==null?0:index.estimatedBytes());
        if(pendingStores.size()>=MAX_PENDING_STORES||pendingStoreBytes+bytes>MAX_PENDING_STORE_BYTES){persistBusy++;return false;}
        var warm=hot.get(offer.hash());var receipt=warm==null?new CachePersistenceReceipt():warm.persistence;
        pendingStores.put(key,new StoreWrite(key,body,target,run,index,receipt));pendingStoreBytes+=bytes;pin(offer.hash());
        tagged.put(offer.hash(),offer.owner());while(tagged.size()>4096)tagged.remove(tagged.keySet().iterator().next());return true;
    }
    /** Client thread admission only; reserve IO slots for missing-content reads/cleanup. */
    private static void drainStores(){
        if(io==null)return;
        var pending=pendingStores.entrySet().iterator();int admitted=0;
        while(pending.hasNext()&&admitted<8&&io.getQueue().remainingCapacity()>4){
            var write=pending.next().getValue();
            if(!submit(()->{
                long run=write.generation();if(run!=generation||Thread.currentThread().isInterrupted())return;
                var key=write.key();
                try{
                    if(write.body()!=null&&write.receipt().needsWrite(write.target(),key.hash(),write.index()!=null)){
                        write.target().put(key.hash(),write.body(),write.index());write.receipt().stored(write.target(),key.hash(),write.index()!=null);
                    }
                    write.target().tag(key.hash(),key.owner());Minecraft.getInstance().execute(()->{if(generation==run)persisted++;});
                }
                catch(Exception failed){Minecraft.getInstance().execute(()->{if(generation==run){persistFailed++;tagged.remove(key.hash(),key.owner());settled.remove(key.hash());}});}
            }))break;
            pending.remove();pendingStoreBytes-=write.bytes();admitted++;
        }
    }
    private static void have(String hash){if(notified.add(hash)&&!queue(BuildingCacheRequest.HAVE,0,hash,""))notified.remove(hash);}
    /** Client-local bounded pure composition; no disk, registry, world or GPU access on these workers. */
    private static void prepareManifest(Use use){
        String result=use.message.hash();var worker=composer;
        if(worker==null||hot.containsKey(result)||composing.contains(result))return;
        int allowance=ClientWorkAllocation.compositionLimit();if(worker.inFlight()>=allowance)return;
        var sources=new ArrayList<Warm>();long bytes=0;boolean missing=false;int submitted=0;
        for(String hash:use.manifest.layers()){
            var warm=hot.get(hash);
            if(warm==null){missing=true;var offer=offers.get(hash);if(offer!=null&&submitted<2&&!checking.contains(hash)&&!waiting.containsKey(hash)&&attempts.getOrDefault(hash,0)<3){prepare(offer,null);submitted++;}}
            else{sources.add(warm);bytes+=warm.bytes();}
        }
        if(missing)return;
        // The worker also bounds the combined retained inputs of both active/pending-commit tasks.
        if(bytes>16L*1048576)return;
        long run=generation;composing.add(result);
        if(!worker.submit(result,bytes,allowance,()->{
            if(run!=generation||Thread.currentThread().isInterrupted())return null;
            try(var metric=PipelineMetrics.begin(CLIENT_COMPOSE)){
                var blob=BuildingSectionManifest.compose(sources.stream().map(Warm::blob).toList());
                BuildingCacheBlob.verify(result,blob.encode());
                var states=new BlockState[4096];
                for(var source:sources)for(int i=source.blob.nextCell(0);i>=0;i=source.blob.nextCell(i+1))if(states[i]==null)states[i]=source.state(i);
                metric.units(sources.size());
                return new Warm(blob,states);
            }
        },(done,failure)->{
            if(run!=generation||composer!=worker)return;composing.remove(result);
            if(failure!=null||done==null){for(var entry:List.copyOf(uses.entrySet()))if(entry.getValue().message.hash().equals(result)){fallback(entry.getValue());uses.remove(entry.getKey(),entry.getValue());}status="建筑组装校验失败，已请求权威回退";return;}
            var old=hot.put(result,done);if(old!=null)retained-=old.bytes();retained+=done.bytes();evict();applicationReady=true;status="建筑切片已在本地组装并校验";
        }))composing.remove(result);
    }
    private static void requestMissing(String hash){if(waiting.containsKey(hash)||attempts.getOrDefault(hash,0)>=3)return;notified.remove(hash);waiting.put(hash,ticks);attempts.merge(hash,1,Integer::sum);queue(BuildingCacheRequest.NEED,0,hash,"");}
    private static void evict(){long limit=com.reality.neoforge.client.refresh.ClientRenderConfig.buildingCacheBytes();if(retained<=limit)return;var it=hot.entrySet().iterator();while(retained>limit&&it.hasNext()){var entry=it.next();retained-=entry.getValue().bytes();it.remove();}}
    private static String sourceCapability(){
        return pipelinedSource?BuildingCacheRequest.PIPELINED_SOURCE:BuildingCacheRequest.PREPARED_SOURCE;
    }
    private static boolean hasReceiveRoom(){
        if(!pipelinedSource)return uses.size()<=64;
        if(uses.size()<=BuildingCacheRequest.STRUCTURE_WINDOW)return true;
        int air=0;
        for(var use:uses.values())if(use.lightweight)air++;
        return BuildingCacheRequest.canAdmitNextWindow(uses.size()-air,air);
    }
    private static void queueProgress(){
        receiptsPending=false;
        // Reserve room for the next ordinary or air batch even if placement pauses.
        if(admissionChannel&&ticks!=admissionTick&&seenUseSequence>admittedSequence&&hasReceiveRoom()){
            admissionTick=ticks;admittedSequence=seenUseSequence;
            PacketDistributor.sendToServer(new BuildingAdmissionPayload(session,admittedSequence));
        }
        // Optional completion lane sends at the batch boundary and never waits for HAVE/downloads.
        // Old peers retain cumulative READY and the original reliable control admission.
        if(seenUseSequence>reportedUseSequence){
            long completed=seenUseSequence;
            for(var use:uses.values())completed=Math.min(completed,use.message.sequence()-1);
            for(var request:reliable.keySet()){
                if(request.action()==BuildingCacheRequest.FALLBACK)completed=Math.min(completed,request.sequence()-1);
            }
            if(progressChannel){
                progressReceipt.completed(completed,ticks,ClientBuildingCache::sendProgress);
                reportedUseSequence=Math.max(reportedUseSequence,completed);
            }else if(completed>reportedUseSequence&&queue(BuildingCacheRequest.READY,completed,BuildingCacheRequest.BULK_WINDOW,"")){
                // READY is cumulative: a newer reliable watermark also acknowledges
                // everything covered by the old one. Admit first, so a full queue
                // never discards our only retry; late ACKs still match exact messages.
                long watermark=completed;
                requests.removeIf(r->r.action()==BuildingCacheRequest.READY&&r.sequence()<watermark);
                reliable.keySet().removeIf(r->r.action()==BuildingCacheRequest.READY&&r.sequence()<watermark);
                reportedUseSequence=completed;
            }
        }
        if(progressChannel)progressReceipt.completed(reportedUseSequence,ticks,ClientBuildingCache::sendProgress);
    }
    private static void sendProgress(long sequence){BuildingFlowTrace.point("C_PROGRESS_SEND",sequence,0,"",uses.size());PacketDistributor.sendToServer(new BuildingProgressPayload(session,sequence));progressSent++;}
    private static void flushControls(){
        // Run after this tick's application, so a completed section does not hold
        // the server window for an additional client tick. Pending repairs still gate it.
        queueProgress();
        // 40 control messages/s at normal tick rate, below the server's 64/s per-player
        // admission. Two in-flight envelopes also fit its four-entry queue. Body byte
        // limits, retries, hash checks and cleanup authority remain unchanged.
        BoundedControlDrain.drain(requests,2,65536,250_000L,
                message->34+3*(message.hash().length()+message.owner().length()),message->{
            PacketDistributor.sendToServer(message);var retry=reliable.get(message);
            if(retry!=null)reliable.put(message,new Retry(ticks+100L*(1L<<Math.min(3,retry.attempts))+Math.floorMod(message.hashCode(),80),retry.attempts+1));
        },System::nanoTime);
    }
    public static void tick(){
        var mc=Minecraft.getInstance();if(session==null||mc.getConnection()==null)return;ticks++;evict();
        if (ticks % 5 == 0 && decoder != null && decodeAllocation != null)
            decodeAllocation.maintain(decoder, ticks, ClientBuildingCache::decoderHeadroom);
        if(mc.level!=level){level=mc.level;uses.clear();sequences.clear();appliedHashes.clear();ClientHeightmapUpdates.clear();ClientSkySourceUpdates.clear();applyBudget.clear();applicationReady=false;}
        if(ticks%20==0&&requests.size()<16){var pending=reliable.entrySet().iterator();while(pending.hasNext()){var entry=pending.next();var retry=entry.getValue();if(ticks<retry.next)continue;
            if(retry.attempts>=6&&entry.getKey().action()!=BuildingCacheRequest.READY){notified.remove(entry.getKey().hash());pending.remove();continue;}
            requests.addLast(entry.getKey());entry.setValue(new Retry(Long.MAX_VALUE,retry.attempts));break;}}
        for(var entry:List.copyOf(waiting.entrySet()))if(ticks-entry.getValue()>100L*(1L<<Math.min(3,attempts.getOrDefault(entry.getKey(),1)))){waiting.remove(entry.getKey());requestMissing(entry.getKey());}
        if(checking.size()<8){int submitted=0;for(var offer:offers.values())if(!settled.contains(offer.hash())&&!hot.containsKey(offer.hash())&&!checking.contains(offer.hash())&&!waiting.containsKey(offer.hash())&&attempts.getOrDefault(offer.hash(),0)<3){prepare(offer,null);if(++submitted==2)break;}}
        if(mc.level==null){flushControls();drainStores();return;}
        applyBudget.begin(ticks,applySectionsPerTick());
        applyPending(mc,frameAllowance(mc));
        flushControls();drainStores();
        if(cleanToken!=0&&System.nanoTime()<cleanDeadline&&!scanDone&&!scanning&&requests.size()<16)scan();
    }

    /** A content commit wakes the next client-thread pass. Unready inputs do not
     * block other sections. Finite configurations still share a single tick ledger. */
    public static void continueApplication(){
        if (sparseReady.getAndSet(false)) applicationReady=true;
        // All packets drained since the last frame share a watermark. Paying for a
        // queue scan per packet returns only the first sequence of a receive burst.
        if(receiptsPending&&progressChannel)queueProgress();
        var mc=Minecraft.getInstance();
        if(session==null||mc.getConnection()==null||mc.level==null||mc.level!=level||mc.isPaused()
                ||!BuildingTransferTuning.clientContinuation()||!applicationReady||uses.isEmpty())return;
        if(!applyBudget.opened(ticks))return;
        int allowance=frameAllowance(mc);
        if(allowance==0)return;
        continuationPasses++;
        applyPending(mc,allowance);
        // Only the coalesced completion mailbox may be sent between ticks.
        // Legacy READY and ordinary NEED/HAVE retain flushControls' existing rate.
        if(progressChannel)queueProgress();
    }

    private static int frameAllowance(Minecraft mc) {
        if (!BuildingTransferTuning.clientContinuation()) return applyBudget.sections();
        var timer=mc.getTimer();
        return applyBudget.sectionsForFrame(timer.getGameTimeDeltaPartialTick(false), timer.getGameTimeDeltaTicks());
    }

    private static void applyPending(Minecraft mc,int sectionAllowance){
        long start=System.nanoTime(),previousApplied=applied+skipped,previousChanged=changed;
        long run=generation;
        var batch=new SectionWorkBatch<Warm,SparseSectionFill>(8,
                work->decoder!=null && decoder.getQueue().remainingCapacity()>4 && decode(work),
                warm->SparseSectionFill.compute(warm.blob,warm.palette,warm.airSource),
                ()->run==generation,()->sparseReady.set(true));
        // Sort only the bounded admitted uses, once per client tick. Keep each Use
        // identity/index so partial work, cancellation and progress fences are unchanged.
        if(orderedTick!=ticks&&com.reality.neoforge.client.refresh.ClientBuildingSchedule.active()){
            orderedTick=ticks;var order=com.reality.neoforge.client.refresh.ClientRenderConfig.buildingOrder();
            var camera=mc.gameRenderer.getMainCamera().getPosition();var rows=new ArrayList<ScheduledUse>(uses.size());
            for(var entry:uses.entrySet()){var section=SectionPos.of(entry.getKey().pos);rows.add(new ScheduledUse(entry.getKey(),entry.getValue(),section,order.usesApplicationKeys()?order.applicationKey(section,camera.x,camera.y,camera.z):null,com.reality.neoforge.client.refresh.ClientBuildingSchedule.rank(section)));}
            rows.sort((a,b)->{int rank=Integer.compare(a.rank,b.rank);return rank!=0?rank:a.order!=null?a.order.compareTo(b.order):order.compareApplication(a.section,b.section,camera.x,camera.y,camera.z);});
            uses.clear();for(var row:rows)uses.put(row.key,row.use);
        }
        applicationReady=false;
        var traceFlow=BuildingFlowTrace.active()?flowDiagnostics():null;
        var trace=traceFlow==null?null:BuildingFlowTrace.tick("CLIENT",traceFlow.uses(),traceFlow.ready(),traceFlow.decoderQueued());
        var refresh=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance();
        long renderBefore=refresh.batchedNotifications();
        refresh.beginBuildingBatch();
        int completedSections = 0;
        long previousAirCleared = airCleared;
        try (var metric=PipelineMetrics.begin(STRUCTURE_APPLY)) {
        var iterator=uses.entrySet().iterator();while(iterator.hasNext()&&completedSections<sectionAllowance){
            var entry=iterator.next();var use=entry.getValue();var message=use.message;
            if(trace!=null)trace.inspected++;
            if(!entry.getKey().dimension.equals(mc.level.dimension().location())){iterator.remove();continue;}
            var section=SectionPos.of(message.section());var chunk=mc.level.getChunkSource().getChunk(section.x(),section.z(),false);if(chunk==null){iterator.remove();continue;}
            var warm=hot.get(message.hash());if(warm==null){if(ticks-use.created>100||attempts.getOrDefault(message.hash(),0)>=3&&!waiting.containsKey(message.hash())&&!checking.contains(message.hash())){fallback(use);iterator.remove();status="缓存准备失败，已请求原同步回退";continue;}if(use.manifest!=null)prepareManifest(use);else if(!checking.contains(message.hash())&&!waiting.containsKey(message.hash()))prepare(message,null);continue;}
            var baseline=use.baseline==null?null:hot.get(use.baseline);
            // A matching air palette only changes ownership. Clearing real blocks
            // can invalidate lighting and neighboring meshes, so it consumes one section.
            boolean air=warm.uniformState!=null&&warm.uniformState.isAir();
            // A peer must never smuggle ordinary/partial snapshots into the larger air lane.
            if(use.lightweight&&!warm.batchAir()){fallback(use);iterator.remove();continue;}
            if(use.index==0&&baseline==warm){skipped+=warm.blob.cellCount();if(air)airUnchanged++;if(!air)completedSections++;BuildingFlowTrace.point("C_DONE",message.sequence(),message.section(),message.hash(),3);iterator.remove();continue;}
            int sectionIndex = mc.level.getSectionIndexFromSectionY(section.y());
            if (sectionIndex >= 0 && sectionIndex < chunk.getSections().length
                    && warm.matches(chunk.getSection(sectionIndex), use.index, use.tainted)) {
                // A full matching palette needs no block writes. Keep its exact ownership,
                // so later native light packets still repair the observer's building view.
                boolean ownershipChanged=com.reality.neoforge.client.render.block.ClientBuildingScenes.cachedSectionIfChanged(section, warm.managed);
                if(air){if(ownershipChanged)airOwnershipOnly++;else airUnchanged++;}
                skipped += 4096;
                if(!air)completedSections++;
                rememberApplied(entry.getKey(), message.hash());
                BuildingFlowTrace.point("C_DONE",message.sequence(),message.section(),message.hash(),4);
                iterator.remove();
                continue;
            }
            if(sectionIndex>=0&&sectionIndex<chunk.getSections().length
                    &&awaitDifference(entry.getKey(),use,warm,chunk.getSection(sectionIndex),batch))continue;
            if ((use.sparseFill != null || use.indexedFill != null) && chunk.getSection(sectionIndex).getStates().maybeHas(
                    state -> state != net.minecraft.world.level.block.Blocks.AIR.defaultBlockState())) use.invalidate();
            // Native changes invalidate both the old hash and any snapshot comparison.
            if(use.tainted)use.differences=null;
            if(use.index==0)BuildingFlowTrace.point("C_APPLY_READY",message.sequence(),message.section(),message.hash(),0);
            // The existing Use remains authoritative. Stage only captured render notifications;
            // removing/replacing this exact Use releases them next tick, while a different world discards them.
            var applyingWorld=mc.level;
            var applyingKey=entry.getKey();
            refresh.beginSectionApplication(use,()->mc.level==applyingWorld,
                    ()->uses.get(applyingKey)==use&&use.index<4096);
            boolean applyFailed=true;
            try {
            if(use.index==0&&!use.tainted&&!use.sectionAttempted&&warm.preparedSection!=null
                    &&com.reality.neoforge.client.refresh.ClientRenderConfig.sectionReplacement()){
                use.sectionAttempted=true;
                long sectionStart=System.nanoTime();
                try{
                    boolean fillingAir = BuildingTransferTuning.SPARSE_AIR_FILL && warm.airSource != null
                            && use.lightInputs == warm.airSource && use.differences == warm.airSource.changed();
                    var sparse = use.sparseFill == null ? use.indexedFill : use.sparseFill.result();
                    int replacement=ClientSectionReplacement.apply(applyingWorld,chunk,section,warm.preparedSection,
                            warm::state,use.differences,use.lightInputs,warm.heightIndex,fillingAir,sparse);
                    if(replacement>=0){
                        if (use.indexedFill!=null && BuildingFlowTrace.active()) indexedFills++;
                        com.reality.neoforge.client.render.block.ClientBuildingScenes.cachedSection(section,warm.managed);
                        applied+=4096;changed+=replacement;use.index=4096;
                        replacedSections++;replacedCells+=replacement;replacementNanos+=System.nanoTime()-sectionStart;
                        use.wroteBlocks|=replacement>0;
                    }
                }catch(RuntimeException failure){
                    com.reality.neoforge.RealityMod.LOGGER.warn("Building section replacement failed; continuing with cell updates at {}",section,failure);
                }
            }
            boolean rangeOwnership=warm.blob.cellCount()==4096&&sectionIndex>=0&&sectionIndex<chunk.getSections().length;
            var nativeSection=rangeOwnership?chunk.getSection(sectionIndex):null;
            int ownershipStart=use.index,ownershipEnd=ownershipStart;
            try {
            while(use.index<4096){
                int index=use.differences==null?warm.blob.nextCell(use.index):use.differences.nextSetBit(use.index);
                if(index<0){if(use.differences!=null){skipped+=4096-use.index;ownershipEnd=4096;}use.index=4096;break;}
                if(use.differences!=null)skipped+=index-use.index;
                use.index=index+1;
                var state=warm.state(index);
                if(use.differences==null&&use.baseline!=null&&baseline!=null&&baseline.state(index)==state&&baseline.blob.managed(index)==warm.blob.managed(index)){skipped++;ownershipEnd=use.index;continue;}
                // A loaded native section gives the same state without allocating a
                // world position for every unchanged air cell. Actual changes still
                // use ClientLevel.setBlock with its normal light/model callbacks.
                var pos=rangeOwnership?null:section.relativeToBlockPos((short)index);
                var before=rangeOwnership?nativeSection.getBlockState(index>>8,index&15,index>>4&15):mc.level.getBlockState(pos);
                applied++;if(before!=state){if(pos==null)pos=section.relativeToBlockPos((short)index);applyingCell=pos;applyingState=state;try{mc.level.setBlock(pos,state,19);changed++;use.wroteBlocks=true;}finally{applyingCell=null;applyingState=null;}}
                if(!rangeOwnership)com.reality.neoforge.client.render.block.ClientBuildingScenes.cachedCell(pos,warm.blob.managed(index));
                ownershipEnd=use.index;
            }
            }finally{if(rangeOwnership&&ownershipEnd>ownershipStart)com.reality.neoforge.client.render.block.ClientBuildingScenes.cachedRange(section,warm.managed,ownershipStart,ownershipEnd);}
            applyFailed=false;
            } finally { refresh.endSectionApplication(use,applyFailed||use.index==4096); }
            if(use.index==4096){
                if(!use.tainted){
                    rememberApplied(entry.getKey(),message.hash());
                    if(sectionIndex>=0&&sectionIndex<chunk.getSections().length)ClientHeightmapUpdates.recordSection(chunk,sectionIndex,warm.heightIndex);
                }else appliedHashes.remove(entry.getKey());
                if(air){
                    if(use.wroteBlocks)airCleared++;
                    else airOwnershipOnly++;
                }
                if(!air||use.wroteBlocks)completedSections++;
                BuildingFlowTrace.point("C_DONE",message.sequence(),message.section(),message.hash(),5);
                iterator.remove();
            }
        }
        applicationReady=!uses.isEmpty()&&completedSections>=sectionAllowance;
        if(trace!=null){
            trace.clientTick=ticks;
            trace.completed=completedSections;
            trace.airClears=(int)(airCleared-previousAirCleared);
            trace.limit=completedSections>=sectionAllowance?1:0;
        }
        metric.units(applied+skipped-previousApplied);
        } finally {
            batch.flush();
            sparseJobs+=batch.jobs;
            sparseItems+=batch.items;
            refresh.endBuildingBatch();appliedRenderNotifications+=refresh.batchedNotifications()-renderBefore;long elapsed=System.nanoTime()-start;applyBudget.spend(completedSections);if(applied+skipped!=previousApplied){applyNanos+=elapsed;maxApplyNanos=Math.max(maxApplyNanos,elapsed);applyTicks++;}
        }
        if(trace!=null){var after=flowDiagnostics();trace.pendingAfter=after.uses();trace.readyAfter=after.ready();trace.compute=after.waitingDiff();trace.slots=after.waitingContent();trace.finish();}
        com.reality.neoforge.client.render.block.BuildingLightBatch.changed(mc.level,changed-previousChanged,uses.size());
        if(cleanToken!=0&&(scanDone||System.nanoTime()>=cleanDeadline)&&requests.isEmpty())status="缓存清理核对结束，已删除 "+deleted+" 个废弃切片";
    }
    private static void rememberApplied(Section section,String hash){
        appliedHashes.put(section,hash);
        while(appliedHashes.size()>32768)appliedHashes.remove(appliedHashes.keySet().iterator().next());
    }
    public static void clean(){if(session==null||disk==null){status="请连接服务器后清理";return;}if(cleanToken!=0&&System.nanoTime()<cleanDeadline&&!scanDone){status="清理核对正在进行";return;}status="正在向服务器申请清理（每分钟最多一次）";queue(BuildingCacheRequest.START_CLEAN,0,"","");}
    private static void scan(){
        var target=disk;var current=scan;if(target==null||current==null)return;scanning=true;long run=generation,token=cleanToken;UUID connection=session;
        if(!submit(()->{var candidates=new ArrayList<BuildingCacheRequest>();boolean done=false;try{
            synchronized(current){if(current.closed||run!=generation)return;if(current.inventory==null){current.inventory=target.inventory();current.files=current.inventory.iterator();}
            for(int i=0;i<16;i++){if(!current.files.hasNext()){done=true;current.close();break;}var file=current.files.next();String hash=file.getFileName().toString().substring(0,64);String owners=target.owners(hash);if(!owners.isBlank()&&!owners.equals("*"))candidates.add(new BuildingCacheRequest(BuildingCacheRequest.CLEAN,connection,token,hash,owners));}}
        }catch(Exception e){done=true;current.close();}boolean end=done;Minecraft.getInstance().execute(()->{if(generation!=run||scan!=current)return;scanning=false;scanDone=end;requests.addAll(candidates);});}))scanning=false;
    }
    private static void cleanReply(BuildingCachePayload reply){
        if(reply.sequence()!=cleanToken||System.nanoTime()>cleanDeadline||reply.data().length!=1||reply.data()[0]!=1||disk==null)return;
        long run=generation;var target=disk;var warm=hot.get(reply.hash());var receipt=warm==null?null:warm.persistence;
        submit(()->{boolean removed=false;try{synchronized(protectedHashes){if(run==generation&&!protectedHashes.contains(reply.hash())&&target.owners(reply.hash()).equals(reply.owner()))removed=target.removeApproved(reply.hash(),protectedHashes);if(removed&&receipt!=null)receipt.invalidate(target,reply.hash());}}catch(Exception ignored){}boolean done=removed;Minecraft.getInstance().execute(()->{if(run==generation&&done){deleted++;tagged.remove(reply.hash());settled.remove(reply.hash());var current=hot.get(reply.hash());if(current!=null&&current.persistence!=receipt)current.persistence.invalidate(target,reply.hash());}});});
    }
}
