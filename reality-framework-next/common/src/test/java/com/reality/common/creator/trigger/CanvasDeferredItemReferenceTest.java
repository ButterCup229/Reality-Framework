package com.reality.common.creator.trigger;


import com.reality.core.creator.trigger.CanvasRegion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasDeferredItemReferenceTest {
    @TempDir Path data;
    private static final String FIRST="a".repeat(64),SECOND="b".repeat(64);
    private CanvasDeferredStore.Task item(){
        return new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
            "minecraft:overworld",10,30,5,"accepted-signature",false,null,"PENDING","");
    }
    private CanvasDeferredStore.Task block(CanvasDeferredStore.Task row){
        return new CanvasDeferredStore.Task(row.id(),row.blueprint(),row.program(),row.item(),row.actor(),row.dimension(),row.created(),row.due(),row.priority(),
            row.signature(),false,new CanvasRegion.Position(1,64,2,row.dimension()),row.status(),row.error(),new CanvasDeferredStore.BlockSource(UUID.randomUUID(),UUID.randomUUID(),42));
    }
    @Test void privateReferenceSurvivesEveryStateTransitionAndRestart()throws Exception{
        var original=item().withItemReference(FIRST).withPulse(UUID.randomUUID());
        var pending=original.withoutItem().state("EXECUTING","uncertain").withPulse(original.pulse());
        assertEquals(FIRST,pending.itemReference());assertEquals(original.group(),pending.group());assertEquals(original.actor(),pending.actor());assertEquals(original.item(),pending.item());
        var store=new CanvasDeferredStore(data);store.replace(store.catalog(),List.of(pending));
        assertEquals(List.of(pending),new CanvasDeferredStore(data).catalog().tasks());
    }
    @Test void blockSourceRetainsItemSnapshotEvenAfterRemoval()throws Exception{
        var source=block(item()).withItemReference(FIRST).withParticipant(UUID.randomUUID()).withPulse(UUID.randomUUID());
        var removed=source.withoutItem().state("PENDING","");
        assertEquals(FIRST,removed.itemReference());assertEquals(source.blockSource(),removed.blockSource());assertEquals(source.participant(),removed.participant());
        var store=new CanvasDeferredStore(data);store.replace(store.catalog(),List.of(removed));assertEquals(removed,new CanvasDeferredStore(data).catalog().tasks().getFirst());
    }
    @Test void versionFiveReadDoesNotRewriteAndUpgradeKeepsExactBackup()throws Exception{
        var old=item();var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new CanvasDeferredStore.Catalog(5,List.of(old))).getAsJsonObject();
        json.getAsJsonArray("tasks").get(0).getAsJsonObject().remove("itemReference");
        String original="\r\n  "+json+"\r\n";var file=data.resolve("creator-deferred-events.json");Files.writeString(file,original);byte[] bytes=Files.readAllBytes(file);
        var store=new CanvasDeferredStore(data);assertEquals(5,store.catalog().format());assertEquals("",store.catalog().tasks().getFirst().itemReference());assertArrayEquals(bytes,Files.readAllBytes(file));
        try(var files=Files.list(data)){assertEquals(1,files.count());}
        var next=old.withItemReference(FIRST);store.replace(store.catalog(),List.of(next));
        assertEquals(CanvasDeferredStore.FORMAT,new CanvasDeferredStore(data).catalog().format());assertEquals(next,new CanvasDeferredStore(data).catalog().tasks().getFirst());
        try(var files=Files.list(data)){var backups=files.filter(p->p.getFileName().toString().startsWith("creator-deferred-events.v5.")).toList();assertEquals(1,backups.size());assertArrayEquals(bytes,Files.readAllBytes(backups.getFirst()));}
    }
    @Test void privateReferencesRequireFormatSixAndNeverSilentlyNormalizeMalformedHashes(){
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(5,List.of(item().withItemReference(FIRST))));
        for(String invalid:List.of("../escape","a".repeat(63),"a".repeat(65),"A".repeat(64)," "+FIRST))
            assertThrows(IllegalArgumentException.class,()->item().withItemReference(invalid));
        assertEquals("",item().withItemReference(null).itemReference());
        var malformed=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item()).getAsJsonObject();malformed.addProperty("itemReference","../escape");
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(malformed,CanvasDeferredStore.Task.class));
    }
    @Test void samePulseCannotMergeDifferentAcceptedDefinitions(){
        var first=item().withPulse(UUID.randomUUID()).withItemReference(FIRST);
        assertNotEquals(first.group(),first.withItemReference(SECOND).group());assertNotEquals(first.group(),first.withItemReference("").group());
        assertEquals(first.group(),first.withoutItem().state("FAILED","kept").group());
    }
    @Test void entityRowsCannotAcquireAnItemDefinitionReference(){
        var old=item();var entity=new CanvasDeferredStore.Task(old.id(),old.blueprint(),old.program(),old.item(),old.actor(),old.dimension(),old.created(),old.due(),old.priority(),
            old.signature(),false,new CanvasRegion.Position(1,2,3,old.dimension()),old.status(),old.error(),null,new CanvasDeferredStore.EntitySource(null));
        assertThrows(IllegalArgumentException.class,()->entity.withItemReference(FIRST));
    }
}
