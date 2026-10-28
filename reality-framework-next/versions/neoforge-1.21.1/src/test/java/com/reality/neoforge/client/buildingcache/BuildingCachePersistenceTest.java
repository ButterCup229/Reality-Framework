package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import com.reality.common.creator.building.cache.BuildingSectionManifest;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BuildingCachePersistenceTest {
    @TempDir Path root;
    BuildingDiskCache disk()throws Exception{return new BuildingDiskCache(root,"a".repeat(64),"b".repeat(64));}
    BuildingCacheBlob blob(int from,int to){
        var cells=new String[4096];var bits=new BitSet();
        for(int i=from;i<to;i++){cells[i]="minecraft:stone";bits.set(i);}
        return new BuildingCacheBlob(cells,bits);
    }
    @Test void composedHashUsedAsStandaloneSurvivesMemoryEviction()throws Exception{
        var composed=BuildingSectionManifest.compose(List.of(blob(0,2048),blob(2048,4096)));
        byte[] expected=blob(0,4096).encode();String hash=BuildingCacheBlob.hash(expected);
        var disk=disk();assertNull(disk.read(hash));
        ClientBuildingCache.storeTaggedContent(disk,hash,"01234567-0123-0123-0123-012345678901",composed);
        // Re-open actual disk store; do not use the in-memory composed object for the assertion.
        assertArrayEquals(expected,disk().read(hash));
        assertEquals(4096,BuildingCacheBlob.decode(disk().read(hash)).cellCount());
        assertEquals("01234567-0123-0123-0123-012345678901",disk.owners(hash));
    }
    @Test void mismatchedHashDoesNotWriteOrTag()throws Exception{
        var disk=disk();String bad="c".repeat(64);
        assertThrows(java.io.IOException.class,()->ClientBuildingCache.storeTaggedContent(disk,bad,"0123",blob(0,4096)));
        assertNull(disk.read(bad));assertEquals("",disk.owners(bad));
    }
    @Test void ordinaryPersistedContentStillOnlyUpdatesOwner()throws Exception{
        var disk=disk();byte[] bytes=blob(0,4096).encode();String hash=BuildingCacheBlob.hash(bytes);disk.put(hash,bytes);
        ClientBuildingCache.storeTaggedContent(disk,hash,"0123",null);
        assertArrayEquals(bytes,disk.read(hash));assertEquals("0123",disk.owners(hash));
    }
}
