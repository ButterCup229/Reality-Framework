package com.reality.common.creator.building.cache;

import com.reality.common.creator.building.BuildingScene;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSectionManifestTest {
    private static BuildingScene.ProjectionSlice slice(Map<String,BuildingScene.Cell> cells) {
        var box=new BuildingScene.Box(new BuildingScene.Pos(-16,-16,-16),new BuildingScene.Pos(-1,-1,-1));
        return new BuildingScene.ProjectionSlice(Map.copyOf(cells),Map.copyOf(cells),Map.of(),box,box,true,false,false);
    }
    @Test void manifestRoundTripsAndRejectsMalformedBounds() throws Exception {
        var manifest=new BuildingSectionManifest("a".repeat(64),List.of("b".repeat(64),"c".repeat(64)));
        assertEquals(manifest,BuildingSectionManifest.decode(manifest.encode()));
        assertThrows(java.io.IOException.class,()->BuildingSectionManifest.decode(Arrays.copyOf(manifest.encode(),manifest.encode().length-1)));
        assertThrows(java.io.IOException.class,()->BuildingSectionManifest.decode(Arrays.copyOf(manifest.encode(),manifest.encode().length+1)));
        var bad=manifest.encode();bad[4]=33;
        assertThrows(java.io.IOException.class,()->BuildingSectionManifest.decode(bad));
        assertThrows(IllegalArgumentException.class,()->new BuildingSectionManifest("../bad",List.of("a".repeat(64))));
        assertThrows(IllegalArgumentException.class,()->new BuildingSectionManifest("a".repeat(64),List.of()));
    }
    @Test void overlappingCardsComposeWithExplicitAirAndDoNotDiscloseHiddenCells() throws Exception {
        var high=slice(Map.of("-16,-16,-16",new BuildingScene.Cell("minecraft:air"),"-15,-16,-16",new BuildingScene.Cell("minecraft:glass")));
        var low=slice(Map.of("-16,-16,-16",new BuildingScene.Cell("minecraft:diamond_block"),"-14,-16,-16",new BuildingScene.Cell("minecraft:stone")));
        var compiled=BuildingLayerCompiler.compile(List.of(high,low));
        assertEquals(2,compiled.contents().size());assertEquals(3,compiled.coverage().cardinality());
        var parts=new ArrayList<BuildingCacheBlob>();
        for(var content:compiled.contents()){BuildingCacheBlob.verify(content.hash(),content.bytes());parts.add(BuildingCacheBlob.decode(content.bytes()));}
        assertNull(parts.get(1).state(0));assertFalse(compiled.palette().contains("minecraft:diamond_block"));
        var composed=BuildingSectionManifest.compose(parts);
        assertEquals("minecraft:air",composed.state(0));assertEquals("minecraft:glass",composed.state(256));assertEquals("minecraft:stone",composed.state(512));
        assertTrue(composed.managed(0));assertNull(composed.state(513));
        BuildingCacheBlob.verify(compiled.manifest().result(),composed.encode());
    }
    @Test void repeatedRecipesAreContentStableAndCopiesAreDefensive() throws Exception {
        var source=slice(Map.of("-1,-1,-1",new BuildingScene.Cell("minecraft:stone")));
        var a=BuildingLayerCompiler.compile(List.of(source));var b=BuildingLayerCompiler.compile(List.of(source));
        assertEquals(a.manifest(),b.manifest());assertEquals(1,a.contents().size());
        assertEquals(a.manifest().result(),a.manifest().layers().getFirst());
        a.coverage().clear();assertEquals(1,a.coverage().cardinality());
        var bytes=a.contents().getFirst().bytes();bytes[0]^=1;
        BuildingCacheBlob.verify(a.contents().getFirst().hash(),a.contents().getFirst().bytes());
    }
    @Test void compositionPreservesOwnershipAndPriority() {
        var top=new String[4096];top[1]="minecraft:air";
        var bottom=new String[4096];bottom[1]="minecraft:stone";bottom[2]="minecraft:glass";
        var managed=new BitSet();managed.set(1,3);
        var result=BuildingSectionManifest.compose(List.of(new BuildingCacheBlob(top,new BitSet()),new BuildingCacheBlob(bottom,managed)));
        assertEquals("minecraft:air",result.state(1));assertFalse(result.managed(1));assertTrue(result.managed(2));
    }
}
