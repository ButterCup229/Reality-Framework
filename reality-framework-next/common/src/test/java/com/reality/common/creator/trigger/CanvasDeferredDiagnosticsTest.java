package com.reality.common.creator.trigger;


import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CanvasDeferredDiagnosticsTest {
    private CanvasDeferredStore.Task task(long due){return new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),null,"minecraft:overworld",0,due,0,"private-signature",false,null,"PENDING","");}
    @Test void readoutIsImmutableBoundedAndDoesNotProbeHiddenRowsOrFutureWaits(){
        var source=new ArrayList<CanvasDeferredStore.Task>();for(int i=0;i<205;i++)source.add(task(10));source.add(task(999).state("FAILED","<img onerror=bad>"));source.add(task(999).state("EXECUTING","unknown"));var before=List.copyOf(source);var probes=new AtomicInteger();
        var result=CanvasDeferredDiagnostics.project(true,20,source,t->{probes.incrementAndGet();return "原件未定位";});
        assertEquals(207,result.total());assertEquals(205,result.pending());assertEquals(1,result.failed());assertEquals(1,result.uncertain());assertEquals(7,result.omitted());assertEquals(200,result.rows().size());assertEquals(198,probes.get());assertEquals(before,source);
        assertEquals("EXECUTING",result.rows().get(0).status());assertEquals("FAILED",result.rows().get(1).status());assertEquals("<img onerror=bad>",result.rows().get(1).reason());assertThrows(UnsupportedOperationException.class,()->result.rows().clear());
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(result).contains("private-signature"));assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(result).contains("itemReference"));
    }
    @Test void unavailableIsNotAnEmptyHealthyQueueAndNoFutureWaitIsEvaluated(){
        var probes=new AtomicInteger();var rows=List.of(task(100));var unavailable=CanvasDeferredDiagnostics.project(false,20,rows,t->{probes.incrementAndGet();return "never";});assertFalse(unavailable.available());assertTrue(unavailable.rows().isEmpty());
        var current=CanvasDeferredDiagnostics.project(true,20,rows,t->{probes.incrementAndGet();return "never";});assertEquals("80",current.rows().getFirst().remainingTicks());assertEquals(0,probes.get());assertEquals("100",current.rows().getFirst().due());
    }
    @Test void potionTargetKindAndOriginalActorArePreservedWithoutPrivatePayload(){
        var seed=task(20);var actor=UUID.randomUUID();var target=UUID.randomUUID();
        var potion=new CanvasDeferredStore.Task(seed.id(),seed.blueprint(),seed.program(),seed.item(),actor,seed.dimension(),0,20,0,"private-signature",false,new com.reality.core.creator.trigger.CanvasRegion.Position(0,64,0,seed.dimension()),"PENDING","").withPotionSource(new CanvasDeferredStore.PotionSource(target,false,false));
        var row=CanvasDeferredDiagnostics.project(true,0,List.of(potion),t->null).rows().getFirst();
        assertEquals("potion_entity",row.source());assertEquals(target,row.target());assertEquals(actor,row.participant());assertEquals("potion_actor",row.participantState());
        var player=potion.withPotionSource(new CanvasDeferredStore.PotionSource(target,true,false));
        assertEquals("potion_player",CanvasDeferredDiagnostics.project(true,0,List.of(player),t->null).rows().getFirst().source());
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(row).contains("private-signature"));
    }
    @Test void groupingAndUnknownParticipantAreNotSilentlyRewritten(){
        var seed=task(20);var pulse=UUID.randomUUID();var one=seed.withPulse(pulse);var two=new CanvasDeferredStore.Task(UUID.randomUUID(),seed.blueprint(),UUID.randomUUID(),seed.item(),seed.actor(),seed.dimension(),0,20,0,"other",false,null,"EXECUTING","").withPulse(pulse);
        var result=CanvasDeferredDiagnostics.project(true,25,List.of(one,two),t->{throw new AssertionError("a frozen group must not probe sources");});assertTrue(result.rows().stream().anyMatch(r->r.status().equals("PENDING")&&r.reason().contains("本组保持冻结")));
        var entity=new CanvasDeferredStore.Task(seed.id(),seed.blueprint(),seed.program(),seed.item(),null,seed.dimension(),0,20,0,"s",false,new com.reality.core.creator.trigger.CanvasRegion.Position(0,64,0,seed.dimension()),"PENDING","",null,new CanvasDeferredStore.EntitySource(UUID.randomUUID()));
        var row=CanvasDeferredDiagnostics.project(true,0,List.of(entity),t->null).rows().getFirst();assertEquals("legacy_unknown",row.participantState());assertNull(row.participant());assertEquals("entity",row.source());
    }
}
