package com.reality.common.realityitem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class EmptyItemLibraryTest {
    @TempDir Path directory;
    @Test void emptyAndReopenedLibrariesNeverRegenerateDeletedSampleTemplates() throws Exception {
        var folder=directory.resolve("items");
        var store=new JsonRealityItemStore(folder);store.initialize();
        assertTrue(Files.isDirectory(folder));assertTrue(store.loadAllStrict().isEmpty());
        store.initialize();assertTrue(store.loadAllStrict().isEmpty());
        try(var files=Files.list(folder)){assertEquals(0,files.count());}
    }
}
