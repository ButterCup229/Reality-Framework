package com.reality.neoforge.client.peek;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeekRenderLayersTest {
    @Test void sodiumCutoutMatchesItsActualMaterialShaderWithoutChangingVanilla(){
        assertEquals(.1f,PeekRenderLayers.alphaCutoff(PeekRenderLayers.CUTOUT_MIPPED,true));
        assertEquals(.5f,PeekRenderLayers.alphaCutoff(PeekRenderLayers.CUTOUT_MIPPED,false));
        for(int layer=0;layer<PeekRenderLayers.COUNT;layer++)if(layer!=PeekRenderLayers.CUTOUT_MIPPED)
            assertEquals(PeekRenderLayers.alphaCutoff(layer),PeekRenderLayers.alphaCutoff(layer,true));
        assertThrows(IllegalArgumentException.class,()->PeekRenderLayers.alphaCutoff(-1,true));
    }
    @Test void foliageUsesTheNativeSeparateTextureFiltersWithoutBlending(){
        assertTrue(PeekRenderLayers.mipmap(PeekRenderLayers.CUTOUT_MIPPED));
        assertFalse(PeekRenderLayers.mipmap(PeekRenderLayers.CUTOUT));
        assertFalse(PeekRenderLayers.translucent(PeekRenderLayers.CUTOUT_MIPPED));
        assertFalse(PeekRenderLayers.translucent(PeekRenderLayers.CUTOUT));
        assertEquals(.1f,PeekRenderLayers.alphaCutoff(PeekRenderLayers.CUTOUT));
        assertEquals(.5f,PeekRenderLayers.alphaCutoff(PeekRenderLayers.CUTOUT_MIPPED));
    }
    @Test void solidAndTranslucentKeepTheirDifferentDepthAndAlphaContracts(){
        assertEquals(0,PeekRenderLayers.alphaCutoff(PeekRenderLayers.SOLID));
        assertTrue(PeekRenderLayers.mipmap(PeekRenderLayers.SOLID));
        assertTrue(PeekRenderLayers.mipmap(PeekRenderLayers.TRANSLUCENT));
        assertTrue(PeekRenderLayers.translucent(PeekRenderLayers.TRANSLUCENT));
        assertEquals(0f,PeekRenderLayers.alphaCutoff(PeekRenderLayers.TRANSLUCENT));
        assertEquals(.1f,PeekRenderLayers.alphaCutoff(PeekRenderLayers.TRIPWIRE));
        assertTrue(PeekRenderLayers.translucent(PeekRenderLayers.TRIPWIRE));
        assertThrows(IllegalArgumentException.class,()->PeekRenderLayers.mipmap(5));
    }
}
