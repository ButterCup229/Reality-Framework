package com.reality.common.creator.building;

import com.reality.common.creator.building.cache.*;
import com.reality.common.creator.building.storage.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingHybridStorageTest {
    @TempDir Path directory;
    private final Map<Path,Map<BuildingDeltaFiles.Column,Map<String,byte[]>>> generations=new HashMap<>();
    private int columnsWritten;
    private BuildingDeltaFiles delta(Path path,boolean writing)throws IOException{
        if(writing)assertNull(generations.put(path,new HashMap<>()));
        var generation=generations.get(path);if(generation==null)throw new IOException("Missing test generation");
        return new BuildingDeltaFiles(){
            public Map<String,byte[]> read(Column column){return Objects.requireNonNull(generation.get(column));}
            public void write(Column column,Map<String,byte[]> data){assertTrue(writing);assertNull(generation.put(column,Map.copyOf(data)));columnsWritten++;}
            public void close(){}
        };
    }
    private BuildingHybridStorage disk(){return new BuildingHybridStorage(directory,this::delta);}
    private BuildingScene.Recording fixture(){
        String id=UUID.randomUUID().toString();var box=new BuildingScene.Box(new BuildingScene.Pos(-16,0,0),new BuildingScene.Pos(31,15,15));
        var config=new BuildingScene.Config(id,"test","minecraft:overworld",box,0,List.of());
        var original=new HashMap<String,BuildingScene.Cell>();var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=-16;x<32;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++){
            String key=x+","+y+","+z;original.put(key,new BuildingScene.Cell("minecraft:air"));
            cells.put(key,new BuildingScene.Cell(y%3==0?"minecraft:stone":"minecraft:glass"));
        }
        return BuildingScene.Recording.empty(config).capture("base",original,cells);
    }
    private Path manifest(BuildingScene.Recording data){return directory.resolve(data.config().id()+".json");}
    @Test void removedLightProducerIgnoresOldAttachmentsAndNewPakContainsOnlyStructure()throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);
        var oldProducer=new BuildingPreparedExtras(){
            public int version(){return 3;}
            public Map<String,byte[]> prepare(BuildingSceneStore.Entry saved){return Map.of("base/0,0,0",new byte[]{7,8,9});}
        };
        var previous=new BuildingHybridStorage(directory,this::delta,oldProducer);previous.write(entry);assertTrue(previous.preparePending());
        var oldManifest=json(manifest(data));oldManifest.getAsJsonObject("extras").addProperty("base/0,0,0","f".repeat(64));
        Files.writeString(manifest(data),oldManifest.toString());
        var current=disk();assertEquals(entry,current.read(manifest(data)),"obsolete missing light does not hide valid structure");
        assertFalse(current.preparePending(),"opening an old pack does not start light preparation");
        var updated=data.edit("base",new BuildingScene.Pos(2,7,3),"minecraft:air","minecraft:dirt");
        var next=new BuildingSceneStore.Entry(2,updated,updated,true);current.write(next);assertTrue(current.preparePending());
        var newManifest=json(manifest(data));assertEquals(0,newManifest.get("extrasVersion").getAsInt());
        assertTrue(newManifest.getAsJsonObject("extras").isEmpty());assertEquals(next,disk().read(manifest(data)));
    }
    @Test void damagedDerivedFramesAreRebuiltWithoutLosingStructuralSource()throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);
        var cooks=new java.util.concurrent.atomic.AtomicInteger();
        var attachments=new BuildingPreparedExtras(){
            public int version(){return 1;}
            public Map<String,byte[]> prepare(BuildingSceneStore.Entry saved){cooks.incrementAndGet();return Map.of("light",new byte[]{7,8,9});}
            public void loaded(BuildingSceneStore.Entry saved,Map<String,byte[]> bytes){assertArrayEquals(new byte[]{7,8,9},bytes.get("light"));}
        };
        var first=new BuildingHybridStorage(directory,this::delta,attachments);first.write(entry);assertTrue(first.preparePending());
        var damaged=json(manifest(data));damaged.getAsJsonObject("extras").addProperty("light","f".repeat(64));Files.writeString(manifest(data),damaged.toString());
        var restarted=new BuildingHybridStorage(directory,this::delta,attachments);assertEquals(entry,restarted.read(manifest(data)));
        restarted.write(entry);assertTrue(restarted.preparePending());assertEquals(2,cooks.get());assertFalse(restarted.preparePending());assertEquals(entry,restarted.read(manifest(data)));
    }
    @Test void derivedPublicationFailureCanRetryAlreadyCommittedPak()throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);var fail=new java.util.concurrent.atomic.AtomicBoolean(true);
        var attachments=new BuildingPreparedExtras(){
            public int version(){return 1;}
            public Map<String,byte[]> prepare(BuildingSceneStore.Entry saved){return Map.of("light",new byte[]{4});}
            public void loaded(BuildingSceneStore.Entry saved,Map<String,byte[]> bytes)throws IOException{if(fail.getAndSet(false))throw new IOException("injected derived publication failure");}
        };
        var storage=new BuildingHybridStorage(directory,this::delta,attachments);storage.write(entry);
        assertThrows(IOException.class,storage::preparePending);assertEquals(entry,disk().read(manifest(data)));assertTrue(storage.preparePending());assertFalse(storage.preparePending());
    }
    @Test void shutdownCancelsEnvironmentWaitButKeepsDurableMca()throws Exception{
        var data=fixture();var started=new java.util.concurrent.CountDownLatch(1);var cancelled=new java.util.concurrent.CountDownLatch(1);var clock=new java.util.concurrent.atomic.AtomicLong();
        var attachments=new BuildingPreparedExtras(){
            public int version(){return 1;}
            public Map<String,byte[]> prepare(BuildingSceneStore.Entry saved)throws IOException{
                started.countDown();try{new java.util.concurrent.CountDownLatch(1).await();throw new AssertionError("unexpected completion");}
                catch(InterruptedException expected){cancelled.countDown();Thread.currentThread().interrupt();throw new InterruptedIOException("cancelled environment capture");}
            }
        };
        var store=new BuildingSceneStore(directory,e->{},root->new BuildingHybridStorage(root,this::delta,attachments),clock::get);
        try{
            store.record(data,0);store.flush();store.publishAsync(data,1);store.flush();
            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(6));store.flushAsync();assertTrue(started.await(10,java.util.concurrent.TimeUnit.SECONDS));
        }finally{store.close();}
        assertEquals(0,cancelled.getCount());var reloaded=new BuildingHybridStorage(directory.resolve("building-scenes"),this::delta).read(directory.resolve("building-scenes").resolve(data.config().id()+".json"));
        assertEquals(data,reloaded.published());
    }
    @Test void immutableBaseAndOneChangedColumnRoundTrip()throws Exception{
        var data=fixture();var store=disk();var entry=new BuildingSceneStore.Entry(1,data,data,true);store.write(entry);
        assertEquals(1,columnsWritten);assertEquals(entry,disk().read(manifest(data)));assertTrue(store.preparePending());
        Path pack=directory.resolve(data.config().id()+".hybrid").resolve(json(manifest(data)).get("pak").getAsString()+".pak");byte[] base=Files.readAllBytes(pack);
        var updated=data.edit("base",new BuildingScene.Pos(2,7,3),"minecraft:air","minecraft:dirt");
        var next=new BuildingSceneStore.Entry(2,updated,updated,true);store.write(next);
        assertEquals(2,columnsWritten);assertArrayEquals(base,Files.readAllBytes(pack));assertEquals(next,disk().read(manifest(data)));
        store.write(new BuildingSceneStore.Entry(3,updated,updated,false));assertEquals(2,columnsWritten,"enable-only writes no column");
    }
    private static com.google.gson.JsonObject json(Path path)throws IOException{return com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();}
    @Test void explicitPublicationReplacesEmptyDraftPackWithPreparedAuthoredBaseline()throws Exception{
        var data=fixture();var storage=disk();storage.write(new BuildingSceneStore.Entry(1,BuildingScene.Recording.empty(data.config()),null,false));
        String oldPack=json(manifest(data)).get("pak").getAsString();
        storage.write(new BuildingSceneStore.Entry(2,data,null,false));int before=columnsWritten;
        var published=new BuildingSceneStore.Entry(3,data,data,true);storage.writeBaseline(published);
        assertEquals(oldPack,json(manifest(data)).get("pak").getAsString(),"publication commits MCA before preparation");assertTrue(storage.preparePending());
        var next=json(manifest(data));assertNotEquals(oldPack,next.get("pak").getAsString());assertEquals(before,columnsWritten,"publication baseline is in PAK, not another MCA delta");
        for(var row:next.getAsJsonObject("published").getAsJsonObject("base").entrySet())assertFalse(row.getValue().getAsJsonObject().has("generation"));
        assertEquals(published,disk().read(manifest(data)));
    }
    @Test void republishingKeepsGameplayInMcaAndNormalResetDoesNotRepack()throws Exception{
        var data=fixture();var storage=disk();storage.writeBaseline(new BuildingSceneStore.Entry(1,data,data,true));storage.preparePending();
        var play=data.edit("base",new BuildingScene.Pos(1,2,3),"minecraft:air","minecraft:gold_block");
        var entry=new BuildingSceneStore.Entry(2,data,data,true,null,play);storage.writeBaseline(entry);
        var metadata=json(manifest(data));String pak=metadata.get("pak").getAsString();
        assertFalse(metadata.getAsJsonObject("published").getAsJsonObject("base").getAsJsonObject("0,0,0").has("generation"));
        assertTrue(metadata.getAsJsonObject("playing").getAsJsonObject("base").getAsJsonObject("0,0,0").has("generation"));
        var reopened=disk();assertEquals(entry,reopened.read(manifest(data)));int count=columnsWritten;
        reopened.write(new BuildingSceneStore.Entry(3,data,data,true));assertEquals(pak,json(manifest(data)).get("pak").getAsString());assertEquals(count,columnsWritten);
    }
    @Test void failedRepackKeepsPreviousManifestAndItsPackReadable()throws Exception{
        var data=fixture();var old=new BuildingSceneStore.Entry(1,data,data,true);disk().writeBaseline(old);byte[] committed=Files.readAllBytes(manifest(data));
        var failing=new BuildingHybridStorage(directory,this::delta,()->{throw new IOException("injected repack commit failure");});failing.read(manifest(data));
        assertThrows(IOException.class,failing::preparePending);
        assertArrayEquals(committed,Files.readAllBytes(manifest(data)));assertEquals(old,disk().read(manifest(data)));
        var retry=disk();retry.read(manifest(data));assertTrue(retry.preparePending());assertEquals(old,disk().read(manifest(data)));assertFalse(retry.preparePending());
    }
    @Test void storePublicationLaneRequestsBaselinePackingAfterAutosavingAnEmptyDraft()throws Exception{
        var data=fixture();String id=data.config().id();
        var clock=new java.util.concurrent.atomic.AtomicLong();
        try(var store=new BuildingSceneStore(directory,e->{},root->new BuildingHybridStorage(root,this::delta),clock::get)){
            store.record(BuildingScene.Recording.empty(data.config()),0);store.flush();store.record(data,1);store.flush();
            store.publishAsync(data,2);store.flush();assertSame(data,store.get(id).published());
            clock.addAndGet(java.util.concurrent.TimeUnit.SECONDS.toNanos(6));store.flushAsync();
            // flush deliberately cancels derived work so shutdown cannot wait for
            // a server-thread environment capture. Observe the actual commit instead.
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while(true){
                store.pollSaves();var base=json(directory.resolve("building-scenes").resolve(id+".json")).getAsJsonObject("published").getAsJsonObject("base");
                if(base.entrySet().stream().noneMatch(row->row.getValue().getAsJsonObject().has("generation")))break;
                assertTrue(System.nanoTime()<deadline,"automatic preparation did not commit");Thread.sleep(5);
            }
            var published=json(directory.resolve("building-scenes").resolve(id+".json")).getAsJsonObject("published");
            for(var row:published.getAsJsonObject("base").entrySet())assertFalse(row.getValue().getAsJsonObject().has("generation"));
        }
    }
    @Test void completedImportStartsPackFromTickWithoutAnotherAutosave()throws Exception{
        var data=fixture();
        try(var store=new BuildingSceneStore(directory,e->{},root->new BuildingHybridStorage(root,this::delta),()->0L)){
            var saved=store.record(data,0);
            store.prepareAfterImport(saved);
            store.flushAsync();
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            while(true){
                store.pollSaves();
                var file=directory.resolve("building-scenes").resolve(data.config().id()+".json");
                if(Files.isRegularFile(file)){
                    var refs=json(file).getAsJsonObject("draft").getAsJsonObject("base").entrySet();
                    if(!refs.isEmpty() && refs.stream().noneMatch(row->row.getValue().getAsJsonObject().has("generation")))break;
                }
                assertTrue(System.nanoTime()<deadline,"import waited for another periodic autosave");Thread.sleep(5);
            }
        }
    }
    @Test void failureBeforeManifestKeepsOldCommit()throws Exception{
        var data=fixture();var original=new BuildingSceneStore.Entry(1,data,data,true);disk().write(original);byte[] committed=Files.readAllBytes(manifest(data));
        var failing=new BuildingHybridStorage(directory,this::delta,()->{throw new IOException("injected");});failing.read(manifest(data));
        var edit=data.edit("base",new BuildingScene.Pos(3,4,5),"minecraft:air","minecraft:dirt");
        assertThrows(IOException.class,()->failing.write(new BuildingSceneStore.Entry(2,edit,edit,true)));
        assertArrayEquals(committed,Files.readAllBytes(manifest(data)));assertEquals(original,disk().read(manifest(data)));
    }
    @Test void legacyMigrationPreservesRecoverableManifestAndSemantics()throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);new BuildingSceneDisk(directory).write(entry);byte[] old=Files.readAllBytes(manifest(data));
        var current=disk();assertEquals(entry,current.read(manifest(data)));assertTrue(current.needsMigration(data.config().id()));current.write(entry);
        assertArrayEquals(old,Files.readAllBytes(directory.resolve(data.config().id()+".legacy")));assertFalse(current.needsMigration(data.config().id()));assertEquals(entry,disk().read(manifest(data)));
    }
    @Test void truncatedLegacyBackupRejectsMigrationAndKeepsOldManifest()throws Exception{
        assertInvalidLegacyBackup("truncated");
    }
    @Test void differentSameLengthLegacyBackupIsNotOverwritten()throws Exception{
        assertInvalidLegacyBackup("different");
    }
    @Test void directoryLegacyBackupRejectsMigrationAndKeepsOldManifest()throws Exception{
        assertInvalidLegacyBackup("directory");
    }
    @Test void linkedLegacyBackupRejectsMigrationAndKeepsOldManifest()throws Exception{
        assertInvalidLegacyBackup("link");
    }
    private void assertInvalidLegacyBackup(String kind)throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);new BuildingSceneDisk(directory).write(entry);
        Path source=manifest(data),backup=directory.resolve(data.config().id()+".legacy");byte[] old=Files.readAllBytes(source);
        byte[] damaged=kind.equals("truncated")?Arrays.copyOf(old,old.length/2):old.clone();
        if(kind.equals("different"))damaged[damaged.length-1]^=1;
        if(kind.equals("directory"))Files.createDirectory(backup);
        else if(kind.equals("link")){
            try{Files.createSymbolicLink(backup,source);}
            catch(FileSystemException|UnsupportedOperationException|SecurityException unavailable){
                Assumptions.assumeTrue(false,"Symbolic links unavailable: "+unavailable);return;
            }
        }else Files.write(backup,damaged);
        var current=disk();assertEquals(entry,current.read(source));
        assertThrows(IOException.class,()->current.write(entry));
        assertArrayEquals(old,Files.readAllBytes(source));assertEquals(entry,new BuildingSceneDisk(directory).read(source));
        assertTrue(current.needsMigration(data.config().id()));
        if(kind.equals("directory"))assertTrue(Files.isDirectory(backup,LinkOption.NOFOLLOW_LINKS));
        else if(kind.equals("link"))assertTrue(Files.isSymbolicLink(backup));
        else assertArrayEquals(damaged,Files.readAllBytes(backup));
        try(var paths=Files.list(directory)){assertFalse(paths.anyMatch(p->p.getFileName().toString().startsWith("legacy-")));}
    }
    @Test void completeExistingLegacyBackupCanBeReused()throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);new BuildingSceneDisk(directory).write(entry);
        Path backup=directory.resolve(data.config().id()+".legacy");byte[] old=Files.readAllBytes(manifest(data));Files.write(backup,old);
        var current=disk();current.read(manifest(data));current.write(entry);
        assertArrayEquals(old,Files.readAllBytes(backup));assertEquals(entry,disk().read(manifest(data)));
    }
    @Test void interruptedMigrationHasCompleteBackupAndCanRetry()throws Exception{
        var data=fixture();var entry=new BuildingSceneStore.Entry(1,data,data,true);new BuildingSceneDisk(directory).write(entry);
        Path source=manifest(data),backup=directory.resolve(data.config().id()+".legacy");byte[] old=Files.readAllBytes(source);
        var failing=new BuildingHybridStorage(directory,this::delta,()->{throw new IOException("before manifest commit");});
        failing.read(source);assertThrows(IOException.class,()->failing.write(entry));
        assertArrayEquals(old,Files.readAllBytes(source));assertArrayEquals(old,Files.readAllBytes(backup));
        try(var paths=Files.list(directory)){assertFalse(paths.anyMatch(p->p.getFileName().toString().startsWith("legacy-")));}
        var retry=disk();retry.read(source);retry.write(entry);assertEquals(entry,disk().read(source));
        assertArrayEquals(old,Files.readAllBytes(backup));
    }
    @Test void preparedBytesMatchActualCompilerAndPartialRangeDoesNotReuse()throws Exception{
        var data=fixture();var sources=data.projectionSlices("base");var expected=new HashMap<String,String>();
        for(var row:sources.entrySet())expected.put(row.getKey(),BuildingLayerCompiler.compile(List.of(row.getValue())).manifest().result());
        disk().write(new BuildingSceneStore.Entry(1,data,data,true));var loaded=disk().read(manifest(data)).draft();
        for(var row:loaded.projectionSlices("base").entrySet()){
            var source=row.getValue();assertNotNull(source.prepared());var actual=BuildingLayerCompiler.compile(List.of(source));assertEquals(expected.get(row.getKey()),actual.manifest().result());
            var part=new BuildingScene.Box(new BuildingScene.Pos(1,1,1),new BuildingScene.Pos(2,2,2));
            assertNull(new BuildingScene.ProjectionSlice(source.original(),source.first(),source.selected(),part,part,true,false,false).prepared());
        }
    }
    @Test void sparseAirAndLargePaletteRemainLossless()throws Exception{
        var cells=new HashMap<String,BuildingScene.Cell>();for(int i=0;i<600;i++)cells.put((i>>8)+","+(i&15)+","+((i>>4)&15),new BuildingScene.Cell("example:b"+i));
        cells.put("15,15,15",new BuildingScene.Cell("minecraft:air"));var slice=BuildingCellMap.copyOf(cells).storageSlices().get("0,0,0");
        var restored=BuildingPreparedSlice.decode("0,0,0",BuildingPreparedSlice.encode(slice));assertEquals(slice,restored);assertNull(restored.prepared);assertNull(restored.get("15,14,15"));
    }
    @Test void corruptedPakFailsBeforeAnyWrite()throws Exception{
        var data=fixture();var storage=disk();storage.write(new BuildingSceneStore.Entry(1,data,data,true));storage.preparePending();byte[] manifest=Files.readAllBytes(manifest(data));
        Path pack=directory.resolve(data.config().id()+".hybrid").resolve(json(manifest(data)).get("pak").getAsString()+".pak");byte[] bytes=Files.readAllBytes(pack);bytes[bytes.length-1]^=1;Files.write(pack,bytes);
        assertThrows(IOException.class,()->disk().read(manifest(data)));assertArrayEquals(manifest,Files.readAllBytes(manifest(data)));
    }
    @Test void automaticPreparationCoalescesEditsAndRetainsGameplayAcrossRestart()throws Exception{
        var data=fixture();var storage=disk();storage.write(new BuildingSceneStore.Entry(1,data,data,true));
        var authored=data.edit("base",new BuildingScene.Pos(1,2,3),"minecraft:air","minecraft:iron_block");
        var playing=authored.edit("base",new BuildingScene.Pos(4,5,6),"minecraft:air","minecraft:gold_block");
        var finalEntry=new BuildingSceneStore.Entry(3,authored,authored,true,null,playing);
        storage.write(new BuildingSceneStore.Entry(2,authored,authored,true));storage.write(finalEntry);
        var restarted=disk();assertEquals(finalEntry,restarted.read(manifest(data)));assertTrue(restarted.preparePending());
        assertEquals(finalEntry,disk().read(manifest(data)));var saved=json(manifest(data));
        assertFalse(saved.getAsJsonObject("published").getAsJsonObject("base").getAsJsonObject("0,0,0").has("generation"));
        assertTrue(saved.getAsJsonObject("playing").getAsJsonObject("base").getAsJsonObject("0,0,0").has("generation"));
        assertFalse(restarted.preparePending());
    }
    @Test void preparedCommitRejectsExternalManifestReplacement()throws Exception{
        var data=fixture();disk().write(new BuildingSceneStore.Entry(1,data,data,true));
        var changed=new BuildingHybridStorage(directory,this::delta,()->Files.writeString(manifest(data),"external replacement"));changed.read(manifest(data));
        assertThrows(IOException.class,changed::preparePending);assertEquals("external replacement",Files.readString(manifest(data)));
    }
}
