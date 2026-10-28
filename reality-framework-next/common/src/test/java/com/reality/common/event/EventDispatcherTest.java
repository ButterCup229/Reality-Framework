package com.reality.common.event;

import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.selector.TargetSelectorDefinition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EventDispatcherTest {

    @Test
    void testEventDispatchPipeline() {
        EventDispatcher dispatcher = new EventDispatcher();

        List<ActionDefinition> capturedServerActions = new ArrayList<>();
        dispatcher.setActionExecutionHandler(new EventDispatcher.ActionExecutionHandler() {
            @Override
            public void onServerAction(ActionDefinition action, VariableHolder targetHolder, EventContext context) {
                capturedServerActions.add(action);
            }

            @Override
            public void onVisualAction(ActionDefinition action, VariableHolder targetHolder, EventContext context) {}
        });

        VariableId san = VariableId.parse("reality:sanity");
        VariableId killCount = VariableId.parse("custom:kill_count");

        // Rule 1: ON_KILL_ENTITY -> HeldItem.kill_count += 1
        EventActionRule rule1 = EventActionRule.builder("rule_weapon_kill", "*", EventType.ON_KILL_ENTITY)
                .withTargetSelector(TargetSelectorDefinition.heldItem())
                .withActions(List.of(ActionDefinition.addVariable(killCount, 1.0)))
                .build();

        // Rule 2: ON_KILL_ENTITY if Player.SAN < 30 -> PotionBuff speed
        EventActionRule rule2 = EventActionRule.builder("rule_sanity_buff", "*", EventType.ON_KILL_ENTITY)
                .withCondition(new ComparisonCondition(
                        VariableReference.player(san),
                        ComparisonOperator.LESS_THAN,
                        30.0
                ))
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.potionBuff("minecraft:speed", 200, 1)))
                .build();

        dispatcher.registerRule(rule1);
        dispatcher.registerRule(rule2);

        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");
        player.set(san, 25.0); // SAN < 30, both rules should fire

        SimpleVariableHolder weapon = new SimpleVariableHolder(HolderType.ITEM, "w1");
        weapon.set(killCount, 5.0);

        EventContext context = EventContext.builder(EventType.ON_KILL_ENTITY, "kill_zombie")
                .withObserver(player)
                .withHeldItem(weapon)
                .build();

        EventDispatcher.DispatchResult result = dispatcher.dispatch(context);

        assertFalse(result.depthExceeded());
        assertEquals(2, result.matchedRules().size());

        // Weapon kill_count should be 6
        assertEquals(6.0, weapon.get(killCount));

        // Server action should be potion buff
        assertEquals(1, capturedServerActions.size());
        assertEquals("minecraft:speed", capturedServerActions.get(0).key());
    }

    @Test
    void testConditionPreventsActionExecution() {
        EventDispatcher dispatcher = new EventDispatcher();

        VariableId san = VariableId.parse("reality:sanity");
        EventActionRule rule = EventActionRule.builder("rule_low_san", "*", EventType.ON_DAMAGE)
                .withCondition(new ComparisonCondition(
                        VariableReference.player(san),
                        ComparisonOperator.LESS_THAN,
                        20.0
                ))
                .withActions(List.of(ActionDefinition.addVariable(san, 5.0)))
                .build();

        dispatcher.registerRule(rule);

        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");
        player.set(san, 50.0); // SAN >= 20, condition fails

        EventContext context = EventContext.builder(EventType.ON_DAMAGE, "dmg")
                .withObserver(player)
                .build();

        EventDispatcher.DispatchResult result = dispatcher.dispatch(context);

        assertEquals(0, result.matchedRules().size());
        assertEquals(50.0, player.get(san)); // unchanged
        assertEquals(EventDispatcher.DispatchTraceStatus.CONDITION_FALSE, result.trace().get(0).status());
        assertTrue(result.durationNanos() >= 0L);
    }

    @Test
    void scriptFailureIsContainedAndReportedInTheEphemeralDispatchTrace() {
        EventDispatcher dispatcher = new EventDispatcher();
        dispatcher.registerRule(EventActionRule.builder("bad-script", "*", EventType.ON_DAMAGE)
                .withScriptSource("while (true) { }")
                .build());

        EventDispatcher.DispatchResult result = dispatcher.dispatch(
                EventContext.builder(EventType.ON_DAMAGE, "damage").build()
        );

        assertEquals(1, result.matchedRules().size());
        assertEquals(EventDispatcher.DispatchTraceStatus.SCRIPT_ERROR, result.trace().get(0).status());
        assertTrue(result.trace().get(0).detail().contains("IllegalArgumentException"));
    }

    @Test
    void deduplicatesNamedGameOccurrencesAndNeverFallsBackToObserverForComplexSelector() {
        EventDispatcher dispatcher = new EventDispatcher();
        VariableId counter = VariableId.parse("reality:counter");
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");

        EventActionRule oneShot = EventActionRule.builder("one-shot", "kill", EventType.ON_KILL_ENTITY)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.addVariable(counter, 1.0)))
                .build();
        EventActionRule allPlayers = EventActionRule.builder("complex-selector", "kill", EventType.ON_KILL_ENTITY)
                .withTargetSelector(TargetSelectorDefinition.allPlayersWithVariable(counter.asString()))
                .withActions(List.of(ActionDefinition.addVariable(counter, 100.0)))
                .build();
        dispatcher.registerRule(oneShot);
        dispatcher.registerRule(allPlayers);

        EventContext context = EventContext.builder(EventType.ON_KILL_ENTITY, "kill")
                .withObserver(player)
                .withDeduplicationKey("zombie-uuid:123")
                .build();
        assertEquals(1, dispatcher.dispatch(context).executedActions().size());
        assertTrue(dispatcher.dispatch(context).matchedRules().isEmpty());
        assertEquals(1.0, player.get(counter));
    }

    @Test
    void testClampVariableAction() {
        EventDispatcher dispatcher = new EventDispatcher();
        VariableId san = VariableId.parse("reality:sanity");
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");

        // Clamp between 0.0 and 100.0
        EventActionRule clampRule = EventActionRule.builder("clamp_san", "*", EventType.ON_DAMAGE)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(new ActionDefinition(com.reality.core.action.ActionType.CLAMP_VARIABLE, san.asString(), 0.0, "100.0")))
                .build();
        dispatcher.registerRule(clampRule);

        // Case 1: Value exceeds max -> clamped to 100
        player.set(san, 150.0);
        dispatcher.dispatch(EventContext.builder(EventType.ON_DAMAGE, "d1").withObserver(player).build());
        assertEquals(100.0, player.get(san));

        // Case 2: Value below min -> clamped to 0
        player.set(san, -20.0);
        dispatcher.dispatch(EventContext.builder(EventType.ON_DAMAGE, "d2").withObserver(player).build());
        assertEquals(0.0, player.get(san));

        // Case 3: Value within range -> preserved
        player.set(san, 42.0);
        dispatcher.dispatch(EventContext.builder(EventType.ON_DAMAGE, "d3").withObserver(player).build());
        assertEquals(42.0, player.get(san));
    }

    @Test
    void testStageCEventTypesDispatch() {
        EventDispatcher dispatcher = new EventDispatcher();
        VariableId counter = VariableId.parse("test:count");
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");

        EventType[] stageCEvents = new EventType[] {
                EventType.ON_BREAK_COMPLETE,
                EventType.ON_PLACE_COMPLETE,
                EventType.ON_PICKUP,
                EventType.ON_EQUIP,
                EventType.ON_UNEQUIP,
                EventType.ON_INTERACT,
                EventType.PLAYER_LEAVE,
                EventType.DAY_CHANGED
        };

        for (EventType type : stageCEvents) {
            dispatcher.registerRule(EventActionRule.builder("rule_" + type.name(), "*", type)
                    .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                    .withActions(List.of(ActionDefinition.addVariable(counter, 1.0)))
                    .build());
        }

        double expected = 0.0;
        for (EventType type : stageCEvents) {
            EventContext ctx = EventContext.builder(type, "ev_" + type.name())
                    .withObserver(player)
                    .build();
            EventDispatcher.DispatchResult res = dispatcher.dispatch(ctx);
            assertEquals(1, res.matchedRules().size(), "Failed to match rule for " + type);
            expected += 1.0;
            assertEquals(expected, player.get(counter));
        }
    }

    @Test
    void testSanActiveDecayAndAppleRestoreRules() {
        EventDispatcher dispatcher = new EventDispatcher();
        VariableId san = VariableId.parse("reality:sanity");
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "p1");
        player.set(san, 50.0);

        dispatcher.setTargetResolver((selector, ctx) -> {
            if (selector.type() == com.reality.core.selector.TargetSelectorType.ALL_PLAYERS_WITH_VARIABLE && selector.argument().contains("san")) {
                return List.of(player);
            }
            return List.of();
        });

        // Rule 1: C-02 (Interval active decay)
        EventActionRule decayRule = EventActionRule.builder("san_active_decay", "san_active_decay_interval", EventType.INTERVAL)
                .withInterval(com.reality.core.event.TimeSource.ACTIVE_PLAY_TIME, 200)
                .withCondition(new ComparisonCondition(
                        VariableReference.executor(san),
                        ComparisonOperator.GREATER_THAN,
                        0.0
                ))
                .withTargetSelector(TargetSelectorDefinition.allPlayersWithVariable(san.asString()))
                .withActions(List.of(ActionDefinition.addVariable(san, -1.0)))
                .build();

        // Rule 2: C-03 (Apple restore)
        EventActionRule appleRule = EventActionRule.builder("apple_restore_san", "minecraft:apple", EventType.ON_EAT_COMPLETE)
                .withCondition(new ComparisonCondition(
                        VariableReference.executor(san),
                        ComparisonOperator.GREATER_THAN,
                        0.0
                ))
                .withTargetSelector(TargetSelectorDefinition.executor())
                .withActions(List.of(ActionDefinition.addVariable(san, 10.0)))
                .build();

        dispatcher.registerRule(decayRule);
        dispatcher.registerRule(appleRule);

        // Test C-02: fire interval
        EventContext intervalCtx = EventContext.builder(EventType.INTERVAL, "san_active_decay_interval")
                .withExecutor(player)
                .withObserver(player)
                .build();
        var decayRes = dispatcher.dispatch(intervalCtx);
        assertEquals(1, decayRes.matchedRules().size());
        assertEquals(49.0, player.get(san));

        // Test C-03: fire eat apple
        EventContext eatCtx = EventContext.builder(EventType.ON_EAT_COMPLETE, "minecraft:apple")
                .withExecutor(player)
                .withObserver(player)
                .build();
        var eatRes = dispatcher.dispatch(eatCtx);
        assertEquals(1, eatRes.matchedRules().size());
        assertEquals(59.0, player.get(san));
    }
}
