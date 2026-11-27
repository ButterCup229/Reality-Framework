package com.reality.common.script.javascript;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class WorkerBundleInstallerTest {
    @TempDir Path root;
    private record Bundle(byte[] bytes,String hash){}
    private Bundle validBundle() throws IOException {
        var manifest=JsonParser.parseString("{\"format\":1,\"protocol\":2,\"sourceVersion\":1,\"apiVersion\":\"reality-js-1\",\"engineVersion\":\"kubejs-rhino-2101\",\"mainClass\":\"com.reality.scriptworker.WorkerMain\",\"jars\":[]}").getAsJsonObject();
        var entries=new LinkedHashMap<String,byte[]>();
        for(int i=0;i<2;i++){
            String path="lib/"+i+".jar";byte[] content={(byte)i};entries.put(path,content);
            var entry=new JsonObject();entry.addProperty("path",path);entry.addProperty("sha256",JavaScriptProgram.hash(content));manifest.getAsJsonArray("jars").add(entry);
        }
        byte[] metadata=manifest.toString().getBytes(StandardCharsets.UTF_8);entries.put("runtime-manifest.json",metadata);
        return new Bundle(zip(entries),JavaScriptProgram.hash(metadata));
    }
    private static byte[] zip(Map<String,byte[]> entries) throws IOException {
        var bytes=new ByteArrayOutputStream();try(var out=new ZipOutputStream(bytes)){for(var entry:entries.entrySet()){out.putNextEntry(new ZipEntry(entry.getKey()));out.write(entry.getValue());out.closeEntry();}}return bytes.toByteArray();
    }
    private WorkerDistribution install(Path target,Bundle bundle) throws IOException{return WorkerBundleInstaller.install(target,new ByteArrayInputStream(bundle.bytes()),bundle.hash());}
    @Test void extractsTrustedRuntimeAndReusesOnlyVerifiedInstallation() throws Exception {
        var bundle=validBundle();var installed=install(root.resolve("world/private/scripts"),bundle);
        assertEquals(2,installed.jars().size());assertEquals(installed.root(),install(root.resolve("world/private/scripts"),bundle).root());
        try(var paths=Files.list(root.resolve("world/private/scripts"))){assertTrue(paths.noneMatch(p->p.getFileName().toString().startsWith(".install-")));}
    }
    @Test void tamperedInstallationIsNotDeletedOrSilentlyReplaced() throws Exception {
        var bundle=validBundle();var installed=install(root.resolve("runtime"),bundle);var jar=installed.jars().getFirst();Files.write(jar,new byte[]{9});
        assertThrows(IOException.class,()->install(root.resolve("runtime"),bundle));assertArrayEquals(new byte[]{9},Files.readAllBytes(jar));
    }
    @Test void redirectedAncestorCannotCreateSubdirectoriesOutsideRoot() throws Exception {
        Path outside=Files.createDirectory(root.resolve("outside")),link=root.resolve("redirect");
        try{Files.createSymbolicLink(link,outside);}catch(IOException|UnsupportedOperationException|SecurityException unavailable){assumeTrue(false,"Host cannot create a symbolic link: "+unavailable.getMessage());}
        var bundle=validBundle();assertThrows(IOException.class,()->install(link.resolve("must-not-exist/child"),bundle));
        assertFalse(Files.exists(outside.resolve("must-not-exist")));
    }
    @Test void invalidZipPathsAndCaseDuplicatesAreRejectedWithoutEscape() throws Exception {
        for(String name:List.of("../outside.txt","/absolute.txt","lib\\redirect.jar","C:/drive.txt","lib/../../outside.txt")){
            var bundle=new Bundle(zip(Map.of(name,new byte[]{1})),"0".repeat(64));assertThrows(IOException.class,()->install(root.resolve("runtime"),bundle));
        }
        var duplicate=new LinkedHashMap<String,byte[]>();duplicate.put("lib/A.jar",new byte[]{1});duplicate.put("lib/a.jar",new byte[]{1});
        assertThrows(IOException.class,()->install(root.resolve("runtime"),new Bundle(zip(duplicate),"0".repeat(64))));
        assertFalse(Files.exists(root.resolve("outside.txt")));
        try(var entries=Files.list(root.resolve("runtime"))){assertEquals(0,entries.count());}
    }
    @Test void untrustedManifestNeverLeavesACompletedInstallation() throws Exception {
        var bundle=validBundle();assertThrows(IOException.class,()->install(root.resolve("runtime"),new Bundle(bundle.bytes(),"0".repeat(64))));
        try(var entries=Files.list(root.resolve("runtime"))){assertEquals(0,entries.count());}
    }
    @Test void excessiveEntryCountIsRejected() throws Exception {
        var entries=new LinkedHashMap<String,byte[]>();for(int i=0;i<4097;i++)entries.put("empty"+i+"/",new byte[0]);
        var bundle=new Bundle(zip(entries),"0".repeat(64));assertThrows(IOException.class,()->install(root.resolve("runtime"),bundle));
        try(var remaining=Files.list(root.resolve("runtime"))){assertEquals(0,remaining.count());}
    }
}
