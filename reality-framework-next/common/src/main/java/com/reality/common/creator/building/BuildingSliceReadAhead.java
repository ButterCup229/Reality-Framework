package com.reality.common.creator.building;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** One manifest-map's bounded file lookahead. Workers only return file text;
 * the owner validates/installs slices and observes failures in reference order. */
final class BuildingSliceReadAhead implements AutoCloseable {
    static final int MAX_CHARS=256*1024;
    private static final int WINDOW=8;
    @FunctionalInterface interface Read {String load(String reference)throws IOException;}
    private final Iterator<String> references;
    private final Set<String> validated;
    private final Read reader;
    private final ExecutorService executor;
    private final Map<String,Future<String>> pending=new LinkedHashMap<>();
    BuildingSliceReadAhead(Collection<String> references,Set<String> validated,Read reader){
        this.references=references.iterator();this.validated=validated;this.reader=reader;
        executor=references.size()<64?null:Executors.newFixedThreadPool(2,task->{
            var thread=new Thread(task,"Reality-building-read");thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY-1);return thread;
        });
    }
    /** Null retains the streaming path for small catalogs and oversized files. */
    String take(String reference)throws IOException{
        BuildingSceneStore.checkLoadingInterrupted();if(executor==null)return null;
        while(pending.size()<WINDOW&&references.hasNext()){
            String next=references.next();
            if(!validated.contains(next)&&!pending.containsKey(next))pending.put(next,executor.submit(()->reader.load(next)));
        }
        var result=pending.remove(reference);if(result==null)return null;
        try{return result.get();}
        catch(InterruptedException error){Thread.currentThread().interrupt();throw new InterruptedIOException("Building read interrupted");}
        catch(ExecutionException error){
            var cause=error.getCause();if(cause instanceof IOException io)throw io;
            if(cause instanceof RuntimeException runtime)throw runtime;if(cause instanceof Error fatal)throw fatal;
            throw new IOException(cause);
        }
    }
    @Override public void close(){
        if(executor==null)return;
        pending.values().forEach(job->job.cancel(true));pending.clear();executor.shutdownNow();
        // Only the loading worker joins; the server cancels its Loading handle
        // without waiting. No short-lived readers survive a completed load.
        executor.close();
    }
}
