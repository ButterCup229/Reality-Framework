package com.reality.common.creator.trigger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class CanvasDeferredStoreTest {
    @TempDir Path dir;
    @Test void potionTargetIsVersionedAndSurvivesEveryTaskMutation()throws Exception{
        var old=task();var origin=new com.reality.core.creator.trigger.CanvasRegion.Position(1,2,3,old.dimension());
        var row=new CanvasDeferredStore.Task(old.id(),old.blueprint(),old.program(),old.item(),old.actor(),old.dimension(),old.created(),old.due(),old.priority(),old.signature(),false,origin,"PENDING","").withPotionSource(new CanvasDeferredStore.PotionSource(UUID.randomUUID(),true,false));
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(8,List.of(row)));
        assertTrue(row.physicalItem());assertEquals(row.potionSource().target(),row.target());assertNotEquals(row.group(),row.withPotionSource(null).group());
        var next=row.withPulse(UUID.randomUUID()).withRangeInside(true).withSequenceStage(0).withItemReference("a".repeat(64)).withoutItem().state("CANCELLED","gone");
        assertEquals(row.potionSource(),next.potionSource());
        var file=dir.resolve("creator-deferred-events.json");String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasDeferredStore.Catalog(8,List.of(old)));Files.writeString(file,original);var store=new CanvasDeferredStore(dir);store.replace(store.catalog(),List.of(row));
        assertEquals(List.of(row),new CanvasDeferredStore(dir).catalog().tasks());try(var files=Files.list(dir)){assertEquals(original,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
        assertThrows(IllegalArgumentException.class,()->old.withPotionSource(row.potionSource()),"source position is required");
    }
    CanvasDeferredStore.Task task(){return new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"minecraft:overworld",1,21,5,"signature",false,null,"PENDING","");}
    @Test void readsNeverWriteAndRestartPreservesOriginalActorAndDestroyedStatus()throws Exception{var store=new CanvasDeferredStore(dir.resolve("queue"));assertFalse(Files.exists(dir.resolve("queue")));var t=task();store.replace(store.catalog(),List.of(t));assertEquals(List.of(t),new CanvasDeferredStore(dir.resolve("queue")).catalog().tasks());store.replace(store.catalog(),List.of(t.withoutItem()));assertTrue(new CanvasDeferredStore(dir.resolve("queue")).catalog().tasks().getFirst().destroyed());}
    @Test void uncertainExecutionIsPreservedWithoutAutomaticReplay()throws Exception{var store=new CanvasDeferredStore(dir);var row=task().state("EXECUTING","");store.replace(store.catalog(),List.of(row));assertEquals(row,new CanvasDeferredStore(dir).catalog().tasks().getFirst());}
    @Test void corruptFileIsNotOverwritten()throws Exception{var file=dir.resolve("creator-deferred-events.json");Files.writeString(file,"bad queue");assertThrows(java.io.IOException.class,()->new CanvasDeferredStore(dir));assertEquals("bad queue",Files.readString(file));}
    @Test void failedWriteAndStalePlanPreserveQueue()throws Exception{var store=new CanvasDeferredStore(dir);var original=store.catalog();store.replace(original,List.of(task()));assertThrows(IllegalStateException.class,()->store.replace(original,List.of()));var before=store.catalog();Files.delete(dir.resolve("creator-deferred-events.json"));Files.createDirectory(dir.resolve("creator-deferred-events.json"));assertThrows(java.io.IOException.class,()->store.replace(before,List.of()));assertSame(before,store.catalog());}
    @Test void transientAccessDeniedRetriesOnlyTheSamePreparedAtomicRename()throws Exception{
        var seed=new CanvasDeferredStore(dir);var old=task();seed.replace(seed.catalog(),List.of(old));
        var file=dir.resolve("creator-deferred-events.json");String original=Files.readString(file);var added=task();
        var attempts=new java.util.concurrent.atomic.AtomicInteger();var temporary=new java.util.concurrent.atomic.AtomicReference<Path>();
        var store=new CanvasDeferredStore(dir,(source,target)->{
            if(temporary.get()==null)temporary.set(source);assertEquals(temporary.get(),source,"one prepared file is reused");
            assertEquals(original,Files.readString(target),"old committed contents survive every failed attempt");
            if(attempts.incrementAndGet()<4)throw new AccessDeniedException(source.toString(),target.toString(),"temporary scanner lock");
            Files.move(source,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        });
        store.replace(store.catalog(),List.of(old,added));assertEquals(4,attempts.get());
        assertEquals(List.of(old,added),store.catalog().tasks());assertEquals(List.of(old,added),new CanvasDeferredStore(dir).catalog().tasks());
        assertFalse(Files.exists(temporary.get()));try(var files=Files.list(dir)){assertEquals(List.of(file),files.toList());}
    }
    @Test void persistentAccessDeniedPreservesOldDiskAndMemoryAndReportsFinalException()throws Exception{
        var seed=new CanvasDeferredStore(dir);seed.replace(seed.catalog(),List.of(task()));
        var file=dir.resolve("creator-deferred-events.json");String original=Files.readString(file);var attempts=new java.util.concurrent.atomic.AtomicInteger();
        var last=new java.util.concurrent.atomic.AtomicReference<AccessDeniedException>();
        var store=new CanvasDeferredStore(dir,(source,target)->{var failure=new AccessDeniedException(source.toString(),target.toString(),"locked attempt "+attempts.incrementAndGet());last.set(failure);throw failure;});
        var before=store.catalog();var failure=assertThrows(AccessDeniedException.class,()->store.replace(before,List.of(task())));
        assertSame(last.get(),failure);assertEquals(4,attempts.get());assertSame(before,store.catalog());assertEquals(original,Files.readString(file));
        try(var files=Files.list(dir)){assertEquals(List.of(file),files.toList());}
    }
    @Test void otherIoFailuresNeverRetryOrFallBackToNonAtomicReplacement()throws Exception{
        var seed=new CanvasDeferredStore(dir);seed.replace(seed.catalog(),List.of(task()));
        var file=dir.resolve("creator-deferred-events.json");String original=Files.readString(file);
        for(var failure:List.of(new java.io.IOException("disk unavailable"),new AtomicMoveNotSupportedException("temporary",file.toString(),"unsupported"))){
            var attempts=new java.util.concurrent.atomic.AtomicInteger();
            var store=new CanvasDeferredStore(dir,(source,target)->{attempts.incrementAndGet();throw failure;});var before=store.catalog();
            assertSame(failure,assertThrows(java.io.IOException.class,()->store.replace(before,List.of(task()))));
            assertEquals(1,attempts.get());assertSame(before,store.catalog());assertEquals(original,Files.readString(file));
            try(var files=Files.list(dir)){assertEquals(List.of(file),files.toList());}
        }
    }
    @Test void duplicateRowsAreRejectedBeforeWriting()throws Exception{var store=new CanvasDeferredStore(dir);var t=task();assertThrows(IllegalArgumentException.class,()->store.replace(store.catalog(),List.of(t,t)));assertTrue(store.catalog().tasks().isEmpty());}
    @Test void oldItemWaitsKeepExactBackupAndBlockTargetSurvivesRestart()throws Exception{
        var old=task();String source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasDeferredStore.Catalog(1,List.of(old)));var file=dir.resolve("creator-deferred-events.json");Files.writeString(file,source);var store=new CanvasDeferredStore(dir);assertEquals(source,Files.readString(file));
        var block=new CanvasDeferredStore.Task(UUID.randomUUID(),old.blueprint(),old.program(),UUID.randomUUID(),old.actor(),old.dimension(),old.created(),old.due(),old.priority(),old.signature(),false,new com.reality.core.creator.trigger.CanvasRegion.Position(1.5,64.5,2.5,old.dimension()),"PENDING","",new CanvasDeferredStore.BlockSource(UUID.randomUUID(),UUID.randomUUID(),42));
        store.replace(store.catalog(),List.of(old,block));var restored=new CanvasDeferredStore(dir);assertEquals(CanvasDeferredStore.FORMAT,restored.catalog().format());assertEquals(List.of(old,block),restored.catalog().tasks());assertEquals(block.blockSource(),block.withoutItem().state("FAILED","test").blockSource());
        try(var files=Files.list(dir)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
    }
    @Test void versionTwoUpgradePreservesExactSourceAndEntityRecipient()throws Exception{
        var old=task();String source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasDeferredStore.Catalog(2,List.of(old)));var file=dir.resolve("creator-deferred-events.json");Files.writeString(file,source);var store=new CanvasDeferredStore(dir);assertEquals(source,Files.readString(file));
        var recipient=UUID.randomUUID();var entity=new CanvasDeferredStore.Task(UUID.randomUUID(),old.blueprint(),old.program(),old.item(),old.actor(),old.dimension(),old.created(),old.due(),old.priority(),old.signature(),false,new com.reality.core.creator.trigger.CanvasRegion.Position(1,2,3,old.dimension()),"PENDING","",null,new CanvasDeferredStore.EntitySource(recipient));
        store.replace(store.catalog(),List.of(old,entity));assertEquals(List.of(old,entity),new CanvasDeferredStore(dir).catalog().tasks());assertEquals(recipient,entity.withoutItem().state("FAILED","test").target());assertFalse(entity.physicalItem());assertTrue(old.physicalItem());
        try(var files=Files.list(dir)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(2,List.of(entity)));
    }
    @Test void versionThreeRowsRemainIndependentAndNewPulsesSurviveEveryStateTransition()throws Exception{
        var first=task();var second=new CanvasDeferredStore.Task(UUID.randomUUID(),first.blueprint(),UUID.randomUUID(),first.item(),first.actor(),first.dimension(),first.created(),first.due(),first.priority(),first.signature(),false,null,"PENDING","");
        String source=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasDeferredStore.Catalog(3,List.of(first,second)));var file=dir.resolve("creator-deferred-events.json");Files.writeString(file,source);var store=new CanvasDeferredStore(dir);
        assertNotEquals(store.catalog().tasks().get(0).group(),store.catalog().tasks().get(1).group(),"same old source and timestamps do not prove a common event");assertEquals(source,Files.readString(file));
        UUID pulse=UUID.randomUUID();var a=first.withPulse(pulse);var b=second.withPulse(pulse);assertEquals(a.group(),b.group());
        store.replace(store.catalog(),List.of(a,b));var restored=new CanvasDeferredStore(dir);assertEquals(CanvasDeferredStore.FORMAT,restored.catalog().format());assertEquals(List.of(a,b),restored.catalog().tasks());
        assertEquals(pulse,a.withoutItem().state("EXECUTING","uncertain").pulse());assertEquals(a.group(),a.withoutItem().state("EXECUTING","uncertain").group());
        try(var files=Files.list(dir)){assertEquals(source,Files.readString(files.filter(p->p.toString().endsWith(".backup")).findFirst().orElseThrow()));}
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(3,List.of(a)));
    }
    @Test void oversizedPulseIsRejectedBeforeWriting()throws Exception{
        var store=new CanvasDeferredStore(dir);var base=task().withPulse(UUID.randomUUID());var rows=new ArrayList<CanvasDeferredStore.Task>();
        for(int i=0;i<=CanvasDeferredStore.MAX_GROUP_SIZE;i++)rows.add(new CanvasDeferredStore.Task(UUID.randomUUID(),base.blueprint(),UUID.randomUUID(),base.item(),base.actor(),base.dimension(),base.created(),base.due(),base.priority(),base.signature(),false,null,"PENDING","").withPulse(base.pulse()));
        assertThrows(IllegalArgumentException.class,()->store.replace(store.catalog(),rows));assertTrue(store.catalog().tasks().isEmpty());assertFalse(Files.exists(dir.resolve("creator-deferred-events.json")));
    }
}
