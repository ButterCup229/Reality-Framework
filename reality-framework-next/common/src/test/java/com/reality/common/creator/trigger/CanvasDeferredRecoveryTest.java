package com.reality.common.creator.trigger;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CanvasDeferredRecoveryTest {
    @TempDir Path dir;
    private static CanvasDeferredStore.Task row(){return new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"minecraft:overworld",1,21,5,"signature",false,null,"PENDING","").withPulse(UUID.randomUUID());}
    private static CanvasDeferredStore.Task sibling(CanvasDeferredStore.Task t){return new CanvasDeferredStore.Task(UUID.randomUUID(),t.blueprint(),UUID.randomUUID(),t.item(),t.actor(),t.dimension(),t.created(),t.due(),t.priority(),t.signature(),false,null,"FAILED","test").withPulse(t.pulse());}
    @Test void explicitAbandonArchivesWholeGroupAndNeverTouchesOtherWaitingOrWorldData()throws Exception{
        var store=new CanvasDeferredStore(dir);var a=row().state("EXECUTING","uncertain");var b=sibling(a);var other=row();
        store.replace(store.catalog(),List.of(a,b,other));var original=store.catalog();var recovery=store.recovery(a.id());
        assertSame(original,store.catalog());assertEquals(2,recovery.branches());assertFalse(Files.exists(dir.resolve("deferred-recovery")));
        var unrelated=dir.resolve("player-values.json");Files.writeString(unrelated,"previously paid");
        var author=UUID.randomUUID();var result=store.abandon(a.id(),recovery.token(),author,"confirmed by creator",30);
        assertEquals(2,result.branches());assertEquals(List.of(other),store.catalog().tasks());
        assertEquals(List.of(other),new CanvasDeferredStore(dir).catalog().tasks());assertEquals("previously paid",Files.readString(unrelated));
        var archive=com.google.gson.JsonParser.parseString(Files.readString(dir.resolve(result.archive()))).getAsJsonObject();
        assertEquals(author.toString(),archive.get("author").getAsString());assertEquals(recovery.token(),archive.get("token").getAsString());
        assertEquals(List.of(a,b).stream().map(CanvasDeferredStore.Task::id).collect(java.util.stream.Collectors.toSet()),archive.getAsJsonArray("tasks").asList().stream().map(x->UUID.fromString(x.getAsJsonObject().get("id").getAsString())).collect(java.util.stream.Collectors.toSet()));
        assertThrows(IllegalStateException.class,()->store.abandon(a.id(),recovery.token(),author,"not retried",31));
    }
    @Test void changedSiblingInvalidatesConfirmationBeforeAnyArchiveOrMutation()throws Exception{
        var store=new CanvasDeferredStore(dir);var a=row();var b=sibling(a);store.replace(store.catalog(),List.of(a,b));var token=store.recovery(a.id()).token();
        store.replace(store.catalog(),List.of(a,b.state("EXECUTING","changed")));var before=store.catalog();
        assertThrows(IllegalStateException.class,()->store.abandon(a.id(),token,UUID.randomUUID(),"stale",30));
        assertSame(before,store.catalog());assertFalse(Files.exists(dir.resolve("deferred-recovery")));
    }
    @Test void sequenceCancellationRetainsTombstoneForNextRealInputAcrossReload()throws Exception{
        var store=new CanvasDeferredStore(dir);var a=row().withRangeInside(true).withSequenceStage(0);store.replace(store.catalog(),List.of(a));
        store.abandon(a.id(),store.recovery(a.id()).token(),UUID.randomUUID(),"cancel sequence",30);
        var restored=new CanvasDeferredStore(dir);var tombstone=restored.catalog().tasks().getFirst();
        assertEquals(a.group(),tombstone.group());assertEquals("CANCELLED",tombstone.status());
        assertThrows(IllegalStateException.class,()->restored.recovery(a.id()));
    }
    @Test void archiveFailureOrQueueCommitFailureNeverDropsPendingRows()throws Exception{
        var seed=new CanvasDeferredStore(dir);var a=row();seed.replace(seed.catalog(),List.of(a));var token=seed.recovery(a.id()).token();
        Files.writeString(dir.resolve("deferred-recovery"),"not a directory");
        assertThrows(IOException.class,()->seed.abandon(a.id(),token,UUID.randomUUID(),"blocked archive",30));
        assertEquals(List.of(a),new CanvasDeferredStore(dir).catalog().tasks());Files.delete(dir.resolve("deferred-recovery"));
        var blocked=new CanvasDeferredStore(dir,(source,target)->{throw new IOException("disk offline");});
        assertThrows(IOException.class,()->blocked.abandon(a.id(),token,UUID.randomUUID(),"blocked commit",30));
        assertEquals(List.of(a),blocked.catalog().tasks());assertEquals(List.of(a),new CanvasDeferredStore(dir).catalog().tasks());
        try(var files=Files.list(dir.resolve("deferred-recovery"))){assertEquals(1,files.count(),"an attempt backup is deliberately retained, never proof of cancellation");}
    }
}
