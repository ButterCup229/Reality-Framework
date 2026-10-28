package com.reality.neoforge.editor.selection;

import com.reality.common.target.TargetDescriptorFactory;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.target.TargetExplanation;
import com.reality.neoforge.target.NeoForgeTargetAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.Objects;
import java.util.Optional;

/**
 * Minimal target selection service for creators selecting blocks and entities in the world.
 */
public class TargetSelectionService {

    private final NeoForgeTargetAdapter adapter;
    private TargetDescriptor currentSelection;

    public TargetSelectionService() {
        this(new NeoForgeTargetAdapter());
    }

    public TargetSelectionService(NeoForgeTargetAdapter adapter) {
        this.adapter = Objects.requireNonNull(adapter, "adapter must not be null");
    }

    public TargetDescriptor selectBlock(Level level, BlockPos pos) {
        TargetDescriptor descriptor = adapter.fromBlock(level, pos);
        this.currentSelection = descriptor;
        return descriptor;
    }

    public TargetDescriptor selectEntity(Entity entity) {
        TargetDescriptor descriptor = adapter.fromEntity(entity);
        this.currentSelection = descriptor;
        return descriptor;
    }

    public void setSelection(TargetDescriptor descriptor) {
        this.currentSelection = descriptor;
    }

    public Optional<TargetDescriptor> getSelectedTarget() {
        return Optional.ofNullable(currentSelection);
    }

    public void clearSelection() {
        this.currentSelection = null;
    }

    /**
     * Explains how a candidate TargetSelector matches or mismatches the currently selected target.
     */
    public TargetExplanation testSelector(TargetSelector selector) {
        Objects.requireNonNull(selector, "selector must not be null");
        return TargetDescriptorFactory.explain(selector, currentSelection);
    }
}