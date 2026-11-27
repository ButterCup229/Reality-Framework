package com.reality.common.script.javascript;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkerDistributionTest {
    @TempDir Path root;
    private JsonObject manifest() throws Exception {
        Files.createDirectories(root.resolve("lib"));Files.write(root.resolve("lib/a.jar"),new byte[]{1});Files.write(root.resolve("lib/b.jar"),new byte[]{2});
        var json=JsonParser.parseString("{\"format\":1,\"protocol\":2,\"sourceVersion\":1,\"apiVersion\":\"reality-js-1\",\"engineVersion\":\"kubejs-rhino-2101\",\"mainClass\":\"com.reality.scriptworker.WorkerMain\",\"jars\":[]}").getAsJsonObject();
        for(String name:new String[]{"a","b"}){var entry=new JsonObject();entry.addProperty("path","lib/"+name+".jar");entry.addProperty("sha256",JavaScriptProgram.hash(Files.readAllBytes(root.resolve("lib/"+name+".jar"))));json.getAsJsonArray("jars").add(entry);}return json;
    }
    private String save(JsonObject json) throws Exception {var bytes=json.toString().getBytes(StandardCharsets.UTF_8);Files.write(root.resolve("runtime-manifest.json"),bytes);return JavaScriptProgram.hash(bytes);}
    @Test void validPinnedDistributionAndEveryReverification() throws Exception {
        var distribution=WorkerDistribution.load(root,save(manifest()));assertEquals(2,distribution.jars().size());distribution.verify();
        Files.write(root.resolve("lib/a.jar"),new byte[]{9});assertThrows(IOException.class,distribution::verify);
    }
    @Test void manifestHashComesFromTrustedCaller() throws Exception {
        save(manifest());assertThrows(IOException.class,()->WorkerDistribution.load(root,null));assertThrows(IOException.class,()->WorkerDistribution.load(root,"0".repeat(64)));
    }
    @Test void traversalCannotBecomeAClasspathEntry() throws Exception {
        var manifest=manifest();manifest.getAsJsonArray("jars").get(0).getAsJsonObject().addProperty("path","lib/../a.jar");var hash=save(manifest);
        assertThrows(IOException.class,()->WorkerDistribution.load(root,hash));
    }
    @Test void duplicatesAndUnknownMetadataAreRejected() throws Exception {
        var manifest=manifest();manifest.getAsJsonArray("jars").add(manifest.getAsJsonArray("jars").get(0));var hash=save(manifest);
        assertThrows(IOException.class,()->WorkerDistribution.load(root,hash));
        var other=manifest();other.addProperty("unknown",true);var otherHash=save(other);assertThrows(IOException.class,()->WorkerDistribution.load(root,otherHash));
    }
    @Test void cannotReplaceHelperEntrypoint() throws Exception {
        var manifest=manifest();manifest.addProperty("mainClass","arbitrary.Main");var hash=save(manifest);assertThrows(IOException.class,()->WorkerDistribution.load(root,hash));
    }
}
