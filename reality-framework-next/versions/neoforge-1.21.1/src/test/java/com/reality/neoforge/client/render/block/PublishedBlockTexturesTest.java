package com.reality.neoforge.client.render.block;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublishedBlockTexturesTest {
    @Test void remapsOnlyAtlasUvsWithoutChangingTargetGeometryColorLightOrNormals(){
        int[] source=new int[32];for(int i=0;i<source.length;i++)source[i]=i+71;
        for(int vertex=0;vertex<4;vertex++){
            source[vertex*8+4]=Float.floatToRawIntBits(.25f+.0625f*vertex);
            source[vertex*8+5]=Float.floatToRawIntBits(.625f-.03125f*vertex);
        }
        var copy=source.clone();var result=PublishedBlockTextures.remapVertices(source,.25f,.5f,.5f,.625f,.75f,.875f,.125f,.375f);
        assertArrayEquals(copy,source,"native baked quads must never be mutated");assertNotSame(source,result);
        for(int i=0;i<32;i++){
            if(i%8==4)assertEquals(.75f+.03125f*(i/8),Float.intBitsToFloat(result[i]),1e-6);
            else if(i%8==5)assertEquals(.375f-.0625f*(i/8),Float.intBitsToFloat(result[i]),1e-6);
            else assertEquals(source[i],result[i]);
        }
    }
    @Test void retainsAdditionalVertexFieldsAndRejectsUnsupportedLayouts(){
        var extended=new int[40];for(int i=0;i<40;i++)extended[i]=Float.floatToRawIntBits(.5f);
        var result=PublishedBlockTextures.remapVertices(extended,0,1,0,1,.25f,.5f,.5f,.75f);
        assertNotNull(result);assertEquals(40,result.length);
        for(int vertex=0;vertex<4;vertex++)for(int offset:new int[]{0,1,2,3,6,7,8,9})assertEquals(extended[vertex*10+offset],result[vertex*10+offset]);
        assertNull(PublishedBlockTextures.remapVertices(new int[7],0,1,0,1,0,1,0,1));
        assertNull(PublishedBlockTextures.remapVertices(new int[16],0,1,0,1,0,1,0,1));
        assertNull(PublishedBlockTextures.remapVertices(extended,0,0,0,1,0,1,0,1));
    }
}
