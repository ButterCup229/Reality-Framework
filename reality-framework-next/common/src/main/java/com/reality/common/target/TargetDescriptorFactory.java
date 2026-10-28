package com.reality.common.target;

import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.core.target.EntityTargetIdentity;
import com.reality.core.target.TargetExplanation;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

/**
 * Pure Java factory and matching inspector for {@link TargetDescriptor}.
 */
public final class TargetDescriptorFactory {

    private TargetDescriptorFactory() {}

    /**
     * Builds a TargetDescriptor for a world block.
     */
    public static TargetDescriptor createBlockDescriptor(
            BlockTargetIdentity identity,
            TargetKey blockTypeKey,
            Set<TargetKey> tagKeys
    ) {
        Objects.requireNonNull(identity, "identity must not be null");
        Objects.requireNonNull(blockTypeKey, "blockTypeKey must not be null");
        Set<TargetKey> tags = (tagKeys != null) ? tagKeys : Collections.emptySet();
        return new TargetDescriptor(identity.toInstanceKey(), blockTypeKey, tags);
    }

    /**
     * Builds a TargetDescriptor for an entity.
     */
    public static TargetDescriptor createEntityDescriptor(
            EntityTargetIdentity identity,
            Set<TargetKey> tagKeys
    ) {
        Objects.requireNonNull(identity, "identity must not be null");
        Set<TargetKey> tags = (tagKeys != null) ? tagKeys : Collections.emptySet();
        return new TargetDescriptor(identity.toInstanceKey(), identity.typeKey(), tags);
    }

    /**
     * Inspects a TargetSelector against a candidate TargetDescriptor, returning
     * a detailed human- and creator-readable explanation.
     */
    public static TargetExplanation explain(TargetSelector selector, TargetDescriptor descriptor) {
        Objects.requireNonNull(selector, "selector must not be null");
        if (descriptor == null) {
            return TargetExplanation.missingTarget(selector);
        }

        return switch (selector.scope()) {
            case GLOBAL -> TargetExplanation.matchedGlobal();
            case TYPE -> {
                if (selector.key().equals(descriptor.typeKey())) {
                    yield TargetExplanation.matchedType(selector.key());
                } else {
                    yield TargetExplanation.mismatchedType(selector.key(), descriptor.typeKey());
                }
            }
            case GROUP_OR_TAG -> {
                if (descriptor.groupOrTagKeys().contains(selector.key())) {
                    yield TargetExplanation.matchedGroupOrTag(selector.key());
                } else {
                    yield TargetExplanation.mismatchedGroupOrTag(selector.key(), descriptor.groupOrTagKeys());
                }
            }
            case INSTANCE -> {
                if (selector.key().equals(descriptor.instanceKey())) {
                    yield TargetExplanation.matchedInstance(selector.key());
                } else {
                    yield TargetExplanation.mismatchedInstance(selector.key(), descriptor.instanceKey());
                }
            }
        };
    }
}