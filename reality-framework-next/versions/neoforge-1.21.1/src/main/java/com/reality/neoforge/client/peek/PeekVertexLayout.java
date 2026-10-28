package com.reality.neoforge.client.peek;

import java.nio.ByteBuffer;
import java.util.List;

/** Copies named vertex fields, never assumes a renderer's extended stride is vanilla BLOCK. */
public final class PeekVertexLayout {
    private PeekVertexLayout() {}
    public record Field(int sourceOffset, int targetOffset, int bytes) {}

    public static byte[] copy(ByteBuffer source, int vertices, int sourceStride, int targetStride,
                              List<Field> fields) {
        if (vertices < 0 || sourceStride <= 0 || targetStride <= 0
                || source.remaining() != Math.multiplyExact(vertices, sourceStride))
            throw new IllegalArgumentException("Invalid source vertex layout");
        for (var field : fields) {
            if (field.bytes() <= 0 || field.sourceOffset() < 0 || field.targetOffset() < 0
                    || field.sourceOffset() > sourceStride - field.bytes()
                    || field.targetOffset() > targetStride - field.bytes())
                throw new IllegalArgumentException("Invalid vertex field mapping");
        }
        var result = new byte[Math.multiplyExact(vertices, targetStride)];
        int start = source.position();
        for (int vertex = 0; vertex < vertices; vertex++) {
            for (var field : fields) {
                source.get(start + vertex * sourceStride + field.sourceOffset(), result,
                        vertex * targetStride + field.targetOffset(), field.bytes());
            }
        }
        return result;
    }
}
