package com.reality.neoforge.creator.content;

import com.reality.common.creator.editor.EditorOperation;
import com.reality.neoforge.network.creator.ExternalEditorRequestPayload;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EditorOperationWireContractTest {
    @Test void sharedRoutesPreserveExistingWireActionsAndOrdinals() {
        var expected = List.of("READ_DRAFT", "SAVE_DRAFT", "LIST_RULES", "SET_RULE_ENABLED", "GIVE_CONTENT",
                "LIVE_VARIABLES", "PUBLISH_CONTENT", "INSTANCE_CONTENT", "READ_DIAGNOSTICS", "ABANDON_WAIT",
                "DRAFT_BACKUPS", "MEDIA_UPLOAD");
        assertEquals(expected, Arrays.stream(ExternalEditorRequestPayload.Action.values()).map(Enum::name).toList());
        assertEquals(expected.size(), Arrays.stream(EditorOperation.values()).filter(operation -> !operation.local()).count());
        for (var operation : EditorOperation.values()) {
            if (!operation.local()) assertNotNull(ExternalEditorRequestPayload.Action.valueOf(operation.wireAction()));
        }
    }
}
