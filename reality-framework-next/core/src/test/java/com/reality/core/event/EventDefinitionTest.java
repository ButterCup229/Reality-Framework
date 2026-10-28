package com.reality.core.event;

import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EventDefinitionTest {

    @Test
    void testLocalEventDefinition() {
        EventDefinition killDef = EventDefinition.local("on_kill", EventType.ON_KILL_ENTITY);
        assertEquals("on_kill", killDef.eventId());
        assertEquals(EventType.ON_KILL_ENTITY, killDef.type());
        assertTrue(killDef.type().isLocal());
        assertFalse(killDef.type().isGlobal());
        assertTrue(killDef.getTimeSource().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> EventDefinition.local("bad", EventType.INTERVAL));
    }

    @Test
    void testIntervalEventDefinition() {
        EventDefinition intervalDef = EventDefinition.interval("every_minute", TimeSource.GAME_TIME, 1200L, "Runs every minute");
        assertEquals("every_minute", intervalDef.eventId());
        assertEquals(EventType.INTERVAL, intervalDef.type());
        assertTrue(intervalDef.type().isGlobal());
        assertEquals(TimeSource.GAME_TIME, intervalDef.getTimeSource().orElseThrow());
        assertEquals(1200L, intervalDef.intervalTicks());

        assertThrows(IllegalArgumentException.class, () ->
                new EventDefinition("bad_ticks", EventType.INTERVAL, TimeSource.GAME_TIME, 0, "")
        );
    }

    @Test
    void testEventContextVariableResolution() {
        SimpleVariableHolder observer = new SimpleVariableHolder(HolderType.PLAYER, "obs-1");
        observer.set(VariableId.parse("reality:sanity"), 45.0);

        SimpleVariableHolder heldItem = new SimpleVariableHolder(HolderType.ITEM, "item-1");
        heldItem.set(VariableId.parse("custom:kill_count"), 25.0);

        SimpleVariableHolder world = new SimpleVariableHolder(HolderType.WORLD, "world");
        world.set(VariableId.parse("reality:corruption"), 80.0);

        EventContext context = EventContext.builder(EventType.ON_KILL_ENTITY, "kill_test")
                .withObserver(observer)
                .withHeldItem(heldItem)
                .withWorld(world)
                .withGameTime(100L)
                .withLightLevel(4)
                .build();

        assertEquals(EventType.ON_KILL_ENTITY, context.eventType());
        assertTrue(context.inDarkness());
        assertEquals(100L, context.gameTime());

        // Test multi-subject variable resolution
        VariableReference obsSan = VariableReference.parse("Observer.reality:sanity");
        assertEquals(45.0, context.getVariableValue(obsSan).orElseThrow());

        VariableReference itemKills = VariableReference.parse("HeldItem.custom:kill_count");
        assertEquals(25.0, context.getVariableValue(itemKills).orElseThrow());

        VariableReference worldCorr = VariableReference.parse("World.reality:corruption");
        assertEquals(80.0, context.getVariableValue(worldCorr).orElseThrow());

        VariableReference missing = VariableReference.parse("Target.reality:rage");
        assertTrue(context.getVariableValue(missing).isEmpty());
    }
}
