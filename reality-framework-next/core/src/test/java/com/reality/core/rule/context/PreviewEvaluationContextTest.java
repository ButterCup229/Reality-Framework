package com.reality.core.rule.context;

import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PreviewEvaluationContextTest {
    @Test void independentViewsAndScopesDoNotMutateReality() {
        var player = VariableReference.parse("player@reality:test");
        var world = VariableReference.parse("world@reality:test");
        var base = SimpleEvaluationContext.builder(UUID.randomUUID()).withVariable(player, 80)
                .withVariable(world, 3).withGameTime(456).withLightLevel(2).withAttribute("dimension", "test").build();
        var edits = new HashMap<>(Map.of(player, 20d));
        var a = new PreviewEvaluationContext(base, edits);
        var b = new PreviewEvaluationContext(base, Map.of(player, 50d));
        edits.put(player, 999d);
        assertEquals(20d, a.getVariableValue(player).orElseThrow());
        assertEquals(50d, b.getVariableValue(player).orElseThrow());
        assertEquals(80d, base.getVariableValue(player).orElseThrow());
        assertEquals(3d, a.getVariableValue(world).orElseThrow());
        assertTrue(a.getVariableValue(VariableReference.parse("target@reality:test")).isEmpty());
        assertEquals(base.observerId(), a.observerId());
        assertEquals(456, a.gameTime());
        assertTrue(a.inDarkness());
        assertEquals(base.getAttribute("dimension"), a.getAttribute("dimension"));
        assertThrows(UnsupportedOperationException.class, () -> a.overrides().put(player, 1d));
    }
    @Test void finiteValuesAreNotClampedButNonFiniteAreRejected() {
        var ref = VariableReference.player("reality:anything");
        var base = SimpleEvaluationContext.builder(UUID.randomUUID()).build();
        assertEquals(-1e100, new PreviewEvaluationContext(base, Map.of(ref, -1e100)).getVariableValue(ref).orElseThrow());
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
            assertThrows(IllegalArgumentException.class, () -> new PreviewEvaluationContext(base, Map.of(ref, value)));
    }
}
