package com.reality.common.realityobject;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.rule.condition.ConditionJsonCodec;
import com.reality.core.realityobject.CollisionDescriptor;
import com.reality.core.realityobject.CollisionType;
import com.reality.core.realityobject.InteractionCapability;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.StateScope;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.condition.Condition;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Standard JSON persistence implementation for Reality Object definitions.
 * Provides atomic file writes and lossless round-trip serialization.
 */
public class JsonRealityObjectStorage implements RealityObjectStorage {

    public static final int CURRENT_DATA_VERSION = 1;
    private static final String DEFINITIONS_FILE = "definitions.json";

    private final Path baseDir;
    private final Path definitionsPath;
    private final Gson gson;

    public JsonRealityObjectStorage(Path baseDir) {
        this.baseDir = Objects.requireNonNull(baseDir, "baseDir must not be null");
        this.definitionsPath = baseDir.resolve(DEFINITIONS_FILE);
        this.gson = new GsonBuilder().setPrettyPrinting().create();
    }

    @Override
    public synchronized void saveObjects(Collection<RealityObjectDefinition> objects) throws IOException {
        Files.createDirectories(baseDir);

        JsonObject root = new JsonObject();
        root.addProperty("dataVersion", CURRENT_DATA_VERSION);
        JsonArray array = new JsonArray();

        for (RealityObjectDefinition def : objects) {
            array.add(serializeObject(def));
        }
        root.add("objects", array);

        writeAtomic(definitionsPath, root);
    }

    @Override
    public synchronized List<RealityObjectDefinition> loadObjects() throws IOException {
        if (!Files.exists(definitionsPath)) {
            return new ArrayList<>();
        }

        List<RealityObjectDefinition> result = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(definitionsPath, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.has("dataVersion") || root.get("dataVersion").getAsInt() != CURRENT_DATA_VERSION
                    || !root.has("objects") || !root.get("objects").isJsonArray()) {
                throw new IOException("Unsupported or incomplete reality object document");
            }
            java.util.Set<RealityObjectId> ids = new java.util.HashSet<>();
            if (root.has("objects") && root.get("objects").isJsonArray()) {
                JsonArray array = root.getAsJsonArray("objects");
                for (JsonElement elem : array) {
                    RealityObjectDefinition definition = deserializeObject(elem.getAsJsonObject());
                    if (!ids.add(definition.id())) throw new IOException("Duplicate object ID: " + definition.id());
                    result.add(definition);
                }
            }
        } catch (Exception e) {
            throw new IOException("Failed to parse reality object definitions: " + definitionsPath, e);
        }
        return result;
    }

    public JsonObject serializeObject(RealityObjectDefinition def) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", def.id().asString());
        obj.addProperty("dimension", def.dimension());

        // Position
        JsonObject posObj = new JsonObject();
        posObj.addProperty("x", def.position().x());
        posObj.addProperty("y", def.position().y());
        posObj.addProperty("z", def.position().z());
        obj.add("position", posObj);

        // Rotation
        JsonObject rotObj = new JsonObject();
        rotObj.addProperty("x", def.rotation().x());
        rotObj.addProperty("y", def.rotation().y());
        rotObj.addProperty("z", def.rotation().z());
        obj.add("rotation", rotObj);

        // Scale
        JsonObject scaleObj = new JsonObject();
        scaleObj.addProperty("x", def.scale().x());
        scaleObj.addProperty("y", def.scale().y());
        scaleObj.addProperty("z", def.scale().z());
        obj.add("scale", scaleObj);

        // Local bounds
        JsonObject boundsObj = new JsonObject();
        boundsObj.addProperty("minX", def.localBounds().minX());
        boundsObj.addProperty("minY", def.localBounds().minY());
        boundsObj.addProperty("minZ", def.localBounds().minZ());
        boundsObj.addProperty("maxX", def.localBounds().maxX());
        boundsObj.addProperty("maxY", def.localBounds().maxY());
        boundsObj.addProperty("maxZ", def.localBounds().maxZ());
        obj.add("localBounds", boundsObj);

        obj.addProperty("renderDefinitionRef", def.renderDefinitionRef());
        obj.addProperty("stateScope", def.stateScope().name());

        // Condition
        if (def.activationCondition().isPresent()) {
            obj.add("activationCondition", ConditionJsonCodec.serialize(def.activationCondition().get()));
        }

        // Collision
        JsonObject colObj = new JsonObject();
        colObj.addProperty("type", def.collisionDescriptor().type().name());
        if (def.collisionDescriptor().customBox().isPresent()) {
            SpatialBounds cb = def.collisionDescriptor().customBox().get();
            JsonObject cbObj = new JsonObject();
            cbObj.addProperty("minX", cb.minX());
            cbObj.addProperty("minY", cb.minY());
            cbObj.addProperty("minZ", cb.minZ());
            cbObj.addProperty("maxX", cb.maxX());
            cbObj.addProperty("maxY", cb.maxY());
            cbObj.addProperty("maxZ", cb.maxZ());
            colObj.add("customBox", cbObj);
        }
        obj.add("collisionDescriptor", colObj);

        // Interaction capability
        JsonObject intObj = new JsonObject();
        intObj.addProperty("canInteract", def.interactionCapability().canInteract());
        intObj.addProperty("interactionType", def.interactionCapability().interactionType());
        JsonArray actions = new JsonArray();
        def.interactionCapability().onInteractActions().forEach(action ->
                actions.add(com.reality.common.realityitem.JsonRealityItemStore.serializeAction(action)));
        intObj.add("actions", actions);
        obj.add("interactionCapability", intObj);

        // Range policy
        JsonObject rangeObj = new JsonObject();
        rangeObj.addProperty("syncRange", def.rangePolicy().syncRange());
        rangeObj.addProperty("renderRange", def.rangePolicy().renderRange());
        rangeObj.addProperty("collisionRange", def.rangePolicy().collisionRange());
        rangeObj.addProperty("interactionRange", def.rangePolicy().interactionRange());
        rangeObj.addProperty("simulationRange", def.rangePolicy().simulationRange());
        obj.add("rangePolicy", rangeObj);

        // Properties
        if (!def.properties().isEmpty()) {
            JsonObject propsObj = new JsonObject();
            for (Map.Entry<String, String> entry : def.properties().entrySet()) {
                propsObj.addProperty(entry.getKey(), entry.getValue());
            }
            obj.add("properties", propsObj);
        }

        return obj;
    }

    public RealityObjectDefinition deserializeObject(JsonObject obj) {
        RealityObjectId id = RealityObjectId.parse(obj.get("id").getAsString());
        String dimension = obj.get("dimension").getAsString();

        JsonObject posObj = obj.getAsJsonObject("position");
        Vector3d position = new Vector3d(
                posObj.get("x").getAsDouble(),
                posObj.get("y").getAsDouble(),
                posObj.get("z").getAsDouble()
        );

        RealityObjectDefinition.Builder builder = RealityObjectDefinition.builder(id, dimension, position);

        if (obj.has("rotation") && obj.get("rotation").isJsonObject()) {
            JsonObject rotObj = obj.getAsJsonObject("rotation");
            builder.rotation(new Vector3d(
                    rotObj.get("x").getAsDouble(),
                    rotObj.get("y").getAsDouble(),
                    rotObj.get("z").getAsDouble()
            ));
        }

        if (obj.has("scale") && obj.get("scale").isJsonObject()) {
            JsonObject scaleObj = obj.getAsJsonObject("scale");
            builder.scale(new Vector3d(
                    scaleObj.get("x").getAsDouble(),
                    scaleObj.get("y").getAsDouble(),
                    scaleObj.get("z").getAsDouble()
            ));
        }

        if (obj.has("localBounds") && obj.get("localBounds").isJsonObject()) {
            JsonObject boundsObj = obj.getAsJsonObject("localBounds");
            builder.localBounds(SpatialBounds.of(
                    boundsObj.get("minX").getAsDouble(),
                    boundsObj.get("minY").getAsDouble(),
                    boundsObj.get("minZ").getAsDouble(),
                    boundsObj.get("maxX").getAsDouble(),
                    boundsObj.get("maxY").getAsDouble(),
                    boundsObj.get("maxZ").getAsDouble()
            ));
        }

        if (obj.has("renderDefinitionRef")) {
            builder.renderDefinitionRef(obj.get("renderDefinitionRef").getAsString());
        }

        if (obj.has("stateScope")) {
            builder.stateScope(StateScope.valueOf(obj.get("stateScope").getAsString()));
        }

        if (obj.has("activationCondition") && obj.get("activationCondition").isJsonObject()) {
            Condition condition = ConditionJsonCodec.deserialize(obj.getAsJsonObject("activationCondition"));
            builder.activationCondition(condition);
        }

        if (obj.has("collisionDescriptor") && obj.get("collisionDescriptor").isJsonObject()) {
            JsonObject colObj = obj.getAsJsonObject("collisionDescriptor");
            CollisionType type = CollisionType.valueOf(colObj.get("type").getAsString());
            if (type == CollisionType.CUSTOM_BOX && colObj.has("customBox") && colObj.get("customBox").isJsonObject()) {
                JsonObject cbObj = colObj.getAsJsonObject("customBox");
                SpatialBounds cb = SpatialBounds.of(
                        cbObj.get("minX").getAsDouble(),
                        cbObj.get("minY").getAsDouble(),
                        cbObj.get("minZ").getAsDouble(),
                        cbObj.get("maxX").getAsDouble(),
                        cbObj.get("maxY").getAsDouble(),
                        cbObj.get("maxZ").getAsDouble()
                );
                builder.collisionDescriptor(CollisionDescriptor.custom(cb));
            } else if (type == CollisionType.FULL_BLOCK) {
                builder.collisionDescriptor(CollisionDescriptor.fullBlock());
            } else {
                builder.collisionDescriptor(CollisionDescriptor.none());
            }
        }

        if (obj.has("interactionCapability") && obj.get("interactionCapability").isJsonObject()) {
            JsonObject intObj = obj.getAsJsonObject("interactionCapability");
            boolean canInteract = intObj.has("canInteract") && intObj.get("canInteract").getAsBoolean();
            String intType = intObj.has("interactionType") ? intObj.get("interactionType").getAsString() : "NONE";
            if (canInteract) {
                var actions = new ArrayList<com.reality.core.action.ActionDefinition>();
                if (intObj.has("actions")) {
                    for (JsonElement action : intObj.getAsJsonArray("actions")) {
                        actions.add(com.reality.common.realityitem.JsonRealityItemStore.deserializeAction(action.getAsJsonObject()));
                    }
                }
                builder.interactionCapability(InteractionCapability.of(intType, actions));
            } else {
                builder.interactionCapability(InteractionCapability.none());
            }
        }

        if (obj.has("rangePolicy") && obj.get("rangePolicy").isJsonObject()) {
            JsonObject rangeObj = obj.getAsJsonObject("rangePolicy");
            builder.rangePolicy(RangePolicy.of(
                    rangeObj.get("syncRange").getAsDouble(),
                    rangeObj.get("renderRange").getAsDouble(),
                    rangeObj.get("collisionRange").getAsDouble(),
                    rangeObj.get("interactionRange").getAsDouble(),
                    rangeObj.get("simulationRange").getAsDouble()
            ));
        }

        if (obj.has("properties") && obj.get("properties").isJsonObject()) {
            JsonObject propsObj = obj.getAsJsonObject("properties");
            for (Map.Entry<String, JsonElement> entry : propsObj.entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    builder.property(entry.getKey(), entry.getValue().getAsString());
                }
            }
        }

        return builder.build();
    }

    private void writeAtomic(Path target, JsonObject json) throws IOException {
        com.reality.common.storage.SafeFileWriter.writeUtf8(baseDir, target, gson.toJson(json));
    }
}
