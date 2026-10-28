package com.reality.common.script.javascript;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Carries one bounded event cascade across game-thread callbacks and asynchronous script completion. */
public final class JavaScriptCausality {
    private static final UUID LEGACY_ACTOR = new UUID(0, 0);
    private final ThreadLocal<Cascade> active = new ThreadLocal<>();
    public boolean active() { return active.get()!=null; }

    public final class Cascade {
        private final JavaScriptOrigin origin;
        private Cascade(JavaScriptOrigin origin) { this.origin=Objects.requireNonNull(origin); }
        private void claim(UUID actor,UUID rule, Collection<UUID> incomingScripts) {
            try { origin.claim(actor,rule,incomingScripts); }
            catch (IllegalArgumentException capacity) { throw new IllegalStateException("同一事件连锁容量超限；本次未执行",capacity); }
        }
        /** Already committed effects are not replayed; only not-yet-committed descendants are cancelled. */
        public void fail() { origin.fail(); }
        public void requireValid() { origin.requireValid(); }
        private boolean valid() { return origin.valid(); }
    }

    /** A true external event has no active context and therefore receives a fresh cascade. */
    public Cascade claim(UUID rule, Collection<UUID> scripts) {
        return claim(LEGACY_ACTOR,rule,scripts);
    }

    /** Real actor identity keeps one player's event progress from consuming another's. */
    public Cascade claim(UUID actor, UUID rule, Collection<UUID> scripts) {
        Objects.requireNonNull(rule); Objects.requireNonNull(scripts); scripts.forEach(Objects::requireNonNull);
        var cascade = active.get();
        if (cascade == null) cascade = new Cascade(JavaScriptOrigin.fresh());
        cascade.claim(actor,rule, scripts);
        return cascade;
    }

    public JavaScriptOrigin currentOrigin() { var cascade=active.get();return cascade==null?null:cascade.origin; }

    /** One atomic clock batch keeps every participant in the same bounded causal lineage. */
    public Cascade claimBatch(UUID rule,Map<UUID,List<UUID>> participants){
        if(participants.isEmpty())throw new IllegalArgumentException("代码批次缺少执行对象");
        Cascade cascade=active.get();if(cascade==null)cascade=new Cascade(JavaScriptOrigin.fresh());
        try{for(var entry:participants.entrySet())cascade.claim(Objects.requireNonNull(entry.getKey()),rule,entry.getValue());}
        catch(RuntimeException failure){cascade.fail();throw failure;}
        return cascade;
    }

    /** Native callbacks resume an origin only if a synchronous parent has not already supplied one. */
    public Scope enterNative(JavaScriptOrigin origin) {
        Objects.requireNonNull(origin);var previous=active.get();
        if(previous==null)active.set(new Cascade(origin));
        return new Scope(previous);
    }

    public final class Scope implements AutoCloseable {
        private final Cascade previous;private boolean closed;
        private Scope(Cascade previous){this.previous=previous;}
        @Override public void close(){if(!closed){closed=true;restore(previous);}}
    }

    public Runnable wrap(Cascade cascade, Runnable action) {
        Objects.requireNonNull(cascade); Objects.requireNonNull(action);
        return () -> {
            var previous = active.get(); active.set(cascade);
            try { action.run(); } finally { restore(previous); }
        };
    }

    public Runnable preserve(Runnable action) {
        Objects.requireNonNull(action);
        var cascade = active.get();
        if (cascade == null) return action;
        return wrap(cascade, action);
    }

    public BooleanSupplier preserveStep(BooleanSupplier action) {
        Objects.requireNonNull(action);
        var cascade = active.get();
        if (cascade == null) return action;
        return () -> {
            var previous = active.get(); active.set(cascade);
            try { return cascade.valid() && action.getAsBoolean(); } finally { restore(previous); }
        };
    }

    private void restore(Cascade previous) {
        if (previous == null) active.remove(); else active.set(previous);
    }
}
