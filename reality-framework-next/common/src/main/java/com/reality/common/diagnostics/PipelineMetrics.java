package com.reality.common.diagnostics;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

/**
 * Opt-in aggregate stage measurements, never per-block tracing. No paths, player IDs,
 * stacks, disk writes or executors. Nested stage spans are inclusive: do not sum them.
 * Allocation is bytes allocated by the executing thread, NOT live/retained memory.
 */
public final class PipelineMetrics {
    public enum Stage {
        CACHE_READ, CACHE_WRITE, BLOB_ENCODE, BLOB_DECODE, CONTENT_HASH, LAYER_COMPILE,
        CLIENT_COMPOSE, STATE_RESOLVE, STRUCTURE_APPLY, LIGHT_PROCESS, REFRESH_DISPATCH,
        CACHE_WORKER_WAIT, CACHE_WORKER_TASK, MODEL_COMPILE, SODIUM_UPLOAD,
        PEEK_CAPTURE, PEEK_CLONE, PEEK_WORKER_WAIT, PEEK_MODEL_BUILD, PEEK_UPLOAD, PEEK_DRAW,
        STRUCTURE_DIFF, HEIGHTMAP_UPDATE, SKY_SOURCE_UPDATE, LIGHT_PROPAGATION
    }
    public enum Role { CLIENT_MAIN, SERVER_MAIN, CACHE_WORKER, SERVER_WORKER, RENDER_WORKER, OTHER }
    public record Row(Stage stage, Role role, long calls, long wallNanos, long maxWallNanos,
                      long cpuSamples, long cpuNanos, long allocationSamples, long allocatedBytes,
                      long units, long bytes) {}
    public interface Probe {
        long wall();
        long cpu();
        long allocated();
    }
    private static final class Counter {
        final LongAdder calls=new LongAdder(),wall=new LongAdder(),cpuSamples=new LongAdder(),cpu=new LongAdder(),
                allocationSamples=new LongAdder(),allocated=new LongAdder(),units=new LongAdder(),bytes=new LongAdder();
        final LongAccumulator max=new LongAccumulator(Long::max,0);
    }
    /** Isolated recorder also used by contract tests. Cardinality is fixed by two enums. */
    public static final class Recorder {
        private final Counter[][] counters=new Counter[Stage.values().length][Role.values().length];
        public Recorder(){for(var row:counters)for(int i=0;i<row.length;i++)row[i]=new Counter();}
        public void record(Stage stage,Role role,long wall,long cpu,long allocated,long units,long bytes){
            var c=counters[stage.ordinal()][role.ordinal()];
            synchronized(c){
            c.calls.increment();c.wall.add(Math.max(0,wall));c.max.accumulate(Math.max(0,wall));
            if(cpu>=0){c.cpuSamples.increment();c.cpu.add(cpu);}
            if(allocated>=0){c.allocationSamples.increment();c.allocated.add(allocated);}
            c.units.add(Math.max(0,units));c.bytes.add(Math.max(0,bytes));
            }
        }
        public List<Row> snapshot(){
            var rows=new ArrayList<Row>();
            for(var stage:Stage.values())for(var role:Role.values()){
                var c=counters[stage.ordinal()][role.ordinal()];
                synchronized(c){long calls=c.calls.sum();
                if(calls>0)rows.add(new Row(stage,role,calls,c.wall.sum(),c.max.get(),c.cpuSamples.sum(),
                        c.cpu.sum(),c.allocationSamples.sum(),c.allocated.sum(),c.units.sum(),c.bytes.sum()));
                }
            }
            return List.copyOf(rows);
        }
    }
    public static final class Scope implements AutoCloseable {
        private static final Scope NONE=new Scope();
        private final Recorder recorder;
        private final Probe probe;
        private final Stage stage;
        private final Role role;
        private final long wall,cpu,allocated,thread;
        private long units,bytes;
        private boolean closed;
        private Scope(){recorder=null;probe=null;stage=null;role=null;wall=cpu=allocated=thread=0;}
        public Scope(Recorder recorder,Probe probe,Stage stage,Role role){
            this.recorder=recorder;this.probe=probe;this.stage=stage;this.role=role;
            thread=Thread.currentThread().threadId();wall=probe.wall();cpu=probe.cpu();allocated=probe.allocated();
        }
        public Scope units(long value){if(recorder!=null)units+=Math.max(0,value);return this;}
        public Scope bytes(long value){if(recorder!=null)bytes+=Math.max(0,value);return this;}
        @Override public void close(){
            if(recorder==null||closed)return;closed=true;
            boolean same=thread==Thread.currentThread().threadId();
            long endCpu=same?probe.cpu():-1,endAllocation=same?probe.allocated():-1;
            recorder.record(stage,role,probe.wall()-wall,
                    cpu>=0&&endCpu>=cpu?endCpu-cpu:-1,
                    allocated>=0&&endAllocation>=allocated?endAllocation-allocated:-1,units,bytes);
        }
    }
    public static final boolean ENABLED=Boolean.getBoolean("reality.pipelineMetrics");
    private static final Recorder TOTALS=ENABLED?new Recorder():null;
    // Lazy holder: no MXBean lookup or enablement on ordinary launches.
    private static final class SystemProbe implements Probe {
        static final SystemProbe INSTANCE=new SystemProbe();
        final java.lang.management.ThreadMXBean bean=ManagementFactory.getThreadMXBean();
        final com.sun.management.ThreadMXBean allocatedBean=bean instanceof com.sun.management.ThreadMXBean b?b:null;
        public long wall(){return System.nanoTime();}
        public long cpu(){return bean.isCurrentThreadCpuTimeSupported()&&bean.isThreadCpuTimeEnabled()?bean.getCurrentThreadCpuTime():-1;}
        public long allocated(){return allocatedBean!=null&&allocatedBean.isThreadAllocatedMemorySupported()
                &&allocatedBean.isThreadAllocatedMemoryEnabled()?allocatedBean.getThreadAllocatedBytes(Thread.currentThread().threadId()):-1;}
    }
    private PipelineMetrics(){}
    private static Role role(){
        String name=Thread.currentThread().getName();
        if(name.equals("Render thread"))return Role.CLIENT_MAIN;
        if(name.equals("Server thread"))return Role.SERVER_MAIN;
        if(name.equals("Reality-building-cache-disk")||name.equals("Reality-building-cache-decode")||name.startsWith("Reality-building-compose-"))return Role.CACHE_WORKER;
        if(name.equals("Reality-building-cache-encode"))return Role.SERVER_WORKER;
        if(name.startsWith("Worker-")||name.startsWith("rend_chk_")||name.startsWith("Chunk Render Task Executor #")||name.equals("Section Renderer"))return Role.RENDER_WORKER;
        return Role.OTHER;
    }
    public static Scope begin(Stage stage){
        return ENABLED?new Scope(TOTALS,SystemProbe.INSTANCE,stage,role()):Scope.NONE;
    }
    public static void waiting(Stage stage,long nanos){
        if(ENABLED)TOTALS.record(stage,role(),nanos,-1,-1,1,0);
    }
    /** Same Runnable when disabled. Measures only admitted work that actually starts. */
    public static Runnable queued(Runnable action){
        if(!ENABLED)return action;
        long queued=System.nanoTime();
        return ()->{
            TOTALS.record(Stage.CACHE_WORKER_WAIT,role(),System.nanoTime()-queued,-1,-1,1,0);
            try(var ignored=begin(Stage.CACHE_WORKER_TASK)){action.run();}
        };
    }
    public static List<Row> snapshot(){return ENABLED?TOTALS.snapshot():List.of();}
}
