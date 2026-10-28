package com.reality.neoforge.client.peek;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekRegionUpdatesTest {
    static final class Picture implements AutoCloseable {
        boolean closed;
        @Override public void close(){closed=true;}
    }
    @Test void multipleDirtyRegionsRemainVisibleUntilEachReplacementIsReady(){
        var updates=new PeekRegionUpdates<String,Picture>();
        var selected=Set.of("a","b","c");
        selected.forEach(updates::mark);
        for(int i=0;i<3;i++)assertTrue(updates.updateOne(selected,k->new Picture()));
        var old=new HashMap<String,Picture>();selected.forEach(k->old.put(k,updates.get(k)));
        selected.forEach(updates::mark);
        for(int i=0;i<3;i++){
            for(var key:selected)assertNotNull(updates.get(key),"Queued rebuild must never clear a visible batch");
            assertTrue(updates.updateOne(selected,key->{
                assertSame(old.get(key),updates.get(key));assertFalse(old.get(key).closed);
                return new Picture();
            }));
        }
        assertTrue(old.values().stream().allMatch(p->p.closed));
        assertEquals(0,updates.pending());updates.clear();
    }
    @Test void failedUploadPreservesPreviousPictureAndRemainsQueued(){
        var updates=new PeekRegionUpdates<String,Picture>();updates.mark("a");
        updates.updateOne(Set.of("a"),k->new Picture());var old=updates.get("a");updates.mark("a");
        assertThrows(IllegalStateException.class,()->updates.updateOne(Set.of("a"),k->{throw new IllegalStateException("upload");}));
        assertSame(old,updates.get("a"));assertFalse(old.closed);assertEquals(1,updates.pending());
        updates.remove("a");assertTrue(old.closed);assertNull(updates.get("a"));assertEquals(0,updates.pending());
    }
    @Test void hiddenBatchDoesNotStarveVisibleQueuedUpdates(){
        var updates=new PeekRegionUpdates<String,Picture>();updates.mark("hidden");updates.mark("visible");
        assertTrue(updates.updateOne(Set.of("visible"),k->new Picture()));
        assertNotNull(updates.get("visible"));assertEquals(1,updates.pending());updates.clear();
    }
    @Test void rapidSectionArrivalsCoalesceWithoutClearingThePreviousBatch(){
        var updates=new PeekRegionUpdates<String,Picture>();var selected=Set.of("a");
        updates.mark("a");assertTrue(updates.updateOne(selected,0,50,k->new Picture()));
        var old=updates.get("a");
        for(int now=1;now<50;now++){
            updates.mark("a");assertFalse(updates.updateOne(selected,now,50,k->new Picture()));
            assertSame(old,updates.get("a"));assertFalse(old.closed);
        }
        assertTrue(updates.updateOne(selected,50,50,k->new Picture()));
        assertTrue(old.closed);assertEquals(0,updates.pending());updates.clear();
    }
    @Test void aCoolingRegionDoesNotBlockTheFirstPictureOfAnotherRegion(){
        var updates=new PeekRegionUpdates<String,Picture>();var selected=Set.of("a","b");
        updates.mark("a");updates.updateOne(selected,0,50,k->new Picture());
        updates.mark("a");updates.mark("b");
        assertTrue(updates.updateOne(selected,10,50,k->{assertEquals("b",k);return new Picture();}));
        assertEquals(1,updates.pending());updates.clear();
    }
    @Test void failureDoesNotConsumeUploadTimeAndRemovalResetsCooldown(){
        var updates=new PeekRegionUpdates<String,Picture>();var selected=Set.of("a");
        updates.mark("a");updates.updateOne(selected,0,50,k->new Picture());
        var old=updates.get("a");updates.mark("a");
        assertThrows(IllegalStateException.class,()->updates.updateOne(selected,50,50,k->{throw new IllegalStateException("upload");}));
        assertSame(old,updates.get("a"));assertFalse(old.closed);
        assertTrue(updates.updateOne(selected,51,50,k->new Picture()));
        updates.remove("a");updates.mark("a");
        assertTrue(updates.updateOne(selected,52,50,k->new Picture()));updates.clear();
    }
    @Test void largeArrivalBatchNeedsBoundedUploadsInsteadOfOnePerSection(){
        var updates=new PeekRegionUpdates<String,Picture>();int uploads=0;
        for(int now=0;now<64;now++){
            updates.mark("a");if(updates.updateOne(Set.of("a"),now,50,k->new Picture()))uploads++;
        }
        if(updates.updateOne(Set.of("a"),100,50,k->new Picture()))uploads++;
        assertEquals(3,uploads);assertEquals(0,updates.pending());updates.clear();
    }
}
