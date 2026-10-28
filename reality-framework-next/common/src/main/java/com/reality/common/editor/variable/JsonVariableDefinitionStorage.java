package com.reality.common.editor.variable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.id.VariableId;
import com.reality.core.path.RealityPathService;
import com.reality.core.validation.ValidationResult;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Stores the authoritative variable-definition catalog at exactly
 * {@code world/reality/data/variable-definitions.json}. This is deliberately
 * separate from per-player values, and is never available to client code for
 * direct mutation.
 */
public final class JsonVariableDefinitionStorage {

    public static final String FILE_NAME = "variable-definitions.json";
    public static final int FORMAT_VERSION = 3;
    public static final int MAX_DEFINITIONS = 1_024;
    public static final int MAX_ID_LENGTH = 128;
    public static final int MAX_DISPLAY_NAME_LENGTH = 128;
    public static final int MAX_DESCRIPTION_LENGTH = 512;

    private final Path dataDir;
    private final Path catalogPath;
    private final RealityPathService pathService;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public JsonVariableDefinitionStorage(Path dataDir, RealityPathService pathService) {
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir must not be null").toAbsolutePath().normalize();
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
        this.catalogPath = this.dataDir.resolve(FILE_NAME).normalize();
        this.pathService.validatePathSafety(catalogPath, this.dataDir, null);
        if (!catalogPath.getParent().equals(this.dataDir)) {
            throw new SecurityException("Variable definition catalog must be a direct child of the world data directory");
        }
    }

    /** Returns an empty collection when this world has no creator catalog yet. */
    public List<VariableDefinition> load() throws VariableDefinitionStorageException {
        if (!Files.exists(catalogPath)) {
            return List.of();
        }

        try (BufferedReader reader = Files.newBufferedReader(catalogPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Catalog root must be a JSON object");
            }
            return readDefinitions(parsed.getAsJsonObject());
        } catch (VariableDefinitionStorageException exception) {
            throw exception;
        } catch (Exception exception) {
            throw corruptedCatalog(exception);
        }
    }

    /**
     * Atomically replaces the catalog. The caller supplies the whole desired
     * catalog so it can persist first and only then mutate the live registry.
     */
    public void save(Collection<VariableDefinition> definitions) throws VariableDefinitionStorageException {
        Objects.requireNonNull(definitions, "definitions must not be null");
        List<VariableDefinition> ordered = validateAndOrder(definitions);
        Path temporaryPath = dataDir.resolve(FILE_NAME + ".tmp").normalize();
        pathService.validatePathSafety(temporaryPath, dataDir, null);

        try {
            pathService.validatePathSafety(catalogPath, dataDir, null);
            if (Files.exists(catalogPath)) {
                JsonObject existing = JsonParser.parseString(Files.readString(catalogPath)).getAsJsonObject();
                if (requireNonNegativeInteger(existing,"formatVersion")==1) {
                    Path backup = dataDir.resolve(FILE_NAME+".v1-backup");
                    pathService.validatePathSafety(backup,dataDir,null);
                    if (!Files.exists(backup)) Files.copy(catalogPath,backup);
                }
            }
            Files.createDirectories(dataDir);
            JsonObject root = new JsonObject();
            root.addProperty("formatVersion", FORMAT_VERSION);
            JsonArray entries = new JsonArray();
            for (VariableDefinition definition : ordered) {
                JsonObject entry = new JsonObject();
                entry.addProperty("id", definition.id().toString());
                entry.addProperty("displayName", definition.displayName());
                entry.addProperty("type", definition.type().name());
                entry.addProperty("min", definition.min());
                entry.addProperty("max", definition.max());
                entry.addProperty("defaultValue", definition.defaultValue());
                entry.addProperty("description", definition.description());
                entry.addProperty("domain", definition.domain().name());
                entry.addProperty("minimumEnabled", definition.minimumEnabled());
                entry.addProperty("maximumEnabled", definition.maximumEnabled());
                entry.addProperty("playerVisible", definition.playerVisible());
                entries.add(entry);
            }
            root.add("definitions", entries);

            try (BufferedWriter writer = Files.newBufferedWriter(temporaryPath, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                gson.toJson(root, writer);
            }

            try {
                Files.move(temporaryPath, catalogPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporaryPath, catalogPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new VariableDefinitionStorageException("Failed to save variable definition catalog at '" + catalogPath + "'", exception);
        } finally {
            try {
                Files.deleteIfExists(temporaryPath);
            } catch (IOException ignored) {
                // A future save will safely replace an abandoned temporary file.
            }
        }
    }

    public Path getCatalogPath() {
        return catalogPath;
    }

    private List<VariableDefinition> readDefinitions(JsonObject root) throws VariableDefinitionStorageException {
        int version = requireNonNegativeInteger(root, "formatVersion");
        if (version != 1 && version != 2 && version != FORMAT_VERSION) {
            throw new VariableDefinitionStorageException("Unsupported variable definition catalog format " + version
                    + " at '" + catalogPath + "' (supported: " + FORMAT_VERSION + ")");
        }
        if (!root.has("definitions") || !root.get("definitions").isJsonArray()) {
            throw new IllegalArgumentException("Catalog definitions must be an array");
        }

        JsonArray entries = root.getAsJsonArray("definitions");
        if (entries.size() > MAX_DEFINITIONS) {
            throw new IllegalArgumentException("Catalog contains more than " + MAX_DEFINITIONS + " definitions");
        }

        List<VariableDefinition> definitions = new ArrayList<>(entries.size());
        Set<VariableId> ids = new HashSet<>();
        for (JsonElement element : entries) {
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("Each catalog definition must be a JSON object");
            }
            JsonObject entry = element.getAsJsonObject();
            VariableDefinition definition = new VariableDefinition(
                    VariableId.parse(requireString(entry, "id", MAX_ID_LENGTH)),
                    requireString(entry, "displayName", MAX_DISPLAY_NAME_LENGTH),
                    VariableType.valueOf(requireString(entry, "type", 16)),
                    requireFiniteNumber(entry, "min"),
                    requireFiniteNumber(entry, "max"),
                    requireFiniteNumber(entry, "defaultValue"),
                    requireString(entry, "description", MAX_DESCRIPTION_LENGTH),
                    version == 1 ? com.reality.core.variable.VariableDomain.LEGACY
                            : com.reality.core.variable.VariableDomain.valueOf(requireString(entry,"domain",32)),
                    version == 1 || requireBoolean(entry,"minimumEnabled"),
                    version == 1 || requireBoolean(entry,"maximumEnabled"),
                    version < 3 || requireBoolean(entry,"playerVisible")
            );
            validateDefinition(definition);
            if (!ids.add(definition.id())) {
                throw new IllegalArgumentException("Duplicate variable definition ID: " + definition.id());
            }
            definitions.add(definition);
        }
        definitions.sort(Comparator.comparing(definition -> definition.id().toString()));
        return List.copyOf(definitions);
    }

    private static List<VariableDefinition> validateAndOrder(Collection<VariableDefinition> definitions)
            throws VariableDefinitionStorageException {
        if (definitions.size() > MAX_DEFINITIONS) {
            throw new VariableDefinitionStorageException("Cannot save more than " + MAX_DEFINITIONS + " variable definitions");
        }
        List<VariableDefinition> ordered = new ArrayList<>(definitions.size());
        Set<VariableId> ids = new HashSet<>();
        for (VariableDefinition definition : definitions) {
            Objects.requireNonNull(definition, "definition must not be null");
            validateDefinition(definition);
            if (!ids.add(definition.id())) {
                throw new VariableDefinitionStorageException("Cannot save duplicate variable definition ID: " + definition.id());
            }
            ordered.add(definition);
        }
        ordered.sort(Comparator.comparing(definition -> definition.id().toString()));
        return ordered;
    }

    private static void validateDefinition(VariableDefinition definition) throws VariableDefinitionStorageException {
        if (definition.id().toString().length() > MAX_ID_LENGTH
                || definition.displayName().length() > MAX_DISPLAY_NAME_LENGTH
                || definition.description().length() > MAX_DESCRIPTION_LENGTH) {
            throw new VariableDefinitionStorageException("Variable definition text exceeds catalog safety limits: " + definition.id());
        }
        ValidationResult validation = new VariableEditorService().validateDefinition(definition);
        if (!validation.isValid()) {
            throw new VariableDefinitionStorageException("Invalid variable definition '" + definition.id() + "': "
                    + String.join("; ", validation.errors()));
        }
    }

    private VariableDefinitionStorageException.CorruptedCatalogException corruptedCatalog(Throwable cause) {
        Path backupPath = null;
        try {
            backupPath = catalogPath.resolveSibling(FILE_NAME + ".corrupted-" + System.currentTimeMillis());
            Files.copy(catalogPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            backupPath = null;
        }
        return new VariableDefinitionStorageException.CorruptedCatalogException(catalogPath, backupPath, cause);
    }

    private static int requireNonNegativeInteger(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.getAsJsonPrimitive(key).isNumber()) {
            throw new IllegalArgumentException(key + " must be a JSON number");
        }
        double value = object.get(key).getAsDouble();
        if (!Double.isFinite(value) || value < 0 || value > Integer.MAX_VALUE || value != Math.rint(value)) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        return (int) value;
    }

    private static String requireString(JsonObject object, String key, int maxLength) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.getAsJsonPrimitive(key).isString()) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        String value = object.get(key).getAsString();
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(key + " exceeds " + maxLength + " characters");
        }
        return value;
    }

    private static double requireFiniteNumber(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.getAsJsonPrimitive(key).isNumber()) {
            throw new IllegalArgumentException(key + " must be a JSON number");
        }
        double value = object.get(key).getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be finite");
        }
        return value;
    }

    private static boolean requireBoolean(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isBoolean())
            throw new IllegalArgumentException(key + " must be boolean");
        return object.get(key).getAsBoolean();
    }
}
