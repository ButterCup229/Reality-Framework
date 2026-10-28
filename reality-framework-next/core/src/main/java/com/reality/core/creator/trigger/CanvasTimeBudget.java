package com.reality.core.creator.trigger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Set;

/** A replenishable trigger requirement, NOT a stream of INTERVAL events.
 *
 * The adapter supplies elapsed GAME ticks and the exact activation tick. Merely reading a
 * model/preview never creates a counter. This class does not decide whether absent players
 * or unloaded objects advance that clock. All transitions are immutable and O(1), including
 * a very long absence; no loop replays missed pulses. Decimal balances avoid 0.1 * 10 drift.
 */
public record CanvasTimeBudget(String mode, String scope, String unit, long interval,
                               double increment, double threshold, double capacity,
                               double cost, double initial) {
    public static final long MAX_TICK = 9_007_199_254_740_991L;

    public CanvasTimeBudget {
        if (!Set.of("pause_ready", "fixed").contains(mode)
                || !Set.of("player", "shared").contains(scope)
                || !Set.of("tick", "second", "day").contains(unit))
            throw new IllegalArgumentException("计时数值的模式、归属或单位无效");
        if (interval < 1 || interval > MAX_TICK / multiplier(unit))
            throw new IllegalArgumentException("计时数值间隔必须是可精确表示的正整数 tick");
        if (!Double.isFinite(increment) || !Double.isFinite(threshold)
                || !Double.isFinite(capacity) || !Double.isFinite(cost) || !Double.isFinite(initial)
                || increment <= 0 || threshold <= 0 || capacity < threshold || cost < 0
                || cost > capacity || initial < 0 || initial > capacity)
            throw new IllegalArgumentException("计时增加量和门槛须为正数；上限须容纳门槛、消耗和初始存量，所有数值须有限");
    }

    private static long multiplier(String unit) {
        return switch (unit) { case "second" -> 20; case "day" -> 24000; default -> 1; };
    }

    public long period() { return interval * multiplier(unit); }

    /** Both the explicit condition AND enough money to pay its independent cost are needed. */
    public BigDecimal required() { return decimal(threshold).max(decimal(cost)); }

    public record State(BigDecimal balance, Long nextTick, long time) {
        public State {
            Objects.requireNonNull(balance);
            // Before doing arithmetic, bound hostile persisted decimal scales/precision.
            if (balance.signum() < 0 || balance.precision() > 800 || Math.abs((long) balance.scale()) > 400)
                throw new IllegalArgumentException("计时存量无效");
            balance = canonical(balance);
            clock(time);
            if (nextTick != null && (nextTick <= time || nextTick > MAX_TICK))
                throw new IllegalArgumentException("下一次计时必须晚于已观察时刻");
        }
    }

    /** A candidate debit. The caller MUST NOT install next until the output transaction commits. */
    public record Debit(boolean accepted, State next) {}

    public State start(long activationTick) {
        clock(activationTick);
        BigDecimal balance = decimal(initial);
        return new State(balance, paused(balance) ? null : future(activationTick, period()), activationTick);
    }

    public void validate(State state) {
        Objects.requireNonNull(state);
        if (state.balance().compareTo(decimal(capacity)) > 0)
            throw new IllegalArgumentException("计时存量超过本配置上限，不自动截断原记录");
        if (paused(state.balance()) && state.nextTick() != null)
            throw new IllegalArgumentException("已满足的暂停计时不能继续补充");
        if (!paused(state.balance()) && state.nextTick() == null && future(state.time(), period()) != null)
            throw new IllegalArgumentException("计时记录丢失下一次补充时刻");
    }

    public boolean ready(State state) {
        validate(state);
        return state.balance().compareTo(required()) >= 0;
    }

    public State advance(State previous, long now) {
        validate(previous);
        clock(now);
        if (now < previous.time())
            throw new IllegalArgumentException("计时发生倒退，保留原进度而非重新赠送初始存量");
        BigDecimal balance = previous.balance();
        Long next = previous.nextTick();
        if (next != null && now >= next) {
            long count = (now - next) / period() + 1;
            if (mode.equals("pause_ready")) {
                BigDecimal needed = pulsesToReady(balance);
                if (needed.compareTo(BigDecimal.valueOf(count)) < 0) count = needed.longValueExact();
            }
            balance = balance.add(decimal(increment).multiply(BigDecimal.valueOf(count))).min(decimal(capacity));
            // At most now + period: the multiplication cannot overflow a signed long.
            next = paused(balance) ? null : future(next, count * period());
        }
        return new State(balance, next, now);
    }

    public Debit debit(State previous, long now) {
        State current = advance(previous, now);
        if (!ready(current)) return new Debit(false, current);
        BigDecimal balance = current.balance().subtract(decimal(cost));
        Long next = current.nextTick();
        // Only the pause-until-needed mode restarts a full interval after consumption.
        // A fixed clock keeps its original phase even when it was sitting at capacity.
        if (mode.equals("pause_ready")) next = paused(balance) ? null : future(now, period());
        return new Debit(true, new State(balance, next, now));
    }

    /** Author effects mutate this same balance. Respect the authored capacity and preserve
     * the running clock's phase; only a paused counter that becomes insufficient restarts.
     */
    public State change(State previous, String operation, double value, long now) {
        if (!Double.isFinite(value) || !Set.of("add", "set").contains(operation))
            throw new IllegalArgumentException("计时数值只支持有限数值的增加或设置");
        State current = advance(previous, now);
        BigDecimal balance = (operation.equals("add") ? current.balance().add(decimal(value)) : decimal(value))
                .max(BigDecimal.ZERO).min(decimal(capacity));
        Long next = current.nextTick();
        if (mode.equals("pause_ready")) {
            if (paused(balance)) next = null;
            else if (paused(current.balance())) next = future(now, period());
        }
        return new State(balance, next, now);
    }

    /** Earliest readiness, not a promise that an action/condition/output is also satisfied.
     * Null means no representable future time. Ready counters return now, never busy-loop.
     */
    public Long readyAt(State previous, long now) {
        State current = advance(previous, now);
        if (ready(current)) return now;
        if (current.nextTick() == null) return null;
        BigDecimal delta = pulsesToReady(current.balance()).subtract(BigDecimal.ONE)
                .multiply(BigDecimal.valueOf(period()));
        if (delta.compareTo(BigDecimal.valueOf(MAX_TICK - current.nextTick())) > 0) return null;
        return current.nextTick() + delta.longValueExact();
    }

    private BigDecimal pulsesToReady(BigDecimal balance) {
        return required().subtract(balance).max(BigDecimal.ZERO)
                .divide(decimal(increment), 0, RoundingMode.CEILING);
    }

    private boolean paused(BigDecimal balance) {
        return mode.equals("pause_ready") && balance.compareTo(required()) >= 0;
    }

    private static BigDecimal decimal(double value) { return canonical(BigDecimal.valueOf(value)); }
    private static BigDecimal canonical(BigDecimal value) {
        return value.signum() == 0 ? BigDecimal.ZERO : value.stripTrailingZeros();
    }
    private static Long future(long now, long distance) {
        return distance > MAX_TICK - now ? null : now + distance;
    }
    private static void clock(long now) {
        if (now < 0 || now > MAX_TICK) throw new IllegalArgumentException("计时须使用可精确表示的非负游戏 tick");
    }
}
