package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasRegion;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasSequenceWaitTest {
    private CanvasDeferredStore.Task task(){return new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"minecraft:overworld",1,6,-1,"signature",false,new CanvasRegion.Position(0,64,0,"minecraft:overworld"),"PENDING","").withPulse(UUID.randomUUID()).withRangeInside(true).withSequenceStage(0);}
    @Test void durableGuardKeepsItsKindAndCannotBecomeAnOutputTask(){
        var guard=task();for(String state:List.of("PENDING","READY","CANCELLED","FAILED")){
            var row=guard.state(state,"reason").withItemReference("").withoutItem();assertTrue(row.sequenceWait());
            assertEquals(row,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(row),CanvasDeferredStore.Task.class));
            assertEquals(1,CanvasDeferredDiagnostics.project(true,10,List.of(row),t->"pending").rows().size());
        }
        assertThrows(IllegalArgumentException.class,()->guard.state("EXECUTING","never executes effects"));
        assertThrows(IllegalArgumentException.class,()->new CanvasDeferredStore.Catalog(7,List.of(guard)));
        assertThrows(IllegalArgumentException.class,()->guard.withSequenceStage(31));
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(guard).getAsJsonObject();json.addProperty("sequenceStage",0.5);assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,CanvasDeferredStore.Task.class));
    }
    @Test void intermediateGuardsNeverBlockTheWholeProgramOrEnterTheEffectSchedule(){
        var guard=task();var index=new CanvasDeferredSchedule();
        for(String status:List.of("PENDING","READY","CANCELLED","FAILED")){
            var row=guard.state(status,"");index.sync(List.of(row),Set.of(row.id()),10);
            assertFalse(index.blocked(row.item(),row.program()));assertTrue(index.pollGroups(10,1).isEmpty());
        }
    }
}
