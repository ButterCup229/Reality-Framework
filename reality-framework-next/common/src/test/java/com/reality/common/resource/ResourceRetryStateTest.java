package com.reality.common.resource;

import com.reality.common.resource.manifest.ResourceRetryState;
import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceManifest;
import com.reality.core.resource.ResourceType;
import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ResourceRetryStateTest {
    private final ResourceId a=ResourceId.parse("retry:a"),b=ResourceId.parse("retry:b");
    @Test void initialFailureGetsExactlyTwoAutomaticAttemptsWithBoundedBackoff(){
        var state=new ResourceRetryState();state.failed(a,100);
        assertTrue(state.claimDue(2_099).isEmpty());assertEquals(Set.of(a),state.claimDue(2_100));
        assertFalse(state.scheduled());assertTrue(state.claimDue(50_000).isEmpty(),"in-flight work cannot be claimed twice");
        state.failed(a,3_000);
        assertTrue(state.claimDue(12_999).isEmpty());assertEquals(Set.of(a),state.claimDue(13_000));
        state.failed(a,14_000);
        assertFalse(state.scheduled());assertTrue(state.claimDue(Long.MAX_VALUE).isEmpty());
    }
    @Test void duplicateFailuresDoNotPostponeOrResetRetriesAndSuccessCancelsOnlyItsResource(){
        var state=new ResourceRetryState();state.failed(a,0);state.failed(a,1_000);state.failed(b,1_000);
        assertEquals(Set.of(a),state.claimDue(2_000));state.succeeded(a);
        assertEquals(Set.of(b),state.claimDue(3_000));state.failed(b,3_100);
        assertTrue(state.claimDue(13_099).isEmpty());assertEquals(Set.of(b),state.claimDue(13_100));
        state.failed(b,13_200);state.failed(b,100_000);
        assertFalse(state.scheduled());assertTrue(state.claimDue(Long.MAX_VALUE).isEmpty());
    }
    @Test void explicitManualAttemptReopensBudgetWithoutCountingAsAnAutomaticAttempt(){
        var state=new ResourceRetryState();state.failed(a,0);state.claimDue(2_000);state.failed(a,2_000);state.claimDue(12_000);state.failed(a,12_000);
        assertFalse(state.scheduled());state.manualAttempt(Set.of(a));
        assertTrue(state.claimDue(100_000).isEmpty());state.failed(a,100_000);
        assertEquals(Set.of(a),state.claimDue(102_000));state.failed(a,102_000);
        assertEquals(Set.of(a),state.claimDue(112_000));state.succeeded(a);assertFalse(state.scheduled());
    }
    @Test void newManifestOrSessionResetForgetsEveryOldDeadlineAndBudget(){
        var state=new ResourceRetryState();state.failed(a,0);state.failed(b,0);state.reset();
        assertFalse(state.scheduled());assertTrue(state.claimDue(Long.MAX_VALUE).isEmpty());
        state.failed(a,20_000);assertTrue(state.claimDue(21_999).isEmpty());assertEquals(Set.of(a),state.claimDue(22_000));
    }
    @Test void recoveredCacheEntryDoesNotRequireARequestOrAnotherRetry(){
        var state=new ResourceRetryState();state.failed(a,0);state.succeeded(a);
        assertFalse(state.scheduled());assertTrue(state.claimDue(2_000).isEmpty());
        state.manualAttempt(Set.of());assertFalse(state.scheduled());
    }
    @Test void laterCacheEvictionCannotReplenishAutomaticAttemptsWithinOneManifest(){
        var state=new ResourceRetryState();state.failed(a,0);assertEquals(Set.of(a),state.claimDue(2_000));
        state.succeeded(a);assertFalse(state.scheduled());state.failed(a,3_000);
        assertTrue(state.claimDue(12_999).isEmpty());assertEquals(Set.of(a),state.claimDue(13_000));
        state.succeeded(a);assertFalse(state.scheduled());state.failed(a,14_000);
        assertFalse(state.scheduled());assertTrue(state.claimDue(Long.MAX_VALUE).isEmpty(),"successful transfers do not reset the per-manifest limit");
    }
    @Test void unavailableIdsIncludeInFlightAndExhaustedFailuresButExcludeRecoveredEntries(){
        var state=new ResourceRetryState();state.failed(a,0);var observed=state.unavailableIds();
        assertEquals(Set.of(a),observed);state.claimDue(2_000);assertEquals(Set.of(a),state.unavailableIds());
        state.succeeded(a);assertTrue(state.unavailableIds().isEmpty());assertEquals(Set.of(a),observed,"returned set is a snapshot");
        state.failed(b,0);state.claimDue(2_000);state.failed(b,2_000);state.claimDue(12_000);state.failed(b,12_000);
        assertFalse(state.scheduled());assertEquals(Set.of(b),state.unavailableIds(),"manual recovery still includes exhausted failures");
        state.manualAttempt(state.unavailableIds());assertEquals(Set.of(b),state.unavailableIds());
        state.succeeded(b);assertTrue(state.unavailableIds().isEmpty());
    }
    @Test void retryGenerationPreservesSuccessfulSettlementAndRejectsOldTransferCompletion(){
        String hash="a".repeat(64);var manifest=ResourceManifest.of(1,List.of(
                new ResourceDescriptor(a,"a.png",hash,1,ResourceType.TEXTURE,1),
                new ResourceDescriptor(b,"b.png",hash,1,ResourceType.TEXTURE,1)));
        var completion=new ResourceManifestCompletion();var retries=new ResourceRetryState();
        completion.begin(manifest);long first=completion.generation();completion.settle(first,a,hash);completion.settle(first,b,hash);
        var fallback=completion.complete(first,Set.of(a)).orElseThrow();retries.failed(b,0);
        assertFalse(completion.begin(manifest),"duplicate delivery does not restart the retry budget");
        assertEquals(Set.of(b),retries.claimDue(2_000));assertTrue(completion.restart());long retry=completion.generation();
        for(var succeeded:fallback.availableIds())assertTrue(completion.settle(retry,succeeded,hash));
        assertEquals(Set.of(b),completion.pendingIds(),"successful entries need no new transfer");
        assertFalse(completion.settle(first,b,hash));assertTrue(completion.settle(retry,b,hash));
        var ready=completion.complete(retry,Set.of(a,b)).orElseThrow();ready.availableIds().forEach(retries::succeeded);
        assertTrue(ready.fallbackIds().isEmpty());assertFalse(retries.scheduled());
    }
}
