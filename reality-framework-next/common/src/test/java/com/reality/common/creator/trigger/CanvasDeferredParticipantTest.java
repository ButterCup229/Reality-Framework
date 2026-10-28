package com.reality.common.creator.trigger;


import com.reality.core.creator.trigger.CanvasRegion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasDeferredParticipantTest {
    @TempDir Path dir;

    private CanvasDeferredStore.Task item(UUID actor){
        return new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
                UUID.randomUUID(),actor,"minecraft:overworld",0,20,0,"signature",false,null,"PENDING","");
    }
    private CanvasDeferredStore.Task object(CanvasDeferredStore.Task seed,UUID actor,UUID target,boolean entity){
        return new CanvasDeferredStore.Task(UUID.randomUUID(),seed.blueprint(),seed.program(),seed.item(),actor,
                seed.dimension(),seed.created(),seed.due(),seed.priority(),seed.signature(),false,
                new CanvasRegion.Position(0,64,0,seed.dimension()),"PENDING","",
                entity?null:new CanvasDeferredStore.BlockSource(seed.blueprint(),target,0),
                entity?new CanvasDeferredStore.EntitySource(target):null).withPulse(seed.pulse());
    }

    @Test void blockWaitsSeparateRealParticipantFromRecipientAndAutomaticSource(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();var target=UUID.randomUUID();
        var row=object(item(a),a,target,false).withParticipant(a);var index=new CanvasDeferredSchedule();
        index.sync(List.of(row),Set.of(),0);
        assertTrue(index.blockedBlock(row.item(),row.program(),target,a));
        assertFalse(index.blockedBlock(row.item(),row.program(),target,b));
        assertFalse(index.blockedBlock(row.item(),row.program(),target,null));
        assertFalse(index.blockedBlock(row.item(),row.program(),b,a));
        var automatic=object(row,null,target,false).withParticipant(null);
        index.sync(List.of(row,automatic),Set.of(),0);
        assertTrue(index.blockedBlock(row.item(),row.program(),target,null));
        assertFalse(index.blockedBlock(row.item(),row.program(),target,b));
        index.sync(List.of(row.state("FAILED","failed"),automatic),Set.of(),1);
        assertFalse(index.blockedBlock(row.item(),row.program(),target,a));
    }

    @Test void entityHitParticipantDoesNotBorrowActorOrEffectRecipient(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();var audience=UUID.randomUUID();
        var row=object(item(null),null,audience,true).withParticipant(a);var index=new CanvasDeferredSchedule();
        index.sync(List.of(row),Set.of(),0);
        assertNull(row.actor());assertEquals(audience,row.target());
        assertTrue(index.blockedEntity(row.item(),row.program(),audience,a));
        assertFalse(index.blockedEntity(row.item(),row.program(),audience,b));
        assertFalse(index.blockedEntity(row.item(),row.program(),audience,audience));
        assertFalse(index.blockedEntity(row.item(),row.program(),audience,null));
        var other=object(row,null,audience,true).withParticipant(b);
        index.sync(List.of(row,other),Set.of(),0);
        assertTrue(index.blockedEntity(row.item(),row.program(),audience,b));
        assertEquals(2,index.pollGroups(20,32).size());
    }

    @Test void oldKnownActorsAndBlockAutomaticSourcesCanBeRecoveredPrecisely(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();var target=UUID.randomUUID();var seed=item(a);
        var block=object(seed,a,target,false);var entity=object(seed,a,target,true);
        var automatic=object(seed,null,target,false);var index=new CanvasDeferredSchedule();
        index.sync(List.of(block,entity,automatic),Set.of(),0);
        assertTrue(index.blockedBlock(seed.item(),seed.program(),target,a));
        assertTrue(index.blockedBlock(seed.item(),seed.program(),target,null));
        assertFalse(index.blockedBlock(seed.item(),seed.program(),target,b));
        assertTrue(index.blockedEntity(seed.item(),seed.program(),target,a));
        assertFalse(index.blockedEntity(seed.item(),seed.program(),target,b));
        assertFalse(index.blockedEntity(seed.item(),seed.program(),target,null));
    }

    @Test void unknownOldEntityRowsUseOnlyTheirExactSourceObjectProgramAndRecipientAsWildcard(){
        var target=UUID.randomUUID();var old=object(item(null),null,target,true);var index=new CanvasDeferredSchedule();
        for(var status:List.of("PENDING","EXECUTING","FAILED")){
            index.sync(List.of(old.state(status,"")),Set.of(),0);boolean blocked=!status.equals("FAILED");
            assertEquals(blocked,index.blockedEntity(old.item(),old.program(),target,UUID.randomUUID()));
            assertEquals(blocked,index.blockedEntity(old.item(),old.program(),target,null));
            assertFalse(index.blockedEntity(old.item(),old.program(),UUID.randomUUID(),null));
            assertFalse(index.blockedEntity(UUID.randomUUID(),old.program(),target,null));
            assertFalse(index.blockedEntity(old.item(),UUID.randomUUID(),target,null));
            assertFalse(index.blockedBlock(old.item(),old.program(),target,null));
            assertFalse(index.blocked(old.item(),old.program()));
            assertEquals(status.equals("PENDING")?List.of(old):List.of(),index.poll(20,32));
        }
        index.sync(List.of(old.withParticipant(null)),Set.of(),0);
        assertTrue(index.blockedEntity(old.item(),old.program(),target,null));
        assertFalse(index.blockedEntity(old.item(),old.program(),target,UUID.randomUUID()));
    }

    @Test void physicalItemWaitsStayExclusiveAcrossTransferAndNeverCollideWithBlockOrEntity(){
        var row=item(UUID.randomUUID());var index=new CanvasDeferredSchedule();index.sync(List.of(row),Set.of(),0);
        assertTrue(index.blocked(row.item(),row.program()),"no current holder is used in the physical wait key");
        assertFalse(index.blockedBlock(row.item(),row.program(),null,null));
        assertFalse(index.blockedEntity(row.item(),row.program(),null,null));
        assertThrows(IllegalArgumentException.class,()->row.withParticipant(UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class,()->row.withParticipant(null));
        var block=object(row,null,null,false).withParticipant(null);
        index.sync(List.of(block),Set.of(),0);
        assertFalse(index.blocked(row.item(),row.program()));
        assertTrue(index.blockedBlock(row.item(),row.program(),null,null));
        assertFalse(index.blockedEntity(row.item(),row.program(),null,null));
        index.sync(List.of(object(row,null,null,true).withParticipant(null)),Set.of(),0);
        assertFalse(index.blockedBlock(row.item(),row.program(),null,null));
        assertTrue(index.blockedEntity(row.item(),row.program(),null,null));
    }

    @Test void uncertainExecutionHaltsOnlyItsParticipantAndKeepsSharedPulseBranchesTogether(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();var target=UUID.randomUUID();
        var row=object(item(null),null,target,true).withPulse(UUID.randomUUID()).withParticipant(a);
        var sibling=new CanvasDeferredStore.Task(UUID.randomUUID(),row.blueprint(),UUID.randomUUID(),row.item(),row.actor(),
                row.dimension(),row.created(),row.due(),row.priority(),row.signature(),false,row.origin(),"PENDING","",
                null,row.entitySource(),row.pulse()).withParticipant(a);
        var other=object(row,null,target,true).withParticipant(b);
        assertEquals(row.group(),sibling.group(),"program is deliberately not a causal-group boundary");
        assertNotEquals(row.group(),other.group());
        var index=new CanvasDeferredSchedule();index.sync(List.of(row,sibling,other),Set.of(),0);
        assertEquals(List.of(List.of(row,sibling)),index.pollGroups(20,1));
        index.sync(List.of(row.state("EXECUTING","uncertain"),sibling,other),Set.of(),21);
        assertEquals(List.of(List.of(other)),index.pollGroups(21,32));
        assertTrue(index.blockedEntity(row.item(),row.program(),target,a));
        assertTrue(index.blockedEntity(sibling.item(),sibling.program(),target,a));
        index.sync(List.of(row.state("EXECUTING","uncertain"),sibling,other.state("FAILED","failed")),Set.of(),22);
        assertFalse(index.blockedEntity(other.item(),other.program(),target,b));
        assertTrue(index.pollGroups(100,32).isEmpty());
    }

    @Test void participantMetadataSurvivesCopiesWithoutChangingEffectRoles(){
        var actor=UUID.randomUUID();var target=UUID.randomUUID();var old=object(item(actor),actor,target,true);
        for(var metadata:List.of(new CanvasDeferredStore.Participant(UUID.randomUUID()),new CanvasDeferredStore.Participant(null))){
            var row=old.withParticipant(metadata.player()).withPulse(UUID.randomUUID());
            var copy=row.withoutItem().state("EXECUTING","uncertain").withPulse(row.pulse());
            assertEquals(metadata,copy.participant());assertEquals(row.group(),copy.group());
            assertEquals(actor,copy.actor());assertEquals(target,copy.target());
            assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(4,List.of(row)));
        }
        assertNull(old.withPulse(UUID.randomUUID()).withoutItem().state("FAILED","").participant());
    }

    @Test void versionFourUpgradeKeepsExactOriginalBytesAndAllThreeIdentitiesAcrossRestart()throws Exception{
        var target=UUID.randomUUID();var actor=UUID.randomUUID();
        var unknown=object(item(null),null,target,true).withPulse(UUID.randomUUID());
        String original="\r\n  "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasDeferredStore.Catalog(4,List.of(unknown)))+"\r\n";
        var file=dir.resolve("creator-deferred-events.json");Files.writeString(file,original);byte[] bytes=Files.readAllBytes(file);
        var store=new CanvasDeferredStore(dir);assertEquals(4,store.catalog().format());assertArrayEquals(bytes,Files.readAllBytes(file));
        try(var files=Files.list(dir)){assertEquals(1,files.count(),"read-only loading does not create a backup or rewrite");}
        var known=object(unknown,null,target,true).withParticipant(actor);
        var automatic=object(unknown,null,target,true).withParticipant(null);
        store.replace(store.catalog(),List.of(unknown,known,automatic));var restored=new CanvasDeferredStore(dir);
        assertEquals(CanvasDeferredStore.FORMAT,restored.catalog().format());assertEquals(List.of(unknown,known,automatic),restored.catalog().tasks());
        assertNull(restored.catalog().tasks().get(0).participant());
        assertEquals(new CanvasDeferredStore.Participant(actor),restored.catalog().tasks().get(1).participant());
        assertEquals(new CanvasDeferredStore.Participant(null),restored.catalog().tasks().get(2).participant());
        try(var files=Files.list(dir)){var backups=files.filter(p->p.getFileName().toString().startsWith("creator-deferred-events.v4.")).toList();assertEquals(1,backups.size());assertArrayEquals(bytes,Files.readAllBytes(backups.getFirst()));}
        var index=new CanvasDeferredSchedule();index.sync(restored.catalog().tasks(),Set.of(),0);
        assertTrue(index.blockedEntity(unknown.item(),unknown.program(),target,UUID.randomUUID()));
        store.replace(store.catalog(),List.of(known,automatic));index.sync(new CanvasDeferredStore(dir).catalog().tasks(),Set.of(),1);
        assertTrue(index.blockedEntity(unknown.item(),unknown.program(),target,actor));
        assertTrue(index.blockedEntity(unknown.item(),unknown.program(),target,null));
        assertFalse(index.blockedEntity(unknown.item(),unknown.program(),target,UUID.randomUUID()));
    }
}
