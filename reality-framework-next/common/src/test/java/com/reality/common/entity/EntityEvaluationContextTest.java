package com.reality.common.entity;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.rule.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityEvaluationContextTest {
    private static final VariableId ID = VariableId.parse("test:value");
    @Test void honorsDefaultsWithoutMaterializingSparseVariables() {
        var viewer = new SimpleVariableHolder(HolderType.PLAYER, "player") {
            @Override public boolean has(VariableId id) { return id.equals(ID); }
            @Override public double get(VariableId id) { return id.equals(ID) ? 100 : 0; }
        };
        var target = new SimpleVariableHolder(HolderType.ENTITY, "entity");
        var context = new EntityEvaluationContext(UUID.randomUUID(), viewer, target, SimpleVariableHolder.world(), 42, 15);
        assertTrue(viewer.snapshot().isEmpty());
        assertEquals(Optional.of(100.0), context.getVariableValue(VariableReference.observer(ID)));
        assertEquals(Optional.of(100.0), context.getVariableValue(VariableReference.player(ID)));
        assertTrue(context.getVariableValue(VariableReference.target(ID)).isEmpty());
        assertTrue(context.getVariableValue(VariableReference.world(ID)).isEmpty());
        assertTrue(context.getVariableValue(VariableReference.executor(ID)).isEmpty());
        assertTrue(target.snapshot().isEmpty());
    }
    @Test void contextsSeparateObserverTargetAndWorldAndRefreshPerEvaluation() {
        var viewer = SimpleVariableHolder.player("player");
        var target = new SimpleVariableHolder(HolderType.ENTITY, "entity");
        var world = SimpleVariableHolder.world();
        viewer.set(ID, 0); target.set(ID, 5); world.set(ID, 9);
        var context = new EntityEvaluationContext(UUID.randomUUID(), viewer, target, world, 42, 3);
        assertEquals(Optional.of(0.0), context.getVariableValue(VariableReference.observer(ID)));
        assertEquals(Optional.of(5.0), context.getVariableValue(VariableReference.of(VariableTargetType.HOLDER, ID)));
        assertEquals(Optional.of(9.0), context.getVariableValue(VariableReference.world(ID)));
        assertTrue(context.inDarkness());
        assertEquals(42, context.gameTime());
        target.reset(ID);
        var refreshed = new EntityEvaluationContext(context.observerId(), viewer, target, world, 43, 15);
        assertTrue(refreshed.getVariableValue(VariableReference.target(ID)).isEmpty());
    }
}
