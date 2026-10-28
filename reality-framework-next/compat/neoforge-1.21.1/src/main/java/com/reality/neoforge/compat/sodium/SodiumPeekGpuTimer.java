package com.reality.neoforge.compat.sodium;

import com.reality.common.diagnostics.PipelineMetrics;
import java.util.ArrayDeque;
import org.lwjgl.opengl.*;

/** Sparse asynchronous GPU samples. Never waits for a result or adds glFinish/fences. */
final class SodiumPeekGpuTimer implements AutoCloseable {
    private static long samples,totalNanos,maxNanos,skipped;
    private final ArrayDeque<Integer> pending=new ArrayDeque<>();
    private long next;
    private int active;
    boolean begin(){
        if(!PipelineMetrics.ENABLED)return false;
        poll();long now=System.nanoTime();if(now<next)return false;next=now+200_000_000L;
        if(pending.size()>=4||GL15.glGetQueryi(GL33.GL_TIME_ELAPSED,GL15.GL_CURRENT_QUERY)!=0){skipped++;return false;}
        active=GL15.glGenQueries();GL15.glBeginQuery(GL33.GL_TIME_ELAPSED,active);return true;
    }
    void end(){GL15.glEndQuery(GL33.GL_TIME_ELAPSED);pending.addLast(active);active=0;}
    private void poll(){
        if(pending.isEmpty()||GL15.glGetQueryObjecti(pending.getFirst(),GL15.GL_QUERY_RESULT_AVAILABLE)==0)return;
        int id=pending.removeFirst();long nanos=GL33.glGetQueryObjectui64(id,GL15.GL_QUERY_RESULT);GL15.glDeleteQueries(id);
        samples++;totalNanos+=nanos;maxNanos=Math.max(maxNanos,nanos);
    }
    static Object snapshot(){return new Stats(samples,totalNanos,maxNanos,skipped);}
    private record Stats(long samples,long totalNanos,long maxNanos,long skipped){}
    @Override public void close(){
        if(active!=0){GL15.glEndQuery(GL33.GL_TIME_ELAPSED);GL15.glDeleteQueries(active);active=0;}
        while(!pending.isEmpty()){poll();if(!pending.isEmpty())GL15.glDeleteQueries(pending.removeFirst());}
    }
}
