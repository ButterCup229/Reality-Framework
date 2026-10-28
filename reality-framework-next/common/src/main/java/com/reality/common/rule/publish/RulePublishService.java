package com.reality.common.rule.publish;

import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleDraft;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.validation.RuleValidator;
import com.reality.core.validation.ValidationResult;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Service managing the creator draft lifecycle, validation, atomic publishing,
 * monotonic versioning, and rollback.
 * The active published RuleSet is strictly isolated from draft edits.
 */
public class RulePublishService {

    private final JsonRuleStore store;
    private final RuleValidator validator;
    private final AtomicReference<RuleSet> publishedRuleSet;
    private final Object draftLock = new Object();
    private RuleDraft currentDraft;
    private final List<RuleLifecycleListener> listeners = new CopyOnWriteArrayList<>();

    public RulePublishService(JsonRuleStore store, RuleValidator validator) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.validator = Objects.requireNonNull(validator, "validator must not be null");

        RuleSet loadedPublished = store.loadPublished().orElse(RuleSet.empty());
        this.publishedRuleSet = new AtomicReference<>(loadedPublished);

        RuleDraft loadedDraft = store.loadDraft().orElseGet(() -> RuleDraft.of(loadedPublished));
        this.currentDraft = loadedDraft;
    }

    /**
     * Returns the currently active, immutable published RuleSet.
     * Guaranteed thread-safe and never modified by draft editing.
     */
    public RuleSet getPublishedRuleSet() {
        return publishedRuleSet.get();
    }

    /**
     * Returns an isolated copy of the working draft.
     */
    public RuleDraft getDraftSnapshot() {
        synchronized (draftLock) {
            return currentDraft.copy();
        }
    }

    /**
     * Validates the current working draft without publishing.
     */
    public ValidationResult validateDraft() {
        synchronized (draftLock) {
            return validator.validateRuleSet(currentDraft.rules());
        }
    }

    /**
     * Attempts to atomically publish the current draft.
     * 1. Validates entire rule set. If invalid, aborts with zero changes.
     * 2. Increments RuleSetVersion monotonically (v+1).
     * 3. Saves to published store and snapshot history. If IO fails, aborts.
     * 4. Atomically swaps the active published RuleSet.
     * 5. Syncs draft baseVersion and notifies listeners.
     */
    public PublishResult publish(String comment) {
        synchronized (draftLock) {
            List<RuleDefinition> snapshotRules = currentDraft.rules();
            ValidationResult validation = validator.validateRuleSet(snapshotRules);
            if (!validation.isValid()) {
                return PublishResult.failure(validation.errors());
            }

            long currentVersion = publishedRuleSet.get().version();
            if (currentVersion == Long.MAX_VALUE) {
                return PublishResult.failure("Cannot publish: RuleSet version has reached Long.MAX_VALUE");
            }
            long nextVersion = currentVersion + 1;
            String desc = (comment != null && !comment.isBlank()) ? comment : "Published version " + nextVersion;
            RuleSet nextSet = new RuleSet(nextVersion, System.currentTimeMillis(), desc, snapshotRules);

            try {
                store.savePublished(nextSet);
            } catch (Exception e) {
                return PublishResult.failure("Failed to persist published rules: " + e.getMessage());
            }

            publishedRuleSet.set(nextSet);
            currentDraft.setBaseVersion(nextVersion);
            currentDraft.setModifiedTimestamp(System.currentTimeMillis());
            currentDraft.setDescription("Draft based on v" + nextVersion);
            try {
                store.saveDraft(currentDraft);
            } catch (Exception failure) {
                notifyListeners(nextSet);
                return new PublishResult(true,nextVersion,List.of("已发布，但草稿备份写入失败，请重试保存草稿"),nextSet);
            }

            notifyListeners(nextSet);
            return PublishResult.success(nextSet);
        }
    }

    /**
     * Publishes only a tool-owned subset against an optimistic published version.
     * Unrelated draft edits stay in the draft and are never implicitly published.
     */
    public PublishResult publishScoped(long expectedVersion, Predicate<RuleDefinition> owns,
                                       List<RuleDefinition> replacements, String comment) {
        Objects.requireNonNull(owns, "owns");
        replacements = List.copyOf(replacements);
        synchronized (draftLock) {
            RuleSet before = publishedRuleSet.get();
            if (before.version() != expectedVersion) {
                return PublishResult.failure("规则已被其他操作更新，请重新打开编辑器后保存");
            }
            if (before.version() == Long.MAX_VALUE) {
                return PublishResult.failure("RuleSet version exhausted");
            }
            if (!currentDraft.rules().stream().filter(owns).toList()
                    .equals(before.rules().stream().filter(owns).toList())) {
                return PublishResult.failure("该目标存在未发布的高级规则草稿，请先处理该草稿");
            }
            if (replacements.stream().anyMatch(owns.negate())) {
                return PublishResult.failure("Replacement contains a rule not owned by this editor");
            }
            java.util.ArrayList<RuleDefinition> nextRules = new java.util.ArrayList<>(
                    before.rules().stream().filter(owns.negate()).toList());
            nextRules.addAll(replacements);
            ValidationResult validation = validator.validateRuleSet(nextRules);
            if (!validation.isValid()) return PublishResult.failure(validation.errors());

            RuleDraft nextDraft = currentDraft.copy();
            nextDraft.rules().stream().filter(owns).map(RuleDefinition::id).toList()
                    .forEach(nextDraft::remove);
            replacements.forEach(nextDraft::addOrUpdate);
            long nextVersion = before.version() + 1;
            RuleSet next = new RuleSet(nextVersion, System.currentTimeMillis(), comment, nextRules);
            try {
                store.savePublished(next);
            } catch (Exception failure) {
                return PublishResult.failure("Failed to persist published rules: " + failure.getMessage());
            }
            publishedRuleSet.set(next);
            currentDraft.resetFrom(new RuleSet(nextVersion, next.publishedTimestamp(),
                    "Draft based on v" + nextVersion, nextDraft.rules()));
            try {
                store.saveDraft(currentDraft);
            } catch (Exception failure) {
                // Publication is already durable; retain unrelated edits in memory.
                notifyListeners(next);
                return new PublishResult(true, nextVersion,
                        List.of("已发布，但草稿备份写入失败；请保留当前会话并重试保存草稿"), next);
            }
            notifyListeners(next);
            return PublishResult.success(next);
        }
    }

    /**
     * Rolls back the active published ruleset to a historical snapshot version.
     * Generates a new monotonically increasing version number to prevent client cache regression.
     */
    public RollbackResult rollback(long targetVersion) {
        synchronized (draftLock) {
            var snapshotOpt = store.loadHistorySnapshot(targetVersion);
            if (snapshotOpt.isEmpty()) {
                return RollbackResult.failure(targetVersion, "Historical snapshot for version " + targetVersion + " does not exist");
            }

            RuleSet historySnapshot = snapshotOpt.get();
            ValidationResult validation = validator.validateRuleSet(historySnapshot.rules());
            if (!validation.isValid()) {
                return RollbackResult.failure(targetVersion, validation.errors());
            }
            long currentVersion = publishedRuleSet.get().version();
            if (currentVersion == Long.MAX_VALUE) {
                return RollbackResult.failure(targetVersion, "Cannot roll back: RuleSet version has reached Long.MAX_VALUE");
            }
            long nextVersion = currentVersion + 1;
            String desc = "Rollback to content of version " + targetVersion + " (published as v" + nextVersion + ")";
            RuleSet rolledBackSet = new RuleSet(nextVersion, System.currentTimeMillis(), desc, historySnapshot.rules());

            try {
                store.savePublished(rolledBackSet);
            } catch (Exception e) {
                return RollbackResult.failure(targetVersion, "Failed to persist rolled back rules: " + e.getMessage());
            }

            publishedRuleSet.set(rolledBackSet);
            currentDraft.resetFrom(rolledBackSet);
            try {
                store.saveDraft(currentDraft);
            } catch (Exception failure) {
                notifyListeners(rolledBackSet);
                return new RollbackResult(true,targetVersion,nextVersion,List.of("已回滚发布，但草稿备份写入失败，请重试保存草稿"),rolledBackSet);
            }

            notifyListeners(rolledBackSet);
            return RollbackResult.success(targetVersion, rolledBackSet);
        }
    }

    /**
     * Discards any uncommitted draft edits and resets the draft to match the current published RuleSet.
     */
    public void revertDraftToPublished() {
        synchronized (draftLock) {
            RuleDraft next = RuleDraft.of(publishedRuleSet.get());
            store.saveDraft(next);
            currentDraft = next;
        }
    }

    /**
     * Executes a mutating action on the draft and persists the updated draft to disk.
     */
    public void updateDraft(Consumer<RuleDraft> updater) {
        Objects.requireNonNull(updater, "updater must not be null");
        synchronized (draftLock) {
            RuleDraft next = currentDraft.copy();
            updater.accept(next);
            store.saveDraft(next);
            currentDraft = next;
        }
    }

    /**
     * Enables or disables a rule in the working draft.
     */
    public boolean setRuleEnabledInDraft(RuleId id, boolean enabled) {
        Objects.requireNonNull(id, "id must not be null");
        synchronized (draftLock) {
            RuleDraft next = currentDraft.copy();
            boolean updated = next.setRuleEnabled(id, enabled);
            if (updated) {
                store.saveDraft(next);
                currentDraft = next;
            }
            return updated;
        }
    }

    /**
     * Duplicates a rule in the working draft under a new RuleId.
     */
    public RuleDefinition copyRuleInDraft(RuleId sourceId, RuleId targetId, String newDisplayName) {
        Objects.requireNonNull(sourceId, "sourceId must not be null");
        Objects.requireNonNull(targetId, "targetId must not be null");
        synchronized (draftLock) {
            RuleDraft next = currentDraft.copy();
            RuleDefinition copy = next.copyRule(sourceId, targetId, newDisplayName);
            store.saveDraft(next);
            currentDraft = next;
            return copy;
        }
    }

    public void addListener(RuleLifecycleListener listener) {
        listeners.add(Objects.requireNonNull(listener, "listener must not be null"));
    }

    public void removeListener(RuleLifecycleListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners(RuleSet activeSet) {
        for (RuleLifecycleListener listener : listeners) {
            try {
                listener.onRuleSetUpdated(activeSet);
            } catch (Exception ignored) {}
        }
    }
}
