package com.reality.common.rule.publish;

import com.reality.core.rule.model.RuleSet;

/**
 * Listener for rule publish lifecycle events (e.g. for network broadcast).
 */
@FunctionalInterface
public interface RuleLifecycleListener {

    /**
     * Invoked immediately after a new RuleSet is successfully published or rolled back.
     *
     * @param activeSet the newly active, immutable RuleSet
     */
    void onRuleSetUpdated(RuleSet activeSet);
}