package com.reality.common.creator.rule;

import com.reality.core.creator.rule.ExternalRule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleDelayStoreTest {
    @TempDir Path data;
    private Path file(){return data.resolve("creator-rule-delays.json");}
    private static void move(Path from,Path to)throws IOException{Files.move(from,to,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
    private static ExternalRule rule(long generation){
        var base=ExternalRuleProgressStoreTest.delayed(generation);
        return new ExternalRule(base.id(),base.name(),true,base.event(),base.ticks(),base.dimension(),base.scope(),base.program(),base.mounts(),null,generation);
    }

    @Test void startupAndRepeatedInputAreReadOnlyAndDifferentPeopleAndWorldKeepSeparateWaits()throws Exception{
        var missing=data.resolve("not-created");var idle=new ExternalRuleDelayStore(missing);idle.retainRules(Map.of());
        assertFalse(Files.exists(missing));assertTrue(idle.catalog().entries().isEmpty());
        var store=new ExternalRuleDelayStore(data);var rule=UUID.randomUUID();var player=UUID.randomUUID();
        var first=store.schedule(rule,1,player,10,20);var original=Files.readAllBytes(file());var modified=Files.getLastModifiedTime(file());
        for(int i=11;i<31;i++)assertEquals(first,store.schedule(rule,1,player,i,i+10));
        assertArrayEquals(original,Files.readAllBytes(file()));assertEquals(modified,Files.getLastModifiedTime(file()));
        var restored=new ExternalRuleDelayStore(data);assertEquals(first,restored.find(rule,1,player).orElseThrow());
        assertArrayEquals(original,Files.readAllBytes(file()));assertTrue(restored.find(rule,2,player).isEmpty());
        var other=store.schedule(rule,1,UUID.randomUUID(),10,20);var world=store.schedule(rule,1,null,10,20);
        assertNotEquals(first.key(),other.key());assertNull(world.player());assertEquals(3,new ExternalRuleDelayStore(data).catalog().entries().size());
    }

    @Test void aWholeRuleCohortGetsOneCallbackAndNativeReentrantWritesArePreserved()throws Exception{
        var store=new ExternalRuleDelayStore(data);var rule=UUID.randomUUID();var unrelated=UUID.randomUUID();
        var a=store.schedule(rule,1,UUID.randomUUID(),1,10);var b=store.schedule(rule,1,UUID.randomUUID(),2,10);var count=new AtomicInteger();
        assertTrue(store.finish(List.of(a,b),()->{
            count.incrementAndGet();assertEquals("EXECUTING",store.find(rule,1,a.player()).orElseThrow().status());
            assertEquals("EXECUTING",store.find(rule,1,b.player()).orElseThrow().status());
            assertEquals(2,assertDoesNotThrow(()->new ExternalRuleDelayStore(data)).catalog().entries().size());
            assertDoesNotThrow(()->store.schedule(unrelated,3,null,3,20));
        }));
        assertEquals(1,count.get());assertEquals(1,store.catalog().entries().size());assertTrue(store.find(unrelated,3,null).isPresent());
        assertFalse(store.finish(List.of(a,b),()->fail("no replay")));assertEquals(store.catalog(),new ExternalRuleDelayStore(data).catalog());
    }

    @Test void legacyOrdinaryFailureConsumesButUncertainRollbackStaysStopped()throws Exception{
        var store=new ExternalRuleDelayStore(data);var rule=UUID.randomUUID();var player=UUID.randomUUID();
        var first=store.schedule(rule,1,player,1,10);var ordinary=new IllegalArgumentException("known rejection before write or after clean rollback");
        assertSame(ordinary,assertThrows(IllegalArgumentException.class,()->store.finish(List.of(first),()->{throw ordinary;})));
        assertTrue(new ExternalRuleDelayStore(data).find(rule,1,player).isEmpty());
        var next=store.schedule(rule,1,player,11,20);var uncertain=new IllegalStateException("partial native rollback");uncertain.addSuppressed(new IllegalStateException("rollback failed"));
        assertSame(uncertain,assertThrows(IllegalStateException.class,()->store.finish(List.of(next),()->{throw uncertain;})));
        var restored=new ExternalRuleDelayStore(data);var stopped=restored.find(rule,1,player).orElseThrow();assertEquals("EXECUTING",stopped.status());
        assertFalse(restored.finish(List.of(stopped),()->fail("uncertain cannot replay")));assertFalse(restored.cancel(stopped));
        assertThrows(IllegalStateException.class,()->restored.schedule(rule,1,player,21,30));
        assertEquals(2,restored.schedule(rule,2,player,21,30).generation(),"new published generation is an explicit fresh wait");
        assertThrows(IllegalStateException.class,()->restored.schedule(rule,1,player,22,31));
        assertEquals(30,restored.find(rule,2,player).orElseThrow().due(),"late old-generation input cannot replace the newer wait");
    }

    @Test void failedExecutingMarkerDoesNotRunCallbackOrAdvanceMemoryOrFile()throws Exception{
        var saves=new AtomicInteger();var store=new ExternalRuleDelayStore(data,(from,to)->{if(saves.incrementAndGet()==2)throw new IOException("marker failure");move(from,to);});
        var entry=store.schedule(UUID.randomUUID(),1,null,1,10);var original=Files.readAllBytes(file());var before=store.catalog();
        assertThrows(IOException.class,()->store.finish(List.of(entry),()->fail("must save marker before effects")));
        assertSame(before,store.catalog());assertArrayEquals(original,Files.readAllBytes(file()));assertEquals(entry,new ExternalRuleDelayStore(data).catalog().entries().getFirst());
    }

    @Test void completedEffectWithFailedFinalSaveKeepsDurableExecutingMarker()throws Exception{
        var saves=new AtomicInteger();var store=new ExternalRuleDelayStore(data,(from,to)->{if(saves.incrementAndGet()==3)throw new IOException("completion save failure");move(from,to);});
        var entry=store.schedule(UUID.randomUUID(),1,null,1,10);var count=new AtomicInteger();
        assertThrows(IOException.class,()->store.finish(List.of(entry),count::incrementAndGet));assertEquals(1,count.get());
        var restored=new ExternalRuleDelayStore(data);var stopped=restored.find(entry.rule(),1,null).orElseThrow();
        assertEquals("EXECUTING",stopped.status());assertEquals(restored.catalog(),store.catalog());
        assertFalse(restored.finish(List.of(stopped),()->fail("effects already ran")));
    }

    @Test void cancellationAndPublicationInvalidateOnlyExactWaitAndGeneration()throws Exception{
        var first=rule(1);var second=new ExternalRule(UUID.randomUUID(),"other",true,first.event(),first.ticks(),first.dimension(),first.scope(),first.program(),first.mounts(),null,2);
        var store=new ExternalRuleDelayStore(data);var player=UUID.randomUUID();
        var a=store.schedule(first.id(),1,player,1,10);var b=store.schedule(second.id(),2,player,1,10);
        var before=Files.readAllBytes(file());var modified=Files.getLastModifiedTime(file());
        store.retainRules(Map.of(first.id(),first,second.id(),second));assertArrayEquals(before,Files.readAllBytes(file()));assertEquals(modified,Files.getLastModifiedTime(file()));
        store.retainRules(Map.of(first.id(),first.generation(3),second.id(),second));assertTrue(store.find(first.id(),1,player).isEmpty());assertEquals(b,store.find(second.id(),2,player).orElseThrow());
        assertFalse(store.cancel(a));assertTrue(store.cancel(b));assertFalse(store.cancel(b));
        var c=store.schedule(second.id(),2,player,2,12);store.retainRules(Map.of(second.id(),second.enabled(false)));assertFalse(store.cancel(c));assertTrue(store.catalog().entries().isEmpty());
    }

    @Test void malformedOrUnknownFilesArePreservedAndBatchIdentityCannotMixRules()throws Exception{
        Files.writeString(file(),"{\"format\":999,\"entries\":[]}");var original=Files.readAllBytes(file());
        assertThrows(IOException.class,()->new ExternalRuleDelayStore(data));assertArrayEquals(original,Files.readAllBytes(file()));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleDelayStore.Entry(UUID.randomUUID(),1,null,10,10,"WAITING"));
        var row=new ExternalRuleDelayStore.Entry(UUID.randomUUID(),1,null,1,10,"WAITING");
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleDelayStore.Catalog(1,List.of(row,row)));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleDelayStore.Catalog(1,Collections.nCopies(4097,row)));
        var otherData=data.resolve("valid");var store=new ExternalRuleDelayStore(otherData);
        var a=store.schedule(UUID.randomUUID(),1,null,1,10);var b=store.schedule(UUID.randomUUID(),1,null,1,10);var before=store.catalog();
        assertThrows(IllegalArgumentException.class,()->store.finish(List.of(a,b),()->fail("separate rules")));assertSame(before,store.catalog());
        assertThrows(IllegalArgumentException.class,()->store.finish(List.of(a,a),()->fail("duplicate participant")));assertSame(before,store.catalog());
    }
}
