package com.reality.common.rule.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.path.RealityPathService;
import com.reality.core.rule.action.MessageAction;
import com.reality.core.rule.action.MutationType;
import com.reality.core.rule.action.PotionEffectAction;
import com.reality.core.rule.action.RuleAction;
import com.reality.core.rule.action.SoundEffectAction;
import com.reality.core.rule.action.VariableMutationAction;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleDraft;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.TargetSelector;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Authoritative file storage for RuleSets, drafts, and version history.
 * Performs safe atomic writes, deterministic serialization, and backup on corruption.
 */
public class JsonRuleStore {

    public static final String PUBLISHED_FILE_NAME = "rules_published.json";
    public static final String DRAFT_FILE_NAME = "rules_draft.json";
    public static final String HISTORY_DIR_NAME = "rule_history";
    public static final int FORMAT_VERSION = 1;

    private final Path dataDir;
    private final Path publishedPath;
    private final Path draftPath;
    private final Path historyDir;
    private final RealityPathService pathService;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public JsonRuleStore(Path dataDir, RealityPathService pathService) {
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir must not be null").toAbsolutePath().normalize();
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
        this.publishedPath = this.dataDir.resolve(PUBLISHED_FILE_NAME).normalize();
        this.draftPath = this.dataDir.resolve(DRAFT_FILE_NAME).normalize();
        this.historyDir = this.dataDir.resolve(HISTORY_DIR_NAME).normalize();

        this.pathService.validatePathSafety(publishedPath, this.dataDir, null);
        this.pathService.validatePathSafety(draftPath, this.dataDir, null);
        this.pathService.validatePathSafety(historyDir, this.dataDir, null);
    }

    public Optional<RuleSet> loadPublished() {
        if (!Files.exists(publishedPath)) {
            return Optional.empty();
        }
        try (BufferedReader reader = Files.newBufferedReader(publishedPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Published rules root must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            int formatVersion = requireInteger(root, "formatVersion");
            if (formatVersion != FORMAT_VERSION) {
                throw new IllegalArgumentException("Unsupported published rule format version: " + formatVersion);
            }
            long version = requireLong(root, "ruleSetVersion");
            long timestamp = requireLong(root, "publishedTimestamp");
            String description = root.has("description") ? root.get("description").getAsString() : "";
            List<RuleDefinition> rules = deserializeRules(root.getAsJsonArray("rules"));
            return Optional.of(new RuleSet(version, timestamp, description, rules));
        } catch (Exception e) {
            throw handleCorruption(publishedPath, e);
        }
    }

    public void savePublished(RuleSet ruleSet) {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        JsonObject root = new JsonObject();
        root.addProperty("formatVersion", FORMAT_VERSION);
        root.addProperty("ruleSetVersion", ruleSet.version());
        root.addProperty("publishedTimestamp", ruleSet.publishedTimestamp());
        root.addProperty("description", ruleSet.description());
        root.add("rules", serializeRules(ruleSet.rules()));

        // A failed history write must not leave a newly published ruleset active. The
        // snapshot is prepared first; only after it succeeds do we atomically replace
        // the published file. If that replacement fails, remove the just-created
        // snapshot so callers observe no partial new version.
        Path snapshotPath = historySnapshotPath(ruleSet.version());
        boolean snapshotExisted = Files.exists(snapshotPath);
        try {
            saveHistorySnapshot(ruleSet);
            atomicWrite(publishedPath, root);
        } catch (RuntimeException exception) {
            if (!snapshotExisted) {
                try {
                    Files.deleteIfExists(snapshotPath);
                } catch (IOException cleanupFailure) {
                    exception.addSuppressed(cleanupFailure);
                }
            }
            throw exception;
        }
    }

    public Optional<RuleDraft> loadDraft() {
        if (!Files.exists(draftPath)) {
            return Optional.empty();
        }
        try (BufferedReader reader = Files.newBufferedReader(draftPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Draft rules root must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            int formatVersion = requireInteger(root, "formatVersion");
            if (formatVersion != FORMAT_VERSION) {
                throw new IllegalArgumentException("Unsupported draft rule format version: " + formatVersion);
            }
            long baseVersion = requireLong(root, "baseVersion");
            long modifiedTimestamp = requireLong(root, "modifiedTimestamp");
            String description = root.has("description") ? root.get("description").getAsString() : "";
            List<RuleDefinition> rules = deserializeRules(root.getAsJsonArray("rules"));
            return Optional.of(new RuleDraft(baseVersion, modifiedTimestamp, description, rules));
        } catch (Exception e) {
            throw handleCorruption(draftPath, e);
        }
    }

    public void saveDraft(RuleDraft draft) {
        Objects.requireNonNull(draft, "draft must not be null");
        JsonObject root = new JsonObject();
        root.addProperty("formatVersion", FORMAT_VERSION);
        root.addProperty("baseVersion", draft.getBaseVersion());
        root.addProperty("modifiedTimestamp", draft.getModifiedTimestamp());
        root.addProperty("description", draft.getDescription());
        root.add("rules", serializeRules(draft.rules()));

        atomicWrite(draftPath, root);
    }

    public void saveHistorySnapshot(RuleSet ruleSet) {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        try {
            Files.createDirectories(historyDir);
        } catch (IOException e) {
            throw new RuleStoreException("Failed to create history directory at '" + historyDir + "'", e);
        }
        Path snapshotPath = historySnapshotPath(ruleSet.version());
        pathService.validatePathSafety(snapshotPath, historyDir, null);

        JsonObject root = new JsonObject();
        root.addProperty("formatVersion", FORMAT_VERSION);
        root.addProperty("ruleSetVersion", ruleSet.version());
        root.addProperty("publishedTimestamp", ruleSet.publishedTimestamp());
        root.addProperty("description", ruleSet.description());
        root.add("rules", serializeRules(ruleSet.rules()));

        atomicWrite(snapshotPath, root);
    }

    public Optional<RuleSet> loadHistorySnapshot(long version) {
        Path snapshotPath = historySnapshotPath(version);
        pathService.validatePathSafety(snapshotPath, historyDir, null);
        if (!Files.exists(snapshotPath)) {
            return Optional.empty();
        }

        try (BufferedReader reader = Files.newBufferedReader(snapshotPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            JsonObject root = parsed.getAsJsonObject();
            long snapVersion = requireLong(root, "ruleSetVersion");
            long timestamp = requireLong(root, "publishedTimestamp");
            String description = root.has("description") ? root.get("description").getAsString() : "";
            List<RuleDefinition> rules = deserializeRules(root.getAsJsonArray("rules"));
            return Optional.of(new RuleSet(snapVersion, timestamp, description, rules));
        } catch (Exception e) {
            throw handleCorruption(snapshotPath, e);
        }
    }

    public List<Long> listHistoryVersions() {
        if (!Files.exists(historyDir)) {
            return List.of();
        }
        List<Long> versions = new ArrayList<>();
        try (var stream = Files.list(historyDir)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                String name = path.getFileName().toString();
                if (name.startsWith("rules_v") && name.endsWith(".json")) {
                    try {
                        String numStr = name.substring("rules_v".length(), name.length() - ".json".length());
                        versions.add(Long.parseLong(numStr));
                    } catch (NumberFormatException ignored) {}
                }
            });
        } catch (IOException e) {
            throw new RuleStoreException("Failed to list history files in '" + historyDir + "'", e);
        }
        Collections.sort(versions);
        return Collections.unmodifiableList(versions);
    }

    public Path getPublishedPath() {
        return publishedPath;
    }

    public Path getDraftPath() {
        return draftPath;
    }

    public Path getHistoryDir() {
        return historyDir;
    }

    private Path historySnapshotPath(long version) {
        if (version < 0) {
            throw new IllegalArgumentException("History version must be non-negative: " + version);
        }
        return historyDir.resolve("rules_v" + version + ".json").normalize();
    }

    private void atomicWrite(Path targetPath, JsonObject root) {
        Path tempPath = targetPath.resolveSibling(targetPath.getFileName().toString() + ".tmp").normalize();
        pathService.validatePathSafety(tempPath, dataDir, null);

        try {
            Files.createDirectories(targetPath.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(tempPath, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                gson.toJson(root, writer);
            }

            try {
                Files.move(tempPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new RuleStoreException("Failed to atomically write rule store file at '" + targetPath + "'", e);
        } finally {
            try {
                Files.deleteIfExists(tempPath);
            } catch (IOException ignored) {}
        }
    }

    public static JsonArray serializeRules(Collection<RuleDefinition> rules) {
        JsonArray array = new JsonArray();
        List<RuleDefinition> sorted = rules.stream().sorted(RuleDefinition.PRECEDENCE).toList();
        for (RuleDefinition rule : sorted) {
            array.add(serializeRule(rule));
        }
        return array;
    }

    public static JsonObject serializeRule(RuleDefinition rule) {
        Objects.requireNonNull(rule, "rule must not be null");
        JsonObject obj = new JsonObject();
        obj.addProperty("id", rule.id().asString());
        obj.addProperty("displayName", rule.displayName());
        obj.addProperty("description", rule.description());
        obj.add("target", serializeTarget(rule.target()));
        obj.addProperty("priority", rule.priority());
        obj.addProperty("order", rule.order());
        obj.addProperty("checkIntervalTicks", rule.checkIntervalTicks());
        obj.addProperty("cooldownTicks", rule.cooldownTicks());
        obj.addProperty("enabled", rule.enabled());
        obj.add("condition", serializeCondition(rule.condition()));
        obj.add("propertyOverrides", serializePropertyOverrides(rule.propertyOverrides()));
        obj.add("actions", serializeActions(rule.actions()));
        return obj;
    }

    public static List<RuleDefinition> deserializeRules(JsonArray array) {
        if (array == null) {
            return List.of();
        }
        List<RuleDefinition> rules = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            rules.add(deserializeRule(element.getAsJsonObject()));
        }
        return rules.stream().sorted(RuleDefinition.PRECEDENCE).toList();
    }

    public static RuleDefinition deserializeRule(JsonObject obj) {
        Objects.requireNonNull(obj, "obj must not be null");
        RuleId id = RuleId.parse(obj.get("id").getAsString());
        String displayName = obj.get("displayName").getAsString();
        String description = obj.has("description") ? obj.get("description").getAsString() : "";
        TargetSelector target = deserializeTarget(obj.getAsJsonObject("target"));
        int priority = obj.get("priority").getAsInt();
        int order = obj.has("order") ? obj.get("order").getAsInt() : 0;
        int checkIntervalTicks = obj.get("checkIntervalTicks").getAsInt();
        int cooldownTicks = obj.get("cooldownTicks").getAsInt();
        boolean enabled = obj.get("enabled").getAsBoolean();
        Condition condition = deserializeCondition(obj.getAsJsonObject("condition"));
        Map<String, RulePropertyValue> overrides = deserializePropertyOverrides(obj.getAsJsonObject("propertyOverrides"));
        List<RuleAction> actions = deserializeActions(obj.getAsJsonArray("actions"));

        return new RuleDefinition(id, displayName, description, target, priority, order,
                checkIntervalTicks, cooldownTicks, enabled, condition, overrides, actions);
    }

    public static JsonObject serializeTarget(TargetSelector target) {
        JsonObject obj = new JsonObject();
        obj.addProperty("scope", target.scope().name());
        if (target.key() != null) {
            obj.addProperty("key", target.key().asString());
        }
        return obj;
    }

    public static TargetSelector deserializeTarget(JsonObject obj) {
        TargetScope scope = TargetScope.valueOf(obj.get("scope").getAsString().toUpperCase(Locale.ROOT));
        if (scope == TargetScope.GLOBAL) {
            return TargetSelector.global();
        }
        TargetKey key = TargetKey.parse(obj.get("key").getAsString());
        return switch (scope) {
            case TYPE -> TargetSelector.type(key);
            case GROUP_OR_TAG -> TargetSelector.groupOrTag(key);
            case INSTANCE -> TargetSelector.instance(key);
            case GLOBAL -> TargetSelector.global();
        };
    }

    public static JsonObject serializePropertyOverrides(Map<String, RulePropertyValue> overrides) {
        JsonObject obj = new JsonObject();
        TreeSet<String> sortedKeys = new TreeSet<>(overrides.keySet());
        for (String key : sortedKeys) {
            RulePropertyValue val = overrides.get(key);
            JsonObject valObj = new JsonObject();
            if (val instanceof RulePropertyValue.Numeric num) {
                valObj.addProperty("type", "numeric");
                valObj.addProperty("value", num.value());
            } else if (val instanceof RulePropertyValue.Text txt) {
                valObj.addProperty("type", "text");
                valObj.addProperty("value", txt.value());
            } else if (val instanceof RulePropertyValue.Flag flag) {
                valObj.addProperty("type", "flag");
                valObj.addProperty("value", flag.value());
            }
            obj.add(key, valObj);
        }
        return obj;
    }

    public static Map<String, RulePropertyValue> deserializePropertyOverrides(JsonObject obj) {
        if (obj == null) {
            return Map.of();
        }
        Map<String, RulePropertyValue> map = new LinkedHashMap<>();
        for (var entry : obj.entrySet()) {
            String key = entry.getKey();
            JsonObject valObj = entry.getValue().getAsJsonObject();
            String type = valObj.get("type").getAsString().toLowerCase(Locale.ROOT);
            RulePropertyValue propVal = switch (type) {
                case "numeric", "number" -> RulePropertyValue.number(valObj.get("value").getAsDouble());
                case "text", "string" -> RulePropertyValue.text(valObj.get("value").getAsString());
                case "flag", "boolean" -> RulePropertyValue.flag(valObj.get("value").getAsBoolean());
                default -> throw new IllegalArgumentException("Unknown property override type: " + type);
            };
            map.put(key, propVal);
        }
        return map;
    }

    public static JsonObject serializeCondition(Condition condition) {
        return com.reality.common.rule.condition.ConditionJsonCodec.serialize(condition);
    }

    public static Condition deserializeCondition(JsonObject obj) {
        return com.reality.common.rule.condition.ConditionJsonCodec.deserialize(obj);
    }

    public static JsonArray serializeActions(List<RuleAction> actions) {
        JsonArray arr = new JsonArray();
        for (RuleAction action : actions) {
            JsonObject obj = new JsonObject();
            if (action instanceof VariableMutationAction mut) {
                obj.addProperty("type", "variable_mutation");
                obj.addProperty("target", mut.target().asString());
                obj.addProperty("mutation", mut.mutationType().name());
                obj.addProperty("value", mut.value());
            } else if (action instanceof PotionEffectAction pot) {
                obj.addProperty("type", "potion_effect");
                obj.addProperty("effectId", pot.effectId());
                obj.addProperty("durationTicks", pot.durationTicks());
                obj.addProperty("amplifier", pot.amplifier());
                obj.addProperty("ambient", pot.ambient());
                obj.addProperty("visible", pot.visible());
            } else if (action instanceof SoundEffectAction snd) {
                obj.addProperty("type", "sound_effect");
                obj.addProperty("soundId", snd.soundId());
                obj.addProperty("volume", snd.volume());
                obj.addProperty("pitch", snd.pitch());
            } else if (action instanceof MessageAction msg) {
                obj.addProperty("type", "message");
                obj.addProperty("message", msg.message());
                obj.addProperty("actionBar", msg.actionBar());
            } else {
                throw new IllegalArgumentException("Unsupported action type for serialization: " + action.getClass());
            }
            arr.add(obj);
        }
        return arr;
    }

    public static List<RuleAction> deserializeActions(JsonArray arr) {
        if (arr == null) {
            return List.of();
        }
        List<RuleAction> list = new ArrayList<>(arr.size());
        for (JsonElement e : arr) {
            JsonObject obj = e.getAsJsonObject();
            String type = obj.get("type").getAsString().toLowerCase(Locale.ROOT);
            RuleAction action = switch (type) {
                case "variable_mutation" -> new VariableMutationAction(
                        VariableReference.parse(obj.get("target").getAsString()),
                        MutationType.valueOf(obj.get("mutation").getAsString().toUpperCase(Locale.ROOT)),
                        obj.get("value").getAsDouble()
                );
                case "potion_effect" -> new PotionEffectAction(
                        obj.get("effectId").getAsString(),
                        obj.get("durationTicks").getAsInt(),
                        obj.get("amplifier").getAsInt(),
                        obj.has("ambient") && obj.get("ambient").getAsBoolean(),
                        !obj.has("visible") || obj.get("visible").getAsBoolean()
                );
                case "sound_effect" -> new SoundEffectAction(
                        obj.get("soundId").getAsString(),
                        obj.has("volume") ? obj.get("volume").getAsFloat() : 1.0f,
                        obj.has("pitch") ? obj.get("pitch").getAsFloat() : 1.0f
                );
                case "message" -> new MessageAction(
                        obj.get("message").getAsString(),
                        obj.has("actionBar") && obj.get("actionBar").getAsBoolean()
                );
                default -> throw new IllegalArgumentException("Unknown action type: " + type);
            };
            list.add(action);
        }
        return list;
    }

    private RuleStoreException handleCorruption(Path targetPath, Exception cause) {
        Path backupPath = null;
        try {
            backupPath = targetPath.resolveSibling(targetPath.getFileName().toString() + ".corrupted-" + System.currentTimeMillis());
            Files.copy(targetPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {}
        return new RuleStoreException.CorruptedRuleFileException(targetPath, backupPath, cause);
    }

    private int requireInteger(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive() || !obj.getAsJsonPrimitive(key).isNumber()) {
            throw new IllegalArgumentException("Missing or invalid integer property '" + key + "'");
        }
        return obj.get(key).getAsInt();
    }

    private long requireLong(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive() || !obj.getAsJsonPrimitive(key).isNumber()) {
            throw new IllegalArgumentException("Missing or invalid long property '" + key + "'");
        }
        return obj.get(key).getAsLong();
    }
}
