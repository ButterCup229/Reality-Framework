package com.reality.common.spatial;

import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;

import java.util.List;
import java.util.Optional;

/**
 * Generic spatial index interface for partitioning and querying Reality Objects in 3D space.
 */
public interface SpatialIndex {

    /**
     * Inserts an object into the spatial index.
     */
    void insert(RealityObjectDefinition object);

    /**
     * Removes an object from the spatial index by its identifier.
     * @return true if the object was present and removed.
     */
    boolean remove(RealityObjectId id);

    /**
     * Updates an existing object in the spatial index (re-indexes according to new bounds/dimension).
     */
    void update(RealityObjectDefinition object);

    /**
     * Retrieves an object by its identifier.
     */
    Optional<RealityObjectDefinition> get(RealityObjectId id);

    /**
     * Queries all objects located within the specified spherical radius in the given dimension.
     */
    List<RealityObjectDefinition> queryRange(String dimension, Vector3d center, double radius);

    /**
     * Queries all objects intersecting the specified axis-aligned bounding box in the given dimension.
     */
    List<RealityObjectDefinition> queryBounds(String dimension, SpatialBounds bounds);

    /**
     * Returns the number of indexed objects in a specific dimension.
     */
    int size(String dimension);

    /**
     * Returns the total number of indexed objects across all dimensions.
     */
    int totalSize();

    /**
     * Clears all objects from the index.
     */
    void clear();
}
