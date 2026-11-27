package com.reality.common.creator.building.cache;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.WINDOWS)
class WindowsCacheFileReadTest {
    @Test void ordinaryReadUsesTheBoundedNativeHandle(@TempDir Path root) throws IOException {
        var data=new byte[]{1,3,7,9};
        var file=Files.write(root.resolve("带空格 的文件.rfc"),data);
        assertArrayEquals(data,WindowsCacheFileRead.tryRead(file,4));
        assertThrows(IOException.class,()->WindowsCacheFileRead.tryRead(file,3));
        assertNull(WindowsCacheFileRead.tryRead(root.resolve("missing.rfc"),4));
        assertNull(WindowsCacheFileRead.tryRead(root,4));
        Files.delete(file);
    }
    @Test void junctionInTheMiddleNeverReadsItsTarget(@TempDir Path root) throws Exception {
        var real=Files.createDirectory(root.resolve("real"));
        Files.write(real.resolve("content.rfc"),new byte[]{3});
        var link=root.resolve("junction");
        // Windows directory junctions do not need the symbolic-link creation privilege.
        var setup=new ProcessBuilder("cmd.exe","/d","/c","mklink","/J",link.toString(),real.toString())
                .redirectErrorStream(true).start();
        assertEquals(0,setup.waitFor(),new String(setup.getInputStream().readAllBytes()));
        try{assertNull(WindowsCacheFileRead.tryRead(link.resolve("content.rfc"),8));}
        finally{Files.delete(link);}
    }
}
