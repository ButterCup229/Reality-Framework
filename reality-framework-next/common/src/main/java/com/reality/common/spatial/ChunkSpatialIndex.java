package com.reality.common.spatial;

import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * High-performance chunk-partitioned spatial index for 3D Reality Objects.
 * <p>
 * Insertion and removal are O(1) per covered chunk cell. Range and bounds queries
 * only scan the intersecting chunk buckets, guaranteeing O(K) query complexity
 * where K is the number of local objects, strictly avoiding full-table scans at 100k+ scale.
 */
public class ChunkSpatialIndex implements SpatialIndex {

    private static final double EPSILON = 1e-7;

    // dimension -> chunkPos -> set of object IDs
    private final Map<String, Map<ChunkPos2D, Set<RealityObjectId>>> dimensionChunks = new ConcurrentHashMap<>();

    // id -> definition
    private final Map<RealityObjectId, RealityObjectDefinition> objectById = new ConcurrentHashMap<>();

    // id -> set of chunks currently indexed in
    private final Map<RealityObjectId, Set<ChunkPos2D>> objectChunks = new ConcurrentHashMap<>();

    @Override
    public void insert(RealityObjectDefinition object) {
        Objects.requireNonNull(object, "object must not be null");

        // If already present, remove old indexing first
        if (objectById.containsKey(object.id())) {
            remove(object.id());
        }

        objectById.put(object.id(), object);
        Set<ChunkPos2D> coveredChunks = calculateCoveredChunks(object.getWorldBounds());
        objectChunks.put(object.id(), coveredChunks);

        Map<ChunkPos2D, Set<RealityObjectId>> chunksInDim = dimensionChunks.computeIfAbsent(
                object.dimension(),
                k -> new ConcurrentHashMap<>()
        );

        for (ChunkPos2D cp : coveredChunks) {
            chunksInDim.computeIfAbsent(cp, k -> ConcurrentHashMap.newKeySet()).add(object.id());
        }
    }

    @Override
    public boolean remove(RealityObjectId id) {
        Objects.requireNonNull(id, "id must not be null");

        RealityObjectDefinition def = objectById.remove(id);
        if (def == null) {
            return false;
        }

        Set<ChunkPos2D> coveredChunks = objectChunks.remove(id);
        if (coveredChunks != null) {
            Map<ChunkPos2D, Set<RealityObjectId>> chunksInDim = dimensionChunks.get(def.dimension());
            if (chunksInDim != null) {
                for (ChunkPos2D cp : coveredChunks) {
                    Set<RealityObjectId> set = chunksInDim.get(cp);
                    if (set != null) {
                        set.remove(id);
                        if (set.isEmpty()) {
                            chunksInDim.remove(cp, Collections.emptySet());
                        }
                    }
                }
            }
        }
        return true;
    }

    @Override
    public void update(RealityObjectDefinition object) {
        Objects.requireNonNull(object, "object must not be null");
        remove(object.id());
        insert(object);
    }

    @Override
    public Optional<RealityObjectDefinition> get(RealityObjectId id) {
        Objects.requireNonNull(id, "id must not be null");
        return Optional.ofNullable(objectById.get(id));
    }

    @Override
    public List<RealityObjectDefinition> queryRange(String dimension, Vector3d center, double radius) {
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(center, "center must not be null");

        if (radius < 0.0) {
            return List.of();
        }

        Map<ChunkPos2D, Set<RealityObjectId>> chunksInDim = dimensionChunks.get(dimension);
        if (chunksInDim == null || chunksInDim.isEmpty()) {
            return List.of();
        }

        int minCX = (int) Math.floor(center.x() - radius) >> 4;
        int maxCX = (int) Math.floor(center.x() + radius) >> 4;
        int minCZ = (int) Math.floor(center.z() - radius) >> 4;
        int maxCZ = (int) Math.floor(center.z() + radius) >> 4;

        double radiusSq = radius * radius;
        Set<RealityObjectId> seen = new HashSet<>();
        List<RealityObjectDefinition> result = new ArrayList<>();

        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                ChunkPos2D cp = new ChunkPos2D(cx, cz);
                Set<RealityObjectId> set = chunksInDim.get(cp);
                if (set == null || set.isEmpty()) {
                    continue;
                }

                for (RealityObjectId id : set) {
                    if (seen.add(id)) {
                        RealityObjectDefinition def = objectById.get(id);
                        if (def != null && distanceSqToBox(center, def.getWorldBounds()) <= radiusSq) {
                            result.add(def);
                        }
                    }
                }
            }
        }

        return result;
    }

    @Override
    public List<RealityObjectDefinition> queryBounds(String dimension, SpatialBounds bounds) {
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(bounds, "bounds must not be null");

        Map<ChunkPos2D, Set<RealityObjectId>> chunksInDim = dimensionChunks.get(dimension);
        if (chunksInDim == null || chunksInDim.isEmpty()) {
            return List.of();
        }

        int minCX = (int) Math.floor(bounds.minX()) >> 4;
        int maxCX = Math.max(minCX, (int) Math.floor(bounds.maxX() - EPSILON) >> 4);
        int minCZ = (int) Math.floor(bounds.minZ()) >> 4;
        int maxCZ = Math.max(minCZ, (int) Math.floor(bounds.maxZ() - EPSILON) >> 4);

        Set<RealityObjectId> seen = new HashSet<>();
        List<RealityObjectDefinition> result = new ArrayList<>();

        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                ChunkPos2D cp = new ChunkPos2D(cx, cz);
                Set<RealityObjectId> set = chunksInDim.get(cp);
                if (set == null || set.isEmpty()) {
                    continue;
                }

                for (RealityObjectId id : set) {
                    if (seen.add(id)) {
                        RealityObjectDefinition def = objectById.get(id);
                        if (def != null && def.getWorldBounds().intersects(bounds)) {
                            result.add(def);
                        }
                    }
                }
            }
        }

        return result;
    }

    @Override
    public int size(String dimension) {
        Objects.requireNonNull(dimension, "dimension must not be null");
        Map<ChunkPos2D, Set<RealityObjectId>> chunks = dimensionChunks.get(dimension);
        if (chunks == null) return 0;
        Set<RealityObjectId> set = new HashSet<>();
        for (Set<RealityObjectId> chunkSet : chunks.values()) {
            set.addAll(chunkSet);
        }
        return set.size();
    }

    @Override
    public int totalSize() {
        return objectById.size();
    }

    @Override
    public void clear() {
        dimensionChunks.clear();
        objectById.clear();
        objectChunks.clear();
    }

    private static Set<ChunkPos2D> calculateCoveredChunks(SpatialBounds bounds) {
        int minCX = (int) Math.floor(bounds.minX()) >> 4;
        int maxCX = Math.max(minCX, (int) Math.floor(bounds.maxX() - EPSILON) >> 4);
        int minCZ = (int) Math.floor(bounds.minZ()) >> 4;
        int maxCZ = Math.max(minCZ, (int) Math.floor(bounds.maxZ() - EPSILON) >> 4);

        Set<ChunkPos2D> chunks = new HashSet<>();
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                chunks.add(new ChunkPos2D(cx, cz));
            }
        }
        return chunks;
    }

    private static double distanceSqToBox(Vector3d point, SpatialBounds box) {
        double dx = Math.max(0.0, Math.max(box.minX() - point.x(), point.x() - box.maxX()));
        double dy = Math.max(0.0, Math.max(box.minY() - point.y(), point.y() - box.maxY()));
        double dz = Math.max(0.0, Math.max(box.minZ() - point.z(), point.z() - box.maxZ()));
        return dx * dx + dy * dy + dz * dz;
    }
}
