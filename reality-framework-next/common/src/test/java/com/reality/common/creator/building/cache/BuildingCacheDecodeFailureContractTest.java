package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.zip.DeflaterOutputStream;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCacheDecodeFailureContractTest {
    private static byte[] fixture(String state, int first, int maskLength, byte[] mask, boolean trailing) throws IOException {
        var packed=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new DeflaterOutputStream(packed))) {
            out.writeInt(0x52464331);out.writeInt(1);
            byte[] text=state.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            out.writeShort(text.length);out.write(text);
            for(int i=0;i<4096;i++)out.writeShort(i==0?first:0);
            out.writeInt(maskLength);out.write(mask);
            if(trailing)out.writeByte(42);
        }
        return packed.toByteArray();
    }

    @Test void tailErrorsPrecedeBlankStateSemantics() throws Exception {
        var e=assertThrows(IOException.class,()->BuildingCacheBlob.decode(fixture(" ",1,0,new byte[0],true)));
        assertEquals("Invalid cache tail",e.getMessage());assertNull(e.getCause());
    }
    @Test void invalidMaskPrecedesBlankStateSemantics() throws Exception {
        var e=assertThrows(IOException.class,()->BuildingCacheBlob.decode(fixture(" ",1,-1,new byte[0],false)));
        assertEquals("Invalid light mask",e.getMessage());assertNull(e.getCause());
    }
    @Test void missingManagedCellPreservesNestedFailure() throws Exception {
        var e=assertThrows(IOException.class,()->BuildingCacheBlob.decode(fixture("minecraft:stone",0,1,new byte[]{1},false)));
        assertEquals("Invalid cache contents",e.getMessage());
        assertEquals(IllegalArgumentException.class,e.getCause().getClass());
        assertEquals("Missing managed cell",e.getCause().getMessage());
    }
    @Test void blankStateStillRejectedAfterValidTail() throws Exception {
        var e=assertThrows(IOException.class,()->BuildingCacheBlob.decode(fixture(" ",1,0,new byte[0],false)));
        assertEquals("Invalid cache contents",e.getMessage());
        assertEquals("Invalid block state",e.getCause().getMessage());
    }
}
