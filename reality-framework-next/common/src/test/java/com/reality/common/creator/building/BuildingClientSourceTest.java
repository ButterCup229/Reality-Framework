package com.reality.common.creator.building;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import com.reality.common.creator.building.cache.BuildingCacheInventoryHint;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.util.BitSet;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingClientSourceTest {
    @Test void publishedSparseSourceExpandsToTheAuthorizedLayerOnly() throws IOException {
        var section=new BuildingScene.Pos(-1,0,2);
        var box=new BuildingScene.Box(new BuildingScene.Pos(-16,0,32),new BuildingScene.Pos(-1,15,47));
        var saved=new BuildingScene.Cell[4096];
        saved[17]=new BuildingScene.Cell("minecraft:stone");
        saved[2031]=new BuildingScene.Cell("minecraft:cave_air");
        var slice=BuildingCellMap.Slice.compact(box.min(),saved);
        slice=BuildingPreparedSlice.decode(section.key(),BuildingPreparedSlice.encode(slice));
        var coverage=BuildingProjectionCells.cover(slice,section,box,null);
        var layer=new BuildingScene.ProjectionSlice(coverage,Map.of(),slice,box,box,false,false,true);
        var source=layer.preparedForClient(section);
        assertNotNull(source);
        var data=BuildingCacheBlob.withOwnedAir(source.contents().getFirst().bytes());
        var decoded=BuildingCacheBlob.decode(data);
        var cells=layer.localCells(section);
        for(int i=0;i<4096;i++){
            assertTrue(decoded.managed(i));
            assertEquals(cells[i].block(),decoded.state(i));
        }
        assertArrayEquals(data,decoded.encode());
        assertNull(layer.preparedForClient(new BuildingScene.Pos(0,0,2)));
        var clipped=new BuildingScene.Box(box.min(),new BuildingScene.Pos(-2,15,47));
        assertNull(new BuildingScene.ProjectionSlice(coverage,Map.of(),slice,box,clipped,false,false,true).preparedForClient(section));
        assertNull(new BuildingScene.ProjectionSlice(slice,Map.of(),slice,box,box,false,false,true).preparedForClient(section));
        assertNull(new BuildingScene.ProjectionSlice(coverage,Map.of(),slice,box,box,false,false,false).preparedForClient(section));
    }

    @Test void rejectsNativeGapsAndNestedSources() throws IOException {
        var states=new String[4096];states[0]="minecraft:stone";
        var encoded=new BuildingCacheBlob(states,new BitSet()).encode();
        var wrapped=BuildingCacheBlob.withOwnedAir(encoded);
        assertThrows(IOException.class,()->BuildingCacheBlob.decode(wrapped));
        assertThrows(IOException.class,()->BuildingCacheBlob.decode(BuildingCacheBlob.withOwnedAir(wrapped)));
    }
    @Test void diskHintIsScopedAndCannotReplaceAnAuthenticatedRead(@TempDir Path root) throws IOException {
        String endpoint="a".repeat(64);
        var disk=new BuildingDiskCache(root,endpoint,"b".repeat(64));
        assertNull(disk.inventoryHint());
        var states=new String[4096];states[32]="minecraft:glass";var managed=new BitSet();managed.set(32);
        var packed=BuildingCacheBlob.withOwnedAir(new BuildingCacheBlob(states,managed).encode());
        String hash=BuildingCacheBlob.hash(packed);disk.put(hash,packed);
        var hint=new BuildingCacheInventoryHint(disk.inventoryHint().bytes());
        assertTrue(hint.mightContain(hash));
        assertNull(new BuildingDiskCache(root,endpoint,"c".repeat(64)).inventoryHint());
        assertArrayEquals(packed,disk.readEntry(hash).content());
        java.nio.file.Files.delete(root.resolve(endpoint).resolve("b".repeat(64)).resolve(hash+".rfc"));
        assertTrue(hint.mightContain(hash));
        assertNull(disk.readEntry(hash));
    }
}
