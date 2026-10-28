package com.reality.core.container;

import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Definition of a Personal Container configuration with optional condition-gated branches.
 * <p>
 * If conditional branches are defined, the container resolves to different effective
 * containers, titles, and layouts depending on the interacting player's runtime variables.
 */
public record PersonalContainerDefinition(
        ContainerId id,
        boolean personal,
        int slotCount,
        String title,
        Optional<ContainerLocation> location,
        List<ConditionalContainerBranch> branches
) {

    public static final int DEFAULT_SLOT_COUNT = 27;
    public static final String DEFAULT_TITLE = "Personal Container";

    public PersonalContainerDefinition {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(location, "location must not be null");
        branches = branches != null ? List.copyOf(branches) : List.of();
        if (slotCount <= 0 || slotCount > 54) {
            throw new IllegalArgumentException("slotCount must be between 1 and 54: " + slotCount);
        }
    }

    public PersonalContainerDefinition(
            ContainerId id,
            boolean personal,
            int slotCount,
            String title,
            Optional<ContainerLocation> location
    ) {
        this(id, personal, slotCount, title, location, List.of());
    }

    /**
     * Resolves the effective target container ID based on the player's variable values.
     * Evaluates branches in priority order; returns default ID if no branch matches.
     */
    public ContainerId resolveEffectiveContainerId(ConditionEvaluationContext context) {
        if (context != null) {
            for (ConditionalContainerBranch branch : branches) {
                if (branch.matches(context)) {
                    return branch.targetContainerId();
                }
            }
        }
        return id;
    }

    /**
     * Resolves the effective title based on the player's variable values.
     */
    public String resolveEffectiveTitle(ConditionEvaluationContext context) {
        if (context != null) {
            for (ConditionalContainerBranch branch : branches) {
                if (branch.matches(context)) {
                    return branch.title();
                }
            }
        }
        return title;
    }

    /**
     * Resolves the effective slot count based on the player's variable values.
     */
    public int resolveEffectiveSlotCount(ConditionEvaluationContext context) {
        if (context != null) {
            for (ConditionalContainerBranch branch : branches) {
                if (branch.matches(context)) {
                    return branch.slotCount();
                }
            }
        }
        return slotCount;
    }

    public static Builder builder(ContainerId id) {
        return new Builder(id);
    }

    public static final class Builder {
        private final ContainerId id;
        private boolean personal = true;
        private int slotCount = DEFAULT_SLOT_COUNT;
        private String title = DEFAULT_TITLE;
        private ContainerLocation location = null;
        private final List<ConditionalContainerBranch> branches = new ArrayList<>();

        public Builder(ContainerId id) {
            this.id = Objects.requireNonNull(id, "id must not be null");
        }

        public Builder personal(boolean personal) {
            this.personal = personal;
            return this;
        }

        public Builder slotCount(int slotCount) {
            this.slotCount = slotCount;
            return this;
        }

        public Builder title(String title) {
            this.title = Objects.requireNonNull(title, "title must not be null");
            return this;
        }

        public Builder location(ContainerLocation location) {
            this.location = location;
            return this;
        }

        public Builder branch(ConditionalContainerBranch branch) {
            if (branch != null) {
                this.branches.add(branch);
            }
            return this;
        }

        public Builder branches(List<ConditionalContainerBranch> branches) {
            if (branches != null) {
                this.branches.addAll(branches);
            }
            return this;
        }

        public PersonalContainerDefinition build() {
            return new PersonalContainerDefinition(
                    id,
                    personal,
                    slotCount,
                    title,
                    Optional.ofNullable(location),
                    branches
            );
        }
    }
}
