package com.reality.common.realityobject;

import com.reality.core.realityobject.RealityObjectDefinition;

import java.io.IOException;
import java.util.Collection;
import java.util.List;

/**
 * Storage interface for persisting Reality Object definitions across world reloads.
 */
public interface RealityObjectStorage {

    /**
     * Saves all reality object definitions to persistent storage.
     */
    void saveObjects(Collection<RealityObjectDefinition> objects) throws IOException;

    /**
     * Loads all reality object definitions from persistent storage.
     */
    List<RealityObjectDefinition> loadObjects() throws IOException;
}
