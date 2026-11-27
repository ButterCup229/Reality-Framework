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

    @Test void nestedUnicodePathAndMissingDescendantsKeepTheirContents() throws Exception {
        var parent=Files.createDirectories(directory.resolve("建筑 快照/a/b/c"));
        var file=Files.writeString(parent.resolve("slice.json"),"preserved");
        SafePathAncestors.validateRealAncestors(file);
        SafePathAncestors.validateRealAncestors(parent.resolve("missing/deeper/slice.json"));
        assertEquals("preserved",Files.readString(file));
        assertFalse(Files.exists(parent.resolve("missing")));
    }

    @Test void existingChildThroughRedirectReportsFirstAncestor() throws Exception {
        var target=Files.createDirectories(directory.resolve("target/nested"));
        Files.writeString(target.resolve("data.json"),"preserved");
        var alias=symlink("alias",target.getParent());
        assertRedirect(alias,alias.resolve("nested/data.json"));
        assertRedirect(alias,alias.resolve("missing/deeper.json"));
        assertEquals("preserved",Files.readString(target.resolve("data.json")));
    }

    @Test void leafAndDanglingSymlinksAreStillRejected() throws Exception {
        var file=Files.writeString(directory.resolve("target.json"),"preserved");
        var alias=symlink("alias.json",file);
        assertRedirect(alias,alias);
        var dangling=symlink("dangling.json",directory.resolve("missing.json"));
        assertRedirect(dangling,dangling);
    }

    @Test void successfulValidationDoesNotTrustReplacedAncestor() throws Exception {
        var parent=Files.createDirectory(directory.resolve("replaceable"));
        var file=Files.writeString(parent.resolve("data.json"),"before");
        SafePathAncestors.validateRealAncestors(file);
        Files.delete(file);Files.delete(parent);
        var target=Files.createDirectory(directory.resolve("replacement"));
        Files.writeString(target.resolve("data.json"),"after");
        var alias=symlink("replaceable",target);
        assertRedirect(alias,alias.resolve("data.json"));
        assertEquals("after",Files.readString(target.resolve("data.json")));
    }

    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @Test void windowsJunctionRejectsExistingAndMissingChildrenWithoutSymlinkPrivilege() throws Exception {
        var target=Files.createDirectory(directory.resolve("junction-target"));
        var file=Files.writeString(target.resolve("data.json"),"preserved");
        var link=directory.resolve("junction");
        // Environment values keep temporary paths out of PowerShell source text.
        var builder=new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",
                "$ErrorActionPreference='Stop'; New-Item -ItemType Junction -Path $env:RF_TEST_LINK -Target $env:RF_TEST_TARGET | Out-Null")
                .redirectErrorStream(true);
        builder.environment().put("RF_TEST_LINK",link.toString());
        builder.environment().put("RF_TEST_TARGET",target.toString());
        var process=builder.start();
        try {
            assertTrue(process.waitFor(20,java.util.concurrent.TimeUnit.SECONDS),"Junction creation timed out");
            assertEquals(0,process.exitValue(),new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            assertRedirect(link,link.resolve("data.json"));
            assertRedirect(link,link.resolve("missing/deeper.json"));
            assertEquals("preserved",Files.readString(file));
        } finally {
            if(process.isAlive())process.destroyForcibly();
            // Delete only the junction itself, never recursively traverse its target.
            Files.deleteIfExists(link);
        }
        assertEquals("preserved",Files.readString(file));
    }

    private Path symlink(String name,Path target) throws IOException {
        try { return Files.createSymbolicLink(directory.resolve(name),target); }
        catch(IOException|UnsupportedOperationException|SecurityException e) {
            assumeTrue(false,"Host cannot create test symbolic links: "+e);
            throw new AssertionError(e);
        }
    }
    private static void assertRedirect(Path ancestor,Path child) {
        var error=assertThrowsExactly(IOException.class,()->SafePathAncestors.validateRealAncestors(child));
        assertEquals("实例数据路径含符号链接或重定向目录，未读写："+ancestor.toAbsolutePath().normalize(),error.getMessage());
    }
}
