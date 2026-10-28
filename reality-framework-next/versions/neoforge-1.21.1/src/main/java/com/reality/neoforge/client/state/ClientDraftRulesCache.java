package com.reality.neoforge.client.state;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side cached mirror of draft rules synced from the server.
 * Completely isolated from runtime evaluation.
 */
public final class ClientDraftRulesCache {

    private static final ClientDraftRulesCache INSTANCE = new ClientDraftRulesCache();

    private volatile long baseVersion = 0;
    private volatile long modifiedTimestamp = 0;
    private volatile String description = "";
    private final List<RuleDefinition> rules = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private ClientDraftRulesCache() {}

    public static ClientDraftRulesCache getInstance() {
        return INSTANCE;
    }

    public synchronized void setDraft(long baseVersion, long modifiedTimestamp, String description, Collection<RuleDefinition> newRules) {
        this.baseVersion = baseVersion;
        this.modifiedTimestamp = modifiedTimestamp;
        this.description = description != null ? description : "";
        this.rules.clear();
        if (newRules != null) {
            this.rules.addAll(newRules);
        }
        notifyListeners();
    }

    public long getBaseVersion() {
        return baseVersion;
    }

    public long getModifiedTimestamp() {
        return modifiedTimestamp;
    }

    public String getDescription() {
        return description;
    }

    public List<RuleDefinition> getRules() {
        return Collections.unmodifiableList(new ArrayList<>(rules));
    }

    public Optional<RuleDefinition> findRule(RuleId id) {
        if (id == null) return Optional.empty();
        return rules.stream().filter(r -> r.id().equals(id)).findFirst();
    }

    public int size() {
        return rules.size();
    }

    public void addListener(Runnable listener) {
        if (listener != null) listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (Exception ignored) {}
        }
    }

    public void clear() {
        this.baseVersion = 0;
        this.modifiedTimestamp = 0;
        this.description = "";
        this.rules.clear();
        notifyListeners();
    }
}
