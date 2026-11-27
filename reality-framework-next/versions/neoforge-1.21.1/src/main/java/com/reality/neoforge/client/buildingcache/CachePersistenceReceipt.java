package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingDiskCache;

/** Successful local persistence only, never a proof of world state or server authority.
 * Owned by one Warm entry, so short-lived offer eviction cannot forget a completed write.
 * Publication follows a verified disk read or successful atomic write. All writes use
 * the existing single IO executor; the decoder may initialize a new, unpublished receipt.
 */
final class CachePersistenceReceipt {
    // Include the receipt, Warm reference and a possibly distinct retained hash String.
    static final long ESTIMATED_BYTES=256;
    private BuildingDiskCache target;
    private String hash;
    private boolean indexed;

    synchronized boolean needsWrite(BuildingDiskCache disk,String contentHash,boolean withIndex){
        return target!=disk||!contentHash.equals(hash)||(withIndex&&!indexed);
    }
    synchronized void stored(BuildingDiskCache disk,String contentHash,boolean withIndex){
        target=disk;hash=contentHash;indexed=withIndex;
    }
    synchronized void invalidate(BuildingDiskCache disk,String contentHash){
        if(target==disk&&contentHash.equals(hash)){target=null;hash=null;indexed=false;}
    }
}
