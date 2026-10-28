package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.common.creator.trigger.CanvasObjectRangeState;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityOverrideProgressTest {
    private static final UUID TEMPLATE=UUID.randomUUID(),OWNER=UUID.randomUUID(),PROGRAM=UUID.randomUUID();
    private static EntityBlueprint definition(String appearance,double value){
        var node=new CanvasItemProgram.Node(OWNER,"对象",appearance,null,true,List.of(),0,List.of());
        var effect=new CanvasEventProgram.Effect("add",VariableDomain.ENTITY,"test:self",value,0);
        var program=new CanvasEventProgram(OWNER,EventType.ON_INTERACT,List.of(new CanvasEventProgram.Node(List.of(),true,0,effect,List.of())),PROGRAM,null);
        return new EntityBlueprint(TEMPLATE,"生物",appearance,new CanvasItemProgram(List.of(node)),Map.of(OWNER,EntityBlueprint.Properties.defaults()),Map.of(),List.of(new CanvasEntityEvent(program,new CanvasEntityEvent.Players("none",null))));
    }
    @Test void visualEditsRebindTheDefinitionWithoutReplacingRuntimeState(){
        var old=definition("minecraft:pig",1);var next=definition("minecraft:cow",1);var ranges=new CanvasObjectRangeState();
        var refs=List.of(StudioDataInput.variable(VariableDomain.ENTITY,"test:self"));
        var spatial=old.events().stream().flatMap(e->e.program().eventSources().stream().filter(s->s.range()!=null).map(s->new BlueprintEntityEvents.Spatial(e,s))).toList();
        var registration=new BlueprintEntityEvents.Registration(old,refs,null,null,null,ranges,spatial,null);
        var rebound=BlueprintEntityEvents.retainUnchangedEvents(registration,next);
        assertNotNull(rebound);assertSame(next,rebound.definition());assertSame(ranges,rebound.ranges());
        assertSame(refs,rebound.references());assertSame(registration.spatial(),rebound.spatial());
        assertSame(registration.timers(),rebound.timers());assertSame(registration.combinations(),rebound.combinations());assertSame(registration.sustained(),rebound.sustained());
    }
    @Test void changedEventConfigurationOrMissingDefinitionDoesNotBorrowOldRuntimeState(){
        var old=definition("minecraft:pig",1);var registration=new BlueprintEntityEvents.Registration(old,List.of(),null,null,null,new CanvasObjectRangeState(),List.of(),null);
        assertNull(BlueprintEntityEvents.retainUnchangedEvents(registration,definition("minecraft:pig",2)));
        assertNull(BlueprintEntityEvents.retainUnchangedEvents(registration,null));
        assertNull(BlueprintEntityEvents.retainUnchangedEvents(null,old));
    }
}
