package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Timer references belong to this physical definition, never the ordinary variable registry. */
public final class CanvasBudgetReferences {
    private CanvasBudgetReferences() {}
    /** Only new delayed timer references add a suffix; old no-timer task identities stay
     * unchanged. Disclosure and collection order never invalidate a paid wait. */
    public static String delayDependencies(CanvasEventProgram program,Collection<CanvasTimeBudgetBinding> bindings){
        if(program.delay()==null)return "";
        var needed=new TreeSet<String>();program.references().stream().filter(r->r.kind()==StudioDataInput.Kind.TIMER).forEach(r->needed.add(r.key()));
        program.nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).filter(CanvasEventProgram.Effect::timingValue).forEach(e->needed.add(e.variable()));
        if(needed.isEmpty())return "";
        var selected=new TreeMap<String,CanvasTimeBudgetBinding>();for(var binding:bindings)if(binding!=null&&needed.contains(binding.id()))selected.put(binding.id(),binding.privateDefinition());
        if(!selected.keySet().equals(needed))throw new IllegalArgumentException("延迟引用的计时储量绑定已缺失");
        return "|timerDependencies:"+selected;
    }
    public static void validate(VariableDomain domain, CanvasItemProgram canvas,
                                List<CanvasTimeBudgetBinding> bindings, List<CanvasEventProgram> programs) {
        var indexed = new HashMap<String, CanvasTimeBudgetBinding>();
        for (var binding : CanvasBudgetSources.bindings(programs,bindings)) {
            if (!binding.enabled() || indexed.putIfAbsent(binding.id(), binding) != null)
                throw new IllegalArgumentException("计时数值绑定必须启用且在同一对象内唯一");
        }
        if(canvas!=null)for (var ref : canvas.references()) check(domain, indexed, ref);
        for (var program : programs) {
            // Delayed reads/writes resolve only this exact source's existing clocks. The
            // platform must wait for its loaded registration, never initialize from a view.
            for (var ref : program.references()) check(domain, indexed, ref);
            for (var node : program.nodes()) {
                var effect = node.effect();
                if (effect != null && effect.timingValue())
                    check(domain, indexed, StudioDataInput.timer(effect.subject(), effect.variable()));
            }
        }
    }
    private static void check(VariableDomain domain, Map<String, CanvasTimeBudgetBinding> bindings,
                              StudioDataInput ref) {
        if (ref.kind() != StudioDataInput.Kind.TIMER) return;
        var binding = bindings.get(ref.key());
        if (binding == null) throw new IllegalArgumentException("计时数值未绑定到本对象：" + ref.key());
        var expected = binding.value().scope().equals("player") ? VariableDomain.PLAYER : domain;
        if (ref.source() != expected || expected != VariableDomain.PLAYER && ref.role() != null)
            throw new IllegalArgumentException("计时数值引用的分区或角色与绑定不符：" + ref.key());
    }
}
