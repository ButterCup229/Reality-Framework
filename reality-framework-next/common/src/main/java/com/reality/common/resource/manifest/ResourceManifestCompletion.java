package com.reality.common.resource.manifest;

import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import java.util.*;

/** Per-connection, whole-manifest readiness. Settlement includes failure/fallback; availability
 * is a separate, verified fact supplied by the cache owner only after every entry has settled.
 * No file access, network access, callbacks or renderer work happens in this state machine. */
public final class ResourceManifestCompletion {
    public record Snapshot(long generation, ResourceManifest manifest, Set<ResourceId> availableIds) {
        public Snapshot {
            if (generation < 1) throw new IllegalArgumentException("Invalid manifest generation");
            Objects.requireNonNull(manifest);
            availableIds=Set.copyOf(availableIds);
            if (!manifest.descriptors().keySet().containsAll(availableIds))
                throw new IllegalArgumentException("Available resources must belong to this manifest");
        }
        public Set<ResourceId> fallbackIds() {
            var result=new LinkedHashSet<>(manifest.descriptors().keySet());
            result.removeAll(availableIds);return Set.copyOf(result);
        }
    }

    private long generation;
    private ResourceManifest manifest;
    private final Set<ResourceId> pending=new LinkedHashSet<>();
    private Snapshot ready;

    /** Duplicate delivery does not reopen settled failures or emit a second batch notification. */
    public boolean begin(ResourceManifest next) {
        Objects.requireNonNull(next);
        if (next.equals(manifest)) return false;
        start(next);return true;
    }
    private void start(ResourceManifest next) {
        generation=Math.incrementExact(generation);manifest=next;ready=null;
        pending.clear();pending.addAll(next.descriptors().keySet());
    }
    /** Explicit cache reinitialization is a new verification generation, not duplicate delivery. */
    public boolean restart() {
        if (manifest==null) return false;
        start(manifest);return true;
    }
    public long generation() { return generation; }
    public Optional<ResourceManifest> activeManifest() { return Optional.ofNullable(manifest); }
    public Optional<Snapshot> readySnapshot() { return Optional.ofNullable(ready); }
    public Set<ResourceId> pendingIds() { return Set.copyOf(pending); }

    /** Both generation and content hash must match. A late old transfer cannot settle a new one. */
    public boolean settle(long token,ResourceId id,String expectedHash) {
        if (token!=generation||manifest==null||ready!=null) return false;
        var descriptor=manifest.find(id).orElse(null);
        return descriptor!=null&&descriptor.hash().equalsIgnoreCase(expectedHash)&&pending.remove(id);
    }
    public boolean awaitingCompletion() { return manifest!=null&&ready==null&&pending.isEmpty(); }

    /** Caller must verify these IDs against the exact current hashes, not merely cache metadata. */
    public Optional<Snapshot> complete(long token,Set<ResourceId> verifiedAvailable) {
        if (token!=generation||!awaitingCompletion()) return Optional.empty();
        ready=new Snapshot(generation,manifest,verifiedAvailable);
        return Optional.of(ready);
    }

    /** A disconnect clears consumers with one empty snapshot, but leaves no active server manifest. */
    public Optional<Snapshot> disconnect() {
        if (manifest==null) return Optional.empty();
        generation=Math.incrementExact(generation);manifest=null;pending.clear();
        ready=new Snapshot(generation,ResourceManifest.empty(),Set.of());
        return Optional.of(ready);
    }
}
