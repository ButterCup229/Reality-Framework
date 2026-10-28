package com.reality.neoforge.client.resource;

import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.resource.*;
import org.junit.jupiter.api.Test;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PublishedEntityTextureReferencesTest {
    private static VisualAssetReference ref(int number) {
        var hash = String.format("%064x", number);
        return new VisualAssetReference(VisualAssetReference.ENTITY_TEXTURE,
                "reality:external/" + "a".repeat(64) + "/" + hash + ".png", hash, 64, 32);
    }

    @Test void duplicateProjectionAndAnotherBodySharingTheTextureDoNotScheduleLoads() {
        var refs = new PublishedEntityTextureReferences();
        var first = UUID.randomUUID(); var second = UUID.randomUUID(); var body = ref(1);
        assertTrue(refs.projection(first, body));
        assertFalse(refs.projection(first, body));
        assertFalse(refs.projection(second, body));
        assertFalse(refs.projection(first, null));
        assertEquals(Set.of(body), refs.combined());
        assertTrue(refs.projection(second, null));
        assertTrue(refs.combined().isEmpty());
    }

    @Test void normalAndPeekHaveIndependentReferencesForTheSameEntity() {
        var refs = new PublishedEntityTextureReferences();
        var entity = UUID.randomUUID(); var normal = ref(1); var peek = ref(2);
        assertTrue(refs.projection(entity, normal));
        assertTrue(refs.peek(List.of(peek)));
        assertEquals(Set.of(normal, peek), refs.combined());
        assertTrue(refs.peek(List.of()));
        assertEquals(Set.of(normal), refs.combined());
        refs.peek(List.of(peek));
        assertTrue(refs.clearNormal());
        assertEquals(Set.of(peek), refs.combined());
    }

    @Test void removingOneViewDoesNotUnloadTheOtherViewsSharedTexture() {
        var refs = new PublishedEntityTextureReferences(); var body = ref(1);
        refs.projection(UUID.randomUUID(), body);
        assertFalse(refs.peek(List.of(body, body)));
        assertFalse(refs.clearNormal());
        assertEquals(Set.of(body), refs.combined());
        assertTrue(refs.peek(Set.of()));
        assertTrue(refs.combined().isEmpty());
    }

    @Test void categoryChangesAndSessionResetRevokeReferencesWithoutBorrowingOtherAssetTypes() {
        var refs = new PublishedEntityTextureReferences(); var body = ref(1); var entity = UUID.randomUUID();
        var item = new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE, body.resource(), body.hash(), body.width(), body.height());
        refs.projection(entity, body);
        assertTrue(refs.projection(entity, item));
        assertFalse(refs.peek(List.of(item)));
        assertTrue(refs.combined().isEmpty());
        refs.projection(entity, body); refs.peek(List.of(ref(2)));
        refs.clear();
        assertTrue(refs.combined().isEmpty());
        assertFalse(refs.projection(entity, null));
        assertFalse(refs.clearNormal());
        assertTrue(refs.projection(entity, body));
    }

    @Test void aChangedBodyReleasesOnlyItsOwnOldReference() {
        var refs = new PublishedEntityTextureReferences(); var first = UUID.randomUUID(); var second = UUID.randomUUID();
        refs.projection(first, ref(1)); refs.projection(second, ref(1));
        assertTrue(refs.projection(first, ref(2)));
        assertEquals(Set.of(ref(1), ref(2)), refs.combined());
        assertTrue(refs.projection(second, null));
        assertEquals(Set.of(ref(2)), refs.combined());
    }

    @Test void excessiveTrackingIsBoundedAndEvictionReleasesTheOldReference() {
        var refs = new PublishedEntityTextureReferences(); var first = new UUID(0, 0);
        refs.projection(first, ref(1));
        for (int i = 1; i <= 4096; i++) refs.projection(new UUID(0, i), ref(2));
        assertEquals(Set.of(ref(2)), refs.combined());
        assertFalse(refs.projection(first, null));
        refs.clearNormal();
        assertTrue(refs.combined().isEmpty());
    }

    @Test void sameHashAcrossBundlesReusesResidencyButEachAddressStillNeedsAuthorization() {
        var original = ref(1);
        var moved = new VisualAssetReference(original.category(), original.resource().replace("a".repeat(64), "b".repeat(64)),
                original.hash(), original.width(), original.height());
        var first = PublishedAssetResidency.plan(Set.of(original), Set.of(), r -> true);
        var next = PublishedAssetResidency.plan(Set.of(moved), first.references(), r -> r.equals(moved));
        assertEquals(first.keys(), next.keys());
        assertEquals(Set.of(moved), next.references());

        var originalManifest = manifest(original);
        var newManifest = manifest(moved);
        var oldSettled = new ResourceManifestCompletion.Snapshot(1, originalManifest, originalManifest.descriptors().keySet());
        assertTrue(PublishedAssetResidency.authorised(original, originalManifest, oldSettled));
        assertFalse(PublishedAssetResidency.authorised(moved, newManifest, oldSettled));
        assertFalse(PublishedAssetResidency.authorised(original, newManifest, oldSettled));
        var newSettled = new ResourceManifestCompletion.Snapshot(2, newManifest, newManifest.descriptors().keySet());
        assertTrue(PublishedAssetResidency.authorised(moved, newManifest, newSettled));
    }

    @Test void entityBodyResidencySharesContentButNotItemAtlasCategory() {
        var body = ref(1);
        var item = new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE, body.resource(), body.hash(), body.width(), body.height());
        assertNotEquals(PublishedAssetResidency.Key.of(body), PublishedAssetResidency.Key.of(item));
        var first = PublishedAssetResidency.plan(Set.of(body), Set.of(), r -> true);
        var left = PublishedAssetResidency.plan(Set.of(), first.references(), r -> true);
        assertEquals(first.keys(), left.keys());
        assertEquals(first.keys(), PublishedAssetResidency.plan(Set.of(body), left.references(), r -> true).keys());
        assertTrue(PublishedAssetResidency.plan(Set.of(), left.references(), r -> false).keys().isEmpty());
    }

    private static ResourceManifest manifest(VisualAssetReference ref) {
        return ResourceManifest.of(1, List.of(new ResourceDescriptor(ResourceId.parse(ref.resource()),
                "entity.png", ref.hash(), 1, ResourceType.TEXTURE, 1)));
    }
}
