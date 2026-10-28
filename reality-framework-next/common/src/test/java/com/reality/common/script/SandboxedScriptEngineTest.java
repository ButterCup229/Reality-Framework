package com.reality.common.script;

import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.script.RealityScriptAst;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.*;

class SandboxedScriptEngineTest {

    private final SandboxedScriptEngine engine = new SandboxedScriptEngine();

    @Test
    void testSecurityValidationRejectsArbitraryJava() {
        String dangerous1 = "Runtime.getRuntime().exec(\"calc.exe\");";
        SandboxedScriptEngine.ScriptValidationResult res1 = engine.validate(dangerous1);
        assertFalse(res1.isValid());
        assertTrue(res1.errors().stream().anyMatch(e -> e.contains("Forbidden token 'runtime'")));

        String dangerous2 = "import java.io.File;\nFile f = new File(\"/\");";
        SandboxedScriptEngine.ScriptValidationResult res2 = engine.validate(dangerous2);
        assertFalse(res2.isValid());
        assertTrue(res2.errors().stream().anyMatch(e -> e.contains("Forbidden token 'import'")));

        String dangerous3 = "System.exit(0);";
        SandboxedScriptEngine.ScriptValidationResult res3 = engine.validate(dangerous3);
        assertFalse(res3.isValid());
        assertTrue(res3.errors().stream().anyMatch(e -> e.contains("Forbidden token 'system'")));
    }

    @Test
    void testValidScriptCompilationAndExecution() {
        String script = """
                if (executor.sanity < 30) {
                    executor.sanity += 10;
                    executor.effect("minecraft:speed", 200, 1);
                }
                """;

        SandboxedScriptEngine.ScriptValidationResult valRes = engine.validate(script);
        assertTrue(valRes.isValid(), () -> "Validation failed with: " + valRes.errors());

        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        player.set(VariableId.parse("reality:sanity"), 20.0);

        RealityScriptAst.ScriptExecutionContext ctx = new RealityScriptAst.ScriptExecutionContext(
                player, player, null, null, null
        );

        SandboxedScriptEngine.ScriptExecutionResult execution = engine.execute(script, ctx);
        assertEquals(1, execution.topLevelStatementCount());

        // SAN remains unchanged until the normal server action pipeline applies
        // the emitted ADD_VARIABLE action.
        assertEquals(20.0, player.get(VariableId.parse("reality:sanity")));

        // Variable action and gameplay action are both emitted.
        assertEquals(2, ctx.getEmittedActions().size());
        assertEquals(com.reality.core.action.ActionType.ADD_VARIABLE, ctx.getEmittedActions().get(0).action().type());
        assertEquals("minecraft:speed", ctx.getEmittedActions().get(1).action().key());
    }

    @Test
    void multiVariableAndConditionEmitsActionsOnlyWhenBothSubjectsMatch() {
        String script = """
                if (executor.reality:sanity < 30 && heldItem.reality:kill_count >= 5) {
                    executor.effect("minecraft:strength", 100, 1);
                }
                """;
        assertTrue(engine.validate(script).isValid());

        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        player.set(VariableId.parse("reality:sanity"), 20.0);
        SimpleVariableHolder item = new SimpleVariableHolder(HolderType.ITEM, "item-1");
        item.set(VariableId.parse("reality:kill_count"), 5.0);
        RealityScriptAst.ScriptExecutionContext context = new RealityScriptAst.ScriptExecutionContext(
                player, player, null, item, null
        );

        engine.execute(script, context);
        assertEquals(1, context.getEmittedActions().size());
        assertEquals("minecraft:strength", context.getEmittedActions().get(0).action().key());
    }

    @Test
    void rejectsUnclosedBlocksAndOversizedSourceBeforeExecution() {
        assertFalse(engine.validate("if (executor.sanity < 30) {\n executor.sanity += 1;").isValid());
        assertFalse(engine.validate("x".repeat(SandboxedScriptEngine.MAX_SOURCE_CHARACTERS + 1)).isValid());
    }

    @Test
    void testScriptSyntaxErrorHandling() {
        String badScript = "invalid syntax without assignment or call";
        SandboxedScriptEngine.ScriptValidationResult res = engine.validate(badScript);
        assertFalse(res.isValid());
        assertTrue(res.errors().get(0).contains("Syntax Error"));
    }
}
