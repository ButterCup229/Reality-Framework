package com.reality.neoforge.client.buildingcache;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CacheProgressReceiptTest {
    @Test void sendsAtCompletionCoalescesAndRetriesOnlyLatestAfterAckLoss() {
        var receipt = new CacheProgressReceipt(); var sent = new ArrayList<Long>();
        receipt.completed(0,1,sent::add); assertTrue(sent.isEmpty());
        receipt.completed(10,1,sent::add); receipt.completed(10,1,sent::add);
        receipt.completed(20,1,sent::add);
        assertEquals(List.of(10L,20L),sent,"newly finished batch does not wait for a tick or old ACK");
        receipt.acknowledge(10); receipt.acknowledge(99);
        receipt.completed(20,20,sent::add); assertEquals(2,sent.size());
        receipt.completed(20,21,sent::add); assertEquals(List.of(10L,20L,20L),sent);
        receipt.acknowledge(20);receipt.completed(20,2000,sent::add);assertEquals(3,sent.size());
        receipt.clear();receipt.completed(1,1,sent::add);assertEquals(1L,sent.getLast());
    }

    @Test void failedSendIsRetriedAndDoesNotClaimAckOrConsumeOrdinaryQueueSpace() {
        var receipt=new CacheProgressReceipt(); var sent=new ArrayList<Long>();
        assertThrowsExactly(IllegalStateException.class,()->receipt.completed(10,1,seq->{throw new IllegalStateException();}));
        receipt.completed(10,1,sent::add);assertEquals(List.of(10L),sent);
        receipt.completed(5,1,sent::add);assertEquals(1,sent.size());
        receipt.completed(10000,1,sent::add);assertEquals(10000L,sent.getLast());
    }
}
