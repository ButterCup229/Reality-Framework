package com.reality.neoforge.client.peek;

import org.junit.jupiter.api.Test;
import java.nio.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekBatchGeometryTest {
    @Test void regionOriginsUseFloorIncludingNegativeWorldCoordinates(){
        assertEquals(-64,PeekBatchGeometry.regionOrigin(-1));
        assertEquals(-64,PeekBatchGeometry.regionOrigin(-64));
        assertEquals(-128,PeekBatchGeometry.regionOrigin(-65));
        assertEquals(0,PeekBatchGeometry.regionOrigin(63));
        assertEquals(64,PeekBatchGeometry.regionOrigin(64));
        assertEquals(29_999_936,PeekBatchGeometry.regionOrigin(29_999_999));
    }
    @Test void batchingTranslatesOnlyPositionPreservingPackedUvLightAndColor(){
        var input=ByteBuffer.allocate(64).order(ByteOrder.nativeOrder());
        for(int i=0;i<64;i++)input.put(i,(byte)(i+1));
        input.putFloat(0,.25f).putFloat(4,1.5f).putFloat(8,15.75f);
        input.putFloat(32,2).putFloat(36,3).putFloat(40,4);
        var original=input.array().clone();
        var output=ByteBuffer.allocate(96).order(ByteOrder.nativeOrder());output.position(32);
        PeekBatchGeometry.append(output,input.array(),32,0,48,16,32);
        assertEquals(96,output.position());
        assertEquals(48.25f,output.getFloat(32));assertEquals(17.5f,output.getFloat(36));
        assertEquals(47.75f,output.getFloat(40));assertEquals(50,output.getFloat(64));
        for(int vertex=0;vertex<2;vertex++)for(int i=12;i<32;i++)
            assertEquals(original[vertex*32+i],output.get(32+vertex*32+i));
        assertArrayEquals(original,input.array(),"Retained section data must stay reusable");
        assertThrows(IllegalArgumentException.class,()->PeekBatchGeometry.append(output,new byte[31],32,0,0,0,0));
    }
}
