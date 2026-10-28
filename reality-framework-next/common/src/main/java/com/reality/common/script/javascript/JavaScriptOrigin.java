package com.reality.common.script.javascript;

import java.util.*;
import java.util.function.Consumer;

/** A monotonic, actor-partitioned origin carried by actual native effect instances and their copies. */
public final class JavaScriptOrigin {
    public static final int MAX_RULES=64,MAX_SCRIPTS=1024;
    public record Visit(UUID actor,UUID node) {
        public Visit { Objects.requireNonNull(actor);Objects.requireNonNull(node); }
    }
    public record Snapshot(UUID id,Set<Visit> rules,Set<Visit> scripts,boolean failed) {
        public Snapshot {
            Objects.requireNonNull(id);rules=Set.copyOf(rules);scripts=Set.copyOf(scripts);
            if(rules.size()>MAX_RULES||scripts.size()>MAX_SCRIPTS)throw new IllegalArgumentException("JAVASCRIPT_ORIGIN_CAPACITY");
        }
        public Snapshot merge(Snapshot other) {
            if(!id.equals(other.id))throw new IllegalArgumentException("JAVASCRIPT_ORIGIN_ID_MISMATCH");
            var joinedRules=new HashSet<>(rules);joinedRules.addAll(other.rules);
            var joinedScripts=new HashSet<>(scripts);joinedScripts.addAll(other.scripts);
            return new Snapshot(id,joinedRules,joinedScripts,failed||other.failed);
        }
    }
    private Snapshot state;
    private Consumer<Snapshot> durable;
    public JavaScriptOrigin(Snapshot state){this.state=Objects.requireNonNull(state);}
    public static JavaScriptOrigin fresh(){return new JavaScriptOrigin(new Snapshot(UUID.randomUUID(),Set.of(),Set.of(),false));}
    public synchronized Snapshot snapshot(){return state;}
    synchronized boolean durable(){return durable!=null;}
    public synchronized boolean valid(){return !state.failed();}
    public synchronized void requireValid(){if(state.failed())throw new IllegalStateException("原生状态的代码事件来源已失效；本次派生代码事件不再执行");}
    public synchronized void claim(UUID actor,UUID rule,Collection<UUID> scripts){
        requireValid();Objects.requireNonNull(scripts);
        var ruleVisit=new Visit(actor,rule);var added=new HashSet<Visit>();for(var script:scripts)added.add(new Visit(actor,script));
        if(state.rules().contains(ruleVisit)||added.size()!=scripts.size()||added.stream().anyMatch(state.scripts()::contains))
            throw new IllegalStateException("同一玩家的同一事件连锁不能重复执行相同规则或代码卡；循环已阻止");
        var rules=new HashSet<>(state.rules());rules.add(ruleVisit);var codes=new HashSet<>(state.scripts());codes.addAll(added);
        commit(new Snapshot(state.id(),rules,codes,false));
    }
    /** Merge sibling snapshots monotonically; never forget a visit while reloading another effect. */
    public synchronized void merge(Snapshot incoming){if(state.equals(incoming))return;commit(state.merge(incoming));}
    public synchronized void fail(){
        if(state.failed())return;
        try{commit(new Snapshot(state.id(),state.rules(),state.scripts(),true));}
        catch(RuntimeException persistenceFailure){
            // commit already marked the in-memory origin failed. Failure handling must still
            // release pending batches and settle their futures, even when the disk is unavailable.
        }
    }
    synchronized void makeDurable(Consumer<Snapshot> writer){
        Objects.requireNonNull(writer);if(durable!=null)throw new IllegalStateException("ORIGIN_ALREADY_DURABLE");
        writer.accept(state);durable=writer;
    }
    private void commit(Snapshot next){
        if(next.equals(state))return;
        // Persist the visit before allowing an action to escape. Failure blocks the live origin,
        // rather than allowing the same event to be replayed under an older durable snapshot.
        if(durable!=null)try{durable.accept(next);}catch(RuntimeException failed){state=new Snapshot(state.id(),state.rules(),state.scripts(),true);throw failed;}
        state=next;
    }
}
