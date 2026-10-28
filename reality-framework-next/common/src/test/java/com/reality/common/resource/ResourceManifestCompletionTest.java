package com.reality.common.resource;

import com.reality.common.resource.cache.ClientResourceCache;
import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.core.resource.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ResourceManifestCompletionTest {
    @TempDir Path dir;
    private final ResourceId a=ResourceId.parse("ready:a"),b=ResourceId.parse("ready:b"),c=ResourceId.parse("ready:c");
    private ResourceDescriptor descriptor(ResourceId id,String hash){return new ResourceDescriptor(id,id.path()+".png",hash,1,ResourceType.TEXTURE,1);}
    private ResourceManifest manifest(long version,ResourceId... ids){return ResourceManifest.of(version,Arrays.stream(ids).map(id->descriptor(id,"a".repeat(64))).toList());}
    private void settled(ResourceManifestCompletion state,ResourceId id){assertTrue(state.settle(state.generation(),id,"a".repeat(64)));}

    @Test void fullCacheHitCompletesOneWholeManifestNotOneCallbackPerFile(){
        var state=new ResourceManifestCompletion();var manifest=manifest(1,a,b);assertTrue(state.begin(manifest));long token=state.generation();
        assertTrue(state.complete(token,Set.of(a,b)).isEmpty());settled(state,a);assertFalse(state.awaitingCompletion());settled(state,b);
        var snapshot=state.complete(token,Set.of(a,b)).orElseThrow();assertEquals(manifest,snapshot.manifest());assertEquals(Set.of(a,b),snapshot.availableIds());assertTrue(snapshot.fallbackIds().isEmpty());
        assertFalse(state.begin(manifest));assertTrue(state.complete(token,Set.of(a,b)).isEmpty());assertEquals(snapshot,state.readySnapshot().orElseThrow());assertFalse(state.settle(token,a,"a".repeat(64)));
    }
    @Test void firstEmptyManifestIsAnActualBatchAndDuplicatePendingManifestDoesNotResetProgress(){
        var state=new ResourceManifestCompletion();assertTrue(state.begin(ResourceManifest.empty()));
        var empty=state.complete(state.generation(),Set.of()).orElseThrow();assertTrue(empty.availableIds().isEmpty());
        var next=manifest(1,a,b);assertTrue(state.begin(next));long token=state.generation();settled(state,a);
        assertFalse(state.begin(next));assertEquals(token,state.generation());assertEquals(Set.of(b),state.pendingIds());
        settled(state,b);assertTrue(state.complete(token,Set.of(a,b)).isPresent());
    }
    @Test void partialDownloadFailureAndTimeoutSettleAsFallbackWithoutClaimingAvailability(){
        var state=new ResourceManifestCompletion();state.begin(manifest(2,a,b,c));settled(state,a);
        assertTrue(state.readySnapshot().isEmpty());settled(state,b); // Download rejected or cache write failed.
        assertTrue(state.complete(state.generation(),Set.of(a)).isEmpty());settled(state,c); // Timeout.
        var snapshot=state.complete(state.generation(),Set.of(a)).orElseThrow();assertEquals(Set.of(a),snapshot.availableIds());assertEquals(Set.of(b,c),snapshot.fallbackIds());
        assertFalse(state.begin(snapshot.manifest()));assertTrue(state.complete(state.generation(),Set.of(a,b,c)).isEmpty(),"late files cannot cause extra reloads for a settled generation");
    }
    @Test void emptyManifestAndDeletionStillEmitACompleteSnapshot(){
        var state=new ResourceManifestCompletion();state.begin(manifest(1,a,b));settled(state,a);settled(state,b);var old=state.complete(state.generation(),Set.of(a,b)).orElseThrow();
        assertTrue(state.begin(manifest(2,b)));settled(state,b);var reduced=state.complete(state.generation(),Set.of(b)).orElseThrow();assertTrue(reduced.generation()>old.generation());assertEquals(Set.of(b),reduced.availableIds());
        assertTrue(state.begin(ResourceManifest.empty()));assertTrue(state.awaitingCompletion());var empty=state.complete(state.generation(),Set.of()).orElseThrow();assertEquals(0,empty.manifest().size());assertTrue(empty.availableIds().isEmpty());assertFalse(state.begin(ResourceManifest.empty()));
    }
    @Test void staleGenerationAndOldHashCannotSettleTheReplacement(){
        var state=new ResourceManifestCompletion();state.begin(manifest(1,a));long old=state.generation();
        var replacement=ResourceManifest.of(2,List.of(descriptor(a,"b".repeat(64))));state.begin(replacement);long current=state.generation();
        assertFalse(state.settle(old,a,"a".repeat(64)));assertFalse(state.settle(old,a,"b".repeat(64)));assertFalse(state.settle(current,a,"a".repeat(64)));assertEquals(Set.of(a),state.pendingIds());
        assertTrue(state.complete(old,Set.of(a)).isEmpty());assertTrue(state.settle(current,a,"B".repeat(64)));assertEquals(Set.of(a),state.complete(current,Set.of(a)).orElseThrow().availableIds());
    }
    @Test void disconnectClearsPendingAndReadyConsumersAndReconnectDoesNotReuseOldGeneration(){
        var state=new ResourceManifestCompletion();assertTrue(state.disconnect().isEmpty());var manifest=manifest(1,a);state.begin(manifest);long pending=state.generation();
        var cleared=state.disconnect().orElseThrow();assertTrue(cleared.generation()>pending);assertTrue(cleared.availableIds().isEmpty());assertTrue(state.activeManifest().isEmpty());assertTrue(state.pendingIds().isEmpty());assertFalse(state.settle(pending,a,"a".repeat(64)));assertTrue(state.disconnect().isEmpty());
        assertTrue(state.begin(manifest));settled(state,a);var ready=state.complete(state.generation(),Set.of(a)).orElseThrow();assertTrue(ready.generation()>cleared.generation());assertTrue(state.disconnect().orElseThrow().availableIds().isEmpty());
    }
    @Test void uninitializedCacheWaitsAndExplicitReinitializationInvalidatesOldResults(){
        var state=new ResourceManifestCompletion();assertFalse(state.restart());state.begin(manifest(1,a));long old=state.generation();
        for(int i=0;i<1000;i++)assertTrue(state.complete(old,Set.of()).isEmpty(),"nonempty manifest is not ready just because cache initialization has not happened");
        assertTrue(state.restart());assertFalse(state.settle(old,a,"a".repeat(64)));settled(state,a);assertEquals(Set.of(),state.complete(state.generation(),Set.of()).orElseThrow().availableIds(),"explicit failure can finish safely with an empty available set");
    }
    @Test void finalVerificationUsesReadableHashValidatedBytesNotExistenceOrEarlierSuccess()throws Exception{
        var cache=new ClientResourceCache(dir,ResourceTransferPolicy.DEFAULT);byte[] bytes={1,2,3};String hash=ServerResourceManager.computeSha256(bytes);
        var resource=new ResourceDescriptor(a,"a.png",hash,bytes.length,ResourceType.TEXTURE,1);var state=new ResourceManifestCompletion();state.begin(ResourceManifest.of(1,List.of(resource)));cache.putResource(a,hash,bytes);assertTrue(cache.getResource(a,hash).isPresent());assertTrue(state.settle(state.generation(),a,hash));
        Files.write(dir.resolve(hash+".bin"),new byte[]{9,9,9});assertTrue(cache.hasResource(a,hash));
        var available=new HashSet<ResourceId>();for(var d:state.activeManifest().orElseThrow().descriptors().values())if(cache.getResource(d.id(),d.hash()).filter(data->data.length==d.size()).isPresent())available.add(d.id());
        assertTrue(state.complete(state.generation(),available).orElseThrow().availableIds().isEmpty(),"corrupt cache metadata is not availability");
    }
    @Test void snapshotsAreImmutableAndCannotIncludeForeignResourceIds(){
        var state=new ResourceManifestCompletion();state.begin(manifest(1,a));settled(state,a);assertThrows(IllegalArgumentException.class,()->state.complete(state.generation(),Set.of(b)));assertTrue(state.awaitingCompletion());
        var mutable=new HashSet<>(Set.of(a));var ready=state.complete(state.generation(),mutable).orElseThrow();mutable.clear();assertEquals(Set.of(a),ready.availableIds());assertThrows(UnsupportedOperationException.class,()->ready.availableIds().clear());
    }
}
