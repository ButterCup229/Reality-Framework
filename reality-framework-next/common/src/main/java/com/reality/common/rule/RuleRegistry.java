package com.reality.common.rule;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;

import java.util.Collection;
import java.util.Optional;

/**
 * Registry storing active rule definitions.
 */
public interface RuleRegistry {

    /** Registers or updates a rule definition. */
    void register(RuleDefinition rule);

    /** Looks up a rule definition by its unique identifier. */
    Optional<RuleDefinition> find(RuleId id);

    /** Returns all registered rules in deterministic order. */
    Collection<RuleDefinition> all();

    /** Unregisters a rule definition. */
    boolean unregister(RuleId id);

    /** Clears all registered rules. */
    void clear();
}