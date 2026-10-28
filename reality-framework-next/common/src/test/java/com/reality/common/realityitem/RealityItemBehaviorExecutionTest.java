package com.reality.common.realityitem;

import com.reality.core.action.ActionDefinition;
import com.reality.core.id.VariableId;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemUseType;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Reality Item Behavior Execution & Dual Perception Tests")
class RealityItemBehaviorExecutionTest {

    private DefaultRealityItemRegistry registry;
    private RealityItemResolver resolver;

    private final UUID playerAUuid = UUID.randomUUID();
    private final UUID playerBUuid = UUID.randomUUID();
    private final VariableId sanId = VariableId.of("reality", "san");

    @BeforeEach
    void setUp() {
        registry = new DefaultRealityItemRegistry();
        resolver = new RealityItemResolver();
    }

    @Test
    @DisplayName("P4-01 & P4-02: Dual players observe different visuals and resolve different behaviors for eldritch_flesh")
    void testEldritchFleshDualPlayerResolution() {
        RealityItemId fleshId = RealityItemId.of("reality", "eldritch_flesh");
        RealityItemDefinition fleshDef = registry.find(fleshId)
                .orElseThrow(() -> new AssertionError("eldritch_flesh must be seeded"));

        // Player A: High SAN (80.0) -> Normal flesh visual, CONSUME (+10 SAN) behavior
        ConditionEvaluationContext ctxPlayerA = SimpleEvaluationContext.builder(playerAUuid)
                .withVariable(VariableReference.observer(sanId), 80.0)
                .withVariable(VariableReference.player(sanId), 80.0)
                .withVariable(VariableReference.executor(sanId), 80.0)
                .build();

        RealityItemVisual visualA = resolver.resolveVisual(fleshDef, ctxPlayerA);
        RealityItemBehavior behaviorA = resolver.resolveBehavior(fleshDef, ctxPlayerA);

        assertEquals("异化血肉", visualA.displayName());
        assertEquals(TargetKey.of("minecraft", "rotten_flesh"), visualA.displayCarrier().orElse(null));
        assertEquals(RealityItemUseType.CONSUME, behaviorA.useType());
        assertEquals(10.0, behaviorA.consumptionSanityDelta());
        assertTrue(behaviorA.placementBlock().isEmpty());

        // Player B: Low SAN (20.0) -> Abyssal flesh visual, PLACE_BLOCK (netherrack) behavior
        ConditionEvaluationContext ctxPlayerB = SimpleEvaluationContext.builder(playerBUuid)
                .withVariable(VariableReference.observer(sanId), 20.0)
                .withVariable(VariableReference.player(sanId), 20.0)
                .withVariable(VariableReference.executor(sanId), 20.0)
                .build();

        RealityItemVisual visualB = resolver.resolveVisual(fleshDef, ctxPlayerB);
        RealityItemBehavior behaviorB = resolver.resolveBehavior(fleshDef, ctxPlayerB);

        assertEquals("§c深渊血肉 (活体)", visualB.displayName());
        assertEquals(TargetKey.of("minecraft", "netherrack"), visualB.displayCarrier().orElse(null));
        assertEquals(RealityItemUseType.PLACE_BLOCK, behaviorB.useType());
        assertEquals(TargetKey.of("minecraft", "netherrack"), behaviorB.placementBlock().orElse(null));
        assertEquals(0.0, behaviorB.consumptionSanityDelta());
    }

    @Test
    @DisplayName("P4-03: Inert relic resolves NONE behavior despite edible carrier (minecraft:apple)")
    void testInertRelicSuppressesCarrierBehavior() {
        RealityItemId relicId = RealityItemId.of("reality", "inert_relic");
        RealityItemDefinition relicDef = registry.find(relicId)
                .orElseThrow(() -> new AssertionError("inert_relic must be seeded"));

        ConditionEvaluationContext ctx = SimpleEvaluationContext.builder(playerAUuid)
                .withVariable(VariableReference.observer(sanId), 100.0)
                .withVariable(VariableReference.executor(sanId), 100.0)
                .build();

        RealityItemVisual visual = resolver.resolveVisual(relicDef, ctx);
        RealityItemBehavior behavior = resolver.resolveBehavior(relicDef, ctx);

        assertEquals("§8失活圣物", visual.displayName());
        assertEquals(TargetKey.of("minecraft", "apple"), relicDef.defaultCarrier());
        assertEquals(RealityItemUseType.NONE, behavior.useType());
        assertTrue(behavior.placementBlock().isEmpty());
        assertEquals(0.0, behavior.consumptionSanityDelta());
        assertTrue(behavior.onUseActions().isEmpty());
    }

    @Test
    @DisplayName("P4-04: Whispering tome resolves CONSUME behavior (+5 SAN) on non-food carrier (minecraft:book)")
    void testWhisperingTomeConsumesNonFoodCarrier() {
        RealityItemId tomeId = RealityItemId.of("reality", "whispering_tome");
        RealityItemDefinition tomeDef = registry.find(tomeId)
                .orElseThrow(() -> new AssertionError("whispering_tome must be seeded"));

        ConditionEvaluationContext ctx = SimpleEvaluationContext.builder(playerAUuid)
                .withVariable(VariableReference.observer(sanId), 50.0)
                .withVariable(VariableReference.executor(sanId), 50.0)
                .build();

        RealityItemVisual visual = resolver.resolveVisual(tomeDef, ctx);
        RealityItemBehavior behavior = resolver.resolveBehavior(tomeDef, ctx);

        assertEquals("§5低语魔典", visual.displayName());
        assertEquals(TargetKey.of("minecraft", "book"), tomeDef.defaultCarrier());
        assertEquals(RealityItemUseType.CONSUME, behavior.useType());
        assertEquals(5.0, behavior.consumptionSanityDelta());
    }

    @Test
    @DisplayName("CUSTOM behavior preserves ActionDefinitions and useType")
    void testCustomBehaviorResolution() {
        RealityItemId customId = RealityItemId.of("reality", "teleport_scroll");
        TargetKey paper = TargetKey.of("minecraft", "paper");
        ActionDefinition healAction = ActionDefinition.heal(4.0);

        RealityItemDefinition customDef = RealityItemDefinition.builder(customId, paper)
                .defaultBehavior(RealityItemBehavior.custom(List.of(healAction)))
                .build();

        ConditionEvaluationContext ctx = SimpleEvaluationContext.builder(playerAUuid).build();
        RealityItemBehavior behavior = resolver.resolveBehavior(customDef, ctx);

        assertEquals(RealityItemUseType.CUSTOM, behavior.useType());
        assertEquals(1, behavior.onUseActions().size());
        assertEquals(healAction, behavior.onUseActions().get(0));
    }

    @Test
    @DisplayName("Defensive: Unregistered ID or missing definition yields empty lookup")
    void testUnknownRealityIdHandling() {
        RealityItemId ghostId = RealityItemId.of("reality", "non_existent");
        assertFalse(registry.has(ghostId));
        assertTrue(registry.find(ghostId).isEmpty());
    }
}
