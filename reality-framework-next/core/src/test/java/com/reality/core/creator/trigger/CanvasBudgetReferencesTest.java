package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.variable.VariableDomain;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasBudgetReferencesTest {
    private static CanvasTimeBudgetBinding binding(String scope) {
        return new CanvasTimeBudgetBinding(true,"reality:charge","计时储量",
                new CanvasTimeBudget("pause_ready",scope,"tick",10,1,1,3,1,0));
    }
    private static CanvasItemProgram canvas(VariableDomain domain) {
        var ref = StudioDataInput.timer(new StudioDataInput.Subject(domain,null),"reality:charge");
        return new CanvasItemProgram(List.of(new CanvasItemProgram.Node(UUID.randomUUID(),"入口","minecraft:stone",null,true,
                List.of(new CanvasItemProgram.Test(ref,">=",StudioDataInput.constant(1))),0,List.of())));
    }
    @Test void sharedReferencesStayOnPhysicalObject() {
        assertDoesNotThrow(() -> CanvasBudgetReferences.validate(VariableDomain.BLOCK,canvas(VariableDomain.BLOCK),List.of(binding("shared")),List.of()));
        assertThrows(IllegalArgumentException.class,() -> CanvasBudgetReferences.validate(VariableDomain.BLOCK,canvas(VariableDomain.PLAYER),List.of(binding("shared")),List.of()));
    }
    @Test void personalReferencesStayOnPlayer() {
        assertDoesNotThrow(() -> CanvasBudgetReferences.validate(VariableDomain.ENTITY,canvas(VariableDomain.PLAYER),List.of(binding("player")),List.of()));
        assertThrows(IllegalArgumentException.class,() -> CanvasBudgetReferences.validate(VariableDomain.ENTITY,canvas(VariableDomain.ENTITY),List.of(binding("player")),List.of()));
    }
    @Test void unboundAndDuplicateReferencesAreRejected() {
        assertThrows(IllegalArgumentException.class,() -> CanvasBudgetReferences.validate(VariableDomain.BLOCK,canvas(VariableDomain.BLOCK),List.of(),List.of()));
        assertThrows(IllegalArgumentException.class,() -> CanvasBudgetReferences.validate(VariableDomain.BLOCK,canvas(VariableDomain.BLOCK),List.of(binding("shared"),binding("shared")),List.of()));
    }
}
