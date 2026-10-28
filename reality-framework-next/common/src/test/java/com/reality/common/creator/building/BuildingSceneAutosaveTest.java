package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingSceneAutosaveTest {
    @Test void asynchronousDeleteDoesNotWaitOnEarlierAutosaveAndCannotResurrect()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var block=new AtomicBoolean();
        try(var store=new BuildingSceneStore(data,e->{if(block.get()){entered.countDown();try{if(!release.await(5,TimeUnit.SECONDS))throw new IOException("test timeout");}catch(InterruptedException ex){throw new IOException(ex);}}})){
            var old=store.save(seed(),0);String id=old.draft().config().id();var latest=store.record(old.draft().edit("base",pos,"minecraft:air","minecraft:glass"),old.revision());block.set(true);store.flushAsync();assertTrue(entered.await(2,TimeUnit.SECONDS));
            try{store.removeAsync(id,latest.revision());assertFalse(store.finishPublication(id));assertSame(latest,store.get(id));assertThrows(IllegalStateException.class,()->store.record(old.draft(),latest.revision()));}
            finally{release.countDown();}
            store.flush();assertNull(store.get(id));try(var loaded=new BuildingSceneStore(data)){assertNull(loaded.get(id));}
        }finally{release.countDown();}
    }
    @Test void failedAsynchronousPartialDeleteRetainsPreviousSnapshot()throws Exception{
        var fail=new AtomicBoolean();try(var store=new BuildingSceneStore(data,e->{if(fail.get())throw new IOException("simulated full disk");})){
            var old=store.publish(seed(),0);String id=old.draft().config().id();fail.set(true);
            store.replaceAsync(id,old.revision(),old.draft().removeCards(Set.of("base")),null,false);
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(true){try{if(store.finishPublication(id))fail("expected storage failure");}catch(IOException expected){break;}Thread.sleep(1);}});
            assertSame(old,store.get(id));try(var loaded=new BuildingSceneStore(data)){assertEquals(old,loaded.get(id));}fail.set(false);
        }
    }
    @TempDir Path data;
    final BuildingScene.Pos pos=new BuildingScene.Pos(1,64,1);
    BuildingScene.Recording seed(){return BuildingScene.Recording.empty(new BuildingScene.Config(UUID.randomUUID().toString(),"保存测试","minecraft:overworld",new BuildingScene.Box(pos,pos),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true));}
    @Test void autosaveWritesOnlyChangedSpatialSliceAndPublicationReusesIt()throws Exception{
        var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(15,255,15));
        var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"分片保存","minecraft:overworld",box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var cells=new HashMap<String,BuildingScene.Cell>();var air=new BuildingScene.Cell("minecraft:air");
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=0;y<256;y++)cells.put(new BuildingScene.Pos(x,y,z).key(),air);
        try(var store=new BuildingSceneStore(data)){
            var row=store.publish(BuildingScene.Recording.empty(cfg).capture("base",cells,cells),0);long initialBytes=store.lastWrite().bytes();
            for(int i=0;i<128;i++)row=store.record(row.draft().edit("base",new BuildingScene.Pos(i%16,64,i/16),"minecraft:air","minecraft:stone"),row.revision());
            store.flush();var delta=store.lastWrite();assertEquals(1,delta.slices());assertEquals(4096,delta.cells());assertTrue(delta.bytes()<4096,"palette/run encoding does not repeat full coordinate strings");
            System.out.println("BUILDING_SLICE_SAVE cells=65536 edits=128 changedSlices="+delta.slices()+" serializedCells="+delta.cells()+" bytes="+delta.bytes()+" initialBytes="+initialBytes);
            row=store.publish(row.draft(),row.revision());assertEquals(0,store.lastWrite().slices(),"upload only updates manifest, cells already saved");
            try(var disk=new BuildingSceneStore(data)){
                assertEquals(row,disk.get(cfg.id()));var loaded=disk.get(cfg.id());loaded=disk.record(loaded.draft().edit("base",pos,"minecraft:air","minecraft:glass"),loaded.revision());disk.flush();assertEquals(1,disk.lastWrite().slices(),"restart retains slice reuse");
            }
        }
    }
    @Test void existingMonolithicWorldConvertsOnceWithoutLosingEitherSnapshot()throws Exception{
        var r=seed().edit("base",pos,"minecraft:stone","minecraft:glass");String id=r.config().id();var old=new BuildingSceneStore.Entry(5,r.edit("base",pos,"minecraft:stone","minecraft:dirt"),r,true);
        var dir=data.resolve("building-scenes");java.nio.file.Files.createDirectories(dir);var file=dir.resolve(id+".json");java.nio.file.Files.writeString(file,new com.google.gson.Gson().toJson(old));
        try(var store=new BuildingSceneStore(data)){
            assertEquals(old,store.get(id));var next=store.record(old.draft().edit("base",pos,"minecraft:stone","minecraft:air"),5);store.flush();
            assertTrue(java.nio.file.Files.readString(file).contains("\"storageFormat\":3"));try(var disk=new BuildingSceneStore(data)){assertEquals(next,disk.get(id));assertEquals("minecraft:glass",disk.get(id).published().base().get(pos.key()).block());}
        }
    }
    @Test void interruptedSliceCommitPreservesLastCompleteManifest()throws Exception{
        var dir=data.resolve("building-scenes");java.nio.file.Files.createDirectories(dir);var fail=new AtomicBoolean();
        var disk=new BuildingSceneDisk(dir,()->{if(fail.get())throw new IOException("commit interrupted");});
        var r=seed().edit("base",pos,"minecraft:stone","minecraft:glass");var old=new BuildingSceneStore.Entry(1,r,r,true);String id=r.config().id();disk.write(old);
        var file=dir.resolve(id+".json");String manifest=java.nio.file.Files.readString(file);var next=new BuildingSceneStore.Entry(2,r.edit("base",pos,"minecraft:stone","minecraft:dirt"),r,true);
        fail.set(true);assertThrows(IOException.class,()->disk.write(next));assertEquals(manifest,java.nio.file.Files.readString(file));assertEquals(old,new BuildingSceneDisk(dir).read(file));
        fail.set(false);disk.write(next);assertEquals(next,new BuildingSceneDisk(dir).read(file));
        try(var files=java.nio.file.Files.list(dir.resolve(id+".slices"))){assertEquals(3,files.count(),"failed writes leave no orphan; publication still owns its previous slice");}
    }
    @Test void slowDiskDoesNotBlockEditsAndOldCompletionCannotClearNewerSnapshot()throws Exception{
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var block=new AtomicBoolean();var writes=new AtomicInteger();
        try(var store=new BuildingSceneStore(data,e->{writes.incrementAndGet();if(block.get()){entered.countDown();try{if(!release.await(5,TimeUnit.SECONDS))throw new IOException("test timeout");}catch(InterruptedException x){Thread.currentThread().interrupt();throw new IOException(x);}}})){
            var row=store.publish(seed(),0);var published=row.published();block.set(true);
            row=store.record(row.draft().edit("base",pos,"minecraft:stone","minecraft:dirt"),row.revision());store.flushAsync();assertTrue(entered.await(2,TimeUnit.SECONDS));
            try{
                for(int i=0;i<128;i++){row=store.record(row.draft().edit("base",pos,"minecraft:stone",i%2==0?"minecraft:air":"minecraft:glass"),row.revision());store.flushAsync();}
                assertEquals(2,writes.get(),"only one IO job in flight, later changes coalesce");assertTrue(published.original().isEmpty());assertSame(published,row.published());
            }finally{release.countDown();}
            store.flush();assertFalse(store.hasPendingWrites());assertEquals(3,writes.get());
            try(var restored=new BuildingSceneStore(data)){assertEquals(row,restored.get(row.draft().config().id()));}
        }finally{release.countDown();}
    }
    @Test void failedSaveKeepsPreviousFileAndRetriesLatestEdits()throws Exception{
        var fail=new AtomicBoolean();
        try(var store=new BuildingSceneStore(data,e->{if(fail.get())throw new IOException("simulated full disk");})){
            var old=store.save(seed(),0);String id=old.draft().config().id();fail.set(true);
            var next=store.record(old.draft().edit("base",pos,"minecraft:stone","minecraft:glass"),old.revision());store.flushAsync();
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(true){try{store.pollSaves();}catch(IOException expected){assertTrue(expected.getMessage().contains("full disk"));break;}Thread.sleep(1);}});
            assertTrue(store.hasPendingWrites());try(var restored=new BuildingSceneStore(data)){assertEquals(old,restored.get(id));}
            fail.set(false);store.flush();assertFalse(store.hasPendingWrites());try(var restored=new BuildingSceneStore(data)){assertEquals(next,restored.get(id));}
        }
    }
    @Test void publicationAndRemovalCannotBeOverwrittenByEarlierAutosave()throws Exception{
        try(var store=new BuildingSceneStore(data)){
            var row=store.save(seed(),0);String id=row.draft().config().id();row=store.record(row.draft().edit("base",pos,"minecraft:stone","minecraft:dirt"),row.revision());store.flushAsync();
            row=store.publish(row.draft().edit("base",pos,"minecraft:stone","minecraft:glass"),row.revision());store.flush();
            try(var disk=new BuildingSceneStore(data)){assertEquals(row,disk.get(id));assertEquals("minecraft:glass",disk.get(id).published().base().get(pos.key()).block());}
            row=store.record(row.draft().edit("base",pos,"minecraft:stone","minecraft:air"),row.revision());store.flushAsync();store.remove(id,row.revision());store.flush();
            assertNull(store.get(id));try(var disk=new BuildingSceneStore(data)){assertNull(disk.get(id));}
        }
    }
    @Test void shardedMapsAreImmutableAndSingleCellLookupMatchesProjection(){
        var r=seed().edit("base",pos,"minecraft:stone","minecraft:glass");var before=r;
        assertThrows(UnsupportedOperationException.class,()->before.base().put(pos.key(),new BuildingScene.Cell("minecraft:air")));
        assertThrows(UnsupportedOperationException.class,()->before.base().entrySet().iterator().next().setValue(new BuildingScene.Cell("minecraft:air")));
        r=r.edit("base",pos,"minecraft:stone","minecraft:dirt");assertEquals("minecraft:glass",before.base().get(pos.key()).block());assertEquals(r.selectedCells("base").get(pos.key()),r.selectedCell("base",pos));
        var json=new com.google.gson.Gson();assertEquals(before,json.fromJson(json.toJson(before),BuildingScene.Recording.class));
    }
}
