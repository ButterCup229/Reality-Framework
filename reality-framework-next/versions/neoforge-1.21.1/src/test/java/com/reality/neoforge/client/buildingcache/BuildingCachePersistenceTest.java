package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import com.reality.common.creator.building.cache.BuildingSectionManifest;
import com.reality.common.creator.building.cache.BuildingSliceHeights;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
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
    Path contentPath(String hash){return root.resolve("a".repeat(64)).resolve("b".repeat(64)).resolve(hash+".rfc");}
    @Test void repeatedHotStoresPreserveAtomicFileAndHeightIndexButStillMergeOwners()throws Exception{
        var disk=disk();var blob=blob(0,4096);String hash=BuildingCacheBlob.hash(blob.encode());
        var index=BuildingSliceHeights.create(blob,new byte[]{0,15});var receipt=new CachePersistenceReceipt();
        ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,index,receipt);
        byte[] file=Files.readAllBytes(contentPath(hash));var stamp=FileTime.fromMillis(1234567000L);Files.setLastModifiedTime(contentPath(hash),stamp);
        // Both callers captured the immutable blob before the first queued store finished.
        ClientBuildingCache.storeTaggedContent(disk,hash,"4567",blob,null,receipt);
        ClientBuildingCache.storeTaggedContent(disk,hash,"4567",blob,index,receipt);
        assertEquals(stamp,Files.getLastModifiedTime(contentPath(hash)),"same content must not be atomically replaced again");
        assertArrayEquals(file,Files.readAllBytes(contentPath(hash)),"owner-only reuse must retain the optional index");
        assertArrayEquals(index.encode(hash),disk().readEntry(hash).heightIndex());
        assertEquals("0123;4567",disk.owners(hash));
    }
    @Test void legacyContentGetsItsIndexOnce()throws Exception{
        var disk=disk();var blob=blob(0,4096);String hash=BuildingCacheBlob.hash(blob.encode());disk.put(hash,blob.encode());
        var receipt=new CachePersistenceReceipt();receipt.stored(disk,hash,false);
        assertTrue(receipt.needsWrite(disk,hash,true));
        var index=BuildingSliceHeights.create(blob,new byte[]{0,15});
        ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,index,receipt);
        assertFalse(receipt.needsWrite(disk,hash,true));assertArrayEquals(index.encode(hash),disk().readEntry(hash).heightIndex());
    }
    @Test void failedContentWriteDoesNotPublishReceiptAndCanRetry()throws Exception{
        var disk=disk();var blob=blob(0,4096);String hash=BuildingCacheBlob.hash(blob.encode());var receipt=new CachePersistenceReceipt();
        Files.createDirectory(contentPath(hash));
        assertThrows(java.io.IOException.class,()->ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,null,receipt));
        assertTrue(receipt.needsWrite(disk,hash,false));
        Files.delete(contentPath(hash));ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,null,receipt);
        assertFalse(receipt.needsWrite(disk,hash,false));assertArrayEquals(blob.encode(),disk().read(hash));
    }
    @Test void ownerFailureRetriesWithoutRewritingSuccessfulContent()throws Exception{
        var disk=disk();var blob=blob(0,4096);String hash=BuildingCacheBlob.hash(blob.encode());var receipt=new CachePersistenceReceipt();
        var owners=contentPath(hash).resolveSibling(hash+".owners");Files.createDirectory(owners);Files.writeString(owners.resolve("blocker"),"fixture");
        assertThrows(java.io.IOException.class,()->ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,null,receipt));
        assertFalse(receipt.needsWrite(disk,hash,false),"successful atomic content write survives a later tag failure");
        var stamp=FileTime.fromMillis(1234567000L);Files.setLastModifiedTime(contentPath(hash),stamp);
        Files.delete(owners.resolve("blocker"));Files.delete(owners);
        ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,null,receipt);
        assertEquals(stamp,Files.getLastModifiedTime(contentPath(hash)));assertEquals("0123",disk.owners(hash));
    }
    @Test void approvedDeletionInvalidatesReceiptAndAnotherCacheCannotBorrowIt()throws Exception{
        var disk=disk();var blob=blob(0,4096);String hash=BuildingCacheBlob.hash(blob.encode());var receipt=new CachePersistenceReceipt();
        ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,null,receipt);
        assertTrue(receipt.needsWrite(disk(),hash,false),"a new disk lifetime must validate/persist for itself");
        assertTrue(receipt.needsWrite(disk,"c".repeat(64),false),"receipt is bound to the exact hash");
        assertTrue(disk.removeApproved(hash,java.util.Set.of()));receipt.invalidate(disk,hash);
        assertTrue(receipt.needsWrite(disk,hash,false));
        ClientBuildingCache.storeTaggedContent(disk,hash,"0123",blob,null,receipt);
        assertArrayEquals(blob.encode(),disk().read(hash));
    }
}
