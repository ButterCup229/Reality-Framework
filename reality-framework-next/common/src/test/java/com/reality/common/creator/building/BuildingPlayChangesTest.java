package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class BuildingPlayChangesTest {
    @TempDir Path directory;
    private final String card=UUID.randomUUID().toString();
    private final BuildingScene.Pos position=new BuildingScene.Pos(1,2,3);
    private BuildingScene.Recording baseline(){
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"play","minecraft:overworld",
                new BuildingScene.Box(position,position),0,List.of(new BuildingScene.Phase(card,"second",1,"all",List.of())));
        return BuildingScene.Recording.empty(config)
                .edit("base",position,"minecraft:air","minecraft:stone")
                .edit(card,position,"minecraft:air","minecraft:glass");
    }
    @Test void noPlayRestoreIsNoOpButStillValidatesCard(){
        var base=baseline();assertNull(BuildingPlayChanges.restore(base,null,"base"));
        assertThrows(IllegalArgumentException.class,()->BuildingPlayChanges.restore(base,null,UUID.randomUUID().toString()));
    }
    @Test void restoringOneCardPreservesOtherThenDropsTheLastDelta(){
        var base=baseline();var play=base.edit("base",position,"minecraft:air","minecraft:dirt")
                .edit(card,position,"minecraft:air","minecraft:gold_block");
        var first=BuildingPlayChanges.restore(base,play,"base");assertNotNull(first);
        assertEquals(base.base(),first.base());assertEquals(play.states().get(card),first.states().get(card));
        assertEquals("minecraft:stone",base.base().get(position.key()).block());
        assertNull(BuildingPlayChanges.restore(base,first,card));
    }
    @Test void authoringRebaseKeepsGameplaySeparateFromNewBaseline(){
        var base=baseline();var play=base.edit(card,position,"minecraft:air","minecraft:gold_block");
        var next=base.edit("base",position,"minecraft:air","minecraft:iron_block");
        var rebased=BuildingPlayChanges.rebase(base,play,next);assertNotNull(rebased);
        assertEquals(next.base(),rebased.base());assertEquals(play.states().get(card),rebased.states().get(card));
        assertNull(BuildingPlayChanges.restore(next,rebased,card));
    }
    private static final class MemoryDisk implements BuildingSceneStorage {
        volatile BuildingSceneStore.Entry written;
        volatile boolean fail;
        volatile CountDownLatch entered,release;
        @Override public BuildingSceneStore.Entry read(Path file){return written;}
        @Override public void write(BuildingSceneStore.Entry entry)throws IOException{
            if(entered!=null){entered.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new IOException("test release timed out");}
                catch(InterruptedException error){Thread.currentThread().interrupt();throw new IOException(error);}}
            if(fail)throw new IOException("injected persistence failure");written=entry;
        }
        @Override public void removeManifest(String id){written=null;}
        @Override public void removeUnusedSlices(String id){}
    }
    @Test void unchangedWritesDoNotAdvanceRevisionOrCreateDirtyWork()throws Exception{
        var disk=new MemoryDisk();var base=baseline();String id=base.config().id();
        try(var store=BuildingSceneStore.open(directory,root->disk)){
            var published=store.publish(base,0);
            assertSame(published,store.recordPlay(id,published.revision(),base));
            assertSame(published,store.restorePlay(id,published.revision(),card));
            assertFalse(store.hasPendingWrites());
        }
    }
    @Test void asyncRestoreDoesNotPublishBeforeDurableCompletionAndLocksTheScene()throws Exception{
        var disk=new MemoryDisk();var base=baseline();String id=base.config().id();
        try(var store=BuildingSceneStore.open(directory,root->disk)){
            store.publish(base,0);var play=base.edit("base",position,"minecraft:air","minecraft:dirt");
            var old=store.recordPlay(id,1,play);store.flush();
            disk.entered=new CountDownLatch(1);disk.release=new CountDownLatch(1);
            try{
                store.restorePlayAsync(id,old.revision(),"base");assertTrue(disk.entered.await(10,TimeUnit.SECONDS));
                assertSame(old,store.get(id));assertFalse(store.finishPublication(id));
                assertThrows(IllegalStateException.class,()->store.recordPlay(id,old.revision(),play));
            }finally{disk.release.countDown();}
            store.flush();assertSame(base,store.get(id).active());assertNull(store.get(id).playing());
            assertSame(base,store.get(id).published());assertSame(base,store.get(id).draft());
        }
    }
    @Test void failedAsyncRestoreRetainsActiveAndLastDurablePlay()throws Exception{
        var disk=new MemoryDisk();var base=baseline();String id=base.config().id();
        try(var store=BuildingSceneStore.open(directory,root->disk)){
            store.publish(base,0);var old=store.recordPlay(id,1,base.edit("base",position,"minecraft:air","minecraft:dirt"));store.flush();
            disk.fail=true;store.restorePlayAsync(id,old.revision(),"base");
            assertThrows(IOException.class,store::flush);assertSame(old,store.get(id));assertSame(old,disk.written);
            disk.fail=false;
        }
    }
}
