package com.reality.core.script;

import com.reality.core.action.ActionDefinition;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.rule.model.VariableTargetType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RealityScriptAstTest {

    @Test
    void testScriptExecutionEmitsValidatedVariableAndGameplayActions() {
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");
        player.set(VariableId.parse("reality:sanity"), 15.0);

        SimpleVariableHolder heldItem = new SimpleVariableHolder(HolderType.ITEM, "i1");
        heldItem.set(VariableId.parse("custom:kill_count"), 60.0);

        RealityScriptAst.ScriptExecutionContext context = new RealityScriptAst.ScriptExecutionContext(
                player, player, null, heldItem, null, 100
        );

        // AST:
        // if (executor.sanity < 20 && heldItem.kill_count >= 50) {
        //     executor.sanity += 5;
        //     heldItem.enchant("minecraft:sharpness", 3);
        // }
        RealityScriptAst.Expression cond = new RealityScriptAst.BinaryExpression(
                new RealityScriptAst.BinaryExpression(
                        new RealityScriptAst.VariableExpression(VariableTargetType.EXECUTOR, VariableId.parse("reality:sanity")),
                        "<",
                        new RealityScriptAst.LiteralExpression(20.0)
                ),
                "&&",
                new RealityScriptAst.BinaryExpression(
                        new RealityScriptAst.VariableExpression(VariableTargetType.HELD_ITEM, VariableId.parse("custom:kill_count")),
                        ">=",
                        new RealityScriptAst.LiteralExpression(50.0)
                )
        );

        RealityScriptAst.Statement assign = new RealityScriptAst.VariableAssignStatement(
                VariableTargetType.EXECUTOR,
                VariableId.parse("reality:sanity"),
                "+=",
                new RealityScriptAst.LiteralExpression(5.0)
        );

        RealityScriptAst.Statement actionStmt = new RealityScriptAst.ActionStatement(
                VariableTargetType.HELD_ITEM,
                ActionDefinition.enchantment("minecraft:sharpness", 3)
        );

        RealityScriptAst.IfStatement ifStmt = new RealityScriptAst.IfStatement(
                cond,
                List.of(assign, actionStmt),
                List.of()
        );

        ifStmt.execute(context);

        // AST does not mutate a holder directly: the normal authoritative
        // EventDispatcher action pipeline owns that mutation.
        assertEquals(15.0, player.get(VariableId.parse("reality:sanity")));

        // Verify variable and enchantment actions were recorded in order.
        List<RealityScriptAst.TargetedAction> actions = context.getEmittedActions();
        assertEquals(2, actions.size());
        assertEquals(VariableTargetType.EXECUTOR, actions.get(0).subject());
        assertEquals(com.reality.core.action.ActionType.ADD_VARIABLE, actions.get(0).action().type());
        assertEquals(VariableTargetType.HELD_ITEM, actions.get(1).subject());
        assertEquals("minecraft:sharpness", actions.get(1).action().key());
    }

    @Test
    void testExecutionBudgetExceeded() {
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");
        // Budget limited to only 3 steps
        RealityScriptAst.ScriptExecutionContext context = new RealityScriptAst.ScriptExecutionContext(
                player, player, null, null, null, 3
        );

        RealityScriptAst.Statement assign = new RealityScriptAst.VariableAssignStatement(
                VariableTargetType.EXECUTOR,
                VariableId.parse("reality:sanity"),
                "+=",
                new RealityScriptAst.LiteralExpression(1.0)
        );

        // Running it 5 times should exceed budget
        assertThrows(RealityScriptAst.ScriptExecutionException.class, () -> {
            for (int i = 0; i < 5; i++) {
                assign.execute(context);
            }
        });
    }
}
