package com.reality.common.scheduler;

import com.reality.common.event.EventDispatcher;
import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventDefinition;
import com.reality.core.event.EventType;
import com.reality.core.event.TimeSource;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.selector.TargetSelectorDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class GlobalSchedulerServiceTest {
    @Test void removingIntervalClearsEveryPlayersTrigger() {
        var dispatcher = new EventDispatcher();
        var player = new SimpleVariableHolder(HolderType.PLAYER,"p");
        var scheduler = new GlobalSchedulerService(dispatcher,id -> player,null);
        var event = EventDefinition.interval("test",TimeSource.ACTIVE_PLAY_TIME,100,"test");
        scheduler.registerIntervalEvent(event); scheduler.tickPlayerActiveTime("p",100);
        scheduler.unregisterIntervalEvent("test");
        assertTrue(scheduler.getStateSnapshot().activeTimeLastTrigger().values().stream().noneMatch(m -> m.containsKey("test")));
    }

    @Test
    void testGameTimeIntervalTrigger() {
        EventDispatcher dispatcher = new EventDispatcher();
        SimpleVariableHolder world = new SimpleVariableHolder(HolderType.WORLD, "world");
        VariableId corruption = VariableId.parse("reality:corruption");

        EventActionRule rule = EventActionRule.builder("rule_periodic_corruption", "interval_50_ticks", EventType.INTERVAL)
                .withTargetSelector(TargetSelectorDefinition.world())
                .withActions(List.of(ActionDefinition.addVariable(corruption, 5.0)))
                .withInterval(TimeSource.GAME_TIME, 50L)
                .build();
        dispatcher.registerRule(rule);

        GlobalSchedulerService scheduler = new GlobalSchedulerService(dispatcher, id -> null, world);

        EventDefinition event = EventDefinition.interval("interval_50_ticks", TimeSource.GAME_TIME, 50L, "Tick 50");
        scheduler.registerIntervalEvent(event);

        assertEquals(0.0, world.get(corruption));

        // Advance 30 ticks -> Should not fire
        scheduler.tickGameTime(30);
        assertEquals(0.0, world.get(corruption));

        // Advance 25 more ticks (total 55 >= 50) -> Should fire once (+5.0)
        scheduler.tickGameTime(25);
        assertEquals(5.0, world.get(corruption));

        // Advance 50 more ticks -> Should fire second time (+5.0 -> 10.0)
        scheduler.tickGameTime(50);
        assertEquals(10.0, world.get(corruption));
    }

    @Test
    void testActivePlayTimeIntervalTrigger() {
        EventDispatcher dispatcher = new EventDispatcher();
        Map<String, SimpleVariableHolder> players = new ConcurrentHashMap<>();
        SimpleVariableHolder player1 = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        VariableId san = VariableId.parse("reality:sanity");
        player1.set(san, 100.0);
        players.put("player-1", player1);

        EventActionRule rule = EventActionRule.builder("rule_decay_san", "active_hourly_decay", EventType.INTERVAL)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.addVariable(san, -1.0)))
                .withInterval(TimeSource.ACTIVE_PLAY_TIME, 1000L)
                .build();
        dispatcher.registerRule(rule);

        GlobalSchedulerService scheduler = new GlobalSchedulerService(dispatcher, players::get, null);

        EventDefinition event = EventDefinition.interval("active_hourly_decay", TimeSource.ACTIVE_PLAY_TIME, 1000L, "1000 ticks active");
        scheduler.registerIntervalEvent(event);

        // Advance player-1 by 500 ticks -> Not triggered
        scheduler.tickPlayerActiveTime("player-1", 500);
        assertEquals(100.0, player1.get(san));

        // Advance player-1 by 600 ticks (total 1100 >= 1000) -> Triggered! SAN becomes 99.0
        scheduler.tickPlayerActiveTime("player-1", 600);
        assertEquals(99.0, player1.get(san));
    }

    @Test
    void activePlayTimeDoesNotResetWhenThePlayerReconnects() {
        EventDispatcher dispatcher = new EventDispatcher();
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        VariableId san = VariableId.parse("reality:sanity");
        player.set(san, 100.0);
        dispatcher.registerRule(EventActionRule.builder("decay", "active", EventType.INTERVAL)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.addVariable(san, -1.0)))
                .withInterval(TimeSource.ACTIVE_PLAY_TIME, 100L)
                .build());

        GlobalSchedulerService scheduler = new GlobalSchedulerService(dispatcher, id -> player, null);
        scheduler.registerIntervalEvent(EventDefinition.interval("active", TimeSource.ACTIVE_PLAY_TIME, 100L, "test"));
        scheduler.tickPlayerActiveTime("player-1", 60L);
        scheduler.removePlayer("player-1");
        scheduler.tickPlayerActiveTime("player-1", 40L);

        assertEquals(100L, scheduler.getPlayerActiveTime("player-1"));
        assertEquals(99.0, player.get(san));
    }

    @Test
    void restoredTriggerPositionDoesNotDoubleFireAnActiveTimeInterval() {
        VariableId san = VariableId.parse("reality:sanity");
        SimpleVariableHolder firstSessionPlayer = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        firstSessionPlayer.set(san, 100.0);

        EventDispatcher firstDispatcher = new EventDispatcher();
        firstDispatcher.registerRule(EventActionRule.builder("decay", "active_decay", EventType.INTERVAL)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.addVariable(san, -1.0)))
                .withInterval(TimeSource.ACTIVE_PLAY_TIME, 100L)
                .build());
        GlobalSchedulerService firstScheduler = new GlobalSchedulerService(firstDispatcher, id -> firstSessionPlayer, null);
        firstScheduler.registerIntervalEvent(EventDefinition.interval("active_decay", TimeSource.ACTIVE_PLAY_TIME, 100L, "test"));
        firstScheduler.tickPlayerActiveTime("player-1", 100L);
        firstScheduler.tickPlayerActiveTime("player-1", 50L);
        assertEquals(99.0, firstSessionPlayer.get(san));

        SimpleVariableHolder resumedPlayer = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        resumedPlayer.set(san, 99.0);
        EventDispatcher resumedDispatcher = new EventDispatcher();
        resumedDispatcher.registerRule(EventActionRule.builder("decay", "active_decay", EventType.INTERVAL)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.addVariable(san, -1.0)))
                .withInterval(TimeSource.ACTIVE_PLAY_TIME, 100L)
                .build());
        GlobalSchedulerService resumedScheduler = new GlobalSchedulerService(resumedDispatcher, id -> resumedPlayer, null);
        resumedScheduler.restoreState(firstScheduler.getStateSnapshot());
        resumedScheduler.registerIntervalEvent(EventDefinition.interval("active_decay", TimeSource.ACTIVE_PLAY_TIME, 100L, "test"));

        resumedScheduler.tickPlayerActiveTime("player-1", 49L);
        assertEquals(99.0, resumedPlayer.get(san), "restart must not immediately repeat the prior interval action");
        resumedScheduler.tickPlayerActiveTime("player-1", 1L);
        assertEquals(98.0, resumedPlayer.get(san));
    }

    @Test
    void intervalAddedAfterRestoringOldV1CountersStartsFromItsRegistrationPoint() {
        VariableId san = VariableId.parse("reality:sanity");
        SimpleVariableHolder player = new SimpleVariableHolder(HolderType.PLAYER, "player-1");
        player.set(san, 100.0);
        EventDispatcher dispatcher = new EventDispatcher();
        dispatcher.registerRule(EventActionRule.builder("new_decay", "new_active_decay", EventType.INTERVAL)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(ActionDefinition.addVariable(san, -1.0)))
                .withInterval(TimeSource.ACTIVE_PLAY_TIME, 100L)
                .build());

        GlobalSchedulerService scheduler = new GlobalSchedulerService(dispatcher, id -> player, null);
        // Version 1 storage only had the cumulative counter, not per-event triggers.
        scheduler.restoreActiveTimes(Map.of("player-1", 5_000L));
        scheduler.registerIntervalEvent(EventDefinition.interval("new_active_decay", TimeSource.ACTIVE_PLAY_TIME, 100L, "test"));

        scheduler.tickPlayerActiveTime("player-1", 99L);
        assertEquals(100.0, player.get(san));
        scheduler.tickPlayerActiveTime("player-1", 1L);
        assertEquals(99.0, player.get(san));
    }
}
