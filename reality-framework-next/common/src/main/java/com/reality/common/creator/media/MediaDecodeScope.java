package com.reality.common.creator.media;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;

/** Cancels only this playback's queued decode jobs; running native decoders are not interrupted. */
public final class MediaDecodeScope implements AutoCloseable {
    private final ThreadPoolExecutor executor;
    private final Set<FutureTask<Void>> tasks=new HashSet<>();
    private volatile boolean closed;
    public MediaDecodeScope(ThreadPoolExecutor executor){this.executor=executor;}
    public boolean closed(){return closed;}
    public synchronized void execute(Runnable work){
        if(closed)throw new RejectedExecutionException("Media decode owner is closed");
        var task=new FutureTask<Void>(()->{if(!closed)work.run();return null;}){
            @Override protected void done(){synchronized(MediaDecodeScope.this){tasks.remove(this);}}
        };
        tasks.add(task);
        try{executor.execute(task);}catch(RejectedExecutionException error){tasks.remove(task);task.cancel(false);throw error;}
    }
    @Override public synchronized void close(){
        if(closed)return;closed=true;
        for(var task:List.copyOf(tasks)){task.cancel(false);executor.remove(task);}
        tasks.clear();
    }
}
