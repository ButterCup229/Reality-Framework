package com.reality.common.script.javascript;

import com.reality.common.resource.ContentHash;
import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** A distribution pinned by a manifest digest supplied by trusted application packaging, not by the editor. */
public final class WorkerDistribution {
    public static final String MAIN_CLASS = "com.reality.scriptworker.WorkerMain";
    private final Path root; private final String manifestHash; private final List<Path> jars;
    private final Path externalEngine;
    private final String externalHash;

    private WorkerDistribution(Path root, String hash, List<Path> jars, Path externalEngine, String externalHash) {
        this.root = root;
        this.manifestHash = hash;
        this.jars = List.copyOf(jars);
        this.externalEngine = externalEngine;
        this.externalHash = externalHash;
    }

    /** Only NeoForge supplies this file. Card content cannot specify a classpath. */
    public WorkerDistribution withExternalEngine(Path installedMod) throws IOException {
        Path engine = installedMod.toRealPath();
        if (!Files.isRegularFile(engine)) throw new IOException("Rhino Mod JAR required");
        var classpath = new ArrayList<>(jars);
        classpath.add(engine);
        return new WorkerDistribution(root, manifestHash, classpath, engine, hashFile(engine));
    }

    public Path root() { return root; }
    public String manifestHash() { return manifestHash; }
    public List<Path> jars() { return jars; }
    public String classpath() { return String.join(File.pathSeparator, jars.stream().map(Path::toString).toList()); }
    public void verify() throws IOException { load(root, manifestHash); if (externalEngine != null && !externalHash.equals(hashFile(externalEngine))) throw new IOException("Installed Rhino changed"); }

    public static WorkerDistribution load(Path directory, String trustedManifestHash) throws IOException {
        if (trustedManifestHash == null || !trustedManifestHash.matches("[0-9a-f]{64}")) throw new IOException("TRUSTED_MANIFEST_HASH_REQUIRED");
        Path root = directory.toRealPath(); Path manifest = root.resolve("runtime-manifest.json");
        if (Files.isSymbolicLink(manifest) || Files.size(manifest) > 65536) throw new IOException("INVALID_RUNTIME_MANIFEST");
        byte[] bytes = Files.readAllBytes(manifest);
        if (!JavaScriptProgram.hash(bytes).equals(trustedManifestHash)) throw new IOException("RUNTIME_MANIFEST_HASH_MISMATCH");
        try {
            JsonObject json = JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            JavaScriptProtocol.exact(json, "format", "protocol", "apiVersion", "sourceVersion", "engineVersion", "mainClass", "jars");
            if (JavaScriptProtocol.integer(json, "format") != 1 || JavaScriptProtocol.integer(json, "protocol") != JavaScriptProtocol.VERSION
                    || JavaScriptProtocol.integer(json, "sourceVersion") != JavaScriptProgram.SOURCE_VERSION
                    || !JavaScriptProgram.API_VERSION.equals(JavaScriptProtocol.text(json.get("apiVersion"), 32))
                    || !"kubejs-rhino-2101".equals(JavaScriptProtocol.text(json.get("engineVersion"), 32))
                    || !MAIN_CLASS.equals(JavaScriptProtocol.text(json.get("mainClass"), 128))) throw new IOException("UNSUPPORTED_RUNTIME_MANIFEST");
            JsonArray entries = json.getAsJsonArray("jars");
            if (entries.size() < 2 || entries.size() > 32) throw new IOException("RUNTIME_JAR_COUNT");
            var paths = new ArrayList<Path>(); var names = new HashSet<String>(); long totalBytes = 0;
            for (var element : entries) {
                JsonObject entry = element.getAsJsonObject(); JavaScriptProtocol.exact(entry, "path", "sha256");
                String name = JavaScriptProtocol.text(entry.get("path"), 192); String hash = JavaScriptProtocol.text(entry.get("sha256"), 64);
                if (!name.matches("lib/[A-Za-z0-9_.-]+\\.jar") || !hash.matches("[0-9a-f]{64}") || !names.add(name)) throw new IOException("INVALID_RUNTIME_ENTRY");
                Path lexical = root.resolve(name); Path jar = lexical.toRealPath();
                if (Files.isSymbolicLink(lexical) || !jar.startsWith(root) || !Files.isRegularFile(jar)) throw new IOException("RUNTIME_PATH_ESCAPE");
                totalBytes += Files.size(jar); if (totalBytes > 256L * 1024 * 1024) throw new IOException("RUNTIME_SIZE_LIMIT");
                if (!hash.equals(hashFile(jar))) throw new IOException("RUNTIME_JAR_HASH_MISMATCH: " + name);
                paths.add(jar);
            }
            return new WorkerDistribution(root, trustedManifestHash, paths, null, null);
        } catch (RuntimeException invalid) { throw new IOException("INVALID_RUNTIME_MANIFEST", invalid); }
    }
    private static String hashFile(Path file) throws IOException {
        return ContentHash.sha256File(file);
    }
}
