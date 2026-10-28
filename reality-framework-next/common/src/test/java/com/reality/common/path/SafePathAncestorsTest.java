package com.reality.common.path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

class SafePathAncestorsTest {
    @TempDir Path directory;
    @Test void validatesMissingDescendantsWithoutCreatingThem() throws Exception {
        var path=directory.resolve("not-created/sub/file.json");
        SafePathAncestors.validateRealAncestors(path);
        assertFalse(Files.exists(path.getParent()));
    }
    @Test void validatesExistingPathWithoutChangingData() throws Exception {
        var path=Files.writeString(directory.resolve("data.json"),"unchanged");
        SafePathAncestors.validateRealAncestors(path);
        assertEquals("unchanged",Files.readString(path));
    }
    @Test void rejectsRedirectedAncestorBeforeAccessingItsChildren() throws Exception {
        var target=Files.createDirectory(directory.resolve("target"));
        var link=directory.resolve("alias");
        try { Files.createSymbolicLink(link,target); }
        catch(IOException|UnsupportedOperationException|SecurityException e) { assumeTrue(false,"Host cannot create test symbolic links: "+e); }
        var error=assertThrows(IOException.class,()->SafePathAncestors.validateRealAncestors(link.resolve("new.json")));
        assertEquals("实例数据路径含符号链接或重定向目录，未读写："+link.toAbsolutePath().normalize(),error.getMessage());
        assertFalse(Files.exists(target.resolve("new.json")));
    }
}
