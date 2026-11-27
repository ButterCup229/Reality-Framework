package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingBackgroundLoadTest {
    @TempDir Path root;
    private BuildingScene.Recording seed(){
        var p=new BuildingScene.Pos(0,64,0);
        var c=new BuildingScene.Config(UUID.randomUUID().toString(),"async","minecraft:overworld",new BuildingScene.Box(p,p),0,List.of());
        return BuildingScene.Recording.empty(c).edit("base",p,"minecraft:stone","minecraft:glass");
    }
    private static BuildingSceneStore take(BuildingSceneStore.Loading load)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(System.nanoTime()<deadline){var store=load.poll();if(store!=null)return store;Thread.sleep(2);}
        throw new AssertionError("background load did not finish");
    }
    @Test void pendingIsUnobservableAndTransferredStoreRetainsNormalSaveSemantics()throws Exception{
        var data=seed();BuildingSceneStore.Entry expected;
        try(var store=new BuildingSceneStore(root)){expected=store.publish(data,0);}
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var load=BuildingSceneStore.loadAsync(root,()->{
            entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
        })){
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertTimeoutPreemptively(Duration.ofMillis(500),()->assertNull(load.poll()));
            release.countDown();
            try(var store=take(load)){
                load.close(); // Handle no longer owns the transferred store.
                assertEquals(expected,store.get(data.config().id()));assertNull(load.poll());
                var p=new BuildingScene.Pos(0,64,0);
                store.recordLive(data.edit("base",p,"minecraft:stone","minecraft:gold_block"),expected.revision());store.flush();
            }
        }finally{release.countDown();}
        try(var store=new BuildingSceneStore(root)){assertEquals("minecraft:gold_block",store.get(data.config().id()).published().base().get("0,64,0").block());}
    }
    @Test void cancellationDoesNotWaitWriteOrDeliverIntoNextLifecycle()throws Exception{
        var data=seed();try(var store=new BuildingSceneStore(root)){store.publish(data,0);}
        var file=root.resolve("building-scenes").resolve(data.config().id()+".json");var before=Files.readAllBytes(file);
        var entered=new CountDownLatch(1);var interrupted=new CountDownLatch(1);
        var load=BuildingSceneStore.loadAsync(root,()->{
            entered.countDown();try{new CountDownLatch(1).await();}catch(InterruptedException e){interrupted.countDown();Thread.currentThread().interrupt();throw new IOException(e);}
        });
        try{
            assertTrue(entered.await(5,TimeUnit.SECONDS));assertTimeoutPreemptively(Duration.ofMillis(500),load::close);
            assertTrue(interrupted.await(5,TimeUnit.SECONDS));assertNull(load.poll());
            try(var next=BuildingSceneStore.loadAsync(root.resolve("next"));var empty=take(next)){assertTrue(empty.all().isEmpty());}
            assertArrayEquals(before,Files.readAllBytes(file));
        }finally{load.close();}
    }
    @Test void corruptCatalogFailsWithoutWritingAnyFiles()throws Exception{
        var data=seed();try(var store=new BuildingSceneStore(root)){store.publish(data,0);}
        var file=root.resolve("building-scenes").resolve(data.config().id()+".json");Files.writeString(file,"{broken");
        try(var load=BuildingSceneStore.loadAsync(root)){
            assertThrows(IOException.class,()->take(load));assertNull(load.poll());
        }
        assertEquals("{broken",Files.readString(file));
    }
    @Test void closeAfterReadBeforePollStillDiscardsStore()throws Exception{
        var load=BuildingSceneStore.loadAsync(root);Thread.sleep(50);load.close();assertNull(load.poll());
        assertFalse(Files.exists(root.resolve("building-scenes")),"cancellation must not create a catalog");
    }
}
