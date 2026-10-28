package com.reality.common.event.publish;

import com.reality.common.event.store.EventRuleStore;
import com.reality.common.script.SandboxedScriptEngine;
import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventType;
import com.reality.core.event.PublishedEventRuleSet;
import com.reality.core.id.VariableId;
import com.reality.core.selector.TargetSelectorType;
import com.reality.core.validation.ValidationResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Service managing the lifecycle of EventActionRules and Sandboxed Scripts:
 * draft isolation, server-side validation, atomic publishing, monotonic versioning, and reload notifications.
 */
public class EventRulePublishService {

    private static final int MAX_RULES = 256;
    private static final int MAX_ACTIONS_PER_RULE = 64;
    private static final Pattern NAMESPACED_RESOURCE_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    @FunctionalInterface
    public interface EventRuleLifecycleListener {
        void onPublishedRuleSetChanged(PublishedEventRuleSet newRuleSet);
    }

    private final EventRuleStore store;
    private final SandboxedScriptEngine scriptEngine = new SandboxedScriptEngine();
    private final AtomicReference<PublishedEventRuleSet> publishedRuleSet;
    private final Object draftLock = new Object();
    private List<EventActionRule> currentDraft;
    private final List<EventRuleLifecycleListener> listeners = new CopyOnWriteArrayList<>();
    private final String initializationFailure;

    public EventRulePublishService(EventRuleStore store) {
        this.store = Objects.requireNonNull(store, "store must not be null");

        PublishedEventRuleSet loadedPublished;
        String loadFailure = null;
        try {
            loadedPublished = store.loadPublishedRuleSet().orElse(new PublishedEventRuleSet(0L, 0L, "Initial published event rules", List.of()));
        } catch (Exception e) {
            loadedPublished = new PublishedEventRuleSet(0L, 0L, "Unavailable published event rules", List.of());
            loadFailure = "Cannot load published event rules: " + e.getMessage();
        }
        this.publishedRuleSet = new AtomicReference<>(loadedPublished);

        List<EventActionRule> loadedDraft;
        try {
            loadedDraft = new ArrayList<>(store.loadDraftRules());
            if (loadedDraft.isEmpty() && !loadedPublished.rules().isEmpty()) {
                loadedDraft.addAll(loadedPublished.rules());
            }
        } catch (Exception e) {
            loadedDraft = new ArrayList<>(loadedPublished.rules());
            loadFailure = loadFailure == null
                    ? "Cannot load event-rule draft: " + e.getMessage()
                    : loadFailure + "; cannot load draft: " + e.getMessage();
        }
        this.currentDraft = loadedDraft;
        this.initializationFailure = loadFailure;
    }

    public PublishedEventRuleSet getPublishedRuleSet() {
        return publishedRuleSet.get();
    }

    public Optional<String> initializationFailure() {
        return Optional.ofNullable(initializationFailure);
    }

    public List<EventActionRule> getDraftSnapshot() {
        synchronized (draftLock) {
            return Collections.unmodifiableList(new ArrayList<>(currentDraft));
        }
    }

    public void addListener(EventRuleLifecycleListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        listeners.add(listener);
    }

    public ValidationResult validateRule(EventActionRule rule) {
        if (rule == null) {
            return ValidationResult.failure("Rule must not be null");
        }
        List<String> errors = new ArrayList<>();
        if (rule.ruleId() == null || rule.ruleId().isBlank()) {
            errors.add("Rule ID must not be empty");
        }
        if (rule.eventId() == null || rule.eventId().isBlank()) {
            errors.add("Event ID must not be empty");
        }
        if (rule.targetSelector() == null) {
            errors.add("TargetSelector must not be null");
        }
        if (rule.actions().size() > MAX_ACTIONS_PER_RULE) {
            errors.add("A rule may contain at most " + MAX_ACTIONS_PER_RULE + " actions");
        }
        if (rule.actions().isEmpty() && !rule.hasScript()) {
            errors.add("A rule must contain at least one action or a script");
        }
        if (rule.eventType() == EventType.INTERVAL) {
            if (rule.timeSource() == null || rule.intervalTicks() <= 0L) {
                errors.add("INTERVAL rules require a positive persisted interval and time source");
            }
            if ("*".equals(rule.eventId())) {
                errors.add("INTERVAL rules must use a concrete event ID");
            }
        }
        if (rule.targetSelector() != null) {
            validateSelector(rule, errors);
        }
        for (ActionDefinition action : rule.actions()) {
            validateAction(action, errors);
        }
        if (rule.hasScript()) {
            SandboxedScriptEngine.ScriptValidationResult scriptRes = scriptEngine.validate(rule.scriptSource());
            if (!scriptRes.isValid()) {
                errors.addAll(scriptRes.errors());
            }
        }
        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(errors);
    }

    public ValidationResult validateDraft() {
        synchronized (draftLock) {
            List<String> allErrors = new ArrayList<>();
            if (initializationFailure != null) {
                allErrors.add(initializationFailure + ". Repair or restore the data files before editing or publishing.");
            }
            if (currentDraft.size() > MAX_RULES) {
                allErrors.add("At most " + MAX_RULES + " event rules may be published");
            }
            java.util.Set<String> ruleIds = new java.util.HashSet<>();
            java.util.Set<String> intervalEventIds = new java.util.HashSet<>();
            for (EventActionRule rule : currentDraft) {
                if (!ruleIds.add(rule.ruleId())) {
                    allErrors.add("Duplicate rule ID: " + rule.ruleId());
                }
                if (rule.eventType() == EventType.INTERVAL && !intervalEventIds.add(rule.eventId())) {
                    allErrors.add("Duplicate INTERVAL event ID: " + rule.eventId());
                }
                ValidationResult res = validateRule(rule);
                if (!res.isValid()) {
                    for (String err : res.errors()) {
                        allErrors.add("[" + rule.ruleId() + "] " + err);
                    }
                }
            }
            return allErrors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(allErrors);
        }
    }

    public void updateDraft(Consumer<List<EventActionRule>> mutator) {
        Objects.requireNonNull(mutator, "mutator must not be null");
        synchronized (draftLock) {
            ensureStorageHealthy();
            List<EventActionRule> copy = new ArrayList<>(currentDraft);
            mutator.accept(copy);
            try {
                store.saveDraftRules(copy);
                this.currentDraft = copy;
            } catch (Exception e) {
                throw new RuntimeException("Failed to persist draft event rules: " + e.getMessage(), e);
            }
        }
    }

    public EventPublishResult publish(String description) {
        synchronized (draftLock) {
            ValidationResult validation = validateDraft();
            if (!validation.isValid()) {
                return EventPublishResult.failure(validation.errors());
            }

            long currentVersion = publishedRuleSet.get().version();
            if (currentVersion == Long.MAX_VALUE) return EventPublishResult.failure("Version exhausted");
            long nextVersion = currentVersion + 1;
            String desc = (description != null && !description.isBlank()) ? description : "Published event rules v" + nextVersion;

            PublishedEventRuleSet nextSet = new PublishedEventRuleSet(
                    nextVersion,
                    System.currentTimeMillis(),
                    desc,
                    new ArrayList<>(currentDraft)
            );

            try {
                store.savePublishedRuleSet(nextSet);
            } catch (Exception e) {
                return EventPublishResult.failure("Failed to persist published event rules: " + e.getMessage());
            }

            publishedRuleSet.set(nextSet);
            notifyListeners(nextSet);
            return EventPublishResult.success(nextSet);
        }
    }

    public long getPublishedVersion() {
        return publishedRuleSet.get().version();
    }

    public List<EventActionRule> getDraftRulesSnapshot() {
        return getDraftSnapshot();
    }

    public void revertDraftToPublished() {
        revertDraft();
    }

    public void revertDraft() {
        synchronized (draftLock) {
            ensureStorageHealthy();
            List<EventActionRule> published = new ArrayList<>(publishedRuleSet.get().rules());
            try {
                store.saveDraftRules(published);
                this.currentDraft = published;
            } catch (Exception e) {
                throw new RuntimeException("Failed to revert draft: " + e.getMessage(), e);
            }
        }
    }

    public EventPublishResult rollbackToVersion(long targetVersion) {
        synchronized (draftLock) {
            if (initializationFailure != null) {
                return EventPublishResult.failure(initializationFailure + ". Repair or restore the data files before rollback.");
            }
            try {
                Optional<PublishedEventRuleSet> snapshot = store.loadHistorySnapshot(targetVersion);
                if (snapshot.isEmpty()) {
                    return EventPublishResult.failure("History version v" + targetVersion + " not found");
                }
                PublishedEventRuleSet target = snapshot.get();
                if (target.rules().size() > MAX_RULES) return EventPublishResult.failure("History exceeds rule limit");
                var ids = new java.util.HashSet<String>();
                var intervals = new java.util.HashSet<String>();
                for (var rule : target.rules()) {
                    var validation = validateRule(rule);
                    if (!validation.isValid()) return EventPublishResult.failure(validation.errors());
                    if (!ids.add(rule.ruleId()) || (rule.eventType() == EventType.INTERVAL && !intervals.add(rule.eventId())))
                        return EventPublishResult.failure("Duplicate rule or interval ID in history");
                }
                long currentVersion = publishedRuleSet.get().version();
                if (currentVersion == Long.MAX_VALUE) return EventPublishResult.failure("Version exhausted");
                long nextVersion = currentVersion + 1;
                PublishedEventRuleSet rolledBackSet = new PublishedEventRuleSet(
                        nextVersion,
                        System.currentTimeMillis(),
                        "Rollback to v" + targetVersion + ": " + target.description(),
                        new ArrayList<>(target.rules())
                );
                store.savePublishedRuleSet(rolledBackSet);
                publishedRuleSet.set(rolledBackSet);
                List<String> warnings = List.of();
                var restoredDraft = new ArrayList<>(target.rules());
                try {
                    store.saveDraftRules(restoredDraft);
                    this.currentDraft = restoredDraft;
                } catch (Exception draftFailure) {
                    warnings = List.of("Published rollback succeeded; draft was retained because saving it failed: " + draftFailure.getMessage());
                }
                notifyListeners(rolledBackSet);
                return new EventPublishResult(true, rolledBackSet.version(), warnings, rolledBackSet);
            } catch (Exception e) {
                return EventPublishResult.failure("Rollback failed: " + e.getMessage());
            }
        }
    }

    private void notifyListeners(PublishedEventRuleSet ruleSet) {
        for (EventRuleLifecycleListener listener : listeners) {
            try {
                listener.onPublishedRuleSetChanged(ruleSet);
            } catch (Exception ignored) {}
        }
    }

    private void ensureStorageHealthy() {
        if (initializationFailure != null) {
            throw new IllegalStateException(initializationFailure + ". Repair or restore the data files before editing.");
        }
    }

    private static void validateSelector(EventActionRule rule, List<String> errors) {
        TargetSelectorType type = rule.targetSelector().type();
        String argument = rule.targetSelector().argument();
        try {
            switch (type) {
                case ALL_PLAYERS_WITH_VARIABLE -> {
                    if (argument == null || argument.isBlank()) {
                        errors.add("ALL_PLAYERS_WITH_VARIABLE requires a variable ID");
                    } else {
                        VariableId.parse(argument);
                    }
                }
                case ENTITIES_BY_TYPE, ENTITIES_BY_TAG -> {
                    if (argument == null || argument.isBlank()) {
                        errors.add(type + " requires a non-empty selector argument");
                    }
                }
                case RADIUS -> {
                    if (argument == null || argument.isBlank()) {
                        errors.add("RADIUS requires a radius from 1 to 128");
                    } else {
                        double radius = Double.parseDouble(argument);
                        if (!Double.isFinite(radius) || radius < 1.0 || radius > 128.0) {
                            errors.add("RADIUS must be a finite value from 1 to 128");
                        }
                    }
                }
                default -> {
                    // Context selectors intentionally take no argument.
                }
            }
        } catch (IllegalArgumentException ex) {
            errors.add("Invalid selector argument for " + type + ": " + argument);
        }
    }

    private static void validateAction(ActionDefinition action, List<String> errors) {
        if (action == null) {
            errors.add("Action must not be null");
            return;
        }
        ActionType type = action.type();
        try {
            if (type.isVariableAction()) {
                if (action.key() == null || action.key().isBlank()) {
                    errors.add(type + " requires a variable ID");
                } else {
                    VariableId.parse(action.key());
                }
                if (type == ActionType.CLAMP_VARIABLE
                        && (action.textValue() == null || !Double.isFinite(Double.parseDouble(action.textValue())))) {
                    errors.add("CLAMP_VARIABLE requires a finite maximum in textValue");
                }
            } else if (type == ActionType.POTION_BUFF || type == ActionType.ENCHANTMENT) {
                if (action.key() == null || action.key().isBlank()) {
                    errors.add(type + " requires a namespaced resource ID");
                } else if (!NAMESPACED_RESOURCE_ID.matcher(action.key()).matches()) {
                    errors.add(type + " has an invalid namespaced resource ID: " + action.key());
                }
                if (action.numberValue() < 1.0) {
                    errors.add(type + " requires a positive numeric value");
                }
                if (type == ActionType.ENCHANTMENT && action.numberValue() != Math.rint(action.numberValue())) {
                    errors.add("ENCHANTMENT requires an integer level");
                }
                if (type == ActionType.POTION_BUFF && action.textValue() != null) {
                    int amplifier = Integer.parseInt(action.textValue());
                    if (amplifier < 0 || amplifier > 255) {
                        errors.add("POTION_BUFF amplifier must be from 0 to 255");
                    }
                }
            } else if ((type == ActionType.DAMAGE || type == ActionType.HEAL) && action.numberValue() <= 0.0) {
                errors.add(type + " requires a positive numeric value");
            } else if (type == ActionType.SET_MODEL || type == ActionType.SET_TEXTURE || type == ActionType.SET_NAME) {
                if (action.textValue() == null || action.textValue().isBlank()) {
                    errors.add(type + " requires a non-empty text value");
                }
            }
        } catch (IllegalArgumentException ex) {
            errors.add("Invalid " + type + " action: " + ex.getMessage());
        }
    }
}
