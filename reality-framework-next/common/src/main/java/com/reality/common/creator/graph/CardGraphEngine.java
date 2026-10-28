package com.reality.common.creator.graph;

import com.reality.core.creator.graph.CardGraph;
import com.reality.core.creator.graph.CardGraph.*;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.variable.VariableDomain;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import java.util.function.Function;

/** Plan from a snapshot first. A missing required effect target fails before any write. */
public final class CardGraphEngine {
    public record Write(VariableHolder holder, VariableId variable, Double before, double after) {}
    private record Key(VariableHolder holder,VariableId variable) {}
    public List<Write> plan(CardGraph graph, Map<Subject,VariableHolder> holders,
                            Function<VariableId,Optional<VariableDefinition>> definitions) {
        return plan(graph,holders,definitions,null);
    }
    public List<Write> plan(CardGraph graph,Map<Subject,VariableHolder> holders,
                            Function<VariableId,Optional<VariableDefinition>> definitions,StudioDataInput.Context nativeContext){
        graph.validate(definitions);
        Map<Subject,Map<VariableId,Double>> snapshot=new EnumMap<>(Subject.class);
        holders.forEach((subject,holder)->snapshot.put(subject,holder.snapshot()));
        Map<Subject,Map<VariableId,Double>> effective=new EnumMap<>(Subject.class);
        holders.forEach((subject,holder)->effective.put(subject,holder.effectiveSnapshot()));
        Map<String,OptionalDouble> natives=new HashMap<>();
        if(nativeContext!=null)for(var node:graph.nodes())for(var input:node.inputReferences())if(input.kind()==StudioDataInput.Kind.BUILTIN)
            natives.putIfAbsent(input.source()+":"+input.key(),input.read(nativeContext));
        var context=new StudioDataInput.Context(){
            private Subject subject(VariableDomain source){return Arrays.stream(Subject.values()).filter(s->s.domain==source).findFirst().orElse(null);}
            public boolean available(VariableDomain source){return holders.containsKey(subject(source))||nativeContext!=null&&nativeContext.available(source);}
            public OptionalDouble variable(VariableDomain source,VariableId id){var v=effective.getOrDefault(subject(source),Map.of()).get(id);return v==null?OptionalDouble.empty():OptionalDouble.of(v);}
            public OptionalDouble builtin(VariableDomain source,String key){return natives.getOrDefault(source+":"+key,OptionalDouble.empty());}
        };
        Map<UUID,Boolean> active=new HashMap<>(); Map<Key,Write> writes=new LinkedHashMap<>();
        for(Node n:graph.ordered()) {
            List<Boolean> inputs=graph.edges().stream().filter(e->e.to().equals(n.id())).map(e->active.getOrDefault(e.from(),false)).toList();
            boolean on=n.kind()==Kind.TRIGGER || (!inputs.isEmpty() && (n.kind()==Kind.ANY ? inputs.stream().anyMatch(Boolean::booleanValue) : inputs.stream().allMatch(Boolean::booleanValue)));
            if(on && n.kind()==Kind.COMPARE) {
                var a=n.leftInput().read(context);var b=n.rightInput().read(context);
                on=a.isPresent()&&b.isPresent()&&n.operator().test(a.getAsDouble(),b.getAsDouble());
            }
            if(on && (n.kind()==Kind.HAS || n.kind()==Kind.NOT_HAS)) {
                // Missing context is not the same as a present player without a variable.
                var input=n.leftInput();boolean exists=input.read(context).isPresent();
                on=context.available(input.source()) && (n.kind()==Kind.HAS?exists:!exists);
            }
            active.put(n.id(),on);
            if(on && (n.kind()==Kind.ADD||n.kind()==Kind.SET||n.kind()==Kind.GRANT)) {
                VariableId id=VariableId.parse(n.variable());
                VariableHolder holder=holders.get(n.subject());
                Double initial=snapshot.getOrDefault(n.subject(),Map.of()).get(id);
                if(holder==null) throw new IllegalArgumentException("本事件缺少目标："+n.subject().label);
                VariableDefinition definition=definitions.apply(id).orElseThrow();
                definition.domain().require(holder.type());
                Key key=new Key(holder,id);
                if(n.kind()==Kind.GRANT && (initial!=null||writes.containsKey(key))) continue;
                if(initial==null && !writes.containsKey(key) && n.kind()!=Kind.GRANT)
                    throw new IllegalArgumentException(n.subject().label+"尚未赋予该数值："+id);
                double current=writes.containsKey(key)?writes.get(key).after:initial==null?definition.defaultValue():initial;
                double number=n.kind()==Kind.GRANT?0:n.rightInput().read(context).orElseThrow(()->new IllegalArgumentException("效果输入不可用：缺失数值 / 非法计算"));
                if(n.kind()==Kind.ADD&&!Double.isFinite(current+number))throw new IllegalArgumentException("加减结果溢出，整图未执行");
                double after=n.kind()==Kind.GRANT?definition.defaultValue():n.kind()==Kind.ADD?definition.add(current,number):definition.set(number);
                writes.put(key,new Write(holder,id,initial,after));
            }
        }
        return List.copyOf(writes.values());
    }
    public void apply(List<Write> writes) {
        List<Write> applied=new ArrayList<>();
        try { for(Write write:writes) { applied.add(write); write.holder.set(write.variable,write.after); } }
        catch(RuntimeException failure) {
            Collections.reverse(applied);
            for(Write write:applied) try {
                if(write.before==null) write.holder.removeExplicit(write.variable); else write.holder.set(write.variable,write.before);
            } catch(RuntimeException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }
}
