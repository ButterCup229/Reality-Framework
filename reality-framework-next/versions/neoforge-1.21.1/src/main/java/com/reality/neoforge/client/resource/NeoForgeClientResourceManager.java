package com.reality.neoforge.client.resource;

import com.reality.common.resource.cache.ClientResourceCache;
import com.reality.common.resource.fallback.ResourceFallbackProvider;
import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.common.resource.manifest.ResourceRetryState;
import com.reality.common.resource.transfer.ChunkAssembler;
import com.reality.common.resource.transfer.ResourceChunk;
import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import com.reality.core.resource.ResourcePriority;
import com.reality.core.resource.ResourceTransferPolicy;
import com.reality.core.resource.ResourceType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.resource.ServerboundRequestResourcePayload;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Client-thread resource manager coordinating cache, chunk assembly, and hot-swapping.
 * Whole-manifest consumers receive one verified snapshot per settled batch, including fallback
 * entries and deletion/disconnect. Registering this hook alone does not reload Minecraft assets.
 */
public class NeoForgeClientResourceManager {

    private static final NeoForgeClientResourceManager INSTANCE = new NeoForgeClientResourceManager();

    private ClientResourceCache cache;
    private final ChunkAssembler assembler = new ChunkAssembler();
    private final List<Consumer<ResourceId>> hotSwapListeners = new CopyOnWriteArrayList<>();
    private final ResourceManifestCompletion completion = new ResourceManifestCompletion();
    private final ResourceRetryState retries = new ResourceRetryState();
    private final List<ManifestSubscription> manifestListeners = new CopyOnWriteArrayList<>();
    private final List<ActiveManifestSubscription> activeManifestListeners = new CopyOnWriteArrayList<>();
    private long activeManifestRevision;
    private ResourceManifest latestManifest = ResourceManifest.empty();
    private final Deque<ServerboundRequestResourcePayload.RequestItem> waiting = new ArrayDeque<>();
    private final Map<ResourceId, ActiveRequest> requested = new HashMap<>();

    private record ActiveRequest(long generation, String hash, long lastActivity) {
        ActiveRequest touch() { return new ActiveRequest(generation, hash, System.currentTimeMillis()); }
    }

    /** close() unregisters this consumer without checked exceptions. Use on the client thread. */
    public interface ManifestListenerRegistration extends AutoCloseable {
        @Override void close();
    }

    private final class ManifestSubscription implements ManifestListenerRegistration {
        private final Consumer<ResourceManifestCompletion.Snapshot> listener;
        private boolean active = true;
        private long lastDeliveredGeneration;

        private ManifestSubscription(Consumer<ResourceManifestCompletion.Snapshot> listener) {
            this.listener = listener;
        }

        private void deliver(ResourceManifestCompletion.Snapshot snapshot) {
            // A listener may synchronously replace/reset the manifest. Never deliver the older
            // outer notification after that nested newer generation (or after unregistration).
            if (!active || snapshot.generation() <= lastDeliveredGeneration
                    || snapshot.generation() != completion.generation()) return;
            lastDeliveredGeneration = snapshot.generation();
            try {
                listener.accept(snapshot);
            } catch (Exception e) {
                RealityMod.LOGGER.error("[Reality Resource] Error in manifest listener", e);
            }
        }

        @Override public void close() {
            active = false;
            manifestListeners.remove(this);
        }
    }

    private final class ActiveManifestSubscription implements ManifestListenerRegistration {
        private final Consumer<ResourceManifest> listener;
        private boolean active = true;
        private long lastDeliveredRevision;

        private ActiveManifestSubscription(Consumer<ResourceManifest> listener) {
            this.listener = listener;
        }

        private void deliver(long revision, ResourceManifest manifest) {
            // Separate from transfer generations: cache retries do not change authorization.
            if (!active || revision <= lastDeliveredRevision || revision != activeManifestRevision) return;
            lastDeliveredRevision = revision;
            try {
                listener.accept(manifest);
            } catch (Exception e) {
                RealityMod.LOGGER.error("[Reality Resource] Error in active manifest listener", e);
            }
        }

        @Override public void close() {
            active = false;
            activeManifestListeners.remove(this);
        }
    }

    private NeoForgeClientResourceManager() {}

    public static NeoForgeClientResourceManager getInstance() {
        return INSTANCE;
    }

    public void initialize(Path cacheDir) {
        this.cache = new ClientResourceCache(cacheDir, ResourceTransferPolicy.DEFAULT);
        RealityMod.LOGGER.info("[Reality Resource] Initialized client cache at {}", cacheDir);
        if (completion.restart()) {
            retries.reset();
            clearTransfers();
            prepareManifest();
        }
    }

    public void handleManifestReceived(ResourceManifest manifest) {
        if (!completion.begin(manifest)) return;
        retries.reset();
        clearTransfers();
        this.latestManifest = manifest;
        RealityMod.LOGGER.info("[Reality Resource] Received manifest v{} with {} resources", manifest.version(), manifest.size());
        long generation = completion.generation();
        notifyActiveManifestChanged(manifest);
        // The callback may have replaced/reset/reinitialized the active batch synchronously.
        if (generation == completion.generation()) prepareManifest();
    }

    private void prepareManifest() {
        if (cache == null) {
            RealityMod.LOGGER.warn("[Reality Resource] Client cache not yet initialized!");
            // Empty manifests can still clear the previous consumer state. Nonempty manifests
            // wait for initialize(), rather than reporting files ready before cache validation.
            completeIfReady();
            return;
        }
        long generation = completion.generation();
        int cached = 0;
        for (ResourceDescriptor desc : latestManifest.descriptors().values()) {
            if (verifiedCached(desc)) {
                completion.settle(generation, desc.id(), desc.hash());
                cached++;
            } else if (requestable(desc)) {
                waiting.add(new ServerboundRequestResourcePayload.RequestItem(desc.id(), ResourcePriority.VIEW));
            } else {
                // Invalid/unrequestable descriptors must not leave the whole batch pending forever.
                completion.settle(generation, desc.id(), desc.hash());
                RealityMod.LOGGER.warn("[Reality Resource] Resource cannot be requested; fallback retained: {}", desc.id());
            }
        }
        RealityMod.LOGGER.info("[Reality Resource] Manifest verification: {} cached, {} requested", cached, waiting.size());
        requestNext();
    }

    public boolean handleChunkReceived(ResourceChunk chunk) {
        ResourceId id = chunk.resourceId();
        ActiveRequest request = requested.get(id);
        var descriptor = latestManifest.find(id).orElse(null);
        // Reject old hashes before touching assembly or timeout state for the current request.
        if (cache == null || descriptor == null || request == null
                || request.generation() != completion.generation()
                || !request.hash().equalsIgnoreCase(chunk.expectedHash())
                || !descriptor.hash().equalsIgnoreCase(chunk.expectedHash())) return false;
        try {
            requested.put(id, request.touch());
            Optional<byte[]> completeData = assembler.acceptChunk(chunk);
            if (completeData.isPresent()) {
                byte[] data = completeData.get();
                if (data.length != descriptor.size()) throw new SecurityException("Manifest size mismatch");
                cache.putResource(id, chunk.expectedHash(), data);
                if (!verifiedCached(descriptor)) throw new IOException("Written resource failed cache read verification");
                settleRequest(id, request, true);
                RealityMod.LOGGER.info("[Reality Resource] Successfully assembled and cached resource: {}", id);
                notifyHotSwap(id);
                requestNext();
            }
            return true;
        } catch (IOException e) {
            RealityMod.LOGGER.error("[Reality Resource] Failed to cache assembled resource {}: {}", id, e.getMessage());
        } catch (RuntimeException e) {
            RealityMod.LOGGER.error("[Reality Resource] Rejected resource transfer {}: {}", id, e.getMessage());
        }
        settleRequest(id, request, false);
        requestNext();
        return false;
    }

    private void settleRequest(ResourceId id, ActiveRequest request, boolean success) {
        ActiveRequest current = requested.get(id);
        if (current == null || current.generation() != request.generation()
                || !current.hash().equalsIgnoreCase(request.hash())) return;
        requested.remove(id);
        assembler.cancel(id);
        // Retry success becomes authoritative only after the whole batch's final verification.
        // An eviction/corruption before that point must not replenish its attempt budget.
        if(!success)retries.failed(id,System.currentTimeMillis());
        completion.settle(request.generation(), id, request.hash());
    }

    private void requestNext() {
        while (requested.size() < ChunkAssembler.MAX_SESSIONS && !waiting.isEmpty()) {
            var next = waiting.removeFirst();
            var descriptor = latestManifest.find(next.id()).orElseThrow();
            var request = new ActiveRequest(completion.generation(), descriptor.hash(), System.currentTimeMillis());
            requested.put(next.id(), request);
            try {
                PacketDistributor.sendToServer(new ServerboundRequestResourcePayload(List.of(next)));
            } catch (RuntimeException e) {
                settleRequest(next.id(), request, false);
                RealityMod.LOGGER.warn("[Reality Resource] Cannot request resource {}; fallback retained: {}", next.id(), e.getMessage());
            }
        }
        completeIfReady();
    }

    public void tickTransfers() {
        if (requested.isEmpty() && waiting.isEmpty() && !completion.awaitingCompletion() && !retries.scheduled()) return;
        long now = System.currentTimeMillis();
        for (var entry : Map.copyOf(requested).entrySet()) {
            if (now - entry.getValue().lastActivity() <= 60_000) continue;
            settleRequest(entry.getKey(), entry.getValue(), false);
            RealityMod.LOGGER.warn("[Reality Resource] Transfer timed out; fallback retained: {}", entry.getKey());
        }
        assembler.cleanupStale(60_000);
        requestNext();
        // A retry opens a fresh whole-manifest generation, but only failed resources are requested.
        // Do not cancel or reset an unrelated transfer still progressing in the current batch.
        if(requested.isEmpty()&&waiting.isEmpty()&&completion.readySnapshot().isPresent()){
            var due=retries.claimDue(now);if(!due.isEmpty())retryResources(due);
        }
    }

    /** Client-thread report from a completed cache read, not a format/decode/budget failure.
     * Stale cache instances or content hashes cannot schedule work for the current connection.
     * No I/O is performed here; the normal bounded tick scheduler handles recovery. */
    public void reportUnavailable(ResourceId id, String expectedHash, ClientResourceCache expectedCache) {
        if (cache == null || cache != expectedCache || requested.containsKey(id)) return;
        var descriptor = completion.activeManifest().flatMap(manifest -> manifest.find(id)).orElse(null);
        if (descriptor == null || !descriptor.hash().equalsIgnoreCase(expectedHash) || !requestable(descriptor)) return;
        for (var pending : waiting) if (pending.id().equals(id)) return;
        retries.failed(id, System.currentTimeMillis());
    }

    /** Client-thread entry point for an explicit user F3+T/manual retry. Automatic model reloads
     * must not call this: otherwise they would replenish the bounded transfer retry budget.
     * A healthy all-success or still-downloading batch is a strict no-op, with no new generation or I/O. */
    public void retryFallbacks(){
        if(cache==null||!requested.isEmpty()||!waiting.isEmpty()||completion.activeManifest().isEmpty())return;
        var snapshot=completion.readySnapshot().orElse(null);if(snapshot==null)return;
        var fallback=new HashSet<>(snapshot.fallbackIds());fallback.addAll(retries.unavailableIds());
        fallback.removeIf(id->latestManifest.find(id).filter(NeoForgeClientResourceManager::requestable).isEmpty());
        if(fallback.isEmpty())return;
        retries.manualAttempt(fallback);retryResources(fallback);
    }

    private void retryResources(Set<ResourceId> ids){
        if(ids.isEmpty()||cache==null||completion.activeManifest().isEmpty()||!completion.restart())return;
        long generation=completion.generation();
        for(var descriptor:latestManifest.descriptors().values()){
            if(!ids.contains(descriptor.id())){
                completion.settle(generation,descriptor.id(),descriptor.hash());
            }else if(verifiedCached(descriptor)){
                completion.settle(generation,descriptor.id(),descriptor.hash());
            }else{
                waiting.add(new ServerboundRequestResourcePayload.RequestItem(descriptor.id(),ResourcePriority.VIEW));
            }
        }
        requestNext();
    }

    private static boolean requestable(ResourceDescriptor descriptor){
        return descriptor.size()>=0&&descriptor.size()<=ChunkAssembler.MAX_RESOURCE_BYTES
                &&descriptor.hash().matches("[a-fA-F0-9]{64}");
    }

    public void resetSession() {
        clearTransfers();
        retries.reset();
        latestManifest = ResourceManifest.empty();
        completion.disconnect().ifPresent(snapshot -> {
            notifyActiveManifestChanged(ResourceManifest.empty());
            notifyManifestReady(snapshot);
        });
    }

    private void clearTransfers() {
        assembler.clear();
        waiting.clear();
        requested.clear();
    }

    private boolean verifiedCached(ResourceDescriptor descriptor) {
        try {
            return cache != null && cache.getResource(descriptor.id(), descriptor.hash())
                    .filter(bytes -> bytes.length == descriptor.size()).isPresent();
        } catch (RuntimeException e) {
            // Filesystem/security failures must not strand a batch or mark unreadable files ready.
            RealityMod.LOGGER.warn("[Reality Resource] Cannot verify cached resource {}; fallback retained: {}",
                    descriptor.id(), e.getMessage());
            return false;
        }
    }

    private void completeIfReady() {
        // This check prevents filesystem reads on ordinary client ticks. Final verification runs
        // once per settled generation, accounting for cache eviction/corruption during transfer.
        if (!completion.awaitingCompletion()) return;
        Set<ResourceId> available = new HashSet<>();
        for (var descriptor : latestManifest.descriptors().values()) {
            if (verifiedCached(descriptor)) available.add(descriptor.id());
        }
        completion.complete(completion.generation(), available).ifPresent(snapshot->{
            long now=System.currentTimeMillis();
            for(var id:snapshot.availableIds())retries.succeeded(id);
            for(var id:snapshot.fallbackIds())if(latestManifest.find(id).filter(NeoForgeClientResourceManager::requestable).isPresent())retries.failed(id,now);
            notifyManifestReady(snapshot);
        });
    }

    /** Client-thread authorization-change hook. Replays the current active manifest, if any;
     * duplicate packets and transfer retries do not notify. Disconnect sends an empty manifest.
     * Use only to revoke removed/changed resources, not to authorize unverified new files. */
    public ManifestListenerRegistration registerActiveManifestListener(Consumer<ResourceManifest> listener) {
        var subscription = new ActiveManifestSubscription(Objects.requireNonNull(listener));
        activeManifestListeners.add(subscription);
        completion.activeManifest().ifPresent(manifest -> subscription.deliver(activeManifestRevision, manifest));
        return subscription;
    }

    private void notifyActiveManifestChanged(ResourceManifest manifest) {
        long revision = activeManifestRevision = Math.incrementExact(activeManifestRevision);
        for (var subscription : activeManifestListeners) subscription.deliver(revision, manifest);
    }

    /** Replays the latest ready snapshot, if any; later callbacks are once per settled generation.
     * Consumers should perform any expensive installation/reload from this batch hook, not from
     * per-file hot-swap callbacks. No Minecraft reload is triggered by the manager itself. */
    public ManifestListenerRegistration registerManifestListener(Consumer<ResourceManifestCompletion.Snapshot> listener) {
        var subscription = new ManifestSubscription(Objects.requireNonNull(listener));
        manifestListeners.add(subscription);
        completion.readySnapshot().ifPresent(subscription::deliver);
        return subscription;
    }

    public Optional<ResourceManifestCompletion.Snapshot> getReadyManifestSnapshot() {
        return completion.readySnapshot();
    }

    private void notifyManifestReady(ResourceManifestCompletion.Snapshot snapshot) {
        RealityMod.LOGGER.info("[Reality Resource] Manifest generation {} settled: {} available, {} fallback",
                snapshot.generation(), snapshot.availableIds().size(), snapshot.fallbackIds().size());
        for (var subscription : manifestListeners) subscription.deliver(snapshot);
    }

    public byte[] getResourceOrFallback(ResourceId id, ResourceType type) {
        if (cache != null && latestManifest != null) {
            Optional<ResourceDescriptor> desc = latestManifest.find(id);
            if (desc.isPresent()) {
                Optional<byte[]> cached = cache.getResource(id, desc.get().hash());
                if (cached.isPresent()) {
                    return cached.get();
                }
            }
        }
        return ResourceFallbackProvider.getFallbackData(id, type);
    }

    public void registerHotSwapListener(Consumer<ResourceId> listener) {
        hotSwapListeners.add(listener);
    }

    private void notifyHotSwap(ResourceId id) {
        for (Consumer<ResourceId> listener : hotSwapListeners) {
            try {
                listener.accept(id);
            } catch (Exception e) {
                RealityMod.LOGGER.error("[Reality Resource] Error in hot-swap listener: {}", e.getMessage());
            }
        }
    }

    public ClientResourceCache getCache() {
        return cache;
    }

    public ResourceManifest getLatestManifest() {
        return latestManifest;
    }
}
