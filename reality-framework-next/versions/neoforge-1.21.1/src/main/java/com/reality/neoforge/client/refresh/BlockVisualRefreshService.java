package com.reality.neoforge.client.refresh;

import net.minecraft.client.Minecraft;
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
    // Same live membership, separate rotating inspection order. Never rotates FIFO age.
    // No tombstones/history: removal, unload and clear update both sets immediately.
    private final LinkedHashSet<SectionPos> visibilityScanOrder = new LinkedHashSet<>();
    private final Set<SectionPos> initialMeshRequested = new HashSet<>();
    private Thread batchThread;
    private int batchDepth;
    private long batchedNotifications;
    private long dispatchTicks, dispatchNanos, maxDispatchNanos, dispatchedSections;
    private final RefreshRateGate<SectionPos> rateGate = new RefreshRateGate<>();
    private boolean rateLimited;
    private boolean dispatching;
    private final SectionApplicationRefresh<SectionPos> applicationRefresh = new SectionApplicationRefresh<>();
    private Object applicationOwner;
    private java.util.function.BooleanSupplier applicationWorld, applicationPending;
    private final Map<Long, Set<SectionPos>> queuedByChunk = new HashMap<>();
    private final Map<ResourceLocation, Set<SectionPos>> sectionsByBlock = new HashMap<>();
    private final Map<SectionPos, Set<ResourceLocation>> blocksBySection = new HashMap<>();
    private final Map<Long, Set<SectionPos>> sectionsByChunk = new HashMap<>();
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
        if (queued != null) { queuedPositions.removeAll(queued); visibilityScanOrder.removeAll(queued); initialMeshRequested.removeAll(queued); }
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
            visibilityScanOrder.add(section);
            queuedByChunk.computeIfAbsent(chunkKey(section), ignored -> new HashSet<>()).add(section);
        }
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
        if (completeOrFailed) applicationRefresh.finish(owner, this::enqueueSection);
    }

    private void enqueueCapturedSection(SectionPos section) {
        if (applicationOwner == null || ClientRenderConfig.applyWaitTicks() == 0
                || !applicationRefresh.defer(applicationOwner, applicationWorld, applicationPending, section))
            enqueueSection(section);
    }
    public synchronized boolean captureBuildingDirty(int x,int y,int z) {
        if (dispatching) return false;
        if ((batchDepth == 0 || batchThread != Thread.currentThread()) && !BuildingRefreshBatch.receivingOnClientThread()) return false;
        batchedNotifications++; enqueueCapturedSection(SectionPos.of(x,y,z)); return true;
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
                    var section = SectionPos.of(x,y,z);
                    if (captured) enqueueCapturedSection(section); else enqueueSection(section);
                }
    }

    public synchronized List<SectionPos> drainBudget(int budget) {
        List<SectionPos> drained = new ArrayList<>();
        var iterator = queuedPositions.iterator();
        while (drained.size() < budget && iterator.hasNext()) {
            SectionPos section = iterator.next();
            iterator.remove();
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
        int supply = com.reality.neoforge.compat.sodium.SodiumMainWorld.refreshBudget(ClientRenderConfig.sections());
        rateLimited = true;
        try { processScheduled(supply, Math.min(supply,ClientRenderConfig.backgroundSections()),
                ClientRenderConfig.nanos(), view,
                section->{var chunk=minecraft.level.getChunkSource().getChunk(section.x(),section.z(),false);
                    int index=minecraft.level.getSectionIndexFromSectionY(section.y());
                    // An air section can still have an old non-air mesh that must be cleared.
                    return chunk!=null&&index>=0&&index<chunk.getSections().length;},
                section->minecraft.levelRenderer.isSectionCompiled(section.origin()),
                section->minecraft.levelRenderer.setSectionDirty(section.x(),section.y(),section.z()),
                System::nanoTime); } finally { rateLimited = false; }
    }

    synchronized void advanceSchedule() {
        rateGate.advance();
        applicationRefresh.advance(ClientRenderConfig.applyWaitTicks(), this::enqueueSection);
    }

    public record ApplicationDiagnostics(int owners, int sections, long coalesced, long released, long expired, long discarded) {}
    public synchronized ApplicationDiagnostics applicationDiagnostics() {
        var d = applicationRefresh.diagnostics();
        return new ApplicationDiagnostics(d.owners(), d.sections(), d.coalesced(), d.released(), d.expired(), d.discarded());
    }

    /** Select once per tick (at most 128 candidates), then stop dispatching on either budget.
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
        if (budget <= 0 || nanos <= 0 || queuedPositions.isEmpty()) return;
        try(var metric=com.reality.common.diagnostics.PipelineMetrics.begin(
                com.reality.common.diagnostics.PipelineMetrics.Stage.REFRESH_DISPATCH)){
        long start = clock.getAsLong();
        // Bound filtering as well as sorting. A throttled entry stays in place with only
        // one pending invalidation, so stopping edits cannot strand the final state.
        var candidates = inspectionWindow(view);
        var selected = view == null ? candidates.stream().limit(budget).toList()
                : SectionRefreshOrder.select(candidates, initialMeshRequested, budget, backgroundBudget,
                        view, dispatchTicks % 4 == 0);
        int processed = 0;
        try {
            for (var section : selected) {
                if (processed > 0 && clock.getAsLong() - start >= nanos) break;
                queuedPositions.remove(section);
                visibilityScanOrder.remove(section);
                removeChunkMember(queuedByChunk, section);
                processed++;
                processSection(section, loaded, compiled, target -> {
                    // Our own queue drain must reach the renderer even while more packets
                    // arrive. Recapturing it would requeue forever during continuous changes.
                    dispatching = true;
                    try { invalidate.accept(target); } finally { dispatching = false; }
                    if (rateLimited) rateGate.dispatched(target, ClientRenderConfig.interval());
                });
            }
        } finally {
            long elapsed = Math.max(0, clock.getAsLong() - start);
            dispatchTicks++; dispatchedSections += processed; dispatchNanos += elapsed;
            maxDispatchNanos = Math.max(maxDispatchNanos, elapsed);
            metric.units(processed);
        }
        }
    }

    public record DispatchDiagnostics(long ticks, long sections, long totalNanos, long maxNanos, int pending) {}
    public synchronized DispatchDiagnostics dispatchDiagnostics() {
        return new DispatchDiagnostics(dispatchTicks, dispatchedSections, dispatchNanos, maxDispatchNanos, queuedPositions.size());
    }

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
        if (view == null || !view.hasVisibility()) return queuedPositions.stream()
                .limit(SectionRefreshOrder.LOOK_AHEAD)
                .filter(section -> !rateLimited || rateGate.ready(section)).toList();
        var result = new ArrayList<SectionPos>(SectionRefreshOrder.LOOK_AHEAD);
        var oldest = queuedPositions.getFirst();
        if (!rateLimited || rateGate.ready(oldest)) result.add(oldest);
        var inspected = new ArrayList<SectionPos>(SectionRefreshOrder.LOOK_AHEAD - 1);
        var iterator = visibilityScanOrder.iterator();
        while (iterator.hasNext() && inspected.size() < SectionRefreshOrder.LOOK_AHEAD - 1) {
            var section = iterator.next();
            if (section.equals(oldest)) continue;
            inspected.add(section);
            if (!rateLimited || rateGate.ready(section)) result.add(section);
        }
        for (var section : inspected) visibilityScanOrder.remove(section);
        visibilityScanOrder.addAll(inspected);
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
        var section=SectionPos.of(pos);var types=new HashSet<>(blocksBySection.getOrDefault(section,Set.of()));
        if(types.add(type))recordIndexedSection(section,types);
    }

    /** Clears queues and all world-bound section index state on disconnect. */
    public synchronized void clear() {
        ClientRefreshView.clear();
        com.reality.neoforge.compat.sodium.SodiumMainWorld.reset();
        applicationRefresh.clear();
        applicationOwner = null;
        applicationWorld = applicationPending = null;
        queuedPositions.clear();
        visibilityScanOrder.clear();
        initialMeshRequested.clear();
        batchThread=null;batchDepth=0;batchedNotifications=0;
        dispatchTicks=dispatchNanos=maxDispatchNanos=dispatchedSections=0;
        rateGate.clear(); rateLimited=false; dispatching=false;
        queuedByChunk.clear();
        sectionsByBlock.clear();
        blocksBySection.clear();
        sectionsByChunk.clear();
        trackedBlockTypes = Set.of();
    }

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
            LevelChunkSection section = sections[index];
            int sectionY = chunk.getSectionYFromSectionIndex(index);
            SectionPos position = SectionPos.of(chunk.getPos().x, sectionY, chunk.getPos().z);
            if (section == null || section.hasOnlyAir()) {
                removeIndexedSection(position);
                continue;
            }

            Set<ResourceLocation> containedBlocks = new HashSet<>();
            // Visit the section's palette once, instead of re-reading it for every watched type.
            section.getStates().getAll(state -> {
                var type = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                if (trackedBlockTypes.contains(type)) containedBlocks.add(type);
            });
            recordIndexedSection(position, containedBlocks);
        }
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

    private static void removeChunkMember(Map<Long, Set<SectionPos>> index, SectionPos section) {
        long key = chunkKey(section);
        var members = index.get(key);
        if (members != null) {
            members.remove(section);
            if (members.isEmpty()) index.remove(key);
        }
    }
}
