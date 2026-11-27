package com.reality.neoforge.client.refresh;

import net.minecraft.client.Minecraft;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Maintains a client-local index from a real block type to loaded sections that
 * contain it. Variable transitions therefore enqueue only previously indexed
 * sections; they do not rescan the view distance. The bounded scan happens when
 * a visual rule changes its watched type or when a new client chunk is loaded.
 */
public final class BlockVisualRefreshService {

    private static final BlockVisualRefreshService INSTANCE = new BlockVisualRefreshService();
    public static final int SECTION_BUDGET_PER_TICK = 4;

    private final LinkedHashSet<SectionPos> queuedPositions = new LinkedHashSet<>();
    // Neighbor callbacks repeatedly address the same 3x3x3 cube. Positions contain
    // only coordinates; queue membership, priority and invalidation are still live.
    private final SectionPos[] nearbyCoordinates = new SectionPos[64];
    // Structural work has already passed count admission. Its light publications
    // and neighbor invalidations must not acquire a second refresh-count quota.
    private final Set<SectionPos> admittedBuilding = new HashSet<>();
    private long ordinaryDispatched,admittedDispatched;
    private final RefreshPriorityIndex scheduling=new RefreshPriorityIndex();
    private final com.reality.neoforge.creator.building.BuildingNearFirstWindow.Window nearWindow =
            new com.reality.neoforge.creator.building.BuildingNearFirstWindow.Window();
    // Same live membership, separate rotating inspection order. Never rotates FIFO age.
    // No tombstones/history: removal, unload and clear update both sets immediately.
    private final LinkedHashSet<SectionPos> visibilityScanOrder = new LinkedHashSet<>();
    private final Set<SectionPos> initialMeshRequested = new HashSet<>();
    private Thread batchThread;
    private int batchDepth;
    private long batchedNotifications;
    private long dispatchTicks, dispatchNanos, maxDispatchNanos, dispatchedSections;
    private long schedulePasses,countLimitedSelections,timeBudgetReached,allLightBlocked;
    private int maxTickProcessed,maxQueued;
    private long fastAirNotifications;
    private final RefreshRateGate<SectionPos> rateGate = new RefreshRateGate<>();
    private boolean rateLimited;
    private boolean dispatching;
    private long workflowTick,lightDeferred,lightPublicationsCaptured,fastHiddenNotifications;
    private final Map<SectionPos,Long> lightWaitSince=new HashMap<>();
    private final SectionApplicationRefresh<SectionPos> applicationRefresh = new SectionApplicationRefresh<>();
    private Object applicationOwner;
    private java.util.function.BooleanSupplier applicationWorld, applicationPending;
    private final Long2ObjectOpenHashMap<Set<SectionPos>> queuedByChunk = new Long2ObjectOpenHashMap<>();
    private final Map<ResourceLocation, Set<SectionPos>> sectionsByBlock = new HashMap<>();
    private final Map<SectionPos, Set<ResourceLocation>> blocksBySection = new HashMap<>();
    private final Long2ObjectOpenHashMap<Set<SectionPos>> sectionsByChunk = new Long2ObjectOpenHashMap<>();
    private Set<ResourceLocation> trackedBlockTypes = Set.of();

    private BlockVisualRefreshService() {}

    public static BlockVisualRefreshService getInstance() {
        return INSTANCE;
    }

    /**
     * Replaces the source block types mentioned by the current published visual
     * rules. This scans currently loaded chunks once only when that set changes;
     * ordinary observer-variable updates use {@link #queueChangedBlocks(Set)}.
     */
    public synchronized void replaceTrackedBlockTypes(Collection<ResourceLocation> blockTypes) {
        Set<ResourceLocation> next = new HashSet<>();
        if (blockTypes != null) {
            for (ResourceLocation blockType : blockTypes) {
                if (blockType != null) next.add(blockType);
            }
        }
        next = Set.copyOf(next);
        if (next.equals(trackedBlockTypes)) {
            return;
        }

        // A source type that disappears from the published rules may currently
        // be rendered as an override. Queue its indexed sections *before*
        // dropping the old index, otherwise the real model can remain visible
        // as the stale override until the player reloads the chunk.
        Set<ResourceLocation> removedTypes = new HashSet<>(trackedBlockTypes);
        removedTypes.removeAll(next);
        enqueueIndexedSections(removedTypes);
        relightTypes(removedTypes);

        Set<ResourceLocation> addedTypes = new HashSet<>(next);
        addedTypes.removeAll(trackedBlockTypes);
        trackedBlockTypes = next;
        // Removing rules cannot introduce new source blocks. Keep retained memberships without
        // visiting every loaded chunk just to remove one type from the rule set.
        for (var section : List.copyOf(blocksBySection.keySet())) {
            var contained = blocksBySection.get(section);
            if (!java.util.Collections.disjoint(contained, removedTypes)) recordIndexedSection(section, contained);
        }
        if (!addedTypes.isEmpty()) indexCurrentlyLoadedChunks();
    }

    /** Records a newly loaded client chunk in the affected-section index. */
    public synchronized void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ClientLevel) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        com.reality.neoforge.client.buildingcache.ClientBuildingCache.nativeColumnLoaded(chunk.getPos().x,chunk.getPos().z);
        com.reality.neoforge.client.render.block.SpatialBuildingLight.changed((ClientLevel)event.getLevel(),chunk.getPos().x,chunk.getPos().z);
        indexChunk(chunk);
        relightChunk(chunk.getPos().x,chunk.getPos().z);
    }

    /** Removes all index entries belonging to an unloaded client chunk. */
    public synchronized void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        int chunkX = chunk.getPos().x;
        int chunkZ = chunk.getPos().z;
        com.reality.neoforge.client.render.block.SpatialBuildingLight.changed((ClientLevel)event.getLevel(),chunkX,chunkZ);
        com.reality.neoforge.client.render.block.NativeVisualLighting.unload(chunkX,chunkZ);
        com.reality.neoforge.client.render.block.ClientBuildingScenes.unload(chunkX,chunkZ);
        com.reality.neoforge.client.buildingcache.ClientBuildingCache.unload(chunkX,chunkZ);
        unloadChunk(chunkX, chunkZ);
    }

    synchronized void unloadChunk(int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        for (SectionPos section : List.copyOf(sectionsByChunk.getOrDefault(key, Set.of()))) {
            removeIndexedSection(section);
        }
        // Canvas-only sections need not occur in the legacy tracked-type index.
        var queued = queuedByChunk.remove(key);
        if (queued != null) { queuedPositions.removeAll(queued); admittedBuilding.removeAll(queued); visibilityScanOrder.removeAll(queued); initialMeshRequested.removeAll(queued);for(var section:queued){scheduling.remove(section);lightWaitSince.remove(section);} }
    }

    /**
     * Enqueues only the loaded sections indexed for changed source block types.
     * Candidate ordering is recomputed from the local player at enqueue time so
     * nearby sections remain first without polling the world every tick.
     */
    public synchronized void queueChangedBlocks(Set<ResourceLocation> changedBlocks) {
        if (changedBlocks == null || changedBlocks.isEmpty()) return;
        enqueueIndexedSections(changedBlocks);
        relightTypes(changedBlocks);
    }

    private void relightTypes(Set<ResourceLocation> types){
        for(var type:types)for(var section:sectionsByBlock.getOrDefault(type,Set.of()))
            com.reality.neoforge.client.render.block.NativeVisualLighting.enqueueSection(section,Set.of(type));
    }
    /** Received server light arrays must not erase observer-specific legacy lighting. */
    public synchronized void relightChunk(int x,int z){
        var active=com.reality.neoforge.client.render.block.ClientBlockVisualManager.getInstance().activeTypes();
        if(active.isEmpty())return;
        forEachRelightSection(x,z,active,
                com.reality.neoforge.client.render.block.NativeVisualLighting::enqueueSection);
    }

    /** Nine chunk lookups, independent of the number of distant indexed sections. */
    synchronized void forEachRelightSection(int x,int z,Set<ResourceLocation> active,
            java.util.function.BiConsumer<SectionPos,Set<ResourceLocation>> visit){
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)
            for(var section:sectionsByChunk.getOrDefault(ChunkPos.asLong(x+dx,z+dz),Set.of())){
                var types=new HashSet<>(blocksBySection.get(section));types.retainAll(active);
                if(!types.isEmpty())visit.accept(section,Set.copyOf(types));
            }
    }

    private void enqueueIndexedSections(Collection<ResourceLocation> blockTypes) {
        if (blockTypes == null || blockTypes.isEmpty()) return;

        Set<SectionPos> affectedSections = new HashSet<>();
        for (ResourceLocation blockType : blockTypes) {
            Set<SectionPos> indexed = sectionsByBlock.get(blockType);
            // The legacy index stores section membership, not exact boundary block positions.
            // Include its one-section halo for neighbor culling/AO; overlaps are deduplicated.
            if (indexed != null) for(var section:indexed)for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)
                affectedSections.add(SectionPos.of(section.x()+dx,section.y()+dy,section.z()+dz));
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        List<SectionPos> candidates;
        if (player == null) {
            candidates = List.copyOf(affectedSections);
        } else {
            var view = new SectionRefreshOrder.View(player.getX(), player.getY(), player.getZ());
            candidates = affectedSections.stream()
                    .sorted(Comparator.comparingDouble(view::distanceSquared))
                    .toList();
        }
        for (SectionPos section : candidates) {
            enqueueSection(section);
        }
    }

    public synchronized void enqueueSection(SectionPos section) {
        if (section != null && queuedPositions.add(section)) {
            scheduling.put(section,ClientBuildingSchedule.rank(section));
            visibilityScanOrder.add(section);
            queuedByChunk.computeIfAbsent(chunkKey(section), ignored -> new HashSet<>()).add(section);
        }
    }
    synchronized void enqueueAdmittedBuilding(SectionPos section){
        if(section!=null){
            if(!com.reality.neoforge.creator.building.BuildingTransferTuning.legacyRefreshQuota() && !admittedBuilding.add(section))return;
            enqueueSection(section);
        }
    }

    private SectionPos coordinate(int x, int y, int z) {
        int slot = ((x & 3) << 4) | ((y & 3) << 2) | (z & 3);
        var prior = nearbyCoordinates[slot];
        if (prior != null && prior.x() == x && prior.y() == y && prior.z() == z) return prior;
        return nearbyCoordinates[slot] = SectionPos.of(x, y, z);
    }

    /** Coalesce our cache application and incoming building batches. Block changes, BE lifecycle and lighting still
     * run normally; thousands of duplicate renderer notifications become section-level work. */
    public synchronized void beginBuildingBatch() {
        if (batchDepth != 0 && batchThread != Thread.currentThread()) throw new IllegalStateException("Cross-thread render batch");
        batchThread = Thread.currentThread(); batchDepth++;
    }
    public synchronized void endBuildingBatch() {
        if (batchDepth == 0 || batchThread != Thread.currentThread()) throw new IllegalStateException("Unbalanced render batch");
        if (batchDepth == 1 && applicationOwner != null) throw new IllegalStateException("Unclosed section application");
        if (--batchDepth == 0) batchThread = null;
    }

    /** Only tags checks caused by our structure/packet application on its owning thread. */
    public synchronized boolean capturingBuilding(){
        return (batchDepth>0&&batchThread==Thread.currentThread())||BuildingRefreshBatch.receivingOnClientThread();
    }
    /** Native light publication must rejoin the same final mesh queue, including
     * Sodium's neighbor helper which bypasses individual dirty notifications. */
    public synchronized boolean captureBuildingLight(int x,int y,int z){
        if(dispatching||!com.reality.neoforge.client.render.block.ClientLightScheduler.publishingBuilding())return false;
        lightPublicationsCaptured++;
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)enqueueAdmittedBuilding(coordinate(x+dx,y+dy,z+dz));
        return true;
    }

    /** Observes an existing cache Use; does not own, cancel or reschedule that Use. */
    public synchronized void beginSectionApplication(Object owner, java.util.function.BooleanSupplier sameWorld,
            java.util.function.BooleanSupplier stillApplying) {
        if (batchDepth == 0 || batchThread != Thread.currentThread() || applicationOwner != null)
            throw new IllegalStateException("Section application outside its client batch or nested");
        java.util.Objects.requireNonNull(owner);
        java.util.Objects.requireNonNull(sameWorld);
        java.util.Objects.requireNonNull(stillApplying);
        applicationOwner = owner;
        applicationWorld = sameWorld;
        applicationPending = stillApplying;
    }

    public synchronized void endSectionApplication(Object owner, boolean completeOrFailed) {
        if (applicationOwner != owner || batchThread != Thread.currentThread())
            throw new IllegalStateException("Unbalanced section application");
        applicationOwner = null;
        applicationWorld = applicationPending = null;
        if (completeOrFailed) applicationRefresh.finish(owner, this::enqueueAdmittedBuilding);
    }

    private void enqueueCapturedSection(SectionPos section) {
        if (applicationOwner == null || ClientRenderConfig.applyWaitTicks() == 0
                || !applicationRefresh.defer(applicationOwner, applicationWorld, applicationPending, section))
            enqueueAdmittedBuilding(section);
    }
    public synchronized boolean captureBuildingDirty(int x,int y,int z) {
        if (dispatching) return false;
        if (!capturingBuilding()&&!com.reality.neoforge.client.render.block.ClientLightScheduler.publishingBuilding()) return false;
        // ClientChunkCache.onLightUpdate uses the single-section overload in
        // 1.21.1. Count both entry points, not only the neighbor helper.
        if(com.reality.neoforge.client.render.block.ClientLightScheduler.publishingBuilding())lightPublicationsCaptured++;
        batchedNotifications++; enqueueCapturedSection(coordinate(x,y,z)); return true;
    }
    public synchronized boolean captureBuildingBlock(net.minecraft.core.BlockPos pos) {
        if (dispatching) return false;
        if ((batchDepth == 0 || batchThread != Thread.currentThread()) && !BuildingRefreshBatch.receivingOnClientThread()) return false;
        batchedNotifications++; enqueueBlockChange(pos, true); return true;
    }
    public synchronized long batchedNotifications() { return batchedNotifications; }

    /** Face culling and AO read one block beyond the changed block, including corner diagonals.
     * Interior edits touch one section; a corner edit touches at most eight, never the full world. */
    public synchronized void enqueueBlockChange(net.minecraft.core.BlockPos pos){
        enqueueBlockChange(pos, false);
    }
    private void enqueueBlockChange(net.minecraft.core.BlockPos pos, boolean captured) {
        for(int x=(pos.getX()-1)>>4;x<=((pos.getX()+1)>>4);x++)
            for(int y=(pos.getY()-1)>>4;y<=((pos.getY()+1)>>4);y++)
                for(int z=(pos.getZ()-1)>>4;z<=((pos.getZ()+1)>>4);z++) {
                    var section = coordinate(x,y,z);
                    if (captured) enqueueCapturedSection(section); else enqueueSection(section);
                }
    }

    public synchronized List<SectionPos> drainBudget(int budget) {
        List<SectionPos> drained = new ArrayList<>();
        var iterator = queuedPositions.iterator();
        while (drained.size() < budget && iterator.hasNext()) {
            SectionPos section = iterator.next();
            iterator.remove();
            admittedBuilding.remove(section);
            lightWaitSince.remove(section);
            scheduling.remove(section);
            visibilityScanOrder.remove(section);
            removeChunkMember(queuedByChunk, section);
            drained.add(section);
        }
        return drained;
    }

    public synchronized void onClientTick() {
        advanceSchedule();
        if (queuedPositions.isEmpty()) { ClientRefreshView.clear(); return; }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.levelRenderer == null || minecraft.level == null) return;
        var camera = minecraft.gameRenderer.getMainCamera().getPosition();
        var view = switch (ClientRenderConfig.order()) {
            case VISIBLE_FIRST -> ClientRefreshView.request(minecraft);
            case NEAR_FIRST -> new SectionRefreshOrder.View(camera.x, camera.y, camera.z);
            case FIFO -> null;
        };
        // Building hints override the generic visual-rule preference. Spatial
        // ordering is never allowed to reverse an authoritative overlap result.
        if(ClientBuildingSchedule.active()&&scheduling.prioritized())view=new SectionRefreshOrder.View(camera.x,camera.y,camera.z,null,
                ClientRenderConfig.buildingOrder(),ClientBuildingSchedule::rank);
        int configured=ClientRenderConfig.sections();
        int supply = com.reality.neoforge.compat.sodium.SodiumMainWorld.refreshBudget(configured==0?Integer.MAX_VALUE:configured);
        if (pacedRefresh() && configured > 0) supply = Math.min(supply, configured);
        rateLimited = true;
        try { processTickScheduled(supply==Integer.MAX_VALUE?0:supply,
                Long.MAX_VALUE, view,
                section->{var chunk=minecraft.level.getChunkSource().getChunk(section.x(),section.z(),false);
                    int index=minecraft.level.getSectionIndexFromSectionY(section.y());
                    // An air section can still have an old non-air mesh that must be cleared.
                    return chunk!=null&&index>=0&&index<chunk.getSections().length;},
                section->minecraft.levelRenderer.isSectionCompiled(section.origin()),
                section->{var chunk=minecraft.level.getChunkSource().getChunk(section.x(),section.z(),false);
                    int index=minecraft.level.getSectionIndexFromSectionY(section.y());
                    return chunk!=null&&index>=0&&index<chunk.getSections().length&&chunk.getSection(index).hasOnlyAir();},
                section->com.reality.neoforge.client.render.block.ClientLightScheduler.workflowEnabled()
                        &&com.reality.neoforge.compat.sodium.SodiumMainWorld.deferredRebuild(section),
                section->minecraft.levelRenderer.setSectionDirty(section.x(),section.y(),section.z()),
                System::nanoTime); } finally { rateLimited = false; }
    }

    private static boolean pacedRefresh() {
        return com.reality.neoforge.client.render.block.BuildingLightCadenceTrial.PACED;
    }

    synchronized void advanceSchedule() {
        workflowTick++;
        rateGate.advance();
        applicationRefresh.advance(ClientRenderConfig.applyWaitTicks(), this::enqueueAdmittedBuilding);
    }

    /** Share the configured section count across visible and offscreen work.
     * Live dispatch scans successive windows while ready work makes progress.
     * Tests can supply a finite duration to exercise interrupted scans. */
    synchronized void processTickScheduled(int count,long nanos,SectionRefreshOrder.View view,
            java.util.function.Predicate<SectionPos> loaded,java.util.function.Predicate<SectionPos> compiled,
            java.util.function.Predicate<SectionPos> empty,java.util.function.Predicate<SectionPos> deferred,
            java.util.function.Consumer<SectionPos> invalidate,java.util.function.LongSupplier clock){
        if(count<0||nanos<=0||queuedPositions.isEmpty())return;
        long started=clock.getAsLong(),before=dispatchedSections,ordinaryBefore=ordinaryDispatched;
        maxQueued=Math.max(maxQueued,queuedPositions.size());
        do{
            int pending=queuedPositions.size();long remaining=nanos==Long.MAX_VALUE?Long.MAX_VALUE:nanos-Math.max(0,clock.getAsLong()-started);
            if(remaining<=0)break;
            long charged=pacedRefresh()?dispatchedSections-before:ordinaryDispatched-ordinaryBefore;
            int allowance=count==0?Integer.MAX_VALUE:(int)Math.max(0,count-charged);
            if(pacedRefresh() && allowance==0)break;
            processScheduled(allowance,allowance,remaining,view,loaded,compiled,empty,deferred,invalidate,clock);
            if(queuedPositions.size()>=pending||(count!=0&&ordinaryDispatched-ordinaryBefore>=count&&admittedBuilding.isEmpty()))break;
        }while(!queuedPositions.isEmpty());
        maxTickProcessed=Math.max(maxTickProcessed,(int)Math.min(Integer.MAX_VALUE,dispatchedSections-before));
        if(Boolean.getBoolean("reality.outerGodBenchmark"))
            com.reality.neoforge.client.render.block.BuildingLightCadenceTrial.dispatched(dispatchedSections-before);
    }

    public record ApplicationDiagnostics(int owners, int sections, long coalesced, long released, long expired, long discarded) {}
    public synchronized boolean hasApplicationOwners() { return applicationRefresh.hasOwners(); }
    public synchronized ApplicationDiagnostics applicationDiagnostics() {
        var d = applicationRefresh.diagnostics();
        return new ApplicationDiagnostics(d.owners(), d.sections(), d.coalesced(), d.released(), d.expired(), d.discarded());
    }

    /** Select once per tick (at most 128 candidates). Ordinary work obeys both
     * count/time limits; already-built air may use remaining time in that window.
     * Unprocessed selections retain their exact original age/membership. */
    synchronized void processScheduled(int budget,long nanos,SectionRefreshOrder.View view,
            java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Consumer<SectionPos> invalidate,
            java.util.function.LongSupplier clock) {
        processScheduled(budget, budget, nanos, view, loaded, compiled, invalidate, clock);
    }

    synchronized void processScheduled(int budget,int backgroundBudget,long nanos,SectionRefreshOrder.View view,
            java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Consumer<SectionPos> invalidate,
            java.util.function.LongSupplier clock) {
        processScheduled(budget,backgroundBudget,nanos,view,loaded,compiled,section->false,invalidate,clock);
    }

    /** Empty targets still invalidate old meshes. Once the first mesh is ready,
     * their cheap notifications can use the remaining time in the SAME bounded
     * inspection window, without consuming additional non-air dispatch slots. */
    synchronized void processScheduled(int budget,int backgroundBudget,long nanos,SectionRefreshOrder.View view,
            java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Predicate<SectionPos> empty,
            java.util.function.Consumer<SectionPos> invalidate,java.util.function.LongSupplier clock) {
        processScheduled(budget,backgroundBudget,nanos,view,loaded,compiled,empty,s->false,invalidate,clock);
    }

    /** Already-built hidden Sodium sections only receive a pending marker. Keep
     * them out of the visible rebuild quota, within the same time/window bound. */
    synchronized void processScheduled(int budget,int backgroundBudget,long nanos,SectionRefreshOrder.View view,
            java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Predicate<SectionPos> empty,
            java.util.function.Predicate<SectionPos> deferred,
            java.util.function.Consumer<SectionPos> invalidate,java.util.function.LongSupplier clock) {
        if (budget < 0 || (budget==0&&admittedBuilding.isEmpty()) || nanos <= 0 || queuedPositions.isEmpty()) return;
        schedulePasses++;
        try(var metric=com.reality.common.diagnostics.PipelineMetrics.begin(
                com.reality.common.diagnostics.PipelineMetrics.Stage.REFRESH_DISPATCH)){
        long start = clock.getAsLong();
        // Bound filtering as well as sorting. A throttled entry stays in place with only
        // one pending invalidation, so stopping edits cannot strand the final state.
        var candidates = inspectionWindow(view);
        if(com.reality.neoforge.client.render.block.ClientLightScheduler.workflowEnabled()){
            var ready=new ArrayList<SectionPos>(candidates.size());
            for(var section:candidates){
                // Clearing air cannot compile geometry and must remove an old mesh
                // immediately. Other work gives its local light wave a bounded head
                // start; a later publication always retains a final invalidation.
                boolean pending=!empty.test(section)&&com.reality.neoforge.client.render.block.ClientLightScheduler.pendingNear(section);
                if(!pending){lightWaitSince.remove(section);ready.add(section);continue;}
                long first=lightWaitSince.computeIfAbsent(section,ignored->workflowTick);
                if(workflowTick-first>=8)ready.add(section);else lightDeferred++;
            }
            candidates=ready;
        }
        if(candidates.isEmpty()){allLightBlocked++;return;}
        // A first build may have finished since its kick. Restore visible priority
        // before selection, but retain the final invalidation in queuedPositions.
        for(var section:candidates)if(initialMeshRequested.contains(section)&&compiled.test(section))initialMeshRequested.remove(section);
        var selected = SectionRefreshOrder.forDispatch(candidates, initialMeshRequested, budget, backgroundBudget,
                view, dispatchTicks % 4 == 0, pacedRefresh()?Set.of():admittedBuilding);
        if(budget>0&&selected.size()>=budget&&candidates.size()>selected.size())countLimitedSelections++;
        int processed = 0;
        try {
            for (var section : selected) {
                if (nanos != Long.MAX_VALUE && processed > 0 && clock.getAsLong() - start >= nanos) break;
                processed++;
                dispatchSection(section,loaded,compiled,invalidate);
            }
            for(var section:candidates){
                if(pacedRefresh() && processed>=budget)break;
                if(nanos!=Long.MAX_VALUE&&processed>0&&clock.getAsLong()-start>=nanos)break;
                if(!queuedPositions.contains(section)||!compiled.test(section))continue;
                boolean air=empty.test(section);
                if(!air&&!deferred.test(section))continue;
                processed++;
                dispatchSection(section,loaded,compiled,invalidate);
                if(air)fastAirNotifications++;else fastHiddenNotifications++;
            }
        } finally {
            long elapsed = Math.max(0, clock.getAsLong() - start);
            if(elapsed>=nanos&&!queuedPositions.isEmpty())timeBudgetReached++;
            dispatchTicks++; dispatchedSections += processed; dispatchNanos += elapsed;
            maxDispatchNanos = Math.max(maxDispatchNanos, elapsed);
            metric.units(processed);
        }
        }
    }

    private void dispatchSection(SectionPos section,java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Consumer<SectionPos> invalidate){
        boolean admitted=admittedBuilding.remove(section);
        if(!admitted)ordinaryDispatched++;else admittedDispatched++;
        queuedPositions.remove(section);
        lightWaitSince.remove(section);
        scheduling.remove(section);
        visibilityScanOrder.remove(section);
        removeChunkMember(queuedByChunk,section);
        try{processSection(section,loaded,compiled,target->{
            // Draining must reach the renderer even inside an active building batch.
            dispatching=true;
            try{invalidate.accept(target);}finally{dispatching=false;}
            if(rateLimited)rateGate.dispatched(target,ClientRenderConfig.interval());
        });}finally{if(admitted&&queuedPositions.contains(section))admittedBuilding.add(section);}
    }

    public record DispatchDiagnostics(long ticks, long sections, long totalNanos, long maxNanos, int pending) {}
    public synchronized DispatchDiagnostics dispatchDiagnostics() {
        return new DispatchDiagnostics(dispatchTicks, dispatchedSections, dispatchNanos, maxDispatchNanos, queuedPositions.size());
    }
    public record ScheduleDiagnostics(long passes,long countLimitedSelections,long timeBudgetReached,
            long allLightBlocked,int maxTickProcessed,int maxQueued,long admittedDispatched){}
    public synchronized ScheduleDiagnostics scheduleDiagnostics(){return new ScheduleDiagnostics(
            schedulePasses,countLimitedSelections,timeBudgetReached,allLightBlocked,maxTickProcessed,maxQueued,admittedDispatched);}
    public synchronized long fastAirNotifications(){return fastAirNotifications;}
    public record WorkflowDiagnostics(long lightDeferred,long lightPublicationsCaptured,int waitingSections,long fastHiddenNotifications){}
    public synchronized WorkflowDiagnostics workflowDiagnostics(){return new WorkflowDiagnostics(lightDeferred,lightPublicationsCaptured,lightWaitSince.size(),fastHiddenNotifications);}

    /** Kick an unbuilt section once, then retain invalidation until its first mesh completes.
     * Sodium may ignore the kick while a first build is in flight; the final invalidation prevents
     * that older build from remaining visible. No repeated rebuild requests while waiting. */
    synchronized void processReady(int budget,java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Consumer<SectionPos> invalidate){
        for(var section:drainBudget(budget)){
            processSection(section, loaded, compiled, invalidate);
        }
    }

    /** Inspect at most 128 live members per tick. A fixed FIFO prefix plus slow background
     * draining could hide foreground work for seconds. Rotation discovers deeper work without
     * rescanning/sorting the whole queue, while the real oldest member keeps its fairness slot. */
    private List<SectionPos> inspectionWindow(SectionRefreshOrder.View view) {
        if(ClientBuildingSchedule.active()&&scheduling.prioritized()&&view!=null){
            var result=new LinkedHashSet<SectionPos>(SectionRefreshOrder.LOOK_AHEAD);
            // Keep the oldest task, the chosen global direction, and a rotating
            // escape lane when that frontier is waiting for light/first meshes.
            var oldest=queuedPositions.getFirst();if(!rateLimited||rateGate.ready(oldest))result.add(oldest);
            if(view.order()==com.reality.neoforge.creator.building.BuildingUpdateOrder.NEAR_FIRST){
                // Distance-index rebuilds stay bounded. Discover newly nearby
                // work now without waiting for that global migration to finish.
                if(queuedPositions.size()<=SectionRefreshOrder.LOOK_AHEAD){
                    for(var section:queuedPositions)if(!rateLimited||rateGate.ready(section))result.add(section);
                    return new ArrayList<>(result);
                }
                result.addAll(nearWindow.select(
                        view.x(),view.y(),view.z(),s->queuedPositions.contains(s)&&(!rateLimited||rateGate.ready(s)),
                        view.priority(),com.reality.neoforge.creator.building.BuildingNearFirstWindow.LIMIT));
            }
            var scanned=scheduling.leading(SectionRefreshOrder.LOOK_AHEAD-result.size()-32,view);
            for(var section:scanned)if(!rateLimited||rateGate.ready(section))result.add(section);
            scheduling.rotate(scanned);
            var inspected=new ArrayList<SectionPos>();var iterator=visibilityScanOrder.iterator();
            int limit=SectionRefreshOrder.LOOK_AHEAD-result.size();
            while(iterator.hasNext()&&inspected.size()<limit){
                var section=iterator.next();if(result.contains(section))continue;
                inspected.add(section);if(!rateLimited||rateGate.ready(section))result.add(section);
            }
            for(var section:inspected)visibilityScanOrder.addLast(section);
            return new ArrayList<>(result);
        }
        if (view == null || !view.hasVisibility()) return queuedPositions.stream()
                .limit(SectionRefreshOrder.LOOK_AHEAD)
                .filter(section -> !rateLimited || rateGate.ready(section)).toList();
        var result = new ArrayList<SectionPos>(SectionRefreshOrder.LOOK_AHEAD);
        var oldest = queuedPositions.getFirst();
        if (!rateLimited || rateGate.ready(oldest)) result.add(oldest);
        // Moving into a deep backlog must not wait for a whole rotating pass.
        // Probe only the camera's 3x3x3 neighborhood by existing set membership;
        // it shares the same 128-candidate and dispatch budgets, with FIFO first.
        int cameraX=(int)Math.floor(view.x()/16),cameraY=(int)Math.floor(view.y()/16),cameraZ=(int)Math.floor(view.z()/16);
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++){
            var section=SectionPos.of(cameraX+dx,cameraY+dy,cameraZ+dz);
            if(!section.equals(oldest)&&queuedPositions.contains(section)&&(!rateLimited||rateGate.ready(section)))result.add(section);
        }
        var inspected = new ArrayList<SectionPos>(SectionRefreshOrder.LOOK_AHEAD - 1);
        var iterator = visibilityScanOrder.iterator();
        int limit=SectionRefreshOrder.LOOK_AHEAD-result.size();
        while (iterator.hasNext() && inspected.size() < limit) {
            var section = iterator.next();
            if (result.contains(section)) continue;
            inspected.add(section);
            if (!rateLimited || rateGate.ready(section)) result.add(section);
        }
        for (var section : inspected) visibilityScanOrder.addLast(section);
        return result;
    }

    private void processSection(SectionPos section,java.util.function.Predicate<SectionPos> loaded,
            java.util.function.Predicate<SectionPos> compiled,java.util.function.Consumer<SectionPos> invalidate) {
        if(!loaded.test(section)){initialMeshRequested.remove(section);return;}
        if(!compiled.test(section)){
            if(initialMeshRequested.add(section))invalidate.accept(section);
            enqueueSection(section);return;
        }
        initialMeshRequested.remove(section);
        invalidate.accept(section);
    }

    public synchronized int getQueueSize() {
        return queuedPositions.size();
    }

    public synchronized int getIndexedSectionCount(ResourceLocation blockType) {
        Set<SectionPos> sections = sectionsByBlock.get(blockType);
        return sections == null ? 0 : sections.size();
    }

    /** Conservative section membership grows on individual block packets, not just chunk loads.
     * A stale membership can cause a bounded no-op scan; a missing membership loses updates. */
    public synchronized void onBlockChanged(net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState before,net.minecraft.world.level.block.state.BlockState after){
        if(trackedBlockTypes.isEmpty())return;
        var type=BuiltInRegistries.BLOCK.getKey(after.getBlock());
        if(!trackedBlockTypes.contains(type))return;
        var section=coordinate(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4);
        var existing=blocksBySection.getOrDefault(section,Set.of());
        if(existing.contains(type))return;
        var types=new HashSet<>(existing);
        types.add(type);
        recordIndexedSection(section,types);
    }

    /** Clears queues and all world-bound section index state on disconnect. */
    public synchronized void clear() {
        ClientRefreshView.clear();
        com.reality.neoforge.compat.sodium.SodiumMainWorld.reset();
        applicationRefresh.clear();
        applicationOwner = null;
        applicationWorld = applicationPending = null;
        queuedPositions.clear();
        admittedBuilding.clear();ordinaryDispatched=admittedDispatched=0;
        lightWaitSince.clear();workflowTick=lightDeferred=lightPublicationsCaptured=fastHiddenNotifications=0;
        scheduling.clear();
        visibilityScanOrder.clear();
        initialMeshRequested.clear();
        batchThread=null;batchDepth=0;batchedNotifications=0;
        dispatchTicks=dispatchNanos=maxDispatchNanos=dispatchedSections=0;
        schedulePasses=countLimitedSelections=timeBudgetReached=allLightBlocked=0;
        maxTickProcessed=maxQueued=0;
        fastAirNotifications=0;
        rateGate.clear(); rateLimited=false; dispatching=false;
        queuedByChunk.clear();
        sectionsByBlock.clear();
        blocksBySection.clear();
        sectionsByChunk.clear();
        trackedBlockTypes = Set.of();
    }
    synchronized void schedulingReset(){scheduling.clear();for(var section:queuedPositions)scheduling.put(section,com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST);}
    synchronized void schedulingUpdated(Collection<SectionPos> sections){for(var section:sections)if(queuedPositions.contains(section))scheduling.put(section,ClientBuildingSchedule.rank(section));}

    /* Package-visible so focused JVM tests can verify index replacement and removal
       without starting a Minecraft client. Runtime chunk callbacks use this exact path. */
    synchronized void recordIndexedSection(SectionPos section, Set<ResourceLocation> containedBlocks) {
        if (section == null) return;
        removeIndexedSection(section);
        if (containedBlocks == null || containedBlocks.isEmpty()) return;

        Set<ResourceLocation> filtered = new HashSet<>(containedBlocks);
        filtered.retainAll(trackedBlockTypes);
        if (filtered.isEmpty()) return;

        Set<ResourceLocation> immutable = Set.copyOf(filtered);
        blocksBySection.put(section, immutable);
        sectionsByChunk.computeIfAbsent(chunkKey(section), ignored -> new HashSet<>()).add(section);
        for (ResourceLocation blockType : immutable) {
            sectionsByBlock.computeIfAbsent(blockType, ignored -> new HashSet<>()).add(section);
        }
    }

    private void indexCurrentlyLoadedChunks() {
        if (trackedBlockTypes.isEmpty()) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) return;
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || player == null) return;

        int playerSectionX = SectionPos.blockToSectionCoord(player.getBlockX());
        int playerSectionZ = SectionPos.blockToSectionCoord(player.getBlockZ());
        int renderDistance = minecraft.options.getEffectiveRenderDistance();
        for (int chunkX = playerSectionX - renderDistance; chunkX <= playerSectionX + renderDistance; chunkX++) {
            for (int chunkZ = playerSectionZ - renderDistance; chunkZ <= playerSectionZ + renderDistance; chunkZ++) {
                LevelChunk chunk = level.getChunkSource().getChunk(chunkX, chunkZ, false);
                if (chunk != null) indexChunk(chunk);
            }
        }
    }

    private void indexChunk(LevelChunk chunk) {
        if (trackedBlockTypes.isEmpty()) return;
        LevelChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            indexSectionReplacement(chunk, index);
        }
    }

    /** Client-thread palette replacement refreshes the visual-rule index for that section. */
    public synchronized void indexSectionReplacement(LevelChunk chunk, int index) {
        if (trackedBlockTypes.isEmpty()) return;
        LevelChunkSection section = chunk.getSection(index);
        int sectionY = chunk.getSectionYFromSectionIndex(index);
        SectionPos position = SectionPos.of(chunk.getPos().x, sectionY, chunk.getPos().z);
        if (section == null || section.hasOnlyAir()) {
            removeIndexedSection(position);
            return;
        }
        Set<ResourceLocation> containedBlocks = new HashSet<>();
        section.getStates().getAll(state -> {
            var type = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            if (trackedBlockTypes.contains(type)) containedBlocks.add(type);
        });
        recordIndexedSection(position, containedBlocks);
    }

    private void removeIndexedSection(SectionPos section) {
        Set<ResourceLocation> previous = blocksBySection.remove(section);
        if (previous == null) return;
        removeChunkMember(sectionsByChunk, section);
        for (ResourceLocation blockType : previous) {
            Set<SectionPos> sections = sectionsByBlock.get(blockType);
            if (sections == null) continue;
            sections.remove(section);
            if (sections.isEmpty()) sectionsByBlock.remove(blockType);
        }
    }

    private static long chunkKey(SectionPos section) {
        return ChunkPos.asLong(section.x(), section.z());
    }

    private static void removeChunkMember(Long2ObjectOpenHashMap<Set<SectionPos>> index, SectionPos section) {
        long key = chunkKey(section);
        var members = index.get(key);
        if (members != null) {
            members.remove(section);
            if (members.isEmpty()) index.remove(key);
        }
    }
}
