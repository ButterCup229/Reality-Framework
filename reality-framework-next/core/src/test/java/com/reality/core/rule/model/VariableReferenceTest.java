package com.reality.core.rule.model;

import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VariableReferenceTest {
    @org.junit.jupiter.api.Test
    void dottedNamespaceIsNotMistakenForSubject() {
        assertEquals(VariableReference.player(com.reality.core.id.VariableId.parse("mod.name:stat")),VariableReference.parse("mod.name:stat"));
        assertEquals(VariableReference.observer(com.reality.core.id.VariableId.parse("mod.name:stat")),VariableReference.parse("observer.mod.name:stat"));
    }

    @Test
    void testPlayerReference() {
        VariableReference ref = VariableReference.player(VariableId.parse("reality:san"));
        assertEquals(VariableTargetType.PLAYER_SELF, ref.targetType());
        assertEquals(VariableId.parse("reality:san"), ref.variableId());
        assertEquals("player_self@reality:san", ref.asString());
    }

    @Test
    void testGlobalReference() {
        VariableReference ref = VariableReference.global(VariableId.parse("custom:world_curse"));
        assertEquals(VariableTargetType.GLOBAL, ref.targetType());
        assertEquals(VariableId.parse("custom:world_curse"), ref.variableId());
        assertEquals("global@custom:world_curse", ref.asString());
    }

    @Test
    void testSubjectReferences() {
        VariableReference obs = VariableReference.observer(VariableId.parse("reality:san"));
        assertEquals(VariableTargetType.OBSERVER, obs.targetType());

        VariableReference exec = VariableReference.executor(VariableId.parse("reality:rage"));
        assertEquals(VariableTargetType.EXECUTOR, exec.targetType());

        VariableReference item = VariableReference.heldItem(VariableId.parse("custom:kill_count"));
        assertEquals(VariableTargetType.HELD_ITEM, item.targetType());

        VariableReference target = VariableReference.target(VariableId.parse("custom:infection"));
        assertEquals(VariableTargetType.TARGET, target.targetType());
    }

    @Test
    void testParse() {
        VariableReference ref1 = VariableReference.parse("reality:fear");
        assertEquals(VariableTargetType.PLAYER_SELF, ref1.targetType());
        assertEquals(VariableId.parse("reality:fear"), ref1.variableId());

        VariableReference ref2 = VariableReference.parse("global@custom:event");
        assertEquals(VariableTargetType.GLOBAL, ref2.targetType());
        assertEquals(VariableId.parse("custom:event"), ref2.variableId());

        // Dot notation (T18 Section 8 & 40)
        VariableReference ref3 = VariableReference.parse("Observer.SAN");
        assertEquals(VariableTargetType.OBSERVER, ref3.targetType());
        assertEquals(VariableId.parse("reality:san"), ref3.variableId());

        VariableReference ref4 = VariableReference.parse("HeldItem.kill_count");
        assertEquals(VariableTargetType.HELD_ITEM, ref4.targetType());
        assertEquals(VariableId.parse("reality:kill_count"), ref4.variableId());

        VariableReference ref5 = VariableReference.parse("World.corruption");
        assertEquals(VariableTargetType.WORLD, ref5.targetType());
        assertEquals(VariableId.parse("reality:corruption"), ref5.variableId());
    }
}
