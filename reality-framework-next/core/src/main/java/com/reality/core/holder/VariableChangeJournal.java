package com.reality.core.holder;

import com.reality.core.id.VariableId;
import java.util.*;
import java.util.function.Consumer;

/** Thread-confined notifications, not a second variable store. Only committed effective changes escape. */
public final class VariableChangeJournal {
    public record Key(HolderType type,String holder,VariableId variable) {
        public Key { Objects.requireNonNull(type);Objects.requireNonNull(holder);Objects.requireNonNull(variable); }
    }
    public record Change(Key key,Double before,Double after) {
        public Change { Objects.requireNonNull(key);if(before!=null&&!Double.isFinite(before)||after!=null&&!Double.isFinite(after))throw new IllegalArgumentException("Nonfinite change"); }
    }
    private static final ThreadLocal<Consumer<List<Change>>> LISTENER=new ThreadLocal<>();
    private static final ThreadLocal<Batch> CURRENT=new ThreadLocal<>();
    private static final Batch IDLE=new Batch(false);
    private VariableChangeJournal(){}
    public static boolean active(){return LISTENER.get()!=null;}
    /** Install/remove on the owning server thread. Loading a world is not a gameplay event. */
    public static void listen(Consumer<List<Change>> listener){if(listener==null)LISTENER.remove();else LISTENER.set(listener);}
    public static Double value(OptionalDouble value){return value.isPresent()?value.getAsDouble():null;}
    private static boolean same(Double a,Double b){return a==null?b==null:b!=null&&a.doubleValue()==b.doubleValue();}
    public static void record(HolderType type,String holder,VariableId variable,Double before,Double after){
        if(!active()||same(before,after))return;
        var change=new Change(new Key(type,holder,variable),before,after);var batch=CURRENT.get();
        if(batch==null)LISTENER.get().accept(List.of(change));else batch.add(change);
    }
    public static void modifiers(HolderType type,String holder,Map<VariableId,Double> base,List<TemporaryModifier> before,List<TemporaryModifier> after,long beforeTime,long afterTime){
        if(!active())return;var ids=new LinkedHashSet<VariableId>();
        before.forEach(m->ids.add(VariableId.parse(m.variable())));after.forEach(m->ids.add(VariableId.parse(m.variable())));
        try(var batch=batch()){for(var id:ids){var raw=base.get(id);if(raw!=null)record(type,holder,id,TemporaryModifier.value(before,id,raw,beforeTime),TemporaryModifier.value(after,id,raw,afterTime));}batch.commit();}
    }
    public static Batch batch(){return active()?new Batch(true):IDLE;}
    public static final class Batch implements AutoCloseable {
        private final boolean tracking;private final Batch parent;private final Map<Key,Change> changes=new LinkedHashMap<>();private boolean committed,closed;
        private Batch(boolean tracking){this.tracking=tracking;parent=tracking?CURRENT.get():null;if(tracking)CURRENT.set(this);}
        private void add(Change change){var old=changes.get(change.key());changes.put(change.key(),new Change(change.key(),old==null?change.before():old.before(),change.after()));}
        public void commit(){if(!tracking)return;if(closed)throw new IllegalStateException("Closed batch");committed=true;}
        @Override public void close(){if(!tracking||closed)return;closed=true;if(CURRENT.get()!=this)throw new IllegalStateException("Unbalanced variable transaction");if(parent==null)CURRENT.remove();else CURRENT.set(parent);
            if(!committed)return;var result=changes.values().stream().filter(c->!same(c.before(),c.after())).toList();
            if(parent!=null)result.forEach(parent::add);else if(!result.isEmpty()&&active())LISTENER.get().accept(result);
        }
    }
}
