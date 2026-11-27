package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSliceHeightsTest {
    @TempDir Path root;
    private static BuildingCacheBlob sample(){
        String[] names=new String[4096];Arrays.fill(names,"minecraft:air");
        names[(3<<8)|(7<<4)|4]="minecraft:stone";names[(3<<8)|(7<<4)|12]="minecraft:water";
        return new BuildingCacheBlob(names,new BitSet());
    }
    private static byte[] flags(BuildingCacheBlob blob){
        byte[] flags=new byte[blob.palette().size()+1];
        for(int i=1;i<flags.length;i++)flags[i]=(byte)switch(blob.palette().get(i-1)){case "minecraft:stone"->15;case "minecraft:water"->11;default->0;};
        return flags;
    }
    @Test void topsRespectAxesPredicatesEmptyColumnsAndFullCoverage(){
        var blob=sample();var index=BuildingSliceHeights.create(blob,flags(blob));
        for(int type=0;type<4;type++)for(int x=0;x<16;x++)for(int z=0;z<16;z++)
            assertEquals(x==3&&z==7?(type==2?4:12):-1,index.top(type,x,z));
        assertThrows(IllegalArgumentException.class,()->BuildingSliceHeights.create(new BuildingCacheBlob(new String[4096],new BitSet()),new byte[1]));
    }
    @Test void persistentIndexIsBoundToContentAndResolvedPredicates()throws Exception{
        var blob=sample();var flags=flags(blob);var hash=BuildingCacheBlob.hash(blob.encode());
        var encoded=BuildingSliceHeights.create(blob,flags).encode(hash);
        var copy=BuildingSliceHeights.decode(encoded,hash,flags);
        assertEquals(12,copy.top(0,3,7));assertEquals(4,copy.top(2,3,7));
        assertThrows(IOException.class,()->BuildingSliceHeights.decode(encoded,"b".repeat(64),flags));
        var changed=flags.clone();changed[1]^=1;
        assertThrows(IOException.class,()->BuildingSliceHeights.decode(encoded,hash,changed));
        encoded[encoded.length-1]^=1;
        assertThrows(IOException.class,()->BuildingSliceHeights.decode(encoded,hash,flags));
        assertThrows(IOException.class,()->BuildingSliceHeights.decode(new byte[4096],hash,flags));
    }
    @Test void indexedDiskEntryKeepsNetworkBytesAndSupportsLegacyAndApprovedCleanup()throws Exception{
        var blob=sample();var data=blob.encode();var hash=BuildingCacheBlob.hash(data);var index=BuildingSliceHeights.create(blob,flags(blob));
        var cache=new BuildingDiskCache(root,"a".repeat(64),"b".repeat(64));
        cache.put(hash,data);assertNull(cache.readEntry(hash).heightIndex());
        cache.put(hash,data,index);
        var reopened=new BuildingDiskCache(root,"a".repeat(64),"b".repeat(64));var entry=reopened.readEntry(hash);
        assertArrayEquals(data,reopened.read(hash));assertArrayEquals(data,entry.content());
        assertEquals(12,BuildingSliceHeights.decode(entry.heightIndex(),hash,flags(blob)).top(0,3,7));
        var file=root.resolve("a".repeat(64)).resolve("b".repeat(64)).resolve(hash+".rfc");
        assertTrue(Files.size(file)>data.length);
        try(var files=Files.list(file.getParent())){assertEquals(1,files.filter(p->p.toString().endsWith(".rfc")).count());}
        assertFalse(cache.removeApproved(hash,Set.of(hash)));assertNotNull(cache.read(hash));
        assertTrue(cache.removeApproved(hash,Set.of()));assertFalse(Files.exists(file));
    }
    @Test void damagedOptionalIndexRebuildsWithoutDiscardingVerifiedContent()throws Exception{
        var blob=sample();var data=blob.encode();var hash=BuildingCacheBlob.hash(data);var cache=new BuildingDiskCache(root,"a".repeat(64),"b".repeat(64));
        cache.put(hash,data,BuildingSliceHeights.create(blob,flags(blob)));
        var file=root.resolve("a".repeat(64)).resolve("b".repeat(64)).resolve(hash+".rfc");
        var stored=Files.readAllBytes(file);stored[stored.length-1]^=1;Files.write(file,stored);
        var entry=cache.readEntry(hash);assertArrayEquals(data,entry.content());
        assertThrows(IOException.class,()->BuildingSliceHeights.decode(entry.heightIndex(),hash,flags(blob)));
        stored[12]^=1;Files.write(file,stored);assertThrows(IOException.class,()->cache.read(hash));
    }
    @Test void wrapperAllowanceDoesNotIncreaseLegacyBlobLimit()throws Exception{
        var cache=new BuildingDiskCache(root,"a".repeat(64),"b".repeat(64));
        var oversized=new byte[BuildingCacheBlob.MAX_COMPRESSED+1];var hash=BuildingCacheBlob.hash(oversized);
        Files.write(root.resolve("a".repeat(64)).resolve("b".repeat(64)).resolve(hash+".rfc"),oversized);
        assertThrows(IOException.class,()->cache.readEntry(hash));
    }
}
