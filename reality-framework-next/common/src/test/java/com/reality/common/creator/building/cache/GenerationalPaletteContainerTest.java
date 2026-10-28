package com.reality.common.creator.building.cache;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.ArrayList;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class GenerationalPaletteContainerTest {
    @Test void reusesWithinGenerationAndRejectsRetiredSnapshot() {
        var cache=new GenerationalPaletteContainer<String>(2);
        var old=cache.snapshot();
        assertTrue(cache.putIfCurrent(old,"stone","old-registry"));
        assertSame(old,cache.snapshot());
        cache.advanceGeneration();
        assertNotSame(old,cache.snapshot());
        assertFalse(cache.putIfCurrent(old,"stone","late-old-registry"));
        assertNull(cache.snapshot().get("stone"));
        assertEquals("old-registry",old.get("stone"));
        assertTrue(cache.putIfCurrent(cache.snapshot(),"stone","new-registry"));
    }

    @Test @Timeout(10) void blockedOldParsingCannotCommitAfterNewWorld() throws Exception {
        var cache=new GenerationalPaletteContainer<String>(2);
        var old=cache.snapshot();
        var release=new CountDownLatch(1);
        var worker=Executors.newSingleThreadExecutor();
        try {
            var result=worker.submit(()->{release.await();return cache.putIfCurrent(old,"stone","old");});
            cache.advanceGeneration();
            assertTrue(cache.putIfCurrent(cache.snapshot(),"stone","new"));
            release.countDown();
            assertFalse(result.get(3,TimeUnit.SECONDS));
            assertEquals("new",cache.snapshot().get("stone"));
        } finally {release.countDown();worker.shutdownNow();}
    }

    @Test @Timeout(10) void parallelInsertionNeverExceedsBudget() throws Exception {
        var cache=new GenerationalPaletteContainer<Integer>(4);
        var snapshot=cache.snapshot();
        try(var workers=Executors.newFixedThreadPool(4)) {
            var results=new ArrayList<Future<Boolean>>();
            for(int i=0;i<64;i++){int value=i;results.add(workers.submit(()->cache.putIfCurrent(snapshot,"k"+value,value)));}
            int accepted=0;
            for(var result:results)if(result.get(3,TimeUnit.SECONDS))accepted++;
            assertEquals(4,accepted);
            assertEquals(4,snapshot.size());
        }
    }

    @Test void invalidCapacityRejected() {
        assertThrows(IllegalArgumentException.class,()->new GenerationalPaletteContainer<>(0));
    }
}
