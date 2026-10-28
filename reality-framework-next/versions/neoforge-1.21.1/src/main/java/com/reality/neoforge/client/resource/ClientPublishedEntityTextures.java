package com.reality.neoforge.client.resource;
import com.reality.common.creator.assets.AssetPayloads;

import com.mojang.blaze3d.platform.NativeImage;
import com.reality.common.resource.cache.ClientResourceCache;
import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Static body textures, independent of item atlases. All public lifecycle methods run on
 * the client thread; rendering only reads an immutable ready map. Disk access, PNG checks
 * and decoding run on a single worker. Only client ticks register/release GPU textures. */
public final class ClientPublishedEntityTextures {
    private record Resident(VisualAssetReference reference, ResourceLocation location) {}
    private record Attempt(long epoch, long session, Set<VisualAssetReference> requested) {}
    private record Decoded(VisualAssetReference reference, NativeImage image) {}
    private record Preparation(List<Decoded> images, Set<VisualAssetReference> unreadable) {
        void close() { images.forEach(image -> image.image().close()); }
    }
    private record Installation(Attempt attempt, Deque<Decoded> remaining) {
        void close() { remaining.forEach(image -> image.image().close()); remaining.clear(); }
    }

    private static final long COALESCE_NANOS = 200_000_000L;
    private static final int UPLOADS_PER_TICK = 4;
    private static final long UPLOAD_PIXELS_PER_TICK = 1_048_576L;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "Reality entity texture preparation");
        thread.setDaemon(true);
        return thread;
    });
    private static final PublishedEntityTextureReferences REFERENCES = new PublishedEntityTextureReferences();
    private static final PublishedEntityTextureRetry RETRY = new PublishedEntityTextureRetry();
    private static final Map<PublishedAssetResidency.Key, Resident> RESIDENTS = new LinkedHashMap<>();
    private static final Deque<ResourceLocation> RETIRED = new ArrayDeque<>();
    private static volatile Map<VisualAssetReference, ResourceLocation> ready = Map.of();
    private static Set<VisualAssetReference> eligible = Set.of();
    private static Set<PublishedAssetResidency.Key> eligibleKeys = Set.of();
    private static ResourceManifest activeManifest;
    private static ResourceManifestCompletion.Snapshot settledManifest;
    private static Installation pendingInstall;
    private static boolean initialized, dirty, preparing, budgetBlocked;
    private static long epoch, session, lastChange, preparations, uploads;

    private ClientPublishedEntityTextures() {}

    private static void initialize() {
        if (initialized) return;
        initialized = true;
        var manager = NeoForgeClientResourceManager.getInstance();
        manager.registerActiveManifestListener(next -> {
            boolean different = !Objects.equals(activeManifest, next);
            activeManifest = next;
            changed(different); // Revoke now; only an actual new manifest replenishes failures.
        });
        manager.registerManifestListener(next -> {
            settledManifest = next;
            changed(false); // Transfer retries for the same manifest must not replenish failures.
        });
    }

    public static void projectionChanged(UUID entity, VisualAssetReference reference) {
        projectionChanged(entity,reference,List.of());
    }
    public static void projectionChanged(UUID entity, VisualAssetReference reference,Collection<VisualAssetReference> layers) {
        initialize();
        ClientPublishedItemAssets.entityModel(entity,reference);
        var refs=new HashSet<>(layers);if(reference!=null)refs.add(reference);
        if (REFERENCES.projectionAll(entity, refs)) changed(false);
    }

    public static void removeProjection(UUID entity) {
        ClientPublishedItemAssets.entityModel(entity,null);
        if (REFERENCES.projection(entity, null)) changed(false);
    }

    public static void clearProjections() {
        ClientPublishedItemAssets.clearEntityModels();
        if (REFERENCES.clearNormal()) changed(false);
    }

    /** Only public references from the active peek projection; never ordinary-view facts. */
    public static void peekReferencesChanged(Collection<VisualAssetReference> references) {
        initialize();
        ClientPublishedItemAssets.peekModels(references);
        if (REFERENCES.peek(references)) changed(false);
    }

    public static void clearPeekReferences() {
        ClientPublishedItemAssets.peekModels(Set.of());
        if (REFERENCES.peek(Set.of())) changed(false);
    }

    /** No IO, decoding, registration, retries or mutable state on the rendering path. */
    public static ResourceLocation texture(VisualAssetReference reference) {
        return reference == null ? null : ready.get(reference);
    }

    public static void clearSession() {
        REFERENCES.clear();
        eligible = Set.of();
        eligibleKeys = Set.of();
        ready = Map.of();
        activeManifest = null;
        settledManifest = null;
        epoch++;
        session++;
        discardPending();
        RESIDENTS.values().forEach(resident -> RETIRED.add(resident.location()));
        RESIDENTS.clear();
        RETRY.reset();
        dirty = false;
        budgetBlocked = false;
        // Do not reset preparing: an old worker must finish/close its images before another
        // job starts. Its session+epoch token cannot populate the next connection's cache.
    }

    /** DynamicTexture retains its pixels through native reload. A reload only permits a
     * bounded preparation retry; it never requests files or starts another native reload. */
    public static void resourcesReloaded() {
        if (initialized && settledManifest != null) changed(true);
    }

    private static void changed(boolean resetRetries) {
        if (resetRetries) { epoch++; RETRY.reset(); }
        // Bound the coalescing delay from the first change; constant tracking churn cannot
        // postpone an otherwise valid image forever.
        if (!dirty) lastChange = System.nanoTime();
        dirty = true;
        budgetBlocked = false;
        // References changing does not invalidate decoded pixels. Pending work is rechecked
        // against the current authorisation and residency plan before any tick upload.
        var next = new HashSet<VisualAssetReference>();
        for (var reference : REFERENCES.combined()) if (authorised(reference)) next.add(reference);
        eligible = Set.copyOf(next);
        eligibleKeys = PublishedAssetResidency.keys(eligible);
        publishReady();
    }

    private static boolean authorised(VisualAssetReference reference) {
        return PublishedAssetResidency.authorised(reference, activeManifest, settledManifest);
    }

    private static void publishReady() {
        var next = new HashMap<VisualAssetReference, ResourceLocation>();
        for (var reference : eligible) {
            var resident = RESIDENTS.get(PublishedAssetResidency.Key.of(reference));
            if (resident != null) next.put(reference, resident.location());
        }
        ready = Map.copyOf(next);
    }

    private static void discardPending() {
        if (pendingInstall != null) pendingInstall.close();
        pendingInstall = null;
    }

    public static long preparations() { return preparations; }
    public static long uploads() { return uploads; }
    public static int residentCount() { return RESIDENTS.size(); }
    public static boolean idle() { return !dirty && !preparing && pendingInstall == null && !RETRY.pending(eligibleKeys) && RETIRED.isEmpty(); }

    public static void tick() {
        initialize();
        var mc = Minecraft.getInstance();
        // TextureManager's native reload owns the same texture objects until its overlay ends.
        if (mc.getOverlay() != null) return;
        if (dirty) { pruneRevoked(); publishReady(); }
        releaseRetired(mc);
        if (pendingInstall != null) {
            installBatch(mc);
            return;
        }
        if (!budgetBlocked && RETRY.due(eligibleKeys, System.nanoTime())) dirty = true;
        if (!dirty || preparing || settledManifest == null
                || System.nanoTime() - lastChange < COALESCE_NANOS) return;

        PublishedAssetResidency.Plan plan;
        try {
            plan = plan(Set.of());
        } catch (RuntimeException excessive) {
            dirty = false;
            budgetBlocked = true;
            releaseRetired(mc);
            publishReady();
            RealityMod.LOGGER.warn("[Reality Entity Textures] Referenced texture budget exceeded; native fallback retained", excessive);
            return;
        }
        retain(plan);
        releaseRetired(mc);
        publishReady();
        dirty = false;
        long now = System.nanoTime();
        var missing = plan.references().stream()
                .filter(reference -> !RESIDENTS.containsKey(PublishedAssetResidency.Key.of(reference))
                        && RETRY.mayAttempt(PublishedAssetResidency.Key.of(reference), now)).toList();
        if (missing.isEmpty()) return;
        var attempt = new Attempt(epoch, session, Set.copyOf(missing));
        var cache = NeoForgeClientResourceManager.getInstance().getCache();
        preparing = true;
        preparations++;
        CompletableFuture.supplyAsync(() -> prepare(missing, attempt.requested(), cache), WORKER)
                .whenComplete((result, failure) -> mc.execute(() -> {
                    preparing = false;
                    if (attempt.session() != session) {
                        if (result != null) result.close();
                        return;
                    }
                    dirty = true;
                    if (failure != null) {
                        if (result != null) result.close();
                        preparationFailed(attempt, Set.of());
                        RealityMod.LOGGER.warn("[Reality Entity Textures] Preparation failed; native fallback retained", failure);
                        return;
                    }
                    preparationFailed(attempt, PublishedAssetResidency.keys(result.images().stream().map(Decoded::reference).toList()));
                    // Validation/decoding/capacity failures do not request identical bytes again.
                    for (var reference : result.unreadable()) if (authorised(reference)) NeoForgeClientResourceManager.getInstance()
                            .reportUnavailable(ResourceId.parse(reference.resource()), reference.hash(), cache);
                    pendingInstall = new Installation(attempt, new ArrayDeque<>(result.images()));
                }));
    }

    private static PublishedAssetResidency.Plan plan(Collection<VisualAssetReference> prepared) {
        var previous = new ArrayList<VisualAssetReference>(prepared);
        RESIDENTS.values().forEach(resident -> previous.add(resident.reference()));
        return PublishedAssetResidency.plan(eligible, previous, ClientPublishedEntityTextures::authorised);
    }

    private static Preparation prepare(Collection<VisualAssetReference> references,
            Set<VisualAssetReference> active, ClientResourceCache cache) {
        var unreadable = new HashSet<VisualAssetReference>();
        var data = PublishedAssetPreparation.prepare(references, active, reference -> {
            try {
                var bytes = cache == null ? Optional.<byte[]>empty()
                        : cache.getResource(ResourceId.parse(reference.resource()), reference.hash());
                if (bytes.isEmpty()) unreadable.add(reference);
                return bytes;
            } catch (RuntimeException failure) { unreadable.add(reference); throw failure; }
        }, (reference, bytes) -> AssetPayloads.validatePublishedEntityPng(bytes, reference.width(), reference.height()),
                (reference, reason) -> RealityMod.LOGGER.warn("[Reality Entity Textures] {} unavailable: {}", reference.resource(), reason),
                PublishedAssetPreparation.MAX_BYTES);

        var decoded = new ArrayList<Decoded>();
        boolean completed = false;
        try {
            for (var reference : data.keySet().stream().sorted(Comparator.comparing(VisualAssetReference::hash)).toList()) {
                NativeImage image = null;
                try (var input = new ByteArrayInputStream(data.get(reference))) {
                    image = NativeImage.read(input);
                    if (image.getWidth() != reference.width() || image.getHeight() != reference.height())
                        throw new IllegalArgumentException("Decoded entity texture dimensions do not match publication");
                    if(!Objects.equals(reference.animation(),com.reality.common.creator.assets.TextureAnimationPng.read(data.get(reference),reference.width(),reference.height())))throw new IllegalArgumentException("Animated texture timing does not match publication");
                    decoded.add(new Decoded(reference, image));
                    image = null; // Ownership moves into the result; no GPU upload on this worker.
                } catch (IOException | RuntimeException failure) {
                    RealityMod.LOGGER.warn("[Reality Entity Textures] Could not decode {}; native fallback retained", reference.resource(), failure);
                } finally { if (image != null) image.close(); }
            }
            var result = new Preparation(List.copyOf(decoded), Set.copyOf(unreadable));
            completed = true;
            return result;
        } finally { if (!completed) decoded.forEach(image -> image.image().close()); }
    }

    /** Keep an already-uploaded hash when publication moves it to a newly authorised address. */
    private static void pruneRevoked() {
        var aliases = new HashMap<PublishedAssetResidency.Key, VisualAssetReference>();
        for (var reference : eligible) aliases.put(PublishedAssetResidency.Key.of(reference), reference);
        var entries = RESIDENTS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (authorised(entry.getValue().reference())) continue;
            var alias = aliases.get(entry.getKey());
            if (alias != null) entry.setValue(new Resident(alias, entry.getValue().location()));
            else { RETIRED.add(entry.getValue().location()); entries.remove(); }
        }
    }

    private static void retain(PublishedAssetResidency.Plan plan) {
        var entries = RESIDENTS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!plan.keys().contains(entry.getKey())) { RETIRED.add(entry.getValue().location()); entries.remove(); }
        }
        for (var reference : plan.references()) {
            var key = PublishedAssetResidency.Key.of(reference);
            var old = RESIDENTS.get(key);
            if (old != null && !reference.equals(old.reference())) RESIDENTS.put(key, new Resident(reference, old.location()));
        }
    }

    private static void releaseRetired(Minecraft mc) {
        while (!RETIRED.isEmpty()) mc.getTextureManager().release(RETIRED.removeFirst());
    }

    private static void installBatch(Minecraft mc) {
        var installation = pendingInstall;
        if (installation.attempt().session() != session) { discardPending(); return; }
        PublishedAssetResidency.Plan plan;
        try { plan = plan(installation.remaining().stream().map(Decoded::reference).toList()); }
        catch (RuntimeException excessive) {
            discardPending(); dirty = false; budgetBlocked = true;
            RealityMod.LOGGER.warn("[Reality Entity Textures] Changed references exceed the texture budget; native fallback retained", excessive);
            return;
        }
        retain(plan);
        releaseRetired(mc);
        var selected = new HashMap<PublishedAssetResidency.Key, VisualAssetReference>();
        for (var reference : plan.references()) selected.put(PublishedAssetResidency.Key.of(reference), reference);
        int count = 0;
        long pixels = 0;
        while (!installation.remaining().isEmpty() && count < UPLOADS_PER_TICK) {
            var next = installation.remaining().peekFirst();
            long area = (long) next.reference().width() * next.reference().height();
            // Permit one large image, otherwise a valid large texture would starve forever.
            if (count > 0 && pixels + area > UPLOAD_PIXELS_PER_TICK) break;
            installation.remaining().removeFirst();
            var key = PublishedAssetResidency.Key.of(next.reference());
            var reference = selected.get(key);
            if (reference == null || RESIDENTS.containsKey(key)) { next.image().close(); continue; }
            DynamicTexture texture = null;
            try {
                texture = reference.animation()==null?new DynamicTexture(next.image()):new AnimatedPublishedTexture(next.image(),reference.animation());
                var location = ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID,
                        "published/entity/" + session + "/" + reference.hash());
                mc.getTextureManager().register(location, texture);
                RESIDENTS.put(key, new Resident(reference, location));
                RETRY.succeeded(key);
                uploads++;
            } catch (RuntimeException failure) {
                if (texture != null) texture.close(); else next.image().close();
                failed(key);
                RealityMod.LOGGER.warn("[Reality Entity Textures] Could not upload {}; native fallback retained", next.reference().resource(), failure);
            }
            count++;
            pixels += area;
        }
        publishReady();
        if (installation.remaining().isEmpty()) {
            pendingInstall = null;
            dirty = true; // New references may have arrived while this bounded batch was uploading.
        }
    }

    private static void preparationFailed(Attempt attempt, Set<PublishedAssetResidency.Key> decoded) {
        // A previous manifest's failure cannot consume the explicit new manifest/reload budget.
        if (attempt.session() != session || attempt.epoch() != epoch) return;
        for (var reference : attempt.requested()) {
            var key = PublishedAssetResidency.Key.of(reference);
            if (!decoded.contains(key)) failed(key);
        }
    }

    private static void failed(PublishedAssetResidency.Key key) {
        if (!RETRY.failed(key, System.nanoTime())) RealityMod.LOGGER.warn(
                "[Reality Entity Textures] Retry limit reached for {}; retaining native texture until a new manifest or F3+T.", key.hash());
    }
}
