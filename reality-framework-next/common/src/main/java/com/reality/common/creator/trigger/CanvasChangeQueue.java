package com.reality.common.creator.trigger;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Breadth-first causal chains. Budget yields retain the same visited set, never start a fresh chain. */
public final class CanvasChangeQueue {
    public record Key(UUID rule,String target){public Key{Objects.requireNonNull(rule);if(target==null||target.isBlank()||target.length()>512)throw new IllegalArgumentException("Invalid change target");}}
    public record Task(Key key,BooleanSupplier action){public Task{Objects.requireNonNull(key);Objects.requireNonNull(action);}}
    private static final int MAX_PENDING=65_536;
    private record Queued(Task task,CanvasChangeOrigins.Context context){}
    private static final class Chain {final ArrayDeque<Queued> tasks=new ArrayDeque<>();}
    private final ArrayDeque<Chain> roots=new ArrayDeque<>();private Chain active;private CanvasChangeOrigins.Context context;private int pending;private long suppressed;
    private CanvasChangeOrigins origins=new CanvasChangeOrigins();
    private Key provisional;private Set<UUID> provisionalRoots=Set.of();private boolean confirmed;
    public void origins(CanvasChangeOrigins value){if(active!=null||context!=null||pending!=0)throw new IllegalStateException("Cannot replace active causality");origins=Objects.requireNonNull(value);}
    public CanvasChangeOrigins.Trace capture(){return origins.capture(context);}
    public boolean hasContext(){return context!=null;}
    public Scope enter(CanvasChangeOrigins.Trace trace){var previous=context;context=origins.join(context,trace);return new Scope(previous);}
    public final class Scope implements AutoCloseable {private final CanvasChangeOrigins.Context previous;private boolean closed;private Scope(CanvasChangeOrigins.Context previous){this.previous=previous;}public void close(){if(!closed){closed=true;context=previous;}}}
    public int pending(){return pending;}
    public long suppressed(){return suppressed;}
    /** A fan-in may settle several independently watched branches in one output transaction. */
    public boolean visited(Key key){if(context==null)throw new IllegalStateException("No active change chain");return origins.contains(context,key);}
    /** Before capturing inputs, skip only work definitely consumed by the CURRENT chain. */
    public boolean suppresses(Key key){return context!=null&&origins.contains(context,key);}
    /** A queue task marks its own key before invoking adapters. That provisional
     * guard is not a past completion when resuming this task's saved progress. */
    public boolean suppresses(CanvasChangeOrigins.Trace trace,Key key){
        if(trace==null)return false;var restored=origins.join(null,trace);
        return restored.roots.stream().anyMatch(o->o.visited.contains(key)
                &&(!key.equals(provisional)||confirmed||!provisionalRoots.contains(o.id)));
    }
    public void mark(Collection<Key> keys){
        if(context==null)throw new IllegalStateException("No active change chain");origins.mark(context,keys);if(provisional!=null&&keys.contains(provisional))confirmed=true;
    }
    @FunctionalInterface public interface Commit<E extends Exception>{void run()throws E;}
    public interface UncertainCommit{}
    public static boolean uncertain(Throwable failure){return failure instanceof UncertainCommit||failure.getSuppressed().length>0||failure.getCause()!=null&&failure.getCause()!=failure&&uncertain(failure.getCause());}
    /** Reserve completions before writing effects. Only a demonstrably rolled-back
     * current commit releases its NEW marks; past successful steps remain consumed.
     * A crash or uncertain rollback keeps the reservation (fail closed). */
    public <E extends Exception> void commit(Collection<Key> keys,Commit<E> action)throws E{
        if(context==null||keys.isEmpty()){action.run();return;}
        var added=new LinkedHashMap<CanvasChangeOrigins.Origin,Set<Key>>();
        for(var origin:context.roots){var delta=new HashSet<>(keys);delta.removeAll(origin.visited);added.put(origin,delta);}
        boolean wasConfirmed=confirmed;
        try{mark(keys);action.run();}
        catch(Exception failure){
            if(!uncertain(failure))try{
                for(var entry:added.entrySet())origins.unmark(entry.getKey(),entry.getValue());confirmed=wasConfirmed;
            }catch(RuntimeException rollback){failure.addSuppressed(rollback);}
            throw failure;
        }
    }
    public void clear(){roots.clear();if(active!=null)active.tasks.clear();pending=0;}
    public void submit(List<Task> tasks){
        if(tasks.isEmpty())return;if(tasks.size()>MAX_PENDING-pending)throw new IllegalStateException("数值连锁待处理任务过多，已停止监听；请检查规则规模");
        var chain=active;if(chain==null){chain=new Chain();roots.add(chain);}var inherited=context==null?origins.fresh():context;for(var task:tasks)chain.tasks.add(new Queued(task,inherited));pending+=tasks.size();
    }
    public int drain(int budget){
        if(budget<1||active!=null||context!=null)throw new IllegalArgumentException("Invalid/reentrant chain budget");int steps=0;
        try{while(steps<budget&&!roots.isEmpty()){
            var chain=roots.peek();active=chain;
            while(steps<budget&&!chain.tasks.isEmpty()){
                var queued=chain.tasks.remove();var task=queued.task();context=queued.context();pending--;steps++;
                if(origins.contains(context,task.key())){suppressed++;continue;}
                provisional=task.key();provisionalRoots=context.roots.stream().map(o->o.id).collect(java.util.stream.Collectors.toUnmodifiableSet());confirmed=false;
                origins.mark(context,List.of(task.key()));
                // A false condition is not an executed effect; a later change can make it true.
                if(!task.action().getAsBoolean()&&!confirmed)origins.unmark(context,task.key());
                provisional=null;provisionalRoots=Set.of();
            }
            active=null;context=null;if(chain.tasks.isEmpty())roots.remove(chain);
        }}finally{active=null;context=null;provisional=null;provisionalRoots=Set.of();confirmed=false;}return steps;
    }
}
