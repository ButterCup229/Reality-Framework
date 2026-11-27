package com.reality.neoforge.client.state;

import com.reality.core.event.EventActionRule;
import java.util.Optional;

/**
 * Client-side cached mirror of draft event rules synced from the server.
 * Isolated from runtime evaluation.
 */
public final class ClientDraftEventRulesCache extends ClientDraftCache<EventActionRule> {

    private static final ClientDraftEventRulesCache INSTANCE = new ClientDraftEventRulesCache();

    private ClientDraftEventRulesCache() {}

    public static ClientDraftEventRulesCache getInstance() {
        return INSTANCE;
    }

    public Optional<EventActionRule> findRule(String ruleId) {
        if (ruleId == null) return Optional.empty();
        return getRules().stream().filter(r -> r.ruleId().equals(ruleId)).findFirst();
    }
}
