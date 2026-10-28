package com.reality.neoforge.client.resource;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.core.resource.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PublishedAssetResidencyTest {
    private static VisualAssetReference ref(int number,int size){var hash=String.format("%064x",number);return new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE,"reality:external/"+"a".repeat(64)+"/"+hash+".png",hash,size,size);}
    @Test void leavingAndReturningToTheOnlyInstanceReusesTheSameAtlas(){
        var image=ref(1,16);var first=PublishedAssetResidency.plan(Set.of(image),Set.of(),r->true);
        var left=PublishedAssetResidency.plan(Set.of(),first.references(),r->true);
        var returned=PublishedAssetResidency.plan(Set.of(image),left.references(),r->true);
        assertEquals(first.keys(),left.keys());assertEquals(first.keys(),returned.keys());
    }
    @Test void referencedImagesWinWhenOldCacheUsesAllPixelBudget(){
        var old=ref(1,4096);var next=ref(2,4096);
        var plan=PublishedAssetResidency.plan(Set.of(next),Set.of(old),r->true);
        assertEquals(Set.of(next),plan.references());
    }
    @Test void manifestRemovalAndSessionBoundaryDoNotRetainOldReferences(){
        var image=ref(1,16);
        assertTrue(PublishedAssetResidency.plan(Set.of(),Set.of(image),r->false).references().isEmpty());
        assertTrue(PublishedAssetResidency.plan(Set.of(),Set.of(),r->true).references().isEmpty());
    }
    @Test void samePixelsFromNewBundleReuseModelButItemAndBlockModelsStayDistinct(){
        var block=ref(1,16);var moved=new VisualAssetReference(block.category(),block.resource().replace("a".repeat(64),"b".repeat(64)),block.hash(),16,16);
        var first=PublishedAssetResidency.plan(Set.of(block),Set.of(),r->true);
        var second=PublishedAssetResidency.plan(Set.of(moved),first.references(),r->true);
        assertEquals(first.keys(),second.keys());assertEquals(Set.of(moved),second.references());
        var item=new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE,moved.resource(),moved.hash(),16,16);
        assertEquals(2,PublishedAssetResidency.plan(Set.of(item,moved),Set.of(),r->true).keys().size());
    }
    @Test void residentCountStaysBoundedAndActiveOverflowIsRejected(){
        var cached=new HashSet<VisualAssetReference>();for(int i=1;i<=128;i++)cached.add(ref(i,16));var newcomer=ref(129,16);
        var plan=PublishedAssetResidency.plan(Set.of(newcomer),cached,r->true);
        assertEquals(128,plan.references().size());assertTrue(plan.references().contains(newcomer));
        cached.add(newcomer);assertThrows(IllegalArgumentException.class,()->PublishedAssetResidency.plan(cached,Set.of(),r->true));
    }
    @Test void failedOrIncompleteBakeDoesNotCountAsAnUnchangedHealthyAtlas(){
        var first=ref(1,16);var second=ref(2,16);var refs=Set.of(first,second);var keys=PublishedAssetResidency.keys(refs);
        assertFalse(PublishedAssetResidency.canReuse(keys,refs,Set.of(),true));
        assertFalse(PublishedAssetResidency.canReuse(keys,refs,PublishedAssetResidency.keys(Set.of(first)),true));
        assertTrue(PublishedAssetResidency.canReuse(keys,refs,keys,true));
        assertFalse(PublishedAssetResidency.canReuse(PublishedAssetResidency.keys(Set.of(first)),refs,keys,true));
    }
    @Test void successfulBakeCanReuseNewAddressesButNotAnotherCategory(){
        var original=ref(1,16);var moved=new VisualAssetReference(original.category(),original.resource().replace("a".repeat(64),"b".repeat(64)),original.hash(),16,16);
        var baked=PublishedAssetResidency.keys(Set.of(original));
        assertTrue(PublishedAssetResidency.canReuse(PublishedAssetResidency.keys(Set.of(moved)),Set.of(original),baked,true));
        var item=new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE,moved.resource(),moved.hash(),16,16);
        assertFalse(PublishedAssetResidency.canReuse(PublishedAssetResidency.keys(Set.of(item)),Set.of(item),baked,true));
    }
    @Test void emptyWorldSkipsLoadingButAFailedOldAtlasCleanupMustStillRetry(){
        assertTrue(PublishedAssetResidency.canReuse(Set.of(),Set.of(),Set.of(),false));
        assertFalse(PublishedAssetResidency.canReuse(Set.of(),Set.of(),Set.of(),true));
        var image=ref(1,16);
        assertFalse(PublishedAssetResidency.canReuse(Set.of(),Set.of(image),PublishedAssetResidency.keys(Set.of(image)),true));
    }
    @Test void activeManifestRevokesDeletedTexturesWithoutWaitingForOtherDownloads(){
        var image=ref(1,16);var other=ref(2,16);
        var old=manifest(1,image);var settled=new ResourceManifestCompletion.Snapshot(1,old,Set.of(ResourceId.parse(image.resource())));
        assertTrue(PublishedAssetResidency.authorised(image,old,settled));
        assertFalse(PublishedAssetResidency.authorised(image,manifest(2,other),settled));
        assertFalse(PublishedAssetResidency.authorised(image,ResourceManifest.empty(),settled));
        assertFalse(PublishedAssetResidency.authorised(image,null,settled));
    }
    @Test void newManifestDoesNotAuthorizeUnverifiedFilesOrRevokeUnchangedOnes(){
        var ready=ref(1,16);var downloading=ref(2,16);
        var old=manifest(1,ready);var active=manifest(2,ready,downloading);
        var settled=new ResourceManifestCompletion.Snapshot(1,old,Set.of(ResourceId.parse(ready.resource())));
        assertTrue(PublishedAssetResidency.authorised(ready,active,settled));
        assertFalse(PublishedAssetResidency.authorised(downloading,active,settled));
        var fallback=new ResourceManifestCompletion.Snapshot(2,active,Set.of(ResourceId.parse(ready.resource())));
        assertFalse(PublishedAssetResidency.authorised(downloading,active,fallback));
        var complete=new ResourceManifestCompletion.Snapshot(3,active,active.descriptors().keySet());
        assertTrue(PublishedAssetResidency.authorised(downloading,active,complete));
    }
    private static ResourceManifest manifest(long version,VisualAssetReference... refs){
        return ResourceManifest.of(version,Arrays.stream(refs).map(ref->new ResourceDescriptor(
                ResourceId.parse(ref.resource()),"test.png",ref.hash(),1,ResourceType.TEXTURE,version)).toList());
    }
}
