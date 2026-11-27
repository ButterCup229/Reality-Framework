package com.reality.common.creator.building;

import java.io.IOException;
import java.nio.file.Path;

/** Owned exclusively by BuildingSceneStore's IO lane. Implementations publish a
 * manifest only after immutable referenced data has been written successfully. */
public interface BuildingSceneStorage {
    @FunctionalInterface interface Factory { BuildingSceneStorage open(Path root); }
    BuildingSceneStore.Entry read(Path file) throws IOException;
    default boolean needsMigration(String id) { return false; }
    void write(BuildingSceneStore.Entry entry) throws IOException;
    /** Author publication has the same durability contract as an incremental save.
     * Optional prepared artifacts must not delay or invalidate that commit. */
    default void writeBaseline(BuildingSceneStore.Entry entry) throws IOException { write(entry); }
    /** IO-owner maintenance: prepare at most one already committed scene. Called
     * automatically during idle autosave polls, never on the game thread. Returns
     * true only when a new artifact was committed. Failure leaves saved data usable. */
    default boolean preparePending() throws IOException { return false; }
    void removeManifest(String id) throws IOException;
    void removeUnusedSlices(String id);
}
