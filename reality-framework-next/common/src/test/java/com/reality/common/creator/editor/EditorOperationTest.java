package com.reality.common.creator.editor;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EditorOperationTest {
    @Test void everyRouteAndGatewayIsUniqueAndReversible() {
        var routes = new HashSet<String>();
        var gateways = new HashSet<String>();
        for (var operation : EditorOperation.values()) {
            assertTrue(routes.add(operation.path() + " " + operation.method()));
            assertTrue(gateways.add(operation.gateway()));
            assertTrue(EditorOperation.knownPath(operation.path()));
            assertEquals(operation, EditorOperation.route(operation.path(), operation.method()).orElseThrow());
            assertEquals(operation, EditorOperation.fromGateway(operation.gateway()));
            assertTrue(EditorOperation.route(operation.path(), "DELETE").isEmpty());
            if (operation.local()) assertThrows(IllegalStateException.class, operation::wireAction);
            else assertEquals(operation.name(), operation.wireAction());
        }
        assertEquals(16, routes.size());
        assertFalse(EditorOperation.knownPath("/api/state/extra"));
        assertThrows(IllegalArgumentException.class, () -> EditorOperation.fromGateway("PUT_UNKNOWN"));
    }

    @Test void routeSpecificBodyPoliciesStayExplicit() {
        assertEquals(2048, EditorOperation.SKIN_PREVIEW.bodyLimit());
        assertEquals(2048, EditorOperation.DRAFT_BACKUPS.bodyLimit());
        assertEquals(2048, EditorOperation.ABANDON_WAIT.bodyLimit());
        assertEquals(EditorTransfer.MAX_BYTES, EditorOperation.RENDER_PREVIEW.bodyLimit());
        assertTrue(EditorOperation.READ_DIAGNOSTICS.emptyBody());
        assertTrue(EditorOperation.YSM_MODELS.emptyBody());
        assertTrue(EditorOperation.CURRENT_CONTEXT.emptyBody());
        assertTrue(EditorOperation.CURRENT_CONTEXT.local());
        assertFalse(EditorOperation.CURRENT_CONTEXT.writes());
        assertFalse(EditorOperation.READ_DRAFT.emptyBody());
    }
}
