package com.reality.common.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SafeFileWriterTest {
    @TempDir Path root;

    @Test void replacesCompleteUtf8AndLeavesNoTemporaryFile() throws IOException {
        Path file=root.resolve("nested/state.json");
        SafeFileWriter.writeUtf8(root,file,"旧数值");
        SafeFileWriter.writeUtf8(root,file,"新的完整数值");
        assertEquals("新的完整数值",Files.readString(file));
        try(var files=Files.list(file.getParent())){assertEquals(1,files.count());}
    }

    @Test void refusesEscapeBeforeCreatingDirectories() {
        Path outside=root.resolve("../outside-refactor/state.json");
        assertThrows(Exception.class,()->SafeFileWriter.writeUtf8(root,outside,"bad"));
        assertFalse(Files.exists(outside));
    }

    @Test void failedReplacementPreservesTargetAndCleansOwnTemporary() throws IOException {
        Path target=Files.createDirectory(root.resolve("occupied.json"));
        Files.writeString(target.resolve("keep.txt"),"original");
        assertThrows(IOException.class,()->SafeFileWriter.writeUtf8(root,target,"bad"));
        assertEquals("original",Files.readString(target.resolve("keep.txt")));
        try(var files=Files.list(root)){assertEquals(1,files.count());}
    }

    @Test void injectedPathPolicyAlsoGovernsTemporaryWrites() throws IOException {
        var target = root.resolve("original.json");
        Files.writeString(target, "original");
        var policy = new com.reality.common.path.DefaultRealityPathService() {
            @Override public void validatePathSafety(Path path, Path allowed, Path forbidden) {
                super.validatePathSafety(path, allowed, forbidden);
                if (path.getFileName().toString().endsWith(".tmp")) throw new SecurityException("policy rejects temporary write");
            }
        };
        assertThrows(SecurityException.class, () -> SafeFileWriter.writeUtf8(root, target, "changed", policy));
        assertEquals("original", Files.readString(target));
        try (var files = Files.list(root)) { assertEquals(1, files.count()); }
    }
}
