package com.reality.neoforge.client.state;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import java.util.Optional;

/**
 * Client-side cached mirror of draft rules synced from the server.
 * Completely isolated from runtime evaluation.
 */
public final class ClientDraftRulesCache extends ClientDraftCache<RuleDefinition> {

    private static final ClientDraftRulesCache INSTANCE = new ClientDraftRulesCache();

    private ClientDraftRulesCache() {}

    public static ClientDraftRulesCache getInstance() {
        return INSTANCE;
    }

    public Optional<RuleDefinition> findRule(RuleId id) {
        if (id == null) return Optional.empty();
        return getRules().stream().filter(r -> r.id().equals(id)).findFirst();
    }
}
