package com.reality.neoforge.client.peek;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/** Never waits for the GPU. Unknown, stale, or outstanding visibility is treated conservatively. */
public final class PeekOcclusion implements AutoCloseable {
    private final int[] queries=new int[2];
    private final long[] epochs={-1,-1};
    private final long[] sequences=new long[2];
    private long nextSequence, lastSequence, resultEpoch=-1;
    private boolean visible=true;
    public boolean test(long epoch,Runnable aperture){
        if(resultEpoch!=epoch){visible=true;resultEpoch=epoch;lastSequence=0;}
        for(int i=0;i<queries.length;i++){
            if(queries[i]==0)queries[i]=GL15.glGenQueries();
            if(epochs[i]>=0 && GL15.glGetQueryObjecti(queries[i],GL15.GL_QUERY_RESULT_AVAILABLE)!=0){
                if(epochs[i]==epoch && sequences[i]>lastSequence){
                    visible=GL15.glGetQueryObjecti(queries[i],GL15.GL_QUERY_RESULT)!=0;
                    lastSequence=sequences[i];
                }
                epochs[i]=-1;
            }
        }
        for(int i=0;i<queries.length;i++)if(epochs[i]<0){
            GL15.glBeginQuery(GL33.GL_ANY_SAMPLES_PASSED,queries[i]);
            try{aperture.run();}finally{GL15.glEndQuery(GL33.GL_ANY_SAMPLES_PASSED);}
            epochs[i]=epoch;sequences[i]=++nextSequence;
            break;
        }
        return visible;
    }
    @Override public void close(){
        for(int i=0;i<queries.length;i++){if(queries[i]!=0)GL15.glDeleteQueries(queries[i]);queries[i]=0;epochs[i]=-1;}
        visible=true;resultEpoch=-1;nextSequence=0;lastSequence=0;
    }
}
