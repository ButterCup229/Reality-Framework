package com.reality.neoforge.client.resource;

import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class PublishedEntityTextureRetryTest {
    private static PublishedAssetResidency.Key key(int number) {
        return new PublishedAssetResidency.Key(VisualAssetReference.ENTITY_TEXTURE, String.format("%064x", number), 64, 32);
    }

    @Test void failureHasOnlyTwoDelayedRetriesAndNeverRetriesEveryTick() {
        var retry = new PublishedEntityTextureRetry(); var image = key(1);
        assertTrue(retry.mayAttempt(image, 0));
        assertTrue(retry.failed(image, 0));
        assertFalse(retry.mayAttempt(image, 1_999_999_999L));
        assertTrue(retry.mayAttempt(image, 2_000_000_000L));
        assertTrue(retry.failed(image, 2_000_000_000L));
        assertFalse(retry.mayAttempt(image, 11_999_999_999L));
        assertTrue(retry.mayAttempt(image, 12_000_000_000L));
        assertFalse(retry.failed(image, 12_000_000_000L));
        assertFalse(retry.mayAttempt(image, 1_000_000_000_000L));
        assertFalse(retry.pending(Set.of(image)));
        assertFalse(retry.due(Set.of(image), 1_000_000_000_000L));
    }

    @Test void newImagesAreNotHeldBehindAnotherImagesBackoff() {
        var retry = new PublishedEntityTextureRetry();
        retry.failed(key(1), 0);
        assertFalse(retry.mayAttempt(key(1), 1));
        assertTrue(retry.mayAttempt(key(2), 1));
        assertFalse(retry.due(Set.of(key(2)), 2_000_000_000L));
        assertTrue(retry.due(Set.of(key(1)), 2_000_000_000L));
    }

    @Test void leavingAndReenteringOrChangingThePeekSetDoesNotReplenishFailureBudget() {
        var retry = new PublishedEntityTextureRetry(); var image = key(1);
        retry.failed(image, 0); retry.failed(image, 2_000_000_000L); retry.failed(image, 12_000_000_000L);
        assertFalse(retry.pending(Set.of()));
        assertFalse(retry.due(Set.of(key(2)), 20_000_000_000L));
        assertTrue(retry.mayAttempt(key(2), 20_000_000_000L));
        assertFalse(retry.mayAttempt(image, 20_000_000_000L));
        retry.failed(key(2), 20_000_000_000L);
        assertFalse(retry.mayAttempt(image, 30_000_000_000L));
    }

    @Test void samePixelsInAnotherBundleDoNotGetAnotherFailureBudget() {
        var hash = "a".repeat(64);
        var first = new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE,
                "reality:external/" + "b".repeat(64) + "/" + hash + ".png", hash, 64, 32);
        var moved = new VisualAssetReference(first.category(), first.resource().replace("b".repeat(64), "c".repeat(64)), hash, 64, 32);
        var retry = new PublishedEntityTextureRetry();
        retry.failed(PublishedAssetResidency.Key.of(first), 0);
        assertFalse(retry.mayAttempt(PublishedAssetResidency.Key.of(moved), 1));
        assertTrue(retry.mayAttempt(PublishedAssetResidency.Key.of(moved), 2_000_000_000L));
    }

    @Test void explicitManifestOrReloadResetAndSuccessfulInstallPermitRecovery() {
        var retry = new PublishedEntityTextureRetry(); var image = key(1);
        retry.failed(image, 0);
        assertFalse(retry.mayAttempt(image, 1));
        retry.succeeded(image);
        assertTrue(retry.mayAttempt(image, 1));
        retry.failed(image, 1); retry.failed(image, 2); retry.failed(image, 3);
        assertFalse(retry.mayAttempt(image, 4));
        retry.reset();
        assertTrue(retry.mayAttempt(image, 4));
    }

    @Test void failureHistoryIsBoundedWithoutEvictingBadKeysIntoInfiniteRetries() {
        var retry = new PublishedEntityTextureRetry();
        for (int i = 0; i < 4096; i++) { retry.failed(key(i), 0); retry.failed(key(i), 1); retry.failed(key(i), 2); }
        assertFalse(retry.mayAttempt(key(4096), 30_000_000_000L));
        assertFalse(retry.failed(key(4096), 30_000_000_000L));
        assertFalse(retry.mayAttempt(key(0), 30_000_000_000L));
        retry.reset();
        assertTrue(retry.mayAttempt(key(4096), 30_000_000_000L));
    }
}
