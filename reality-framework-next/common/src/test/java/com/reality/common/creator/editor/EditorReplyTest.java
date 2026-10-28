package com.reality.common.creator.editor;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EditorReplyTest {
    @Test void successfulAndFailedRepliesBothReassembleBeforeDecodingUtf8() {
        for (boolean success : new boolean[]{true, false}) {
            var reply = new EditorReply();
            var id = UUID.randomUUID();
            // Split inside a multi-byte character as well as across a payload boundary.
            String text = "a".repeat(EditorTransfer.CHUNK_BYTES - 1) + "错误或结果".repeat(20);
            var chunks = EditorTransfer.split(text.getBytes(StandardCharsets.UTF_8));
            assertTrue(reply.accept(id, success, 0, chunks.size(), chunks.getFirst(), 0).isEmpty());
            var result = reply.accept(id, success, 1, chunks.size(), chunks.getLast(), 1).orElseThrow();
            assertEquals(success, result.success());
            assertEquals(text, result.body());
        }
    }

    @Test void changedStatusIdentityAndOutOfOrderRepliesAreRejected() {
        var id = UUID.randomUUID();
        for (int mode = 0; mode < 3; mode++) {
            var reply = new EditorReply();
            reply.accept(id, true, 0, 3, new byte[]{1}, 0);
            final int variant = mode;
            assertThrows(IllegalStateException.class, () -> reply.accept(
                    variant == 1 ? UUID.randomUUID() : id, variant != 0,
                    variant == 2 ? 2 : 1, 3, new byte[]{2}, 1));
        }
    }
}
