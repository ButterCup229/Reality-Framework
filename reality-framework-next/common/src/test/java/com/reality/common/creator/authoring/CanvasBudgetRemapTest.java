package com.reality.common.creator.authoring;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.variable.VariableDomain;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasBudgetRemapTest {
    private static StudioDataInput expression() {
        return StudioDataInput.calculate(StudioDataInput.Kind.ADD,
                StudioDataInput.timer(new StudioDataInput.Subject(VariableDomain.ITEM,null),"reality:charge"),
                StudioDataInput.variable(VariableDomain.ITEM,"reality:energy"));
    }
    @Test void placedArithmeticRemapsNestedReferences() {
        var mapped = ExternalPlacementCompiler.remap(expression(),Set.of("reality:energy"));
        assertTrue(mapped.references().stream().allMatch(r->r.source()==VariableDomain.BLOCK));
        assertEquals(StudioDataInput.Kind.TIMER,mapped.inputs().getFirst().kind());
    }
    @Test void entityArithmeticRemapsNestedReferences() {
        var mapped = ExternalObjectEventCompiler.remap(expression(),Set.of("reality:energy"),VariableDomain.ENTITY);
        assertTrue(mapped.references().stream().allMatch(r->r.source()==VariableDomain.ENTITY));
    }
}
