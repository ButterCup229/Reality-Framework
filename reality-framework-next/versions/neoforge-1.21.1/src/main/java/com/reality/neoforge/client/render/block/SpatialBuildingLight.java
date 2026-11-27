package com.reality.neoforge.client.render.block;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.client.refresh.BuildingRefreshBatch;
import com.reality.neoforge.client.buildingcache.ClientBuildingCache;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Client-thread dispatcher. A task owns all columns its edits can illuminate, plus a
 * read border. Other tasks can work concurrently outside that footprint. A later edit
 * inside it invalidates the entire unpublished result. The authoritative server and
 * non-building light checks continue through their normal engine. */
public final class SpatialBuildingLight {
    private static final int LANES=Math.clamp((Runtime.getRuntime().availableProcessors()-2)/2,1,8);
    private static final boolean ENABLED=LANES>1 && !StructureFirstLight.ENABLED
            && !Boolean.getBoolean("reality.buildingCacheSmoke")
            && !(Boolean.getBoolean("reality.outerGodBenchmark") && "1".equals(System.getenv("RF_BUILDING_NATIVE_LIGHT")));
    private static final boolean TRACE=Boolean.getBoolean("reality.outerGodBenchmark");
    // The isolated runner can exercise the previous schedule with the same binary.
    private static final boolean REGIONAL_PRESETS=TRACE && BuildingLightCadenceTrial.mode().equals("regional");
    // Ordinary building switches split automatically. Only the isolated benchmark
    // can request the legacy whole-region repair as its same-build control.
    private static final boolean SPLIT_LIVE_COLUMNS=!TRACE || !"0".equals(System.getenv("RF_SPLIT_LIVE_COLUMNS"));
    private static final LinkedHashMap<Long,BuildingLightRegion> waiting=new LinkedHashMap<>();
    private static final Long2ObjectOpenHashMap<Job> owners=new Long2ObjectOpenHashMap<>();
    private static final List<Job> active=new ArrayList<>();
    private static final LinkedHashMap<Long,List<RepairBatch>> repairs=new LinkedHashMap<>();
    private static long repairedColumns,bakedSections,seamChecks,batchedSkyColumns;
    private static long bakedSkyColumns, nativeSkyReadColumns, skyProofNanos;
    private static long skyCandidates, darkSections, rejectedSky, skippedSkySeeds, skippedSeedSlots;
    private static long splitJobs, splitWorkerColumns, splitLiveColumns;
    private static BuildingLiveLightRepair stagedRepair;
    private static long stagedSkyPasses, discardedSkyPasses;
    private static long observedJobs, observedCells, observedInvalidations;
    private static final BuildingLightSeams nativeSeams = new BuildingLightSeams();
    private static long reconciledColumns;
    private static final Long2LongOpenHashMap touched=new Long2LongOpenHashMap();
    private static final AtomicInteger threadIds=new AtomicInteger();
    private static ThreadPoolExecutor pool;
    private static ClientLevel world;
    private static BuildingLightSnapshots snapshots;
    private static ClientBlockLightPresets clientPresets=new ClientBlockLightPresets();
    private static BuildingLightRegion recent;
    private static long recentKey;
    private static boolean bypass;
    private static long captured,submitted,published,invalid,replayed,unsafe,missing,changedArrays,firstStart,lastInput,firstPublish;
    private static int peak;
    private static final Map<String,Long> fallbackReasons=new TreeMap<>();
    private static final Long2IntOpenHashMap finalWriters=new Long2IntOpenHashMap();
    /** Only the isolated differential samples this counter, after presentation. */
    public static int auditWriter(long column){return finalWriters.get(column);}
    @FunctionalInterface interface NativeComparison {
        void compare(ClientLevel level,BuildingLightVolume volume,BuildingLightRegion inputs,
                     LongOpenHashSet output,BuildingLightVolume.Result result);
    }
    private static NativeComparison comparison;
    static void isolatedComparison(NativeComparison check){
        if(!TRACE)throw new IllegalStateException("Requires the isolated benchmark client");
        comparison=check;
    }

    private SpatialBuildingLight(){}
    private static boolean visualsSupported(){
        return !ClientBlockVisualManager.getInstance().hasAnyOverrides()&&!ClientBlueprintBlocks.hasAnyVisuals();
    }
    private static boolean accepts(ClientLevel level){
        return ENABLED&&!bypass&&level==world&&level!=null&&ClientLightScheduler.workflowEnabled()
                &&visualsSupported()&&BlockVisualRefreshService.getInstance().capturingBuilding();
    }
    private static BuildingLightRegion region(int x,int z){
        long key=BuildingLightRegion.tile(x,z);
        if(recent==null||key!=recentKey){
            recentKey=key;recent=waiting.computeIfAbsent(key,unused->new BuildingLightRegion(world.getGameTime()));
        }
        recent.lastTick=world.getGameTime();
        lastPlacement=recent.lastTick;
        return recent;
    }
    private static BitSet section(BuildingLightRegion group,long key){
        if(!group.checks.containsKey(key)){
            ClientLightScheduler.retain(world,key);
            if(TRACE)lastInput=System.nanoTime();
        }
        return group.section(key);
    }
    public static boolean captureMask(ClientLevel level,SectionPos pos,BitSet mask){
        if(!accepts(level))return false;
        if(!pending() && mask.cardinality()<64)return false;
        if(!mask.isEmpty()){
            changed(level,pos.x(),pos.z());
            section(region(pos.x(),pos.z()),pos.asLong()).or(mask);
            if(TRACE){captured+=mask.cardinality();lastInput=System.nanoTime();}
        }
        return true;
    }
    public static boolean check(ClientLevel level,BlockPos pos){
        if(!ENABLED||level!=world||bypass)return false;
        int x=pos.getX()>>4,z=pos.getZ()>>4;
        changed(level,x,z);
        if(!pending())return false;
        if(!accepts(level))return false;
        var mask=section(region(x,z),SectionPos.asLong(pos));
        mask.set(((pos.getX()&15)<<8)|((pos.getZ()&15)<<4)|(pos.getY()&15));
        if(TRACE)captured++;
        return true;
    }
    public static void changed(ClientLevel level,int x,int z){
        if(!Minecraft.getInstance().isSameThread()){Minecraft.getInstance().execute(()->changed(level,x,z));return;}
        if(level!=world||bypass||!pending())return;
        if (stagedRepair != null && stagedRepair.reads(x,z)) discardRepairStage();
        long k=ChunkPos.asLong(x,z);
        if(earlyJob!=null && earlyJob.read.contains(k))earlyJob.stale=true;
        touched.put(k,level.getGameTime());
        var job=owners.get(k);
        if(job!=null)job.stale=true;
    }
    private static ThreadPoolExecutor pool(){
        if(pool==null){
            pool=new ThreadPoolExecutor(LANES,LANES,15,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),r->{
                var t=new Thread(r,"RF building light "+threadIds.incrementAndGet());
                t.setDaemon(true);return t;
            });
            pool.allowCoreThreadTimeOut(true);
        }
        return pool;
    }
    private enum Capture { READY, WAIT_NATIVE, UNAVAILABLE }
    private static long partialJobs, partialOutputs, partialNativeColumns;

    private static final class Job {
        final long key;
        final BuildingLightRegion inputs;
        LongOpenHashSet read;
        LongOpenHashSet output, deferred;
        final BuildingLightVolume volume;
        final Long2ObjectOpenHashMap<LevelChunk> live=new Long2ObjectOpenHashMap<>();
        Long2ObjectMap<net.minecraft.world.level.chunk.DataLayer> installed;
        boolean checkedDirect;
        boolean triedOptics;
        boolean preparingPresets;
        Future<BuildingLightVolume.Result> future;
        boolean stale;

        Job(long key,BuildingLightRegion inputs,LongOpenHashSet output,LongOpenHashSet read){
            this.key=key;this.inputs=inputs;this.read=read;this.output=output;
            volume=new BuildingLightVolume(world,clientPresets);
        }
        Capture freeze(){ return freeze(false); }
        Capture freeze(boolean presetsOnly){
            var engine = world.getLightEngine();
            var missingInputs = new LongOpenHashSet();
            for (long key : read) {
                var chunk = world.getChunkSource().getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), false);
                if (chunk == null || !engine.lightOnInSection(SectionPos.of(chunk.getPos(),volume.low)))
                    missingInputs.add(key);
                else live.put(key, chunk);
            }
            if (!missingInputs.isEmpty()) {
                var incomplete = BuildingLightRegion.neighbors(missingInputs);
                incomplete.retainAll(output);
                if (!presetsOnly) nativeSeams.mark(incomplete);
                if (incomplete.size() == output.size()) return Capture.UNAVAILABLE;

                // Vanilla receives edits bordering an incomplete halo. Wait for
                // those checks before snapshotting the still-computable columns.
                if (!presetsOnly) {
                    var checks = inputs.newNativeInputs(incomplete);
                    if (!checks.isEmpty()) {
                        enqueueNativeChecks(inputs, checks);
                        partialNativeColumns += checks.size();
                        return Capture.WAIT_NATIVE;
                    }
                }
                output = new LongOpenHashSet(output);
                output.removeAll(incomplete);
                read = BuildingLightRegion.neighbors(output);
                live.keySet().retainAll(read);
                partialJobs++;
                partialOutputs += output.size();
            }
            if(snapshots==null)snapshots=new BuildingLightSnapshots();
            for (var row : live.long2ObjectEntrySet())
                volume.columns.put(row.getLongKey(), volume.new Column(engine,row.getValue(),snapshots,presetsOnly,output.contains(row.getLongKey())));
            return Capture.READY;
        }

        void submit() { submit(false); }
        void startRegion(){
            boolean hasPresets = volume.trial!=null || volume.channels==2 && volume.skyTrial==null
                    && output.longStream().anyMatch(key->volume.columns.get(key).skyProof!=null);
            if(!hasPresets){submit();return;}
            // Freeze geometry once per region. Proofs can run concurrently with
            // placement elsewhere. The live solve reuses this same owned snapshot.
            preparingPresets=true;
            var classified=volume.prepareInterior(output);
            var ready=classified==null ? CompletableFuture.completedFuture(null) : classified;
            future=ready.thenApplyAsync(ignored->volume.preparedDark(output),pool());
        }
        void submit(boolean reuseInterior) {
            var frozen = volume;
            var targets = output;
            var classified = reuseInterior ? null : frozen.prepareInterior(targets);
            boolean locate = BuildingLightVolume.FREEZE_OPTICS && !triedOptics && deferred == null;
            java.util.function.Supplier<BuildingLightVolume.Result> solve = () -> {
                try {
                    if (locate) {
                        var plan = BuildingLightOptics.locate(frozen);
                        if (plan != null && plan.hasCells()) {
                            frozen.optics = plan;
                            throw BuildingLightOptics.InputsRequired.INSTANCE;
                        }
                    }
                    return frozen.solve(targets);
                }
                finally { ClientLightWorkQueue.finishWorker(); }
            };
            future = classified == null ? pool().submit(solve::get)
                    : classified.thenApplyAsync(ignored -> solve.get(),pool());
            submitted++;
        }

        void freezeOptics() {
            triedOptics = true;
            int count = volume.optics.capture(world, live);
            if (count != 0) {
                observedJobs++;
                observedCells += count;
            }
            submit(true);
        }

        boolean splitLiveColumns() {
            if (!SPLIT_LIVE_COLUMNS || deferred != null) return false;
            var affected = volume.liveDependentOutputs(output);
            if (affected.isEmpty() || affected.size() == output.size()) return false;
            var clean = new LongOpenHashSet(output);
            clean.removeAll(affected);
            var halo = BuildingLightRegion.neighbors(clean);
            volume.restrictTo(halo);
            live.keySet().retainAll(halo);
            deferred = affected;
            output = clean;
            // Receipts for the original job stay leased until both branches finish.
            // Preserve already-published interiors and never publish them early twice.
            checkedDirect = true;
            splitJobs++; splitWorkerColumns += clean.size(); splitLiveColumns += affected.size();
            submit();
            return true;
        }
        boolean current(){
            if(stale||!visualsSupported()||volume.skyTrial!=SkyLightPakTrial.current())return false;
            var engine=world.getLightEngine();
            for(var row:live.long2ObjectEntrySet()){
                var cp=row.getValue().getPos();
                if(world.getChunkSource().getChunk(cp.x,cp.z,false)!=row.getValue())return false;
                var col=volume.columns.get(row.getLongKey());
                if(engine.lightOnInSection(SectionPos.of(cp,volume.low))!=col.enabled)return false;
                for(int c=0;c<volume.channels;c++){
                    var layer=BuildingLightVolume.LAYERS[c];
                    var listener=engine.getLayerListener(layer);
                    for(int i=0;i<volume.count;i++){
                        var at=col.lightSections[i];
                        var expected=c==0&&installed!=null?installed.getOrDefault(at.asLong(),col.old[c][i]):col.old[c][i];
                        if((engine.getDebugSectionType(layer,at)==LayerLightSectionStorage.SectionType.LIGHT_AND_DATA)!=col.data[c][i]
                                ||!BuildingLightVolume.equal(listener.getDataLayerData(at),expected))return false;
                    }
                }
            }
            if (triedOptics && volume.optics != null && !volume.optics.current(world, live)) {
                observedInvalidations++;
                return false;
            }
            return true;
        }

        void publishInterior(){
            if(checkedDirect)return;
            var batch=volume.readyInterior();if(batch==null)return;
            checkedDirect=true;
            if(volume.trial!=BlockLightPakTrial.active()||stale)return;
            if(batch.changes().isEmpty()){
                if(volume.trial!=null)volume.trial.published(batch.changes().keySet(),batch.masks(),batch.correct(),0);
                return;
            }
            // Direct arrays are valid only while the same chunks and geometry
            // are current. A later edit reacquires the existing light lease.
            if(!visualsSupported())return;
            // Validate just the structural receipts on which these BLOCK arrays
            // depend. An unrelated SKY publication cannot invalidate their values.
            for(var it=batch.dependencies().iterator();it.hasNext();){
                long s=it.nextLong();
                var expected=volume.receipt(SectionPos.x(s),SectionPos.y(s),SectionPos.z(s));
                if(expected==null||!expected.equals(com.reality.neoforge.client.buildingcache.ClientBuildingCache.committedLightInput(world,s)))return;
            }
            var engine=world.getLightEngine();var block=engine.getLayerListener(net.minecraft.world.level.LightLayer.BLOCK);
            for(var it=batch.changes().keySet().iterator();it.hasNext();){
                var at=SectionPos.of(it.nextLong());long col=ChunkPos.asLong(at.x(),at.z());
                if(world.getChunkSource().getChunk(at.x(),at.z(),false)!=live.get(col)
                        ||!engine.lightOnInSection(at)||!BuildingLightVolume.equal(block.getDataLayerData(at),volume.columns.get(col).old[0][at.y()-volume.low]))return;
            }
            long start=System.nanoTime();ClientLightScheduler.beginBuildingPublication();bypass=true;
            try{
                int count=com.reality.neoforge.creator.building.PreparedBlockLightPropagation.install(world.getLightEngine(),batch.changes());
                if(count!=batch.changes().size())throw new IllegalStateException("Changed BLOCK topology during owner publication");
                installed=batch.changes();
                for(var it=batch.dirty().iterator();it.hasNext();)
                    world.getChunkSource().onLightUpdate(net.minecraft.world.level.LightLayer.BLOCK,SectionPos.of(it.nextLong()));
                if(volume.trial!=null)volume.trial.published(installed.keySet(),batch.masks(),batch.correct(),System.nanoTime()-start);
            }finally{bypass=false;ClientLightScheduler.endBuildingPublication();}
        }
    }

    // The comparison leaves authoritative receipts in waiting. Early publication
    // never acknowledges an edit or consumes its final native/worker repair.
    private static Job earlyJob;
    private static boolean earlyStage;
    private static boolean automaticStage, stagedThisWave;
    private static boolean placementObserved;
    private static long stagedBoundary;
    private static long lastPlacement=Long.MIN_VALUE, firstPlacementTick;
    // Continuous editing must eventually publish its pending live light as well.
    private static final int MAX_PRESET_PHASE_TICKS=160;
    private static final IdentityHashMap<BuildingLightRegion,Long> earlyVisited=new IdentityHashMap<>();
    private static int earlyRegions,earlyDark,earlySkyChanges,earlyBlockChanges,earlyRejected;
    private static int earlySkyAtFence,earlyBlockAtFence,regionsAtFence;
    public record EarlyMetrics(int regions,int provedDark,int skyChanged,int blockChanged,int superseded,
                               int skyChangedAtStructure,int blockChangedAtStructure,int regionsAtStructure){}
    public static EarlyMetrics earlyMetrics(){
        return new EarlyMetrics(earlyRegions,earlyDark,earlySkyChanges,earlyBlockChanges,earlyRejected,
                earlySkyAtFence,earlyBlockAtFence,regionsAtFence);
    }
    static void beginEarly(){
        endEarly();
        if(!BuildingLightCadenceTrial.CLIENT_PRESETS){
            earlyRegions=earlyDark=earlySkyChanges=earlyBlockChanges=earlyRejected=0;
            earlySkyAtFence=earlyBlockAtFence=regionsAtFence=0;
        }
        earlyStage=true;
    }
    static void finishEarlyInputs(){
        if(!earlyStage)return;
        earlySkyAtFence=earlySkyChanges;
        earlyBlockAtFence=earlyBlockChanges;
        regionsAtFence=earlyRegions;
        // A later neighboring placement may complete a 3x3x3 receipt or change
        // a sky-source column without editing the originally inspected region.
        // Recheck the complete final overlay once before releasing live solves.
        earlyVisited.clear();
    }
    private static void endEarly(){
        if(earlyJob!=null)earlyJob.future.cancel(false);
        earlyJob=null;
        earlyStage=false;
        automaticStage=false;
        placementObserved=false;
        earlyVisited.clear();
    }
    private static boolean stillPlacing(long tick){
        if(!automaticStage)return BuildingLightCadenceTrial.placing();
        if(BuildingLightCadenceTrial.CLIENT_PRESETS){
            return tick - Math.max(firstPlacementTick,lastPlacement) < MAX_PRESET_PHASE_TICKS
                    && (BuildingRefreshBatch.receivingOnClientThread() || ClientBuildingCache.structurePending()
                    || BlockVisualRefreshService.getInstance().hasApplicationOwners());
        }
        // Only actual local writes keep the phase open. A missing network input
        // must never hold a completed region waiting for the server.
        return tick-firstPlacementTick<MAX_PRESET_PHASE_TICKS && tick>=lastPlacement && tick-lastPlacement<=1
                && com.reality.neoforge.client.buildingcache.ClientBuildingCache.hasPendingSectionUses();
    }
    private static void publishEarly(Job job){
        var result=job.future.resultNow();
        if(job.volume.trial!=BlockLightPakTrial.active() || job.stale || !visualsSupported()
                || job.volume.skyTrial!=SkyLightPakTrial.current()){earlyRejected++;return;}
        // BLOCK validates its own structural receipts in publishInterior. Early SKY
        // only reads frozen height sources, sealed geometry and the slots it replaces.
        var engine=world.getLightEngine();
        if(!result.changes.isEmpty())for(var entry:job.live.long2ObjectEntrySet()){
            var chunk=entry.getValue();var pos=chunk.getPos();
            if(world.getChunkSource().getChunk(pos.x,pos.z,false)!=chunk
                    || !engine.lightOnInSection(SectionPos.of(pos,job.volume.low))
                    || !job.volume.sameSkySources(entry.getLongKey(),chunk)){earlyRejected++;return;}
        }
        for(var change:result.changes){
            var at=change.at();var column=job.volume.columns.get(ChunkPos.asLong(at.x(),at.z()));int i=at.y()-job.volume.low;
            if(job.volume.portableProof(at)!=com.reality.neoforge.client.refresh.ClientBuildingSchedule.skyProof(at.asLong())
                    || (engine.getDebugSectionType(LightLayer.SKY,at)==LayerLightSectionStorage.SectionType.LIGHT_AND_DATA)!=column.data[1][i]
                    || !BuildingLightVolume.equal(engine.getLayerListener(LightLayer.SKY).getDataLayerData(at),column.old[1][i])){
                earlyRejected++;return;
            }
        }
        earlyRegions++;
        earlyDark+=result.darkSections;
        if(job.volume.trial!=null || job.volume.clientPresets!=null)job.publishInterior();
        if(job.installed!=null)earlyBlockChanges+=job.installed.size();
        if(result.changes.isEmpty())return;
        bypass=true;ClientLightScheduler.beginBuildingPublication();
        try{
            for(var change:result.changes)engine.queueSectionData(net.minecraft.world.level.LightLayer.SKY,change.at(),change.value().copy());
            engine.getLayerListener(net.minecraft.world.level.LightLayer.SKY).runLightUpdates();
            // A subsequent solve on this snapshot must diff against the light we just
            // published. Each live slot owns a copy; workers only see immutable layers.
            if(job.preparingPresets)for(var change:result.changes){
                var at=change.at();
                job.volume.columns.get(ChunkPos.asLong(at.x(),at.z())).old[1][at.y()-job.volume.low]=change.value();
            }
            for(long key:result.dirty.get(1))world.getChunkSource().onLightUpdate(net.minecraft.world.level.LightLayer.SKY,SectionPos.of(key));
            earlySkyChanges+=result.changes.size();
        }finally{bypass=false;ClientLightScheduler.endBuildingPublication();}
    }
    private static boolean advanceEarly(long tick){
        boolean placing=stillPlacing(tick);
        if(BuildingLightCadenceTrial.CLIENT_PRESETS){
            if(placementObserved && !placing){
                earlySkyAtFence=earlySkyChanges;
                earlyBlockAtFence=earlyBlockChanges;
                regionsAtFence=earlyRegions;
            }
            placementObserved=placing;
        }
        if(earlyJob==null && !BuildingLightCadenceTrial.CLIENT_PRESETS && (automaticStage || BuildingLightCadenceTrial.FINAL_PROOF) && BlockLightPakTrial.active()==null
                && !com.reality.neoforge.client.refresh.ClientBuildingSchedule.hasSkyProofs()){
            if(placing)return true;
            endEarly();
            return false;
        }
        if(earlyJob!=null){
            if(!earlyJob.future.isDone())return true;
            int priorChanges=earlyBlockChanges+earlySkyChanges;
            if(earlyJob.future.state()==Future.State.SUCCESS)publishEarly(earlyJob);
            else if(earlyJob.future.state()==Future.State.FAILED){
                var failure=earlyJob.future.exceptionNow();
                if(!automaticStage)throw new IllegalStateException("Prepared-only light comparison failed",failure);
                RealityMod.LOGGER.warn("Building light preset unavailable; resuming live light",failure);
                endEarly();return false;
            }
            earlyJob=null;
            if(automaticStage && BuildingLightCadenceTrial.STAGED_SWITCH && priorChanges!=earlyBlockChanges+earlySkyChanges)return true;
        }
        for(var entry:waiting.entrySet()){
            var group=entry.getValue();
            if(Objects.equals(earlyVisited.get(group),group.lastTick))continue;
            if(placing && group.lastTick>=tick-1)continue;
            earlyVisited.put(group,group.lastTick);
            var job=new Job(entry.getKey(),group,group.output(),group.read());
            if(!visualsSupported() || job.freeze(true)!=Capture.READY){
                if(automaticStage)return true;
                continue;
            }
            var classified=job.volume.prepareInterior(job.output);
            var ready=classified==null?CompletableFuture.completedFuture(null):classified;
            job.future=ready.thenApplyAsync(ignored->job.volume.preparedDark(job.output),pool());
            earlyJob=job;
            return true;
        }
        if(placing)return true;
        endEarly();
        return false;
    }

    public static void frame(ClientLevel level){
        if(world!=level){clear();world=level;}
        if(!ENABLED||world==null)return;
        if(!pending()){snapshots=null;stagedThisWave=false;if(automaticStage)endEarly();if(!touched.isEmpty())touched.clear();return;}
        var engine=world.getLightEngine();
        // Seed from a published native map. Ordinary packets/edit work retains precedence.
        if(engine.hasLightWork())return;
        if(BuildingLightCadenceTrial.CLIENT_PRESETS && !waiting.isEmpty() && active.isEmpty() && repairs.isEmpty()){
            long version=BuildingRefreshBatch.version(level);
            boolean newBatch=version!=0 && version!=stagedBoundary;
            if(newBatch || (!earlyStage && !stagedThisWave && (BuildingRefreshBatch.receivingOnClientThread()
                    || lastPlacement==level.getGameTime()))){
                beginEarly();
                stagedBoundary=version;
                firstPlacementTick=level.getGameTime();
                automaticStage=stagedThisWave=true;
            }
        }
        if(BuildingLightCadenceTrial.STAGED_SWITCH && !stagedThisWave && !earlyStage
                && !waiting.isEmpty() && active.isEmpty() && repairs.isEmpty()
                && lastPlacement==level.getGameTime()
                && com.reality.neoforge.client.buildingcache.ClientBuildingCache.hasPendingSectionUses()){
            beginEarly();
            firstPlacementTick=level.getGameTime();
            automaticStage=stagedThisWave=true;
        }
        if(earlyStage && advanceEarly(level.getGameTime()))return;
        if(BuildingLightCadenceTrial.placing())return;
        for(var it=active.iterator();it.hasNext();){
            var job=it.next();
            // isDone first: a completed worker has published its final volatile batch.
            boolean done=job.future.isDone();
            if(job.preparingPresets){
                if(!done)continue;
                if(!job.stale){
                    if(job.future.state()==Future.State.SUCCESS)publishEarly(job);
                    else if(job.future.state()==Future.State.FAILED)
                        RealityMod.LOGGER.warn("Building light preset proof returned to regional solve",job.future.exceptionNow());
                    job.preparingPresets=false;
                    job.submit(true);
                }else{
                    retry(job);
                    it.remove();
                    for(var col=job.read.iterator();col.hasNext();)owners.remove(col.nextLong());
                }
                // One regional handoff per rendered frame. Other workers continue to run.
                return;
            }
            if(job.volume.trial!=null || job.volume.clientPresets!=null){
                boolean previouslyChecked=job.checkedDirect;
                job.publishInterior();
                if(BuildingLightCadenceTrial.STAGED_SWITCH && !previouslyChecked && job.installed!=null)return;
            }
            if(!done)continue;
            if(!finish(job)){
                if(BuildingLightCadenceTrial.STAGED_SWITCH)return;
                continue;
            }
            it.remove();
            for(var col=job.read.iterator();col.hasNext();)owners.remove(col.nextLong());
            if(engine.hasLightWork())return;
            // Keep completed regions parallel in the pool. Each frame validates
            // and publishes one whole result, with both channels owned together.
            if(BuildingLightCadenceTrial.STAGED_SWITCH)return;
            if(REGIONAL_PRESETS && (job.volume.trial!=null || com.reality.neoforge.client.refresh.ClientBuildingSchedule.hasSkyProofs()))return;
        }
        if(!repairs.isEmpty())repairOne();
        if (waiting.isEmpty() && active.isEmpty() && repairs.isEmpty() && nativeSeams.pending() && !engine.hasLightWork()) {
            long column = nativeSeams.reconcileNext(world);
            if (TRACE) finalWriters.putIfAbsent(column, Integer.MIN_VALUE);
            reconciledColumns++;
            return;
        }
        if(engine.hasLightWork()||active.size()>=LANES||waiting.isEmpty())return;
        long tick=world.getGameTime();
        for(var it=waiting.entrySet().iterator();it.hasNext();){
            var entry=it.next();var group=entry.getValue();
            // Coalesce edits in this region only. Ongoing placement elsewhere never holds it up.
            boolean coalesce=group.canWait(tick);
            if(coalesce&&tick-group.lastTick<2)continue;
            var output=group.output();
            var read=group.read();
            boolean busy=false;
            for(var cols=read.iterator();cols.hasNext();){
                long col=cols.nextLong();
                if(owners.containsKey(col)||(coalesce&&touched.getOrDefault(col,Long.MIN_VALUE)>tick-2)){busy=true;break;}
            }
            if(busy)continue;
            long key=entry.getKey();
            var job=new Job(key,group,output,read);
            var capture=visualsSupported()?job.freeze():Capture.UNAVAILABLE;
            if(capture==Capture.WAIT_NATIVE)return;
            it.remove();recent=null;
            if(capture==Capture.UNAVAILABLE){missing++;replay(group);return;}
            if(REGIONAL_PRESETS)job.startRegion();else job.submit();
            for(var cols=job.read.iterator();cols.hasNext();)owners.put(cols.nextLong(),job);
            active.add(job);peak=Math.max(peak,active.size());
            if(TRACE&&firstStart==0)firstStart=System.nanoTime();
            return;
        }
    }

    /** Returns false while the same leased region has another worker attempt in flight. */
    private static boolean finish(Job job){
        BuildingLightVolume.Result result;
        try{result=job.future.get();}
        catch(InterruptedException e){Thread.currentThread().interrupt();replay(job.inputs);return true;}
        catch(ExecutionException e){
            if(e.getCause() instanceof BuildingLightOptics.InputsRequired && !job.stale && visualsSupported()
                    && job.volume.skyTrial == SkyLightPakTrial.current()){
                // The actual solver validates the full layer snapshot before anything is published.
                job.freezeOptics();
                return false;
            }
            if(!job.current()) { retry(job);return true; }
            unsafe++;
            if(TRACE)fallbackReasons.merge(String.valueOf(e.getCause().getMessage()),1L,Long::sum);
            if(e.getCause() instanceof BuildingLightVolume.NeedsLiveWorld live){
                if(live.unknownOptics && job.splitLiveColumns())return false;
                var remaining = new LongOpenHashSet(job.output);
                if (job.deferred != null) remaining.addAll(job.deferred);
                queueRepairs(job.inputs,remaining);
                return true;
            }else
                RealityMod.LOGGER.warn("Building light region returned to the native engine",e.getCause());
            replay(job.inputs);return true;
        }
        if(!job.current()){retry(job);return true;}
        var engine=world.getLightEngine();
        ClientLightScheduler.beginBuildingPublication();
        bypass=true;
        try{
            if(comparison!=null)comparison.compare(world,job.volume,job.inputs,job.output,result);
            boolean queued=false;
            var direct=job.volume.readyInterior();
            for(var d:result.changes){
                if(d.layer()==0&&job.installed!=null&&BuildingLightVolume.equal(job.installed.get(d.at().asLong()),d.value()))continue;
                var value=d.value();
                // Identical PAK frames can share bytes across jobs. Only the live
                // engine owns (and may later mutate) the array queued for a slot.
                if(d.layer()==0&&direct!=null&&direct.frames().get(d.at().asLong())==value)value=value.copy();
                engine.queueSectionData(BuildingLightVolume.LAYERS[d.layer()],d.at(),value);
                queued=true;
            }
            if(queued)engine.runLightUpdates();
            // Preserve native channel identity for listeners. The existing renderer
            // folds repeated notices for the same mesh into its section queue.
            if(job.installed==null)result.dirty.get(0).addAll(result.bakedDirty);
            for(int c=0;c<job.volume.channels;c++)for(var it=result.dirty.get(c).iterator();it.hasNext();)
                world.getChunkSource().onLightUpdate(BuildingLightVolume.LAYERS[c],SectionPos.of(it.nextLong()));
        }finally{
            bypass=false;
            ClientLightScheduler.endBuildingPublication();
            if(job.deferred==null)ClientLightScheduler.release(world,job.inputs.checks.keySet());
            else queueRepairs(job.inputs,job.deferred);
        }
        published++;changedArrays+=result.changes.size();
        if(!result.learned.isEmpty() && job.volume.clientPresets==clientPresets)clientPresets.accept(result.learned);
        bakedSections+=result.bakedSections;seamChecks+=result.seamChecks;batchedSkyColumns+=result.batchedSkyColumns;
        bakedSkyColumns+=result.bakedSkyColumns;
        nativeSkyReadColumns+=result.nativeSkyReadColumns;
        skyProofNanos+=result.skyProofNanos;
        skyCandidates+=result.skyCandidates;darkSections+=result.darkSections;
        rejectedSky+=result.rejectedSky;skippedSkySeeds+=result.skippedSeeds;skippedSeedSlots+=result.skippedSeedSlots;
        if(!repairs.isEmpty())for(var it=job.output.iterator();it.hasNext();){
            long column=it.nextLong();
            var covered=repairs.remove(column);
            if(covered!=null) {
                if (stagedRepair != null && stagedRepair.target.toLong() == column) discardRepairStage();
                completeColumn(covered,true);
            }
        }
        if(TRACE)for(var it=job.output.iterator();it.hasNext();)finalWriters.put(it.nextLong(),(int)(published+replayed));
        if(TRACE&&firstPublish==0)firstPublish=System.nanoTime();
        return true;
    }

    private static void retry(Job job){
        invalid++;
        var newer=waiting.get(job.key);
        if(newer==null){job.inputs.lastTick=world.getGameTime();waiting.put(job.key,job.inputs);}
        else{
            var duplicates=new LongOpenHashSet();
            for(var row:job.inputs.checks.long2ObjectEntrySet()){
                long s=row.getLongKey();
                if(newer.checks.containsKey(s))duplicates.add(s);
                newer.section(s).or(row.getValue());
            }
            ClientLightScheduler.release(world,duplicates);
        }
        recent=null;
    }

    private static final class RepairBatch{
        final BuildingLightRegion inputs;
        int left;
        boolean failed;
        RepairBatch(BuildingLightRegion inputs,int left){this.inputs=inputs;this.left=left;}
    }
    private static void queueRepairs(BuildingLightRegion inputs,LongOpenHashSet columns) {
        var batch = new RepairBatch(inputs, columns.size());
        for (long column : columns) {
            if (stagedRepair != null && stagedRepair.target.toLong() == column) discardRepairStage();
            repairs.computeIfAbsent(column, ignored -> new ArrayList<>()).add(batch);
        }
    }
    private static void completeColumn(List<RepairBatch> batches,boolean resolved){
        for(var batch:batches){
            batch.failed|=!resolved;
            if(--batch.left!=0)continue;
            if(batch.failed)replay(batch.inputs);
            else ClientLightScheduler.release(world,batch.inputs.checks.keySet());
        }
    }
    private static boolean repairAllowed(long key) {
        return !owners.containsKey(key) && waiting.values().stream().noneMatch(group->group.output().contains(key));
    }

    private static void discardRepairStage() {
        stagedRepair = null;
        discardedSkyPasses++;
    }

    private static void repairOne(){
        if (stagedRepair != null) {
            var staged = stagedRepair;
            long key = staged.target.toLong();
            if (repairs.containsKey(key) && repairAllowed(key) && staged.current(world)) {
                stagedRepair = null;
                repairStep(key,staged);
                return;
            }
            discardRepairStage();
        }
        for (long key : repairs.keySet()) if (repairAllowed(key)) {
            repairStep(key,null);
            return;
        }
    }

    private static void repairStep(long key, BuildingLiveLightRepair staged) {
        boolean done = false;
        ClientLightScheduler.beginBuildingPublication();
        bypass = true;
        try {
            var repair = staged;
            if (visualsSupported()) {
                if (repair == null) {
                    repair = BuildingLiveLightRepair.capture(world,new ChunkPos(key));
                    if (repair != null && world.dimensionType().hasSkyLight()) {
                        if (repair.solve(LightLayer.SKY)) {
                            stagedRepair = repair;
                            stagedSkyPasses++;
                            return;
                        }
                        repair = null;
                    }
                }
                if (repair != null && repair.solve(LightLayer.BLOCK)) {
                    repair.publish();
                    done = true;
                }
            }
        } finally {
            bypass = false;
            ClientLightScheduler.endBuildingPublication();
        }
        if (done) {
            repairedColumns++;
            if (TRACE) finalWriters.put(key,Integer.MAX_VALUE);
        }
        completeColumn(repairs.remove(key),done);
    }
    private static Set<RepairBatch> detachRepairs(){
        var batches=new HashSet<RepairBatch>();
        for(var column:repairs.values())batches.addAll(column);
        repairs.clear();stagedRepair=null;return batches;
    }

    private static void enqueueNativeChecks(BuildingLightRegion group, LongOpenHashSet inputs){
        var loaded=new LongOpenHashSet();
        for(var it=inputs.iterator();it.hasNext();){
            long k=it.nextLong();
            if(world.getChunkSource().getChunk(ChunkPos.getX(k),ChunkPos.getZ(k),false)!=null)loaded.add(k);
        }
        var refresh=BlockVisualRefreshService.getInstance();
        refresh.beginBuildingBatch();bypass=true;
        try{
            group.visit(loaded,p->world.getLightEngine().checkBlock(p));
        }finally{
            bypass=false;refresh.endBuildingBatch();
        }
    }

    private static void replay(BuildingLightRegion group){
        try { enqueueNativeChecks(group,group.columns); }
        finally { ClientLightScheduler.release(world,group.checks.keySet()); }
        replayed++;
        if(TRACE)for(var it=group.output().iterator();it.hasNext();)finalWriters.put(it.nextLong(),-(int)(published+replayed));
    }
    public static boolean pending(){return !waiting.isEmpty()||!active.isEmpty()||!repairs.isEmpty()||nativeSeams.pending();}
    public static void sessionChanged(){
        clientPresets=new ClientBlockLightPresets();
        endEarly();
        stagedBoundary=0;stagedThisWave=false;lastPlacement=Long.MIN_VALUE;
        snapshots=null;
        if(!pending()||world==null||Minecraft.getInstance().level!=world)return;
        // Same world, new session: return the uncommitted checks to its own native engine.
        // Disconnect/world disposal uses clear() and simply releases the old level.
        var groups=new ArrayList<>(waiting.values());
        for(var batch:detachRepairs())groups.add(batch.inputs);
        for(var job:active){job.future.cancel(true);groups.add(job.inputs);}
        waiting.clear();active.clear();owners.clear();touched.clear();recent=null;
        for(var group:groups)replay(group);
    }
    public static void clear(){
        clientPresets=new ClientBlockLightPresets();
        endEarly();
        stagedBoundary=0;stagedThisWave=false;lastPlacement=Long.MIN_VALUE;
        BuildingLightCadenceTrial.placed();
        snapshots=null;
        nativeSeams.clear();
        SkyLightPakTrial.clear();
        if(world!=null){
            for(var batch:detachRepairs())ClientLightScheduler.release(world,batch.inputs.checks.keySet());
            for(var group:waiting.values())ClientLightScheduler.release(world,group.checks.keySet());
            for(var job:active){
                job.future.cancel(true);ClientLightScheduler.release(world,job.inputs.checks.keySet());
            }
        }
        if(pool!=null){pool.shutdownNow();pool=null;}
        waiting.clear();owners.clear();active.clear();touched.clear();recent=null;world=null;
    }
    public static void resetMetrics(){
        earlyRegions=earlyDark=earlySkyChanges=earlyBlockChanges=earlyRejected=0;
        earlySkyAtFence=earlyBlockAtFence=regionsAtFence=0;
        bakedSkyColumns=nativeSkyReadColumns=skyProofNanos=skyCandidates=darkSections=rejectedSky=skippedSkySeeds=skippedSeedSlots=0;
        splitJobs=splitWorkerColumns=splitLiveColumns=0;
        partialJobs=partialOutputs=partialNativeColumns=stagedSkyPasses=discardedSkyPasses=0;
        observedJobs=observedCells=observedInvalidations=reconciledColumns=0;
        captured=submitted=published=invalid=replayed=unsafe=missing=changedArrays=firstStart=lastInput=firstPublish=repairedColumns=bakedSections=seamChecks=batchedSkyColumns=0;peak=0;fallbackReasons.clear();finalWriters.clear();
    }
    public record Diagnostics(int lanes,int peakRegions,long checks,long submitted,long published,long invalidated,
                              long nativeReplay,long unsupported,long missing,long arrays,double firstDispatchBeforeLastInputMs,
                              double firstPublicationBeforeLastInputMs,Map<String,Long> fallbackReasons,long repairedColumns,
                              long publishedBakedSections,long interfaceChecks,long publishedBatchedSkyColumns,
                              long publishedBakedSkyColumns,long nativeSkyReadColumns,double skyProofAndMountWorkerMs,
                              boolean splitLiveEnabled,long splitJobs,long splitWorkerColumns,long splitLiveColumns,
                              long portableSkyCandidates,long portableDarkSections,long rejectedPortableSky,long skippedSkySeedColumns,long skippedSkySeedSlots,
                              long partialJobs,long partialOutputs,long partialNativeColumns,long stagedSkyPasses,long discardedSkyPasses,
                              long observedJobs,long observedCells,long observedInvalidations,long reconciledColumns){}
    public static Diagnostics diagnostics(){
        return new Diagnostics(LANES,peak,captured,submitted,published,invalid,replayed,unsafe,missing,changedArrays,
                firstStart==0?0:(lastInput-firstStart)/1e6,firstPublish==0?0:(lastInput-firstPublish)/1e6,Map.copyOf(fallbackReasons),repairedColumns,bakedSections,seamChecks,batchedSkyColumns,
                bakedSkyColumns,nativeSkyReadColumns,skyProofNanos/1e6,SPLIT_LIVE_COLUMNS,splitJobs,splitWorkerColumns,splitLiveColumns,
                skyCandidates,darkSections,rejectedSky,skippedSkySeeds,skippedSeedSlots,partialJobs,partialOutputs,partialNativeColumns,
                stagedSkyPasses,discardedSkyPasses,observedJobs,observedCells,observedInvalidations,reconciledColumns);
    }
}
