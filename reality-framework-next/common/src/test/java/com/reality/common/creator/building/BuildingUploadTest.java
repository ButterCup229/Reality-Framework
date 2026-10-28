package com.reality.common.creator.building;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class BuildingUploadTest {
    @TempDir Path path;
    private BuildingScene.Recording seed(){
        String phase=UUID.randomUUID().toString();var box=new BuildingScene.Box(new BuildingScene.Pos(0,0,0),new BuildingScene.Pos(31,31,31));
        var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"上传","minecraft:overworld",box,0,List.of(new BuildingScene.Phase(phase,"空白",1,"all",List.of(),box,true)),new BuildingScene.Flow(List.of(),List.of()),false);
        return BuildingScene.Recording.empty(cfg).edit("base",new BuildingScene.Pos(0,1,0),"minecraft:chest","minecraft:stone").edit("base",new BuildingScene.Pos(1,1,0),"minecraft:air","minecraft:chest").edit(phase,new BuildingScene.Pos(2,1,0),"minecraft:stone","minecraft:barrel");
    }
    @Test void filteredProjectionMatchesFullProjectionAndDoesNotRetainMaskedFunctions(){
        var r=seed();String phase=r.config().phases().getFirst().id();
        for(String card:List.of("base",phase))for(var names:List.of(Set.of("minecraft:chest","minecraft:barrel"),Set.of("minecraft:air"),Set.of("minecraft:stone"))){
            var full=new HashMap<String,BuildingScene.Cell>();r.cardCells(card).forEach((k,v)->{if(names.contains(v.block()))full.put(k,v);});assertEquals(full,r.matchingCardCells(card,c->names.contains(c.block())));
        }
        assertFalse(r.matchingCardCells("base",c->c.block().equals("minecraft:chest")).containsKey("0,1,0"));
        var prior=r.cellKinds();var edited=r.edit(phase,new BuildingScene.Pos(2,1,0),"minecraft:stone","minecraft:gold_block");assertTrue(edited.cellKinds().contains(new BuildingScene.Cell("minecraft:gold_block")));assertEquals(prior,r.cellKinds());assertFalse(edited.cellKinds().contains(new BuildingScene.Cell("minecraft:barrel")));
        var gson=new com.google.gson.Gson();assertEquals(r,gson.fromJson(gson.toJson(r),BuildingScene.Recording.class));
    }
    @Test void publicationDoesNotExposeUncommittedSnapshotAndLocksOnlyThatScene()throws Exception{
        var block=new AtomicBoolean();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var store=new BuildingSceneStore(path,e->{if(block.get()){entered.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new IOException("timed out");}catch(InterruptedException x){throw new IOException(x);}}})){
            var row=store.publish(seed(),0);String id=row.draft().config().id();var before=row;var changed=row.draft().edit("base",new BuildingScene.Pos(1,1,0),"minecraft:air","minecraft:glass");block.set(true);
            store.publishAsync(changed,row.revision());assertTrue(entered.await(2,TimeUnit.SECONDS));assertEquals(before,store.get(id));assertFalse(store.finishPublication(id));assertThrows(IllegalStateException.class,()->store.record(changed,before.revision()));assertThrows(IllegalStateException.class,()->store.remove(id,before.revision()));
            var other=store.record(seed(),0);store.flushAsync();assertNotNull(other);assertTrue(store.publicationPending(id));release.countDown();store.flush();assertFalse(store.hasPendingWrites());assertSame(changed,store.get(id).published());
            try(var restored=new BuildingSceneStore(path)){assertEquals(store.get(id),restored.get(id));}
        }finally{release.countDown();}
    }
    @Test void failedPublicationKeepsPreviousVersionAndDirtyDraftCanRetry()throws Exception{
        var fail=new AtomicBoolean();try(var store=new BuildingSceneStore(path,e->{if(fail.get())throw new IOException("disk full");})){
            var row=store.publish(seed(),0);String id=row.draft().config().id();var before=row;var changed=row.draft().edit("base",new BuildingScene.Pos(1,1,0),"minecraft:air","minecraft:glass");row=store.record(changed,row.revision());var draft=row;fail.set(true);store.publishAsync(changed,row.revision());assertThrows(IOException.class,store::flush);assertEquals(draft,store.get(id));assertSame(before.published(),store.get(id).published());
            try(var disk=new BuildingSceneStore(path)){assertEquals(before,disk.get(id));}fail.set(false);store.publishAsync(changed,row.revision());store.flush();assertSame(changed,store.get(id).published());
        }
    }
    @Test void inFlightAutosaveCannotOverwriteLaterAsyncPublication()throws Exception{
        try(var store=new BuildingSceneStore(path)){
            var row=store.publish(seed(),0);String id=row.draft().config().id();row=store.record(row.draft().edit("base",new BuildingScene.Pos(1,1,0),"minecraft:air","minecraft:glass"),row.revision());store.flushAsync();store.publishAsync(row.draft(),row.revision());store.flush();var finalRow=store.get(id);assertSame(finalRow.draft(),finalRow.published());try(var disk=new BuildingSceneStore(path)){assertEquals(finalRow,disk.get(id));}
        }
    }
}
