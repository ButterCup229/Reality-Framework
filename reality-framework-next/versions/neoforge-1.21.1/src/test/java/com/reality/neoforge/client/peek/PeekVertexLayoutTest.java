package com.reality.neoforge.client.peek;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PeekVertexLayoutTest {
    @Test void extendedAndReorderedFieldsRetainEveryVanillaByteWithoutMutatingSource() {
        var source=ByteBuffer.allocate(7+2*52);
        for(int i=0;i<source.capacity();i++)source.put(i,(byte)(i+1));
        source.position(7);
        var fields=List.of(new PeekVertexLayout.Field(0,0,12),
                new PeekVertexLayout.Field(32,12,4),new PeekVertexLayout.Field(16,16,8),
                new PeekVertexLayout.Field(40,24,4),new PeekVertexLayout.Field(28,28,3));
        var result=PeekVertexLayout.copy(source,2,52,32,fields);
        assertEquals(7,source.position());assertEquals(64,result.length);
        for(int vertex=0;vertex<2;vertex++)for(var field:fields)for(int i=0;i<field.bytes();i++)
            assertEquals(source.get(7+vertex*52+field.sourceOffset()+i),result[vertex*32+field.targetOffset()+i]);
        assertEquals(0,result[31]);assertEquals(0,result[63],"target padding is deterministic");
    }
    @Test void exactFormatAndMalformedLayouts() {
        var source=ByteBuffer.allocate(64);for(int i=0;i<64;i++)source.put(i,(byte)i);
        var identity=List.of(new PeekVertexLayout.Field(0,0,32));
        assertArrayEquals(source.array(),PeekVertexLayout.copy(source,2,32,32,identity));
        assertThrows(IllegalArgumentException.class,()->PeekVertexLayout.copy(source,2,52,32,identity));
        assertThrows(IllegalArgumentException.class,()->PeekVertexLayout.copy(source,2,32,32,
                List.of(new PeekVertexLayout.Field(-1,0,12))));
        assertThrows(IllegalArgumentException.class,()->PeekVertexLayout.copy(source,2,32,32,
                List.of(new PeekVertexLayout.Field(24,0,12))));
        assertThrows(IllegalArgumentException.class,()->PeekVertexLayout.copy(source,2,32,32,
                List.of(new PeekVertexLayout.Field(0,31,12))));
    }
}
