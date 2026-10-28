package com.reality.common.event.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.rule.condition.ConditionJsonCodec;
import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventType;
import com.reality.core.event.PublishedEventRuleSet;
import com.reality.core.event.TimeSource;
import com.reality.core.path.RealityPathService;
import com.reality.core.rule.condition.Condition;
import com.reality.core.selector.TargetSelectorDefinition;
import com.reality.core.selector.TargetSelectorType;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative, versioned JSON storage for event-action rules and sandboxed scripts.
 * Supports:
 * - Versioned schema with dataVersion checks (rejection of unsupported high versions).
 * - Lossless Condition tree serialization via {@link ConditionJsonCodec}.
 * - Sandboxed script persistence with language schema tags.
 * - Draft vs Published isolation with history snapshots (event_history/events_v{version}.json).
 * - Safe atomic writes via .tmp files and ATOMIC_MOVE.
 */
public class EventRuleStore {

    public static final String DRAFT_FILE = "events_draft.json";
    public static final String PUBLISHED_FILE = "events_published.json";
    public static final String HISTORY_DIR_NAME = "event_history";
    public static final int CURRENT_DATA_VERSION = 1;
    public static final int CURRENT_FORMAT_VERSION = 1;
    public static final String SCRIPT_LANGUAGE = "reality_script_v1";
    public static final int SCRIPT_SCHEMA_VERSION = 1;
    public static final int ACTION_SCHEMA_VERSION = 1;

    private final Path storageDir;
    private final Path draftPath;
    private final Path publishedPath;
    private final Path historyDir;
    private final RealityPathService pathService;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public EventRuleStore(Path storageDir) {
        this(storageDir, new com.reality.common.path.DefaultRealityPathService());
    }

    public EventRuleStore(Path storageDir, RealityPathService pathService) {
        this.storageDir = Objects.requireNonNull(storageDir, "storageDir must not be null").toAbsolutePath().normalize();
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
        this.draftPath = this.storageDir.resolve(DRAFT_FILE).normalize();
        this.publishedPath = this.storageDir.resolve(PUBLISHED_FILE).normalize();
        this.historyDir = this.storageDir.resolve(HISTORY_DIR_NAME).normalize();

        this.pathService.validatePathSafety(draftPath, this.storageDir, null);
        this.pathService.validatePathSafety(publishedPath, this.storageDir, null);
        this.pathService.validatePathSafety(historyDir, this.storageDir, null);
    }

    public List<EventActionRule> loadDraftRules() throws IOException {
        if (!Files.exists(draftPath)) {
            return Collections.emptyList();
        }
        return readRulesFromFile(draftPath);
    }

    public void saveDraftRules(List<EventActionRule> rules) throws IOException {
        Objects.requireNonNull(rules, "rules must not be null");
        JsonObject root = createRootJson(0L, 0L, "Draft event rules", rules);
        atomicWrite(draftPath, root);
    }

    public Optional<PublishedEventRuleSet> loadPublishedRuleSet() throws IOException {
        if (!Files.exists(publishedPath)) {
            return Optional.empty();
        }
        pathService.validatePathSafety(publishedPath, storageDir, null);

        try (BufferedReader reader = Files.newBufferedReader(publishedPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Published event rules root must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            validateDataVersion(root);

            long version = root.has("publishedVersion") ? root.get("publishedVersion").getAsLong() : 1L;
            long timestamp = root.has("publishedTimestamp") ? root.get("publishedTimestamp").getAsLong() : System.currentTimeMillis();
            String description = root.has("description") ? root.get("description").getAsString() : "";
            List<EventActionRule> rules = deserializeRulesArray(root.getAsJsonArray("rules"));

            return Optional.of(new PublishedEventRuleSet(version, timestamp, description, rules));
        }
    }

    public List<EventActionRule> loadPublishedRules() throws IOException {
        return loadPublishedRuleSet().map(PublishedEventRuleSet::rules).orElse(Collections.emptyList());
    }

    public void savePublishedRuleSet(PublishedEventRuleSet ruleSet) throws IOException {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        JsonObject root = createRootJson(ruleSet.version(), ruleSet.publishedTimestamp(), ruleSet.description(), ruleSet.rules());

        // Snapshot first
        saveHistorySnapshot(ruleSet);
        atomicWrite(publishedPath, root);
    }

    public void savePublishedRules(List<EventActionRule> rules) throws IOException {
        long nextVersion = loadPublishedRuleSet().map(s -> s.version() + 1).orElse(1L);
        savePublishedRuleSet(new PublishedEventRuleSet(nextVersion, System.currentTimeMillis(), "Published rules v" + nextVersion, rules));
    }

    private void saveHistorySnapshot(PublishedEventRuleSet ruleSet) throws IOException {
        Path snapshotPath = historyDir.resolve(String.format("events_v%d.json", ruleSet.version()));
        pathService.validatePathSafety(snapshotPath, storageDir, null);

        JsonObject root = createRootJson(ruleSet.version(), ruleSet.publishedTimestamp(), ruleSet.description(), ruleSet.rules());
        atomicWrite(snapshotPath, root);
    }

    public Optional<PublishedEventRuleSet> loadHistorySnapshot(long version) throws IOException {
        Path snapshotPath = historyDir.resolve(String.format("events_v%d.json", version));
        if (!Files.exists(snapshotPath)) {
            return Optional.empty();
        }
        pathService.validatePathSafety(snapshotPath, storageDir, null);
        try (BufferedReader reader = Files.newBufferedReader(snapshotPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                return Optional.empty();
            }
            JsonObject root = parsed.getAsJsonObject();
            validateDataVersion(root);
            long ver = root.has("publishedVersion") ? root.get("publishedVersion").getAsLong() : version;
            long timestamp = root.has("publishedTimestamp") ? root.get("publishedTimestamp").getAsLong() : System.currentTimeMillis();
            String description = root.has("description") ? root.get("description").getAsString() : "";
            List<EventActionRule> rules = deserializeRulesArray(root.getAsJsonArray("rules"));
            return Optional.of(new PublishedEventRuleSet(ver, timestamp, description, rules));
        }
    }

    private JsonObject createRootJson(long version, long timestamp, String description, List<EventActionRule> rules) {
        JsonObject root = new JsonObject();
        root.addProperty("dataVersion", CURRENT_DATA_VERSION);
        root.addProperty("formatVersion", CURRENT_FORMAT_VERSION);
        root.addProperty("scriptLanguage", SCRIPT_LANGUAGE);
        root.addProperty("scriptSchemaVersion", SCRIPT_SCHEMA_VERSION);
        root.addProperty("actionSchemaVersion", ACTION_SCHEMA_VERSION);
        root.addProperty("publishedVersion", version);
        root.addProperty("publishedTimestamp", timestamp);
        root.addProperty("description", description);
        root.add("rules", serializeRulesArray(rules));
        return root;
    }

    public static JsonArray serializeRulesArray(List<EventActionRule> rules) {
        JsonArray arr = new JsonArray();
        if (rules == null) {
            return arr;
        }
        for (EventActionRule r : rules) {
            JsonObject obj = new JsonObject();
            obj.addProperty("rule_id", r.ruleId());
            obj.addProperty("event_id", r.eventId());
            obj.addProperty("event_type", r.eventType().name());
            obj.addProperty("enabled", r.enabled());
            obj.addProperty("priority", r.priority());

            if (r.eventType() == EventType.INTERVAL) {
                JsonObject intervalObj = new JsonObject();
                intervalObj.addProperty("time_source", r.timeSource().name());
                intervalObj.addProperty("ticks", r.intervalTicks());
                obj.add("interval", intervalObj);
            }

            // Condition tree serialization
            if (r.condition() != null) {
                obj.add("condition", ConditionJsonCodec.serialize(r.condition()));
            }

            // Target selector
            JsonObject selObj = new JsonObject();
            selObj.addProperty("type", r.targetSelector().type().name());
            r.targetSelector().getArgument().ifPresent(arg -> selObj.addProperty("arg", arg));
            obj.add("target_selector", selObj);

            // Actions
            JsonArray actArr = new JsonArray();
            for (ActionDefinition act : r.actions()) {
                JsonObject actObj = new JsonObject();
                actObj.addProperty("type", act.type().name());
                act.getKey().ifPresent(k -> actObj.addProperty("key", k));
                actObj.addProperty("number_value", act.numberValue());
                act.getTextValue().ifPresent(t -> actObj.addProperty("text_value", t));
                actArr.add(actObj);
            }
            obj.add("actions", actArr);
            obj.addProperty("action_schema_version", ACTION_SCHEMA_VERSION);

            // Sandboxed script if present
            if (r.hasScript()) {
                JsonObject scriptObj = new JsonObject();
                scriptObj.addProperty("source", r.scriptSource());
                scriptObj.addProperty("language", SCRIPT_LANGUAGE);
                scriptObj.addProperty("schema_version", SCRIPT_SCHEMA_VERSION);
                obj.add("script", scriptObj);
            }

            arr.add(obj);
        }
        return arr;
    }

    private List<EventActionRule> readRulesFromFile(Path file) throws IOException {
        pathService.validatePathSafety(file, storageDir, null);

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Rules file root must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            validateDataVersion(root);
            return deserializeRulesArray(root.getAsJsonArray("rules"));
        }
    }

    private void validateDataVersion(JsonObject root) {
        if (root.has("dataVersion")) {
            int version = root.get("dataVersion").getAsInt();
            if (version > CURRENT_DATA_VERSION) {
                throw new IllegalArgumentException("Unsupported event rules dataVersion: " + version + " (maximum supported is " + CURRENT_DATA_VERSION + ")");
            }
        }
        validateSchemaVersion(root, "scriptLanguage", SCRIPT_LANGUAGE);
        validateSchemaVersion(root, "scriptSchemaVersion", SCRIPT_SCHEMA_VERSION);
        validateSchemaVersion(root, "actionSchemaVersion", ACTION_SCHEMA_VERSION);
    }

    private void validateSchemaVersion(JsonObject root, String key, Object supportedValue) {
        if (!root.has(key)) {
            // Files without a schema marker are pre-T18.  They are accepted only
            // through the field-level migration checks below; we must never guess
            // an INTERVAL schedule or a script language.
            return;
        }
        if (supportedValue instanceof String expected) {
            String actual = root.get(key).getAsString();
            if (!expected.equals(actual)) {
                throw new IllegalArgumentException("Unsupported " + key + ": " + actual);
            }
        } else if (supportedValue instanceof Integer expected) {
            int actual = root.get(key).getAsInt();
            if (actual > expected) {
                throw new IllegalArgumentException("Unsupported " + key + ": " + actual + " (maximum supported is " + expected + ")");
            }
        }
    }

    public static List<EventActionRule> deserializeRulesArray(JsonArray arr) {
        if (arr == null) {
            return Collections.emptyList();
        }

        List<EventActionRule> rules = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            JsonObject obj = arr.get(i).getAsJsonObject();
            String ruleId = obj.get("rule_id").getAsString();
            String eventId = obj.get("event_id").getAsString();
            EventType eventType = EventType.valueOf(obj.get("event_type").getAsString());
            boolean enabled = !obj.has("enabled") || obj.get("enabled").getAsBoolean();
            int priority = obj.has("priority") ? obj.get("priority").getAsInt() : 0;
            int actionSchemaVersion = obj.has("action_schema_version")
                    ? obj.get("action_schema_version").getAsInt()
                    : ACTION_SCHEMA_VERSION;
            if (actionSchemaVersion > ACTION_SCHEMA_VERSION) {
                throw new IllegalArgumentException("Unsupported action schema version: " + actionSchemaVersion);
            }

            TimeSource timeSource = null;
            long intervalTicks = 0L;
            if (eventType == EventType.INTERVAL) {
                if (!obj.has("interval") || !obj.get("interval").isJsonObject()) {
                    throw new IllegalArgumentException("INTERVAL rule '" + ruleId + "' is missing persisted interval settings");
                }
                JsonObject intervalObj = obj.getAsJsonObject("interval");
                if (!intervalObj.has("time_source") || !intervalObj.has("ticks")) {
                    throw new IllegalArgumentException("INTERVAL rule '" + ruleId + "' has incomplete interval settings");
                }
                timeSource = TimeSource.valueOf(intervalObj.get("time_source").getAsString());
                intervalTicks = intervalObj.get("ticks").getAsLong();
            }

            // Condition tree
            Condition condition = null;
            if (obj.has("condition") && !obj.get("condition").isJsonNull()) {
                condition = ConditionJsonCodec.deserialize(obj.getAsJsonObject("condition"));
            }

            // Target selector
            TargetSelectorDefinition selector = TargetSelectorDefinition.currentPlayer();
            if (obj.has("target_selector")) {
                JsonObject selObj = obj.getAsJsonObject("target_selector");
                TargetSelectorType selType = TargetSelectorType.valueOf(selObj.get("type").getAsString());
                String arg = selObj.has("arg") ? selObj.get("arg").getAsString() : null;
                selector = new TargetSelectorDefinition(selType, arg);
            }

            // Actions
            List<ActionDefinition> actions = new ArrayList<>();
            if (obj.has("actions")) {
                JsonArray actArr = obj.getAsJsonArray("actions");
                for (int j = 0; j < actArr.size(); j++) {
                    JsonObject actObj = actArr.get(j).getAsJsonObject();
                    ActionType actType = ActionType.valueOf(actObj.get("type").getAsString());
                    String key = actObj.has("key") ? actObj.get("key").getAsString() : null;
                    double num = actObj.has("number_value") ? actObj.get("number_value").getAsDouble() : 0.0;
                    String text = actObj.has("text_value") ? actObj.get("text_value").getAsString() : null;
                    actions.add(new ActionDefinition(actType, key, num, text));
                }
            }

            // Sandboxed script
            String scriptSource = null;
            if (obj.has("script") && !obj.get("script").isJsonNull()) {
                JsonObject scriptObj = obj.getAsJsonObject("script");
                if (scriptObj.has("source")) {
                    scriptSource = scriptObj.get("source").getAsString();
                }
                String language = scriptObj.has("language") ? scriptObj.get("language").getAsString() : null;
                if (!SCRIPT_LANGUAGE.equals(language)) {
                    throw new IllegalArgumentException("Unsupported or missing script language for rule '" + ruleId + "'");
                }
                int scriptSchemaVersion = scriptObj.has("schema_version") ? scriptObj.get("schema_version").getAsInt() : -1;
                if (scriptSchemaVersion < 1 || scriptSchemaVersion > SCRIPT_SCHEMA_VERSION) {
                    throw new IllegalArgumentException("Unsupported or missing script schema version for rule '" + ruleId + "'");
                }
            }

            rules.add(new EventActionRule(
                    ruleId, eventId, eventType, condition, selector, actions,
                    scriptSource, enabled, priority, timeSource, intervalTicks
            ));
        }
        return rules;
    }

    private void atomicWrite(Path targetFile, JsonObject content) throws IOException {
        com.reality.common.storage.SafeFileWriter.writeUtf8(storageDir, targetFile, gson.toJson(content), pathService);
    }

    public Path getDraftPath() {
        return draftPath;
    }

    public Path getPublishedPath() {
        return publishedPath;
    }
}
