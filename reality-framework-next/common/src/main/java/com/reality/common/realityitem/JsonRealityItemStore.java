package com.reality.common.realityitem;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.rule.condition.ConditionJsonCodec;
import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemRule;
import com.reality.core.realityitem.RealityItemUseType;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.VariableReference;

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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Pure Java external data-driven JSON storage and codec for Reality Items.
 * Manages loading, saving, and sample template generation in `<world>/reality/data/items/`.
 */
public class JsonRealityItemStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path itemsDir;

    public JsonRealityItemStore(Path itemsDir) {
        this.itemsDir = Objects.requireNonNull(itemsDir, "itemsDir must not be null");
    }

    public Path getItemsDir() {
        return itemsDir;
    }

    /**
     * Ensures the items directory exists. An empty creator library must stay empty.
     */
    public void initialize() {
        try {
            Files.createDirectories(itemsDir);
        } catch (IOException e) {
            System.err.println("[Reality] Failed to initialize JsonRealityItemStore at " + itemsDir + ": " + e.getMessage());
        }
    }

    /**
     * Loads all valid Reality Item definitions from the configured directory.
     * Corrupted or invalid files are defensively logged and skipped without failing the entire batch.
     */
    public List<RealityItemDefinition> loadAll() {
        List<RealityItemDefinition> result = new ArrayList<>();
        if (!Files.isDirectory(itemsDir)) {
            return result;
        }

        try (Stream<Path> stream = Files.list(itemsDir)) {
            List<Path> jsonFiles = stream.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
            for (Path jsonFile : jsonFiles) {
                try {
                    Optional<RealityItemDefinition> defOpt = load(jsonFile);
                    defOpt.ifPresent(result::add);
                } catch (Exception e) {
                    System.err.println("[Reality] Failed to parse custom item file " + jsonFile.getFileName() + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("[Reality] Error listing files in " + itemsDir + ": " + e.getMessage());
        }

        return result;
    }

    /** Live reloads must not replace the registry with a partial set after a corrupt file. */
    public List<RealityItemDefinition> loadAllStrict() throws IOException {
        List<RealityItemDefinition> result = new ArrayList<>();
        if (!Files.isDirectory(itemsDir)) throw new IOException("Item directory unavailable");
        var ids = new java.util.HashSet<RealityItemId>();
        try (var files = Files.list(itemsDir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                var item = load(file).orElseThrow(() -> new IOException("Unreadable item file: " + file));
                if (!ids.add(item.id())) throw new IOException("Duplicate item ID: " + item.id());
                result.add(item);
            }
        } catch (RuntimeException error) { throw new IOException("Invalid item file; registry unchanged",error); }
        return List.copyOf(result);
    }

    /**
     * Loads a single Reality Item definition from a file.
     */
    public Optional<RealityItemDefinition> load(Path file) throws IOException {
        Objects.requireNonNull(file, "file must not be null");
        if (!Files.exists(file) || Files.isDirectory(file)) {
            return Optional.empty();
        }

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject obj = JsonParser.parseReader(reader).getAsJsonObject();
            return Optional.of(deserialize(obj));
        }
    }

    /**
     * Atomically saves a Reality Item definition to its corresponding JSON file.
     */
    public synchronized void save(RealityItemDefinition definition) throws IOException {
        Objects.requireNonNull(definition, "definition must not be null");
        Files.createDirectories(itemsDir);

        String fileName = "item_" + java.util.UUID.nameUUIDFromBytes(definition.id().asString().getBytes(StandardCharsets.UTF_8)) + ".json";
        // Preserve the creator's existing filename only when its embedded full ID matches.
        try (var files = Files.list(itemsDir)) {
            List<Path> matching = new ArrayList<>();
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                try { if (load(file).filter(d -> d.id().equals(definition.id())).isPresent()) matching.add(file); }
                catch (Exception ignored) { /* Do not overwrite malformed files. */ }
            }
            if (matching.size() > 1) throw new IOException("Duplicate item IDs in multiple files; resolve duplicates before saving " + definition.id());
            if (matching.size() == 1) fileName = matching.getFirst().getFileName().toString();
        }
        Path targetFile = itemsDir.resolve(fileName);
        Path tempFile = itemsDir.resolve(fileName + ".tmp");
        if (Files.isSymbolicLink(targetFile) || Files.isSymbolicLink(tempFile)) throw new IOException("Refusing linked item file");

        JsonObject obj = serialize(definition);
        String json = GSON.toJson(obj);

        try (BufferedWriter writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            writer.write(json);
            writer.newLine();
        }

        try {
            Files.move(tempFile, targetFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Generates standard sample item JSON templates for creators.
     */
    private void generateDefaultTemplates() {
        try {
            // Template 1: Blood Chalice (Consumable sanity trade-off item)
            RealityItemId chaliceId = RealityItemId.of("horror", "blood_chalice");
            TargetKey chaliceCarrier = TargetKey.of("minecraft", "potion");

            RealityItemVisual chaliceDefaultVisual = RealityItemVisual.of(
                    "§4鲜血圣杯",
                    List.of(
                            "§c盛满暗红鲜血的古老杯盏，散发出浓烈的铁锈气息。",
                            "§e[右键饮用] §7以精神狂乱为代价获得急速生命恢复（理智 -20，生命恢复 II 20秒）。"
                    ),
                    chaliceCarrier
            );

            RealityItemBehavior chaliceDefaultBehavior = RealityItemBehavior.consume(
                    -20.0,
                    List.of(
                            ActionDefinition.potionBuff("minecraft:regeneration", 400, 1),
                            ActionDefinition.heal(6.0)
                    )
            );

            RealityItemVisual chaliceLowSanVisual = RealityItemVisual.of(
                    "§5旧日神之髓",
                    List.of(
                            "§d在低理智的视野中，杯中之物已彻底化为沸腾蠕动的古神脑髓。",
                            "§e[右键饮用] §7接纳深渊的馈赠，使肉体短时间内爆发出毁灭般的力量（理智 -10，力量 III 30秒）。"
                    ),
                    TargetKey.of("minecraft", "experience_bottle")
            );

            RealityItemBehavior chaliceLowSanBehavior = RealityItemBehavior.consume(
                    -10.0,
                    List.of(
                            ActionDefinition.potionBuff("minecraft:strength", 600, 2),
                            ActionDefinition.potionBuff("minecraft:speed", 600, 1)
                    )
            );

            ComparisonCondition chaliceLowSanCondition = new ComparisonCondition(
                    VariableReference.observer(com.reality.core.id.VariableId.of("reality", "san")),
                    ComparisonOperator.LESS_THAN,
                    30.0
            );

            RealityItemRule chaliceLowSanRule = RealityItemRule.of(10, chaliceLowSanCondition, chaliceLowSanVisual, chaliceLowSanBehavior);

            RealityItemDefinition chaliceDef = RealityItemDefinition.builder(chaliceId, chaliceCarrier)
                    .defaultVisual(chaliceDefaultVisual)
                    .defaultBehavior(chaliceDefaultBehavior)
                    .addRule(chaliceLowSanRule)
                    .build();

            save(chaliceDef);

            // Template 2: Cursed Totem (Behavior suppress & low SAN block placement)
            RealityItemId totemId = RealityItemId.of("horror", "cursed_totem");
            TargetKey totemCarrier = TargetKey.of("minecraft", "totem_of_undying");
            TargetKey placedObsidian = TargetKey.of("minecraft", "crying_obsidian");

            RealityItemVisual totemDefaultVisual = RealityItemVisual.of(
                    "§8沉睡的诅咒图腾",
                    List.of(
                            "§7紧闭双眼的古老图腾，在神智清醒时沉寂无声。",
                            "§8[无法使用] §7图腾上的符文陷入彻底的休眠。"
                    ),
                    totemCarrier
            );

            RealityItemVisual totemLowSanVisual = RealityItemVisual.of(
                    "§c苏醒的邪眼图腾",
                    List.of(
                            "§4图腾猛然睁开了猩红的邪眼，周围的空间开始剧烈震颤！",
                            "§e[右键地面] §7将其作为哭泣黑曜石肉瘤方块扎根于大地。"
                    ),
                    placedObsidian
            );

            RealityItemBehavior totemLowSanBehavior = RealityItemBehavior.placeBlock(placedObsidian);

            ComparisonCondition totemLowSanCondition = new ComparisonCondition(
                    VariableReference.observer(com.reality.core.id.VariableId.of("reality", "san")),
                    ComparisonOperator.LESS_THAN,
                    40.0
            );

            RealityItemRule totemLowSanRule = RealityItemRule.of(10, totemLowSanCondition, totemLowSanVisual, totemLowSanBehavior);

            RealityItemDefinition totemDef = RealityItemDefinition.builder(totemId, totemCarrier)
                    .defaultVisual(totemDefaultVisual)
                    .defaultBehavior(RealityItemBehavior.none())
                    .addRule(totemLowSanRule)
                    .build();

            save(totemDef);

        } catch (Exception e) {
            System.err.println("[Reality] Failed to generate default item templates: " + e.getMessage());
        }
    }

    // =========================================================================
    // JSON Codec Methods
    // =========================================================================

    public static JsonObject serialize(RealityItemDefinition def) {
        Objects.requireNonNull(def, "definition must not be null");
        JsonObject obj = new JsonObject();
        obj.addProperty("id", def.id().asString());
        obj.addProperty("carrier", def.defaultCarrier().asString());
        obj.add("visual", serializeVisual(def.defaultVisual()));
        obj.add("behavior", serializeBehavior(def.defaultBehavior()));

        JsonArray rulesArr = new JsonArray();
        for (RealityItemRule rule : def.rules()) {
            rulesArr.add(serializeRule(rule));
        }
        obj.add("rules", rulesArr);
        return obj;
    }

    public static RealityItemDefinition deserialize(JsonObject obj) {
        Objects.requireNonNull(obj, "obj must not be null");

        String idStr = obj.has("id") ? obj.get("id").getAsString() : "reality:unnamed_item";
        RealityItemId id = idStr.contains(":") ? RealityItemId.parse(idStr) : RealityItemId.of("reality", idStr);

        String carrierStr = obj.has("carrier") ? obj.get("carrier").getAsString() :
                (obj.has("defaultCarrier") ? obj.get("defaultCarrier").getAsString() : "minecraft:apple");
        TargetKey carrier = TargetKey.parse(carrierStr);

        RealityItemVisual visual;
        if (obj.has("visual") && obj.get("visual").isJsonObject()) {
            visual = deserializeVisual(obj.getAsJsonObject("visual"));
        } else if (obj.has("defaultVisual") && obj.get("defaultVisual").isJsonObject()) {
            visual = deserializeVisual(obj.getAsJsonObject("defaultVisual"));
        } else {
            visual = RealityItemVisual.of(id.path(), List.of(), carrier);
        }

        RealityItemBehavior behavior;
        if (obj.has("behavior") && obj.get("behavior").isJsonObject()) {
            behavior = deserializeBehavior(obj.getAsJsonObject("behavior"));
        } else if (obj.has("defaultBehavior") && obj.get("defaultBehavior").isJsonObject()) {
            behavior = deserializeBehavior(obj.getAsJsonObject("defaultBehavior"));
        } else {
            behavior = RealityItemBehavior.none();
        }

        List<RealityItemRule> rules = new ArrayList<>();
        if (obj.has("rules") && obj.get("rules").isJsonArray()) {
            for (JsonElement e : obj.getAsJsonArray("rules")) {
                if (e.isJsonObject()) {
                    rules.add(deserializeRule(e.getAsJsonObject()));
                }
            }
        }

        RealityItemDefinition.Builder builder = RealityItemDefinition.builder(id, carrier)
                .defaultVisual(visual)
                .defaultBehavior(behavior);
        for (RealityItemRule rule : rules) {
            builder.addRule(rule);
        }
        return builder.build();
    }

    public static JsonArray serializeAll(Collection<RealityItemDefinition> defs) {
        JsonArray arr = new JsonArray();
        if (defs != null) {
            for (RealityItemDefinition def : defs) {
                arr.add(serialize(def));
            }
        }
        return arr;
    }

    public static List<RealityItemDefinition> deserializeAll(JsonArray arr) {
        List<RealityItemDefinition> list = new ArrayList<>();
        if (arr != null) {
            for (JsonElement e : arr) {
                if (e.isJsonObject()) {
                    list.add(deserialize(e.getAsJsonObject()));
                }
            }
        }
        return list;
    }

    public static JsonObject serializeVisual(RealityItemVisual visual) {
        if (visual == null) return null;
        JsonObject obj = new JsonObject();
        obj.addProperty("displayName", visual.displayName());
        JsonArray loreArr = new JsonArray();
        for (String line : visual.lore()) {
            loreArr.add(line);
        }
        obj.add("lore", loreArr);
        visual.displayCarrier().ifPresent(carrier -> obj.addProperty("displayCarrier", carrier.asString()));
        return obj;
    }

    public static RealityItemVisual deserializeVisual(JsonObject obj) {
        if (obj == null) return null;
        String displayName = obj.has("displayName") ? obj.get("displayName").getAsString() :
                (obj.has("name") ? obj.get("name").getAsString() : "");
        List<String> lore = new ArrayList<>();
        if (obj.has("lore") && obj.get("lore").isJsonArray()) {
            for (JsonElement e : obj.getAsJsonArray("lore")) {
                lore.add(e.getAsString());
            }
        }
        Optional<TargetKey> displayCarrier = Optional.empty();
        if (obj.has("displayCarrier") && !obj.get("displayCarrier").isJsonNull()) {
            displayCarrier = Optional.of(TargetKey.parse(obj.get("displayCarrier").getAsString()));
        } else if (obj.has("carrier") && !obj.get("carrier").isJsonNull()) {
            displayCarrier = Optional.of(TargetKey.parse(obj.get("carrier").getAsString()));
        }
        return new RealityItemVisual(displayName, lore, displayCarrier);
    }

    public static JsonObject serializeBehavior(RealityItemBehavior behavior) {
        if (behavior == null) return null;
        JsonObject obj = new JsonObject();
        obj.addProperty("useType", behavior.useType().name());
        behavior.placementBlock().ifPresent(block -> obj.addProperty("placementBlock", block.asString()));
        behavior.spawnEntity().ifPresent(ent -> obj.addProperty("spawnEntity", ent.asString()));
        if (behavior.consumptionSanityDelta() != 0.0) {
            obj.addProperty("consumptionSanityDelta", behavior.consumptionSanityDelta());
        }
        if (!behavior.onUseActions().isEmpty()) {
            JsonArray actionsArr = new JsonArray();
            for (ActionDefinition action : behavior.onUseActions()) {
                actionsArr.add(serializeAction(action));
            }
            obj.add("onUseActions", actionsArr);
        }
        return obj;
    }

    public static RealityItemBehavior deserializeBehavior(JsonObject obj) {
        if (obj == null) return RealityItemBehavior.none();
        String useTypeStr = obj.has("useType") ? obj.get("useType").getAsString() : "NONE";
        RealityItemUseType useType;
        try {
            useType = RealityItemUseType.valueOf(useTypeStr.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown item use type: " + useTypeStr, e);
        }

        Optional<TargetKey> placementBlock = Optional.empty();
        if (obj.has("placementBlock") && !obj.get("placementBlock").isJsonNull()) {
            placementBlock = Optional.of(TargetKey.parse(obj.get("placementBlock").getAsString()));
        } else if (obj.has("block") && !obj.get("block").isJsonNull()) {
            placementBlock = Optional.of(TargetKey.parse(obj.get("block").getAsString()));
        }

        Optional<TargetKey> spawnEntity = Optional.empty();
        if (obj.has("spawnEntity") && !obj.get("spawnEntity").isJsonNull()) {
            spawnEntity = Optional.of(TargetKey.parse(obj.get("spawnEntity").getAsString()));
        } else if (obj.has("entity") && !obj.get("entity").isJsonNull()) {
            spawnEntity = Optional.of(TargetKey.parse(obj.get("entity").getAsString()));
        }

        double sanityDelta = 0.0;
        if (obj.has("consumptionSanityDelta")) {
            sanityDelta = obj.get("consumptionSanityDelta").getAsDouble();
        } else if (obj.has("sanityDelta")) {
            sanityDelta = obj.get("sanityDelta").getAsDouble();
        } else if (obj.has("sanity")) {
            sanityDelta = obj.get("sanity").getAsDouble();
        }

        List<ActionDefinition> actions = new ArrayList<>();
        JsonArray actArray = null;
        if (obj.has("onUseActions") && obj.get("onUseActions").isJsonArray()) {
            actArray = obj.getAsJsonArray("onUseActions");
        } else if (obj.has("actions") && obj.get("actions").isJsonArray()) {
            actArray = obj.getAsJsonArray("actions");
        }
        if (actArray != null) {
            for (JsonElement e : actArray) {
                if (e.isJsonObject()) {
                    actions.add(deserializeAction(e.getAsJsonObject()));
                }
            }
        }
        return new RealityItemBehavior(useType, placementBlock, sanityDelta, actions, spawnEntity);
    }

    public static JsonObject serializeRule(RealityItemRule rule) {
        JsonObject obj = new JsonObject();
        obj.addProperty("priority", rule.priority());
        obj.add("condition", ConditionJsonCodec.serialize(rule.condition()));
        rule.visualOverride().ifPresent(v -> obj.add("visual", serializeVisual(v)));
        rule.behaviorOverride().ifPresent(b -> obj.add("behavior", serializeBehavior(b)));
        return obj;
    }

    public static RealityItemRule deserializeRule(JsonObject obj) {
        int priority = obj.has("priority") ? obj.get("priority").getAsInt() : 0;
        Condition condition = ConditionJsonCodec.deserialize(obj.getAsJsonObject("condition"));

        RealityItemVisual visual = null;
        if (obj.has("visual") && obj.get("visual").isJsonObject()) {
            visual = deserializeVisual(obj.getAsJsonObject("visual"));
        } else if (obj.has("visualOverride") && obj.get("visualOverride").isJsonObject()) {
            visual = deserializeVisual(obj.getAsJsonObject("visualOverride"));
        }

        RealityItemBehavior behavior = null;
        if (obj.has("behavior") && obj.get("behavior").isJsonObject()) {
            behavior = deserializeBehavior(obj.getAsJsonObject("behavior"));
        } else if (obj.has("behaviorOverride") && obj.get("behaviorOverride").isJsonObject()) {
            behavior = deserializeBehavior(obj.getAsJsonObject("behaviorOverride"));
        }

        return RealityItemRule.of(priority, condition, visual, behavior);
    }

    public static JsonObject serializeAction(ActionDefinition action) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", action.type().name());
        if (action.key() != null) {
            obj.addProperty("key", action.key());
        }
        obj.addProperty("numberValue", action.numberValue());
        if (action.textValue() != null) {
            obj.addProperty("textValue", action.textValue());
        }
        return obj;
    }

    public static ActionDefinition deserializeAction(JsonObject obj) {
        String typeStr = obj.has("type") ? obj.get("type").getAsString() : "POTION_BUFF";
        ActionType type;
        try {
            type = ActionType.valueOf(typeStr.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown item action: " + typeStr, e);
        }

        String key = null;
        if (obj.has("key")) key = obj.get("key").getAsString();
        else if (obj.has("effect")) key = obj.get("effect").getAsString();
        else if (obj.has("variable")) key = obj.get("variable").getAsString();
        else if (obj.has("enchantment")) key = obj.get("enchantment").getAsString();

        double numberVal = 0.0;
        if (obj.has("numberValue")) numberVal = obj.get("numberValue").getAsDouble();
        else if (obj.has("value")) numberVal = obj.get("value").getAsDouble();
        else if (obj.has("amount")) numberVal = obj.get("amount").getAsDouble();
        else if (obj.has("duration")) numberVal = obj.get("duration").getAsDouble();
        else if (obj.has("delta")) numberVal = obj.get("delta").getAsDouble();

        String textVal = null;
        if (obj.has("textValue")) textVal = obj.get("textValue").getAsString();
        else if (obj.has("amplifier")) textVal = obj.get("amplifier").getAsString();
        else if (obj.has("text")) textVal = obj.get("text").getAsString();

        return new ActionDefinition(type, key, numberVal, textVal);
    }
}
