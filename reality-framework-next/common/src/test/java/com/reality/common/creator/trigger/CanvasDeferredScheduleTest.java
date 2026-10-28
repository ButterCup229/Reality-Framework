package com.reality.common.creator.trigger;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasDeferredScheduleTest {
    @Test void potionWaitsIsolateTargetsFromEachOtherAndFromOrdinaryItemWaits(){
        var seed=task(10);var row=new CanvasDeferredStore.Task(seed.id(),seed.blueprint(),seed.program(),seed.item(),seed.actor(),seed.dimension(),0,10,0,"signature",false,new com.reality.core.creator.trigger.CanvasRegion.Position(1,2,3,seed.dimension()),"PENDING","").withPotionSource(new CanvasDeferredStore.PotionSource(UUID.randomUUID(),true,false));
        var index=new CanvasDeferredSchedule();index.sync(List.of(row),Set.of(),0);assertTrue(index.blockedPotion(row.item(),row.program(),row.target()));assertFalse(index.blockedPotion(row.item(),row.program(),UUID.randomUUID()));assertFalse(index.blocked(row.item(),row.program()));
        index.sync(List.of(row.state("EXECUTING","uncertain")),Set.of(),0);assertTrue(index.blockedPotion(row.item(),row.program(),row.target()));assertTrue(index.poll(10,32).isEmpty());
    }
    @Test void budgetRoundBlocksParticipantAcrossAudienceChangesButNotOtherPlayersOrSources(){
        var index=new CanvasDeferredSchedule();var seed=task(20);var a=UUID.randomUUID();var b=UUID.randomUUID();
        var row=new CanvasDeferredStore.Task(seed.id(),seed.blueprint(),seed.program(),seed.item(),a,seed.dimension(),0,20,0,"signature",false,new com.reality.core.creator.trigger.CanvasRegion.Position(0,64,0,seed.dimension()),"PENDING","",new CanvasDeferredStore.BlockSource(UUID.randomUUID(),b,0)).withParticipant(a);
        index.sync(List.of(row),Set.of(),0);
        assertTrue(index.blockedBlockParticipant(row.item(),row.program(),a));assertFalse(index.blockedBlockParticipant(row.item(),row.program(),b));assertFalse(index.blockedEntityParticipant(row.item(),row.program(),a));
        assertFalse(index.blockedBlock(row.item(),row.program(),UUID.randomUUID(),a),"ordinary delay retains per-recipient behavior");
        index.sync(List.of(row.state("EXECUTING","unknown")),Set.of(),1);assertTrue(index.blockedBlockParticipant(row.item(),row.program(),a));
        index.sync(List.of(row.state("FAILED","cancelled")),Set.of(),2);assertFalse(index.blockedBlockParticipant(row.item(),row.program(),a));index.clear();assertFalse(index.blockedBlockParticipant(row.item(),row.program(),a));
    }
    @Test void actorlessEntityAttackBudgetUsesExplicitHitParticipant(){
        var index=new CanvasDeferredSchedule();var seed=task(20);var hit=UUID.randomUUID();var recipient=UUID.randomUUID();
        var row=new CanvasDeferredStore.Task(seed.id(),seed.blueprint(),seed.program(),seed.item(),null,seed.dimension(),0,20,0,"signature",false,new com.reality.core.creator.trigger.CanvasRegion.Position(0,64,0,seed.dimension()),"PENDING","",null,new CanvasDeferredStore.EntitySource(recipient)).withParticipant(hit);
        index.sync(List.of(row),Set.of(),0);assertTrue(index.blockedEntityParticipant(row.item(),row.program(),hit));assertFalse(index.blockedEntityParticipant(row.item(),row.program(),recipient));assertFalse(index.blockedEntityParticipant(row.item(),row.program(),null));
        var legacy=new CanvasDeferredStore.Task(row.id(),row.blueprint(),row.program(),row.item(),null,row.dimension(),0,20,0,"signature",false,row.origin(),"PENDING","",null,row.entitySource());
        index.sync(List.of(legacy),Set.of(),0);assertTrue(index.blockedEntityParticipant(row.item(),row.program(),hit),"unknown legacy participant stays conservatively exclusive");
    }
    @Test void oneBlocksRangeRecipientsHaveIndependentWaitKeys(){
        var index=new CanvasDeferredSchedule();var old=task(20);var a=UUID.randomUUID();var b=UUID.randomUUID();
        var row=new CanvasDeferredStore.Task(old.id(),old.blueprint(),old.program(),old.item(),old.actor(),old.dimension(),old.created(),old.due(),old.priority(),old.signature(),false,new com.reality.core.creator.trigger.CanvasRegion.Position(0,64,0,old.dimension()),"PENDING","",new CanvasDeferredStore.BlockSource(UUID.randomUUID(),a,0));
        index.sync(List.of(row),Set.of(),0);assertTrue(index.blockedBlock(row.item(),row.program(),a,row.actor()));assertFalse(index.blockedBlock(row.item(),row.program(),b,row.actor()));assertFalse(index.blocked(row.item(),row.program()));
    }
    private CanvasDeferredStore.Task task(long due) {
        return new CanvasDeferredStore.Task(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), null, "minecraft:overworld", 0, due, 0, "signature", false, null, "PENDING", "");
    }
    @Test void offlineRetrySleepsAndSurvivesUnrelatedSaves() {
        var index = new CanvasDeferredSchedule(); var a = task(10); var b = task(10_000);
        index.sync(List.of(a,b), Set.of(), 0);
        assertTrue(index.poll(9,32).isEmpty()); assertEquals(List.of(a),index.poll(10,32));
        index.retry(a.id(),30); index.sync(List.of(a,b,task(500)),Set.of(),11);
        assertEquals(30,index.nextWake()); assertTrue(index.poll(29,32).isEmpty());
        assertEquals(List.of(a),index.poll(30,32));
    }
    @Test void fullQueueRespectsBudgetAndAllTasksMakeProgress() {
        var index = new CanvasDeferredSchedule(); var rows = new ArrayList<CanvasDeferredStore.Task>();
        for(int i=0;i<4096;i++)rows.add(task(10)); index.sync(rows,Set.of(),0);
        var visited = new HashSet<UUID>();
        for(int tick=10;tick<138;tick++) {
            var batch=index.poll(tick,32); assertEquals(32,batch.size());
            for(var row:batch){assertTrue(visited.add(row.id()));index.retry(row.id(),1000);}
            index.sync(rows,Set.of(),tick); // Saving an unrelated row must not restart cursor order.
        }
        assertEquals(4096,visited.size()); assertEquals(1000,index.nextWake());
    }
    @Test void rangePollingAndFailedOrUncertainRowsHaveDistinctBehavior() {
        var index = new CanvasDeferredSchedule(); var range=task(100); var failed=task(10).state("FAILED","error");
        var uncertain=task(10).state("EXECUTING","");
        index.sync(List.of(range,failed,uncertain),Set.of(range.id()),0);
        assertEquals(List.of(range),index.poll(0,32));assertTrue(index.poll(0,32).isEmpty());
        assertEquals(List.of(range),index.poll(1,32));
        assertTrue(index.blocked(uncertain.item(),uncertain.program()));
        assertFalse(index.blocked(failed.item(),failed.program()));
        index.sync(List.of(failed,uncertain),Set.of(),2);assertEquals(Long.MAX_VALUE,index.nextWake());
    }
    @Test void pendingRecordsAreRemovedAndDefinitionRangeChangeReschedules() {
        var index=new CanvasDeferredSchedule();var a=task(100);
        index.sync(List.of(a),Set.of(),0);index.sync(List.of(a),Set.of(a.id()),5);
        assertEquals(List.of(a),index.poll(5,32));assertTrue(index.blocked(a.item(),a.program()));
        index.sync(List.of(),Set.of(),6);assertFalse(index.blocked(a.item(),a.program()));assertTrue(index.poll(1000,32).isEmpty());
    }
    private CanvasDeferredStore.Task sibling(CanvasDeferredStore.Task t,long due,UUID target){
        return new CanvasDeferredStore.Task(UUID.randomUUID(),t.blueprint(),UUID.randomUUID(),t.item(),t.actor(),t.dimension(),t.created(),due,t.priority(),t.signature(),false,new com.reality.core.creator.trigger.CanvasRegion.Position(0,64,0,t.dimension()),"PENDING","",null,new CanvasDeferredStore.EntitySource(target)).withPulse(t.pulse());
    }
    @Test void pollingNeverSplitsOnePulseAtBudgetBoundary(){
        var index=new CanvasDeferredSchedule();var seed=task(10).withPulse(UUID.randomUUID());var target=UUID.randomUUID();var rows=new ArrayList<CanvasDeferredStore.Task>();
        for(int i=0;i<40;i++)rows.add(sibling(seed,10,target));var other=task(10);var all=new ArrayList<>(rows);all.add(other);index.sync(all,Set.of(),0);
        var polled=index.pollGroups(10,32);assertEquals(1,polled.size());assertEquals(new HashSet<>(rows),new HashSet<>(polled.getFirst()));
        rows.forEach(t->index.retry(t.id(),30));index.sync(all,Set.of(),11);assertEquals(List.of(List.of(other)),index.pollGroups(11,32));
    }
    @Test void dueRecipientPulseAndSourceKindAreExactGroupBoundaries(){
        var index=new CanvasDeferredSchedule();var seed=task(10).withPulse(UUID.randomUUID());var target=UUID.randomUUID();var a=sibling(seed,10,target);var same=sibling(seed,10,target);var later=sibling(seed,12,target);var other=sibling(seed,10,UUID.randomUUID());var differentPulse=sibling(seed,10,target).withPulse(UUID.randomUUID());
        var item=new CanvasDeferredStore.Task(UUID.randomUUID(),seed.blueprint(),UUID.randomUUID(),seed.item(),seed.actor(),seed.dimension(),0,10,0,"signature",false,null,"PENDING","").withPulse(seed.pulse());
        index.sync(List.of(a,same,later,other,differentPulse,item),Set.of(),0);var groups=index.pollGroups(10,32);assertEquals(4,groups.size());assertTrue(groups.stream().anyMatch(g->new HashSet<>(g).equals(Set.of(a,same))));assertFalse(groups.stream().flatMap(Collection::stream).anyMatch(later::equals));
        var legacyA=sibling(seed,10,target).withPulse(null);var legacyB=sibling(seed,10,target).withPulse(null);index.sync(List.of(legacyA,legacyB),Set.of(),11);assertEquals(2,index.pollGroups(11,32).size());
    }
    @Test void uncertainMemberStopsPendingSiblingsEvenAfterUnrelatedSave(){
        var index=new CanvasDeferredSchedule();var seed=task(10).withPulse(UUID.randomUUID());var target=UUID.randomUUID();var a=sibling(seed,10,target).state("EXECUTING","uncertain");var b=sibling(seed,10,target);
        index.sync(List.of(a,b),Set.of(),0);assertTrue(index.pollGroups(20,32).isEmpty());assertTrue(index.blockedEntity(b.item(),b.program(),target,null));
        var independent=task(10);index.sync(List.of(a,b,independent),Set.of(),21);assertEquals(List.of(List.of(independent)),index.pollGroups(21,32));
    }
}
