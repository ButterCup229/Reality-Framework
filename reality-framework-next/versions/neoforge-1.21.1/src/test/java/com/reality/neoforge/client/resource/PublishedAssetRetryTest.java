package com.reality.neoforge.client.resource;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublishedAssetRetryTest {
    @Test void transientFailureWaitsBeforeRetryingTheSameSet() {
        var retry = new PublishedAssetRetry();
        assertFalse(retry.pending());
        assertTrue(retry.failed(50));
        assertTrue(retry.pending());
        assertFalse(retry.due(2_000_000_049L));
        assertTrue(retry.due(2_000_000_050L));
        retry.started();
        assertFalse(retry.pending());
        assertFalse(retry.due(Long.MAX_VALUE));
    }
    @Test void repeatedFailureHasTwoRetriesNotATickReloadLoop() {
        var retry = new PublishedAssetRetry();
        assertTrue(retry.failed(0));
        retry.started();
        assertTrue(retry.failed(3_000_000_000L));
        assertFalse(retry.due(12_999_999_999L));
        assertTrue(retry.due(13_000_000_000L));
        retry.started();
        assertFalse(retry.failed(14_000_000_000L));
        assertFalse(retry.pending());
        assertFalse(retry.due(60_000_000_000L));
    }
    @Test void successOrExplicitNewRequestReopensTheBoundedBudget() {
        var retry = new PublishedAssetRetry();
        retry.failed(0); retry.failed(0); retry.failed(0);
        retry.reset();
        assertFalse(retry.pending());
        assertTrue(retry.failed(100));
        assertTrue(retry.due(2_000_000_100L));
        retry.reset();
        assertFalse(retry.due(30_000_000_000L));
    }
    @Test void monotonicClockWrapDoesNotCauseAnEarlyRetry() {
        var retry = new PublishedAssetRetry();
        long start = Long.MAX_VALUE - 1_000_000_000L;
        retry.failed(start);
        assertFalse(retry.due(start + 1_999_999_999L));
        assertTrue(retry.due(start + 2_000_000_000L));
    }
}
