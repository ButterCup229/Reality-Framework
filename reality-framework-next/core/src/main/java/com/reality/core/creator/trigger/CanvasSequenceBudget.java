package com.reality.core.creator.trigger;

import com.reality.core.event.EventType;
import java.util.*;

/** One authored trigger's credit, shared by its downstream branches, not by their outputs. */
public record CanvasSequenceBudget(UUID id, CanvasTimeBudgetBinding binding) {
    public CanvasSequenceBudget {
        Objects.requireNonNull(id); Objects.requireNonNull(binding);
        if (!binding.enabled()) throw new IllegalArgumentException("连续步骤的计时储量必须启用");
    }
    @Override public String toString(){return "CanvasSequenceBudget[id="+id+", binding="+binding.privateDefinition()+"]";}
    public void validate(CanvasEventSequence.Stage stage, Set<EventType> supported) {
        if (stage.input() == null || !supported.containsAll(stage.input().events())
                || stage.source() != null || stage.actionInterval() != null)
            throw new IllegalArgumentException("本步骤的计时储量需要实际动作，不与该卡的另一周期或范围跨越输入混用");
    }
    /** Clock identity depends on this card only. Adding a downstream output must not
     * create a second account or refill an already spent account. This is never executed. */
    public CanvasEventProgram clockProgram(UUID owner, CanvasEventCombination input) {
        return new CanvasEventProgram(owner,input.events().getFirst(),
                List.of(new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),null,true)),
                id,null,input);
    }
    public static List<CanvasSequenceBudget> of(CanvasEventProgram program) {
        return program.sequence()==null?List.of():program.sequence().stages().stream()
                .map(CanvasEventSequence.Stage::budget).filter(Objects::nonNull).toList();
    }
}
