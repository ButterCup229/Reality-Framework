package com.reality.common.creator.rule;

import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeQueue;

import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.reality.core.creator.rule.ExternalRule;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Ordinary single-event waits keep their original mount state machine, not a synthetic ANY.
 * Only queue transitions are durable; movement samples and same-tick guards are session-local. */
public final class ExternalRuleDelayRuntime {
    /** One-shot diagnostics must not be hidden by ordinary per-rule warning throttling. */
    public static final class UncertainWaitException extends IllegalStateException {
        private UncertainWaitException(String message, Throwable cause) { super(message, cause); }
    }
    private record Key(UUID rule, long generation, UUID player) {}
    private final ExternalRuleDelayStore store;
    private final CanvasChangeQueue changes;
    private final Map<Key, CanvasTriggerMounts.State> samples = new HashMap<>();
    private final Map<Key, Long> retries = new HashMap<>();
    private final Map<Key, ExternalRuleDelayStore.Entry> cancellations = new HashMap<>();
    private final Set<Key> reportedFrozen = new HashSet<>(), reportedCancellation = new HashSet<>();

    public ExternalRuleDelayRuntime(ExternalRuleDelayStore store) {
        this(store,null);
    }
    public ExternalRuleDelayRuntime(ExternalRuleDelayStore store,CanvasChangeQueue changes){this.store=Objects.requireNonNull(store);this.changes=changes;}
    public boolean pending(ExternalRule rule,UUID player){return store.find(rule.id(),rule.generation(),player).isPresent();}
    public Integer priority(ExternalRule rule,UUID player){return store.find(rule.id(),rule.generation(),player).map(ExternalRuleDelayStore.Entry::priority).orElse(null);}

    public static boolean supports(ExternalRule rule) {
        return rule.budget()==null && rule.combination() == null && rule.mounts() != null && rule.mounts().delayed();
    }

    /** New single-periodic windows keep their original cadence while durable waits mature
     * on any subsequent tick. Legacy no-window delays retain their previous sampling. */
    public boolean needsSample(ExternalRule rule,long now) {
        return rule.enabled() && supports(rule) && (!rule.singlePeriodicWindow()
                || rule.singlePeriodicWindowDue(now) || store.hasPending(rule.id(),rule.generation()));
    }

    public boolean accept(ExternalRule rule, UUID player, boolean source, long now, long dayTime,
                          BooleanSupplier prefix, Supplier<Boolean> inside) throws IOException {
        return accept(rule,player,source,now,dayTime,prefix,inside,()->null);
    }
    public boolean accept(ExternalRule rule,UUID player,boolean source,long now,long dayTime,
                          BooleanSupplier prefix,Supplier<Boolean> inside,Supplier<Integer> acceptedPriority)throws IOException{
        if (!supports(rule)) throw new IllegalArgumentException("此等待只用于普通单事件延迟");
        if (!rule.enabled()) return false;
        requireParticipant(rule, player);
        var key = new Key(rule.id(), rule.generation(), player);
        boolean backingOff = now < retries.getOrDefault(key, Long.MIN_VALUE);
        if (cancellations.containsKey(key)) { if (!backingOff) finishCancellation(key, now); return false; }
        var waiting = store.find(rule.id(), rule.generation(), player).orElse(null);
        if (waiting != null && !waiting.status().equals("WAITING")) {
            if (reportedFrozen.add(key)) throw new UncertainWaitException("普通规则延迟结算不确定，已冻结且未自动重放；请核对日志后重新发布规则", null);
            return false;
        }
        if (waiting == null && backingOff) return false;
        if (rule.singlePeriodicWindow()) source = source && rule.singlePeriodicWindowDue(now)
                && rule.mounts().acceptsTime(dayTime);
        // Idle action rules need neither holder snapshots nor per-tick file IO.
        if (!source && !rule.mounts().spatialTransition() && waiting == null) return false;
        if (waiting != null && now < waiting.created()) return false; // never shorten a saved wait after clock rollback
        var before = samples.get(key);
        Long due = waiting == null ? null : waiting.due();
        if (before == null || now < before.time()) {
            // A login/restart or a reversed clock is not a spatial crossing.
            before = new CanvasTriggerMounts.State(null, due, null, now);
        } else if (!Objects.equals(before.due(), due)) {
            before = new CanvasTriggerMounts.State(before.inside(), due, before.last(), before.time());
        }
        boolean permitted = waiting != null || prefix.getAsBoolean();
        var step = rule.singlePeriodicWindow()
                ? rule.mounts().stepPeriodic(source && permitted, inside.get(), now, dayTime, rule.ticks(), before)
                : rule.mounts().step(source && permitted, inside.get(), now, dayTime, before);
        if (backingOff) {
            // IO backoff must not stop observing a cancellation or consume the maturity pulse.
            if (!step.fire() && step.next().due() == null) { cancellations.put(key, waiting); samples.remove(key); }
            else samples.put(key, new CanvasTriggerMounts.State(step.next().inside(), due, before.last(), now));
            return false;
        }
        try {
            if (!step.fire()) {
                if (waiting == null && step.next().due() != null)
                    store.schedule(rule.id(), rule.generation(), player, now, step.next().due(),acceptedPriority.get(),changes==null?null:changes.capture());
                else if (waiting != null && step.next().due() == null) {
                    cancellations.put(key, waiting);
                    finishCancellation(key, now);
                }
            }
            // A due row stays WAITING until the entire same-tick group is marked EXECUTING.
            samples.put(key, step.next());
            retries.remove(key);
            return step.fire();
        } catch (IOException | RuntimeException failure) {
            retries.put(key, nextRetry(now));
            throw failure;
        }
    }

    /** The adapter must plan all selected players together, preserving its world-output merge. */
    public boolean finish(ExternalRule rule, List<UUID> players, long now, Runnable complete) throws IOException {
        if (!supports(rule) || !rule.enabled() || players.isEmpty()) return false;
        var entries = new ArrayList<ExternalRuleDelayStore.Entry>();
        var keys = new LinkedHashSet<Key>();
        for (var player : players) {
            requireParticipant(rule, player);
            var key = new Key(rule.id(), rule.generation(), player);
            if (!keys.add(key)) throw new IllegalArgumentException("同一延迟批次不能重复接收者");
            if (cancellations.containsKey(key)) return false;
            var entry = store.find(rule.id(), rule.generation(), player).orElse(null);
            if (entry == null || !entry.status().equals("WAITING") || entry.due() > now) return false;
            entries.add(entry);
        }
        try {
            var roots=new HashSet<UUID>();for(var entry:entries)if(entry.changeTrace()!=null)roots.addAll(entry.changeTrace().roots());
            if(roots.isEmpty())return store.finish(entries,complete);
            if(changes==null)throw new IllegalStateException("等待含数值连锁来源，但运行器未接入原账本");
            try(var cause=changes.enter(new CanvasChangeOrigins.Trace(roots))){return store.finish(entries,complete);}
        } catch (IOException | RuntimeException failure) {
            // A definite effect failure consumed the old single-event attempt. Only a
            // pre-execution storage failure may retry; do not impose a new input cooldown.
            boolean frozen = false;
            for (var key : keys) {
                var remaining = store.find(key.rule(), key.generation(), key.player()).orElse(null);
                if (remaining != null && remaining.status().equals("WAITING")) retries.put(key, nextRetry(now));
                else { retries.remove(key); if (remaining != null) { frozen = true; reportedFrozen.add(key); } }
            }
            if (frozen) throw new UncertainWaitException("普通规则延迟结算或完成保存不确定，已保留 EXECUTING 并冻结该批，不自动重放", failure);
            throw failure;
        }
    }

    public void cancel(ExternalRule rule, UUID player, long now) throws IOException {
        requireParticipant(rule, player);
        var key = new Key(rule.id(), rule.generation(), player);
        var entry = store.find(rule.id(), rule.generation(), player).orElse(null);
        if (entry != null && entry.status().equals("WAITING")) cancellations.putIfAbsent(key, entry);
        samples.remove(key);
        if (now < retries.getOrDefault(key, Long.MIN_VALUE)) return;
        try {
            finishCancellation(key, now);
            samples.remove(key);
            retries.remove(key);
        } catch (IOException | RuntimeException failure) {
            retries.put(key, nextRetry(now));
            throw failure;
        }
    }

    public void retainRules(Map<UUID, ExternalRule> rules, boolean persist) throws IOException {
        samples.keySet().removeIf(key -> !current(rules, key));
        retries.keySet().removeIf(key -> !current(rules, key));
        cancellations.keySet().removeIf(key -> !current(rules, key));
        reportedFrozen.removeIf(key -> !current(rules, key));
        reportedCancellation.removeIf(key -> !current(rules, key));
        // Opening a world is read-only. Stale generations can never execute, even before pruning.
        if (persist) store.retainRules(rules);
    }

    public void forgetPlayer(UUID player) {
        samples.keySet().removeIf(key -> Objects.equals(key.player(), player));
        retries.keySet().removeIf(key -> Objects.equals(key.player(), player) && !cancellations.containsKey(key));
    }

    private void finishCancellation(Key key, long now) throws IOException {
        var expected = cancellations.get(key);
        if (expected == null) return;
        try {
            store.cancel(expected);
            cancellations.remove(key); retries.remove(key); reportedCancellation.remove(key); samples.remove(key);
        } catch (IOException | RuntimeException failure) {
            retries.put(key, nextRetry(now));
            if (reportedCancellation.add(key)) throw new UncertainWaitException("普通规则延迟取消保存失败，本会话已封锁该等待（登出不解除）；原文件仍有等待，重启前请修正或停用规则", failure);
            throw failure;
        }
    }

    private static boolean current(Map<UUID, ExternalRule> rules, Key key) {
        var rule = rules.get(key.rule());
        return rule != null && rule.enabled() && supports(rule) && rule.generation() == key.generation();
    }

    private static void requireParticipant(ExternalRule rule, UUID player) {
        if ((player == null) != rule.scope().equals("world")) throw new IllegalArgumentException("世界等待不能借用玩家，玩家等待必须保留原玩家身份");
    }

    private static long nextRetry(long now) { return now > Long.MAX_VALUE - 20 ? Long.MAX_VALUE : now + 20; }
}
