package com.reality.common.container;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.container.ConditionalContainerBranch;
import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.ContainerLocation;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.VariableReference;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Standard JSON-based atomic persistence for personal container definitions
 * and per-player inventory states.
 */
public class JsonPersonalContainerStorage implements PersonalContainerStorage {

    public static final int CURRENT_DATA_VERSION = 1;
    private static final String DEFINITIONS_FILE = "definitions.json";
    private static final String INVENTORIES_DIR = "inventories";

    private final Path baseDir;
    private final Path definitionsPath;
    private final Path inventoriesDir;
    private final Gson gson;

    public JsonPersonalContainerStorage(Path baseDir) {
        this.baseDir = Objects.requireNonNull(baseDir, "baseDir must not be null");
        this.definitionsPath = baseDir.resolve(DEFINITIONS_FILE);
        this.inventoriesDir = baseDir.resolve(INVENTORIES_DIR);
        this.gson = new GsonBuilder().setPrettyPrinting().create();
    }

    @Override
    public synchronized void saveDefinitions(Collection<PersonalContainerDefinition> definitions) throws IOException {
        Files.createDirectories(baseDir);

        JsonObject root = new JsonObject();
        root.addProperty("dataVersion", CURRENT_DATA_VERSION);
        JsonArray array = new JsonArray();

        for (PersonalContainerDefinition def : definitions) {
            JsonObject obj = new JsonObject();
            obj.addProperty("id", def.id().asString());
            obj.addProperty("personal", def.personal());
            obj.addProperty("slotCount", def.slotCount());
            obj.addProperty("title", def.title());
            if (def.location().isPresent()) {
                ContainerLocation loc = def.location().get();
                JsonObject locObj = new JsonObject();
                locObj.addProperty("dimension", loc.dimension());
                locObj.addProperty("x", loc.x());
                locObj.addProperty("y", loc.y());
                locObj.addProperty("z", loc.z());
                obj.add("location", locObj);
            }
            if (!def.branches().isEmpty()) {
                JsonArray bArray = new JsonArray();
                for (ConditionalContainerBranch branch : def.branches()) {
                    JsonObject bObj = new JsonObject();
                    bObj.addProperty("targetContainerId", branch.targetContainerId().asString());
                    bObj.addProperty("title", branch.title());
                    bObj.addProperty("slotCount", branch.slotCount());

                    if (branch.condition() instanceof ComparisonCondition cmp) {
                        JsonObject cObj = new JsonObject();
                        cObj.addProperty("variable", cmp.variable().asString());
                        cObj.addProperty("operator", cmp.operator().symbol());
                        cObj.addProperty("threshold", cmp.threshold());
                        bObj.add("comparison", cObj);
                    } else throw new IOException("Unsupported container condition; refusing lossy save");
                    bArray.add(bObj);
                }
                obj.add("branches", bArray);
            }
            array.add(obj);
        }
        root.add("definitions", array);

        writeAtomic(definitionsPath, root);
    }

    @Override
    public synchronized List<PersonalContainerDefinition> loadDefinitions() throws IOException {
        if (!Files.exists(definitionsPath)) {
            return new ArrayList<>();
        }

        List<PersonalContainerDefinition> result = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(definitionsPath, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("definitions") || !root.get("definitions").isJsonArray()) throw new IOException("Missing definitions array");
            if (root.has("dataVersion") && root.get("dataVersion").getAsInt() > CURRENT_DATA_VERSION) throw new IOException("Unsupported future data version");
            if (root.has("definitions") && root.get("definitions").isJsonArray()) {
                var ids = new java.util.HashSet<ContainerId>();
                JsonArray array = root.getAsJsonArray("definitions");
                for (JsonElement elem : array) {
                    if (!elem.isJsonObject()) throw new IOException("Invalid container definition entry");
                    JsonObject obj = elem.getAsJsonObject();
                    if (!obj.has("id")) throw new IOException("Missing container ID");
                    ContainerId id = ContainerId.parse(obj.get("id").getAsString());
                    if (!ids.add(id)) throw new IOException("Duplicate container ID: " + id);
                    boolean personal = !obj.has("personal") || obj.get("personal").getAsBoolean();
                    int slotCount = obj.has("slotCount") ? obj.get("slotCount").getAsInt() : PersonalContainerDefinition.DEFAULT_SLOT_COUNT;
                    String title = obj.has("title") ? obj.get("title").getAsString() : PersonalContainerDefinition.DEFAULT_TITLE;

                    ContainerLocation location = null;
                    if (obj.has("location") && obj.get("location").isJsonObject()) {
                        JsonObject locObj = obj.getAsJsonObject("location");
                        String dim = locObj.has("dimension") ? locObj.get("dimension").getAsString() : "minecraft:overworld";
                        int x = locObj.get("x").getAsInt();
                        int y = locObj.get("y").getAsInt();
                        int z = locObj.get("z").getAsInt();
                        location = ContainerLocation.of(dim, x, y, z);
                    }

                    List<ConditionalContainerBranch> branches = new ArrayList<>();
                    if (obj.has("branches") && obj.get("branches").isJsonArray()) {
                        for (JsonElement bElem : obj.getAsJsonArray("branches")) {
                            if (!bElem.isJsonObject()) throw new IOException("Invalid container branch");
                            JsonObject bObj = bElem.getAsJsonObject();
                            if (!bObj.has("targetContainerId")) throw new IOException("Missing branch target ID");
                            ContainerId targetId = ContainerId.parse(bObj.get("targetContainerId").getAsString());
                            String bTitle = bObj.has("title") ? bObj.get("title").getAsString() : title;
                            int bSlotCount = bObj.has("slotCount") ? bObj.get("slotCount").getAsInt() : slotCount;

                            if (bObj.has("comparison") && bObj.get("comparison").isJsonObject()) {
                                JsonObject cObj = bObj.getAsJsonObject("comparison");
                                String rawVar = cObj.get("variable").getAsString();
                                String rawOp = cObj.get("operator").getAsString();
                                double thresh = cObj.get("threshold").getAsDouble();

                                VariableReference reference = rawVar.contains("@") ? VariableReference.parse(rawVar)
                                        : VariableReference.player(VariableId.parse(rawVar));
                                ComparisonOperator op = ComparisonOperator.fromSymbol(rawOp);
                                ComparisonCondition condition = new ComparisonCondition(
                                        reference,
                                        op,
                                        thresh
                                );
                                branches.add(ConditionalContainerBranch.of(condition, targetId, bTitle, bSlotCount));
                            } else throw new IOException("Missing branch condition");
                        }
                    }

                    result.add(PersonalContainerDefinition.builder(id)
                            .personal(personal)
                            .slotCount(slotCount)
                            .title(title)
                            .location(location)
                            .branches(branches)
                            .build());
                }
            }
        } catch (Exception e) {
            throw new IOException("Failed to parse container definitions: " + definitionsPath, e);
        }
        return result;
    }

    @Override
    public synchronized void savePlayerInventory(PersonalInventoryState state) throws IOException {
        Objects.requireNonNull(state, "state must not be null");
        Path containerDir = getContainerDir(state.getContainerId());
        Files.createDirectories(containerDir);

        Path playerFile = containerDir.resolve(state.getPlayerId().toString() + ".json");
        // Legacy flattened paths can alias (a:b_c versus a_b:c). Never overwrite a different identity.
        if (Files.exists(playerFile)) loadPlayerInventory(state.getContainerId(), state.getPlayerId(), -1);

        JsonObject root = new JsonObject();
        root.addProperty("dataVersion", CURRENT_DATA_VERSION);
        root.addProperty("containerId", state.getContainerId().asString());
        root.addProperty("playerId", state.getPlayerId().toString());
        root.addProperty("slotCount", state.getSlotCount());
        root.addProperty("lastModified", state.getLastModified());

        JsonArray itemsArray = new JsonArray();
        for (Map.Entry<Integer, ContainerItem> entry : state.getItems().entrySet()) {
            ContainerItem item = entry.getValue();
            JsonObject itemObj = new JsonObject();
            itemObj.addProperty("slot", item.slot());
            itemObj.addProperty("itemId", item.itemId());
            itemObj.addProperty("count", item.count());
            item.getCustomData().ifPresent(data -> itemObj.addProperty("customData", data));
            itemsArray.add(itemObj);
        }
        root.add("items", itemsArray);

        writeAtomic(playerFile, root);
    }

    @Override
    public synchronized Optional<PersonalInventoryState> loadPlayerInventory(ContainerId containerId, UUID playerId, int slotCount) throws IOException {
        Objects.requireNonNull(containerId, "containerId must not be null");
        Objects.requireNonNull(playerId, "playerId must not be null");

        Path playerFile = getContainerDir(containerId).resolve(playerId.toString() + ".json");
        if (!Files.exists(playerFile)) {
            return Optional.empty();
        }

        try (BufferedReader reader = Files.newBufferedReader(playerFile, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            int fileSlotCount = root.has("slotCount") ? root.get("slotCount").getAsInt() : slotCount;
            if (!root.has("items") || !root.get("items").isJsonArray()) throw new IOException("Missing inventory items array");
            if (root.has("dataVersion") && root.get("dataVersion").getAsInt() > CURRENT_DATA_VERSION) throw new IOException("Unsupported future inventory version");
            int actualSlotCount = slotCount > 0 ? slotCount : fileSlotCount;
            if (root.has("containerId") && !containerId.asString().equals(root.get("containerId").getAsString()))
                throw new IOException("Container identity mismatch; refusing aliased inventory");
            if (root.has("playerId") && !playerId.toString().equals(root.get("playerId").getAsString()))
                throw new IOException("Player identity mismatch");
            if (actualSlotCount <= 0 || actualSlotCount > 1024) throw new IOException("Invalid inventory size");
            long lastModified = root.has("lastModified") ? root.get("lastModified").getAsLong() : System.currentTimeMillis();

            Map<Integer, ContainerItem> items = new HashMap<>();
            if (root.has("items") && root.get("items").isJsonArray()) {
                JsonArray itemsArray = root.getAsJsonArray("items");
                for (JsonElement elem : itemsArray) {
                    if (!elem.isJsonObject()) throw new IOException("Malformed inventory entry");
                    JsonObject itemObj = elem.getAsJsonObject();
                    int slot = itemObj.get("slot").getAsInt();
                    String itemId = itemObj.get("itemId").getAsString();
                    int count = itemObj.get("count").getAsInt();
                    String customData = itemObj.has("customData") ? itemObj.get("customData").getAsString() : null;

                    if (slot < 0 || slot >= actualSlotCount || count <= 0 || items.containsKey(slot))
                        throw new IOException("Invalid or occupied out-of-range slot; refusing data loss: " + slot);
                    items.put(slot, ContainerItem.of(slot, itemId, count, customData));
                }
            }

            return Optional.of(new PersonalInventoryState(containerId, playerId, actualSlotCount, items, lastModified));
        } catch (Exception e) {
            throw new IOException("Failed to parse player inventory file: " + playerFile, e);
        }
    }

    @Override
    public synchronized boolean deletePlayerInventory(ContainerId containerId, UUID playerId) throws IOException {
        Path playerFile = getContainerDir(containerId).resolve(playerId.toString() + ".json");
        if (Files.exists(playerFile)) loadPlayerInventory(containerId,playerId,-1);
        return Files.deleteIfExists(playerFile);
    }

    @Override
    public synchronized List<PersonalInventoryState> loadAllInventories(ContainerId containerId) throws IOException {
        Path containerDir = getContainerDir(containerId);
        if (!Files.exists(containerDir) || !Files.isDirectory(containerDir)) {
            return new ArrayList<>();
        }

        List<PersonalInventoryState> list = new ArrayList<>();
        try (var stream = Files.list(containerDir)) {
            for (Path file : stream.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                String fileName = file.getFileName().toString();
                String uuidStr = fileName.substring(0, fileName.length() - 5);
                try {
                    UUID playerId = UUID.fromString(uuidStr);
                    loadPlayerInventory(containerId, playerId, -1)
                            .ifPresent(list::add);
                } catch (IllegalArgumentException ignored) {
                    // Not a valid UUID file
                }
            }
        }
        return list;
    }

    @Override
    public synchronized void deleteContainer(ContainerId containerId) throws IOException {
        Path containerDir = getContainerDir(containerId);
        if (Files.exists(containerDir)) {
            if (Files.isSymbolicLink(containerDir)) throw new IOException("Refusing linked container directory");
            List<Path> files;
            try (var stream = Files.list(containerDir)) { files = stream.toList(); }
            // Validate the complete deletion set before deleting any file. Legacy flat names can alias.
            for (Path path : files) {
                if (!Files.isRegularFile(path) || Files.isSymbolicLink(path)) throw new IOException("Unexpected container entry: " + path);
                String name = path.getFileName().toString();
                try {
                    if (!name.endsWith(".json")) throw new IllegalArgumentException("Not an inventory");
                    UUID player = UUID.fromString(name.substring(0,name.length()-5));
                    loadPlayerInventory(containerId,player,-1);
                } catch (IllegalArgumentException invalid) { throw new IOException("Unknown file in container directory; deletion refused",invalid); }
            }
            for (Path path : files) Files.delete(path);
            Files.delete(containerDir);
        }
    }

    private Path getContainerDir(ContainerId containerId) {
        String safeName = containerId.namespace() + "_" + containerId.path().replace('/', '_');
        return inventoriesDir.resolve(safeName);
    }

    private void writeAtomic(Path target, JsonObject json) throws IOException {
        com.reality.common.storage.SafeFileWriter.writeUtf8(baseDir, target, gson.toJson(json));
    }
}
