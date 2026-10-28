package com.reality.neoforge.client.peek;

import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class PeekVertexDataTest {
    @Test void repeatingVertexDataRoundTripsExactlyAndReducesCpuStorage(){
        byte[] raw=new byte[32768];for(int i=0;i<raw.length;i++)raw[i]=(byte)(i%32);
        var packed=new PeekVertexData(raw);
        assertEquals(raw.length,packed.size());assertTrue(packed.storedSize()<raw.length/4);
        assertArrayEquals(raw,packed.unpack());assertArrayEquals(raw,packed.unpack());
    }
    @Test void randomAndEmptyDataDoNotExpandOrLoseBytes(){
        for(int size:new int[]{0,1,31,8192,40001}){
            var raw=new byte[size];new Random(size).nextBytes(raw);
            var packed=new PeekVertexData(raw);assertTrue(packed.storedSize()<=size);
            assertArrayEquals(raw,packed.unpack());
        }
    }
}
