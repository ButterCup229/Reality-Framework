package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.variable.VariableDomain;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class CanvasRegionTest{
    record Context(CanvasRegion.Position p)implements StudioDataInput.Context{public CanvasRegion.Position position(String subject){return p;}public boolean available(VariableDomain d){return false;}public OptionalDouble variable(VariableDomain d,VariableId i){return OptionalDouble.empty();}public OptionalDouble builtin(VariableDomain d,String k){return OptionalDouble.empty();}}
    @Test void reversedBoxIncludesBoundaryButDoesNotInferUnknownPosition(){var region=new CanvasRegion("actor","box","fixed","minecraft:overworld",10,10,10,-10,-10,-10,0,0,0,0);assertTrue(region.contains(new Context(new CanvasRegion.Position(10,0,0,"minecraft:overworld"))));assertTrue(region.contains(new Context(new CanvasRegion.Position(10.999,0,0,"minecraft:overworld"))));assertFalse(region.contains(new Context(new CanvasRegion.Position(11,0,0,"minecraft:overworld"))));assertFalse(region.contains(new Context(new CanvasRegion.Position(0,0,0,"minecraft:the_nether"))));assertNull(region.contains(new Context(null)));}
    @Test void missingPositionDoesNotExecuteEitherRangeBranch(){var region=new CanvasRegion("actor","dimension","fixed","minecraft:overworld",0,0,0,0,0,0,0,0,0,0);var effect=new CanvasEventProgram.Effect("grant",VariableDomain.PLAYER,"test:x",1,0);var nodes=List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,false)),region),new CanvasEventProgram.Node(List.of(),true,0,effect,List.of()));var program=new CanvasEventProgram(UUID.randomUUID(),com.reality.core.event.EventType.ON_EAT_COMPLETE,nodes);assertTrue(program.evaluate(new Context(null)).isEmpty());assertEquals(1,program.evaluate(new Context(new CanvasRegion.Position(0,0,0,"minecraft:the_nether"))).size());}
}
