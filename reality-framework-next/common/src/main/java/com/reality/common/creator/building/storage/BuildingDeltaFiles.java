package com.reality.common.creator.building.storage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** Platform adapter for RF-owned immutable MCA generations. These are spatial RF
 * columns, not vanilla world chunks. A writer closes/flushes the entire generation
 * before the caller commits any references to it in the scene manifest. */
public interface BuildingDeltaFiles extends AutoCloseable {
    record Column(int x, int z) {}
    @FunctionalInterface interface Factory { BuildingDeltaFiles open(Path directory, boolean writing) throws IOException; }
    Map<String, byte[]> read(Column column) throws IOException;
    void write(Column column, Map<String, byte[]> contents) throws IOException;
    @Override void close() throws IOException;
}
