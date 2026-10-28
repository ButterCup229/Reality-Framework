package com.reality.core.creator.script;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import java.util.Objects;

/** Pure, ready event output. Code calls are proposals for the trusted platform, never
 * executable during an appearance query or an ordinary effects-only planning call. */
public record CanvasScriptOutput(CanvasEventProgram program,CanvasEventProgram.Evaluation evaluation,StudioDataInput.Context context){
    public CanvasScriptOutput{Objects.requireNonNull(program);Objects.requireNonNull(evaluation);Objects.requireNonNull(context);}
}
