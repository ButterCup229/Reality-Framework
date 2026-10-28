package com.reality.neoforge.client.state;

import com.reality.common.dependency.BlockVisualDependencyIndex;
import com.reality.core.rule.model.RuleSet;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side cached mirror of published rules synced from the server.
 * Completely isolated from creator draft editing.
 */
public final class ClientPublishedRuleCache {

    private static final ClientPublishedRuleCache INSTANCE = new ClientPublishedRuleCache();

    private volatile RuleSet publishedRuleSet = RuleSet.empty();
    private final BlockVisualDependencyIndex dependencyIndex = new BlockVisualDependencyIndex();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private ClientPublishedRuleCache() {}

    public static ClientPublishedRuleCache getInstance() {
        return INSTANCE;
    }

    public synchronized void setPublishedRules(RuleSet ruleSet) {
        this.publishedRuleSet = Objects.requireNonNullElse(ruleSet, RuleSet.empty());
        this.dependencyIndex.rebuild(this.publishedRuleSet.rules());
        notifyListeners();
    }

    public RuleSet getPublishedRules() {
        return publishedRuleSet;
    }

    public BlockVisualDependencyIndex getDependencyIndex() {
        return dependencyIndex;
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

    public synchronized void clear() {
        this.publishedRuleSet = RuleSet.empty();
        this.dependencyIndex.rebuild(null);
        notifyListeners();
    }
}
