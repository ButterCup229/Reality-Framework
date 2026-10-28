package com.reality.common.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.path.RealityPathService;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * Authoritative file storage for world-scoped variable holders (e.g. corruption, world phase).
 * Stored at world/reality/data/world_variables.json.
 */
public class JsonWorldVariableStorage {

    public static final String FILE_NAME = "world_variables.json";
    public static final int CURRENT_DATA_VERSION = 1;

    private final Path storageDir;
    private final Path targetPath;
    private final RealityPathService pathService;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public JsonWorldVariableStorage(Path storageDir) {
        this(storageDir, new com.reality.common.path.DefaultRealityPathService());
    }

    public JsonWorldVariableStorage(Path storageDir, RealityPathService pathService) {
        this.storageDir = Objects.requireNonNull(storageDir, "storageDir must not be null").toAbsolutePath().normalize();
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
        this.targetPath = this.storageDir.resolve(FILE_NAME).normalize();
        this.pathService.validatePathSafety(targetPath, this.storageDir, null);
    }

    public void save(VariableHolder worldHolder) throws IOException {
        Objects.requireNonNull(worldHolder, "worldHolder must not be null");

        JsonObject root = new JsonObject();
        root.addProperty("dataVersion", CURRENT_DATA_VERSION);
        root.addProperty("holderId", worldHolder.holderId());
        root.addProperty("savedTimestamp", System.currentTimeMillis());

        JsonObject varsObj = new JsonObject();
        for (Map.Entry<VariableId, Double> entry : worldHolder.snapshot().entrySet()) {
            varsObj.addProperty(entry.getKey().asString(), entry.getValue());
        }
        root.add("variables", varsObj);
        com.reality.common.storage.TemporaryModifierJson.write(root,worldHolder.modifiers());
        var sources=new JsonObject();worldHolder.grantSources().forEach((id,source)->sources.addProperty(id.toString(),source));root.add("grantSources",sources);

        atomicWrite(targetPath, root);
    }

    public void load(VariableHolder worldHolder) throws IOException {
        Objects.requireNonNull(worldHolder, "worldHolder must not be null");
        if (!Files.exists(targetPath)) {
            return;
        }

        pathService.validatePathSafety(targetPath, storageDir, null);
        try (var ignoredChanges=com.reality.core.holder.VariableChangeJournal.batch();BufferedReader reader = Files.newBufferedReader(targetPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("World variables root must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            var statuses=com.reality.common.storage.TemporaryModifierJson.read(root);
            if (root.has("dataVersion")) {
                int ver = root.get("dataVersion").getAsInt();
                if (ver > CURRENT_DATA_VERSION) {
                    throw new IllegalArgumentException("Unsupported world variables dataVersion: " + ver);
                }
            }

            if(root.has("grantSources"))for(var entry:root.getAsJsonObject("grantSources").entrySet()){
                String source=entry.getValue().getAsString();var id=VariableId.parse(entry.getKey());
                if(source.isBlank()||source.length()>256||!root.has("variables")||!root.getAsJsonObject("variables").has(id.toString()))throw new IllegalArgumentException("Invalid temporary world binding");
            }
            if (root.has("variables")) {
                JsonObject varsObj = root.getAsJsonObject("variables");
                for (String key : varsObj.keySet()) {
                    try {
                        VariableId id = VariableId.parse(key);
                        double val = varsObj.get(key).getAsDouble();
                        if (Double.isFinite(val)) {
                            worldHolder.set(id, val);
                        }
                    } catch (Exception ignored) {}
                }
            }
            if(root.has("grantSources"))for(var entry:root.getAsJsonObject("grantSources").entrySet())worldHolder.grantSource(VariableId.parse(entry.getKey()),entry.getValue().getAsString());
            worldHolder.modifiers(statuses);
        }
    }

    private void atomicWrite(Path file, JsonObject content) throws IOException {
        com.reality.common.storage.SafeFileWriter.writeUtf8(storageDir, file, gson.toJson(content), pathService);
    }

    public Path getTargetPath() {
        return targetPath;
    }
}
