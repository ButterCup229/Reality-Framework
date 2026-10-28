package com.reality.neoforge.compat.sodium;

import com.reality.common.diagnostics.PipelineMetrics;
import java.util.Map;
import java.util.WeakHashMap;

/** Optional metadata only; never owns a task, result or GPU object. */
public final class SodiumPeekWorkMetric {
    private static final Map<Object,Long> queued=new WeakHashMap<>();
    private SodiumPeekWorkMetric() {}
    public static synchronized void queued(Object task){if(PipelineMetrics.ENABLED)queued.put(task,System.nanoTime());}
    public static synchronized void discard(Object task){if(PipelineMetrics.ENABLED)queued.remove(task);}
    public static synchronized PipelineMetrics.Scope begin(Object task){
        Long time=queued.remove(task);
        if(time==null)return PipelineMetrics.begin(PipelineMetrics.Stage.MODEL_COMPILE).units(1);
        PipelineMetrics.waiting(PipelineMetrics.Stage.PEEK_WORKER_WAIT,System.nanoTime()-time);
        return PipelineMetrics.begin(PipelineMetrics.Stage.PEEK_MODEL_BUILD).units(1);
    }
}
