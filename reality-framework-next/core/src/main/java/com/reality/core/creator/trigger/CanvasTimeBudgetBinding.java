package com.reality.core.creator.trigger;

import com.reality.core.id.VariableId;
import com.reality.core.event.EventType;
import java.util.Objects;
import java.util.Set;

/** Stable author reference for a trigger's single authoritative timing value. */
public record CanvasTimeBudgetBinding(boolean enabled, String id, String name, CanvasTimeBudget value, Boolean display) {
    public CanvasTimeBudgetBinding(boolean enabled,String id,String name,CanvasTimeBudget value){this(enabled,id,name,value,null);}
    /** Disclosure is explicit and defaults to private. Missing remains null for old content hashes. */
    public boolean playerVisible(){return enabled&&Boolean.TRUE.equals(display);}
    public CanvasTimeBudgetBinding privateDefinition(){return display==null?this:new CanvasTimeBudgetBinding(enabled,id,name,value);}
    public CanvasTimeBudgetBinding {
        VariableId.parse(id); Objects.requireNonNull(value);
        if(Boolean.TRUE.equals(display)&&id.length()>160)throw new IllegalArgumentException("可公开的储量 ID 最多 160 字符");
        if (name == null || name.isBlank() || name.length() > 80) throw new IllegalArgumentException("请填写计时数值名称（最多 80 字）");
    }
    public void validateEvent(CanvasEventProgram program, Set<EventType> events) {
        validateEvent(program,events,false);
    }
    public void validateEvent(CanvasEventProgram program,Set<EventType> events,boolean supportsDelay){
        validateEvent(program,events,supportsDelay,false);
    }
    /** Scripts are allowed only by adapters that settle debit and all proposals together. */
    public void validateEvent(CanvasEventProgram program,Set<EventType> events,boolean supportsDelay,boolean supportsScripts){
        if (!enabled) throw new IllegalArgumentException("停用的计时要求不应安装到运行事件");
        var actions = program.combination() == null ? java.util.List.of(program.event()) : program.combination().events();
        if (program.id() == null || !events.containsAll(actions) || program.schedule() != null || program.actionInterval() != null
                || program.delay() != null&&!supportsDelay || program.transition() != null || program.changeWatch() != null
                || !supportsScripts&&program.nodes().stream().anyMatch(n -> n.script() != null)
                || program.nodes().stream().filter(CanvasEventProgram.Node::trigger).count() != 1)
            throw new IllegalArgumentException("计时数值要求需要独立实际动作入口；可叠加范围内和每日时段，仅已接通的来源支持完成后延迟，不能同时使用另一周期、代码或功能出口");
    }
}
