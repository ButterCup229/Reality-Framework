package com.reality.common.scheduler;

import com.reality.common.event.EventDispatcher;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventDefinition;
import com.reality.core.event.EventType;
import com.reality.core.event.TimeSource;
import com.reality.core.holder.VariableHolder;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Global scheduler for INTERVAL and timed events.
 * Manages GAME_TIME and ACTIVE_PLAY_TIME time sources as specified in T18 Sections 18 & 50.
 */
public class GlobalSchedulerService {

    private final EventDispatcher eventDispatcher;
    private final Function<String, VariableHolder> playerHolderResolver;
    private final VariableHolder worldHolder;

    private final List<EventDefinition> intervalEvents = new CopyOnWriteArrayList<>();
    private final Map<String, Long> gameTimeLastTrigger = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Long>> playerActiveTimeLastTrigger = new ConcurrentHashMap<>();
    private final Map<String, Long> playerActiveTimeAccumulator = new ConcurrentHashMap<>();

    private long currentGameTime = 0;

    public GlobalSchedulerService(EventDispatcher eventDispatcher,
                                  Function<String, VariableHolder> playerHolderResolver,
                                  VariableHolder worldHolder) {
        this.eventDispatcher = Objects.requireNonNull(eventDispatcher, "eventDispatcher must not be null");
        this.playerHolderResolver = playerHolderResolver;
        this.worldHolder = worldHolder;
    }

    public void registerIntervalEvent(EventDefinition event) {
        Objects.requireNonNull(event, "event must not be null");
        if (event.type() != EventType.INTERVAL) {
            throw new IllegalArgumentException("Can only register INTERVAL events in GlobalSchedulerService");
        }
        intervalEvents.removeIf(existing -> existing.eventId().equals(event.eventId()));
        intervalEvents.add(event);

        // A freshly published interval starts counting from publication/reload.
        // Persisted trigger positions win on restart so an active-time event does
        // not fire immediately merely because its accumulator was restored.
        if (event.timeSource() == TimeSource.GAME_TIME) {
            gameTimeLastTrigger.putIfAbsent(event.eventId(), currentGameTime);
        } else if (event.timeSource() == TimeSource.ACTIVE_PLAY_TIME) {
            for (Map.Entry<String, Long> activeTime : playerActiveTimeAccumulator.entrySet()) {
                playerActiveTimeLastTrigger
                        .computeIfAbsent(activeTime.getKey(), ignored -> new ConcurrentHashMap<>())
                        .putIfAbsent(event.eventId(), activeTime.getValue());
            }
        }
    }

    public void unregisterIntervalEvent(String eventId) {
        intervalEvents.removeIf(e -> e.eventId().equals(eventId));
        gameTimeLastTrigger.remove(eventId);
        playerActiveTimeLastTrigger.values().forEach(triggers -> triggers.remove(eventId));
    }

    public void clearIntervalEvents() {
        // Keep trigger positions until the replacement definitions have been
        // registered.  Server startup restores these positions before rules are
        // loaded; clearing them here caused ACTIVE_PLAY_TIME intervals to fire
        // again immediately after every restart.
        intervalEvents.clear();
    }

    public List<EventDefinition> getIntervalEvents() {
        return Collections.unmodifiableList(intervalEvents);
    }

    /**
     * Ticks the global game time by deltaTicks.
     * Fires GAME_TIME interval events whose threshold has elapsed.
     */
    public void tickGameTime(long deltaTicks) {
        if (deltaTicks <= 0) return;
        currentGameTime += deltaTicks;

        for (EventDefinition event : intervalEvents) {
            if (event.timeSource() == TimeSource.GAME_TIME) {
                long last = gameTimeLastTrigger.getOrDefault(event.eventId(), 0L);
                if (currentGameTime - last >= event.intervalTicks()) {
                    gameTimeLastTrigger.put(event.eventId(), currentGameTime);
                    fireIntervalEvent(event, null);
                }
            }
        }
    }

    /**
     * Aligns the scheduler with Minecraft's persisted world game time.  Unlike
     * an internal tick counter, this remains monotonic across a clean server
     * restart and makes persisted GAME_TIME trigger positions meaningful.
     */
    public void setCurrentGameTime(long gameTime) {
        if (gameTime < 0L) {
            throw new IllegalArgumentException("gameTime must not be negative");
        }
        currentGameTime = gameTime;
    }

    /**
     * Tracks active play time for a specific online player.
     * Fires ACTIVE_PLAY_TIME interval events for this player when interval elapses.
     */
    public void tickPlayerActiveTime(String playerId, long deltaTicks) {
        if (deltaTicks <= 0 || playerId == null) return;

        long currentActiveTime = playerActiveTimeAccumulator.compute(playerId,
                (id, old) -> (old == null ? 0L : old) + deltaTicks);

        Map<String, Long> playerTriggers = playerActiveTimeLastTrigger.computeIfAbsent(playerId,
                k -> new ConcurrentHashMap<>());

        for (EventDefinition event : intervalEvents) {
            if (event.timeSource() == TimeSource.ACTIVE_PLAY_TIME) {
                long last = playerTriggers.getOrDefault(event.eventId(), 0L);
                if (currentActiveTime - last >= event.intervalTicks()) {
                    playerTriggers.put(event.eventId(), currentActiveTime);
                    VariableHolder playerHolder = playerHolderResolver != null ? playerHolderResolver.apply(playerId) : null;
                    fireIntervalEvent(event, playerHolder);
                }
            }
        }
    }

    public void removePlayer(String playerId) {
        // Deliberately retain accumulated active time across reconnects. Logout
        // merely stops tickPlayerActiveTime calls; resetting here lets a player
        // evade an active-play interval by reconnecting before its threshold.
    }

    private void fireIntervalEvent(EventDefinition event, VariableHolder playerHolder) {
        EventContext.Builder builder = EventContext.builder(EventType.INTERVAL, event.eventId())
                .withGameTime(currentGameTime)
                .withWorld(worldHolder);

        if (playerHolder != null) {
            builder.withObserver(playerHolder)
                    .withExecutor(playerHolder);
        }

        eventDispatcher.dispatch(builder.build());
    }

    public long getCurrentGameTime() {
        return currentGameTime;
    }

    public long getPlayerActiveTime(String playerId) {
        return playerActiveTimeAccumulator.getOrDefault(playerId, 0L);
    }

    public Map<String, Long> getActiveTimeSnapshot() {
        return Collections.unmodifiableMap(new ConcurrentHashMap<>(playerActiveTimeAccumulator));
    }

    public void restoreActiveTimes(Map<String, Long> times) {
        if (times != null) {
            times.forEach((playerId, ticks) -> {
                if (playerId != null && ticks != null && ticks >= 0L) {
                    playerActiveTimeAccumulator.put(playerId, ticks);
                }
            });
        }
    }

    public SchedulerState getStateSnapshot() {
        Map<String, Map<String, Long>> activeTriggerCopy = new ConcurrentHashMap<>();
        playerActiveTimeLastTrigger.forEach((playerId, triggers) ->
                activeTriggerCopy.put(playerId, new ConcurrentHashMap<>(triggers))
        );
        return new SchedulerState(
                new ConcurrentHashMap<>(playerActiveTimeAccumulator),
                new ConcurrentHashMap<>(gameTimeLastTrigger),
                activeTriggerCopy
        );
    }

    public void restoreState(SchedulerState state) {
        if (state == null) {
            return;
        }
        restoreActiveTimes(state.activeTimes());
        state.gameTimeLastTrigger().forEach((eventId, tick) -> {
            if (eventId != null && tick != null && tick >= 0L) {
                gameTimeLastTrigger.put(eventId, tick);
            }
        });
        state.activeTimeLastTrigger().forEach((playerId, triggers) -> {
            if (playerId == null || triggers == null) {
                return;
            }
            Map<String, Long> safeTriggers = new ConcurrentHashMap<>();
            triggers.forEach((eventId, tick) -> {
                if (eventId != null && tick != null && tick >= 0L) {
                    safeTriggers.put(eventId, tick);
                }
            });
            if (!safeTriggers.isEmpty()) {
                playerActiveTimeLastTrigger.put(playerId, safeTriggers);
            }
        });
    }

    /** Immutable persisted state; maps are defensively copied on construction. */
    public record SchedulerState(
            Map<String, Long> activeTimes,
            Map<String, Long> gameTimeLastTrigger,
            Map<String, Map<String, Long>> activeTimeLastTrigger
    ) {
        public SchedulerState {
            activeTimes = activeTimes == null ? Map.of() : Map.copyOf(activeTimes);
            gameTimeLastTrigger = gameTimeLastTrigger == null ? Map.of() : Map.copyOf(gameTimeLastTrigger);
            if (activeTimeLastTrigger == null || activeTimeLastTrigger.isEmpty()) {
                activeTimeLastTrigger = Map.of();
            } else {
                Map<String, Map<String, Long>> copy = new java.util.LinkedHashMap<>();
                activeTimeLastTrigger.forEach((playerId, triggers) -> copy.put(
                        playerId,
                        triggers == null ? Map.of() : Map.copyOf(triggers)
                ));
                activeTimeLastTrigger = Map.copyOf(copy);
            }
        }
    }
}
