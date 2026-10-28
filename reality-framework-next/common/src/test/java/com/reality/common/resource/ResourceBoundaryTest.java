package com.reality.common.resource;

import com.reality.common.resource.transfer.*;
import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.resource.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ResourceBoundaryTest {
    final ResourceId id = ResourceId.of("reality","test.bin");
    final String hash = "a".repeat(64);
    @Test void rejectOversizedAndInvalidMetadata() {
        assertThrows(IllegalArgumentException.class,() -> new ResourceChunk(id,hash,0,Integer.MAX_VALUE,new byte[0]));
        assertThrows(IllegalArgumentException.class,() -> new ResourceChunk(id,hash,0,1,new byte[32769]));
        assertThrows(IllegalArgumentException.class,() -> new ResourceChunk(id,"bad",0,1,new byte[0]));
    }
    @Test void defensiveCopiesProtectChunkBytes() {
        byte[] bytes = {1}; var c = new ResourceChunk(id,hash,0,1,bytes); bytes[0] = 2; c.data()[0] = 3;
        assertArrayEquals(new byte[]{1},c.data());
    }
    @Test void changedTotalCancelsSessionWithoutOutOfBounds() {
        var a = new ChunkAssembler(); a.acceptChunk(new ResourceChunk(id,hash,0,2,new byte[]{1}));
        assertThrows(SecurityException.class,() -> a.acceptChunk(new ResourceChunk(id,hash,2,3,new byte[]{2})));
        assertEquals(0,a.getActiveSessionCount());
    }
    @Test void conflictingDuplicateFailsClosed() {
        var a = new ChunkAssembler(); a.acceptChunk(new ResourceChunk(id,hash,0,2,new byte[]{1}));
        assertThrows(SecurityException.class,() -> a.acceptChunk(new ResourceChunk(id,hash,0,2,new byte[]{2})));
        assertEquals(0,a.getActiveSessionCount());
    }
    @Test void concurrentSessionLimitAndDisconnectClear() {
        var a = new ChunkAssembler();
        for (int i=0;i<3;i++) a.acceptChunk(new ResourceChunk(ResourceId.of("reality","r"+i),hash,0,2,new byte[]{1}));
        assertThrows(SecurityException.class,() -> a.acceptChunk(new ResourceChunk(id,hash,0,2,new byte[]{1})));
        a.clear(); assertEquals(0,a.getActiveSessionCount());
    }
    @Test void ackCannotAcknowledgeUnsentChunksOrOtherHash() {
        var policy = new ResourceTransferPolicy(1024,2048,4096,100000,1,1,2);
        var s = new TransferScheduler(policy); var client = UUID.randomUUID(); byte[] bytes = {1,2,3,4};
        String h = ServerResourceManager.computeSha256(bytes);
        s.enqueue(client,new TransferScheduler.TransferRequest(id,h,bytes,ResourcePriority.VIEW,0));
        assertEquals(0,s.pollNextChunk(client).orElseThrow().chunkIndex());
        s.acknowledgeChunk(client,id,h,1); assertTrue(s.pollNextChunk(client).isEmpty());
        s.acknowledgeChunk(client,id,hash,0); assertTrue(s.pollNextChunk(client).isEmpty());
        s.acknowledgeChunk(client,id,h,0); assertEquals(1,s.pollNextChunk(client).orElseThrow().chunkIndex());
        s.acknowledgeChunk(client,id,h,1); assertEquals(0,s.getActiveCount(client));
    }
    @Test void queueBoundAndNewHashReplaceOldVersion() {
        var s = new TransferScheduler(ResourceTransferPolicy.DEFAULT); var client = UUID.randomUUID();
        s.enqueue(client,new TransferScheduler.TransferRequest(id,hash,new byte[]{1},ResourcePriority.VIEW,0));
        String replacement = "b".repeat(64);
        s.enqueue(client,new TransferScheduler.TransferRequest(id,replacement,new byte[]{2},ResourcePriority.VIEW,1));
        assertEquals(1,s.getPendingCount(client)); assertEquals(replacement,s.pollNextChunk(client).orElseThrow().expectedHash());
        for (int i=0;i<15;i++) s.enqueue(client,new TransferScheduler.TransferRequest(ResourceId.of("reality","r"+i),hash,new byte[1],ResourcePriority.VIEW,0));
        assertThrows(IllegalArgumentException.class,() -> s.enqueue(client,new TransferScheduler.TransferRequest(ResourceId.of("reality","overflow"),hash,new byte[1],ResourcePriority.VIEW,0)));
    }
    @Test void negativeTokenConsumptionCannotMintBandwidth() { assertThrows(IllegalArgumentException.class,() -> new TokenBucketThrottler(100).tryConsume(-1)); }
}
