package com.reality.neoforge.action;

import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import com.reality.core.holder.SimpleVariableHolder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("NeoForgeActionExecutor Unit Tests")
class NeoForgeActionExecutorTest {

    @Test
    @DisplayName("onServerAction gracefully handles null server")
    void testOnServerActionWithNullServer() {
        NeoForgeActionExecutor executor = new NeoForgeActionExecutor(() -> null);

        SimpleVariableHolder target = SimpleVariableHolder.player("test-uuid");
        EventContext context = EventContext.builder(EventType.INTERVAL, "test").build();
        ActionDefinition action = ActionDefinition.damage(5.0);

        // Should not throw even when server is null
        assertDoesNotThrow(() -> executor.onServerAction(action, target, context));
    }

    @Test
    @DisplayName("onVisualAction handles action without exception")
    void testOnVisualAction() {
        NeoForgeActionExecutor executor = new NeoForgeActionExecutor(() -> null);

        SimpleVariableHolder target = SimpleVariableHolder.player("test-uuid");
        EventContext context = EventContext.builder(EventType.INTERVAL, "test").build();
        ActionDefinition visualAction = ActionDefinition.setModel("test_model");

        assertDoesNotThrow(() -> executor.onVisualAction(visualAction, target, context));
    }
}
