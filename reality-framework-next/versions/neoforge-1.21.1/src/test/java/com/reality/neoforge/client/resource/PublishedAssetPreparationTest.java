package com.reality.neoforge.client.resource;

import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class PublishedAssetPreparationTest {
    private static VisualAssetReference ref(int number) {
        var hash = String.format("%064x", number);
        return new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE,
                "reality:external/" + "a".repeat(64) + "/" + hash + ".png", hash, 16, 16);
    }
    @Test void activeImageWinsByteBudgetEvenWhenOldHashSortsFirst() {
        var old = ref(1); var active = ref(2); var skipped = new ArrayList<VisualAssetReference>();
        var result = PublishedAssetPreparation.prepare(List.of(old, active), Set.of(active),
                r -> Optional.of(new byte[6]), (r, data) -> {}, (r, why) -> skipped.add(r), 10);
        assertEquals(Set.of(active), result.keySet());
        assertEquals(List.of(old), skipped);
    }
    @Test void sameImageUsedByItemAndBlockConsumesBytesAndDecodeOnlyOnce() {
        var block = ref(1);
        var item = new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE, block.resource(), block.hash(), 16, 16);
        var reads = new AtomicInteger(); var decodes = new AtomicInteger();
        var result = PublishedAssetPreparation.prepare(Set.of(item, block), Set.of(block),
                r -> { reads.incrementAndGet(); return Optional.of(new byte[10]); },
                (r, data) -> decodes.incrementAndGet(), (r, why) -> fail(why), 10);
        assertEquals(Set.of(block, item), result.keySet());
        assertEquals(1, reads.get()); assertEquals(1, decodes.get());
        assertSame(result.get(item), result.get(block));
    }
    @Test void activeAddressChangeStillHasPriorityByContent() {
        var old = ref(1); var image = ref(2);
        var moved = new VisualAssetReference(image.category(), image.resource().replace("a".repeat(64), "b".repeat(64)), image.hash(), 16, 16);
        var result = PublishedAssetPreparation.prepare(Set.of(old, image), Set.of(moved),
                r -> Optional.of(new byte[6]), (r, data) -> {}, (r, why) -> {}, 10);
        assertEquals(Set.of(image), result.keySet());
    }
    @Test void unreadableAndInvalidImagesDoNotConsumeCapacityOrHideValidOnes() {
        var missing = ref(1); var corrupt = ref(2); var valid = ref(3);
        var skipped = new HashSet<VisualAssetReference>();
        var result = PublishedAssetPreparation.prepare(Set.of(missing, corrupt, valid), Set.of(missing, corrupt, valid),
                r -> r.equals(missing) ? Optional.empty() : Optional.of(new byte[10]),
                (r, data) -> { if (r.equals(corrupt)) throw new IllegalArgumentException("invalid PNG"); },
                (r, why) -> skipped.add(r), 10);
        assertEquals(Set.of(valid), result.keySet());
        assertEquals(Set.of(missing, corrupt), skipped);
    }
    @Test void byteSelectionIsDeterministicAndRetainsOnlyFittingResidents() {
        var active = ref(3); var small = ref(1); var big = ref(2);
        var expected = Set.of(active, small);
        for (var refs : List.of(List.of(big, small, active), List.of(active, small, big))) {
            var result = PublishedAssetPreparation.prepare(refs, Set.of(active),
                    r -> Optional.of(new byte[r.equals(big) ? 10 : 5]),
                    (r, data) -> {}, (r, why) -> {}, 10);
            assertEquals(expected, result.keySet());
        }
    }
    @Test void conflictingDimensionsCannotReuseAValidatedHash() {
        var valid = ref(1);
        var conflict = new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE, valid.resource(), valid.hash(), 32, 32);
        var skipped = new HashSet<VisualAssetReference>();
        var result = PublishedAssetPreparation.prepare(List.of(conflict, valid), Set.of(valid),
                r -> Optional.of(new byte[10]), (r, data) -> {}, (r, why) -> skipped.add(r), 20);
        assertEquals(Set.of(valid), result.keySet());
        assertEquals(Set.of(conflict), skipped);
    }
}
