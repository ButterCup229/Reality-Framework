package com.reality.common.diagnostics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.diagnostics.PipelineMetrics.*;

class PipelineMetricsTest {
    @Test void compositionThreadsKeepTheirOwnBackgroundAttribution()throws Exception{
        var method=PipelineMetrics.class.getDeclaredMethod("role");method.setAccessible(true);
        var thread=Thread.currentThread();String previous=thread.getName();
        try{
            for(String name:java.util.List.of("Reality-building-compose-1","Reality-building-compose-2","Reality-building-cache-disk")){
                thread.setName(name);assertEquals(Role.CACHE_WORKER,method.invoke(null));
            }
            thread.setName("Reality-building-cache-encode");assertEquals(Role.SERVER_WORKER,method.invoke(null));
            thread.setName("unrelated-worker");assertEquals(Role.OTHER,method.invoke(null));
        }finally{thread.setName(previous);}
    }
    static final class Clock implements Probe {
        long wall,cpu,bytes;
        public long wall(){return wall;}
        public long cpu(){return cpu;}
        public long allocated(){return bytes;}
    }
    @Test void exactDeltaAndIdempotentClose(){
        var r=new Recorder();var p=new Clock();
        var s=new Scope(r,p,Stage.BLOB_DECODE,Role.CACHE_WORKER).units(3).bytes(50);
        p.wall=500;p.cpu=100;p.bytes=4096;s.close();s.close();
        var row=r.snapshot().getFirst();
        assertEquals(1,row.calls());assertEquals(500,row.wallNanos());assertEquals(100,row.cpuNanos());
        assertEquals(4096,row.allocatedBytes());assertEquals(3,row.units());assertEquals(50,row.bytes());
    }
    @Test void unsupportedAndQueueWaitAreMissingNotZero(){
        var r=new Recorder();var p=new Clock();p.cpu=p.bytes=-1;
        try(var ignored=new Scope(r,p,Stage.BLOB_DECODE,Role.CACHE_WORKER)){p.wall=50;}
        r.record(Stage.CACHE_WORKER_WAIT,Role.CACHE_WORKER,100,-1,-1,1,0);
        for(var row:r.snapshot()){assertEquals(0,row.cpuSamples());assertEquals(0,row.allocationSamples());}
    }
    @Test void exceptionsKeepOriginalAndCloseSpan(){
        var r=new Recorder();var p=new Clock();var error=new IllegalArgumentException("original");
        var actual=assertThrows(IllegalArgumentException.class,()->{
            try(var ignored=new Scope(r,p,Stage.BLOB_DECODE,Role.OTHER)){p.wall=42;throw error;}
        });
        assertSame(error,actual);assertEquals(42,r.snapshot().getFirst().wallNanos());
    }
    @Test void nestingInclusiveAndRolesSeparate(){
        var r=new Recorder();var p=new Clock();
        try(var a=new Scope(r,p,Stage.CLIENT_COMPOSE,Role.CACHE_WORKER)){
            p.wall=10;try(var b=new Scope(r,p,Stage.BLOB_ENCODE,Role.CACHE_WORKER)){p.wall=30;}
            p.wall=50;
        }
        r.record(Stage.CLIENT_COMPOSE,Role.SERVER_MAIN,5,3,1,1,0);
        assertEquals(3,r.snapshot().size());
        assertEquals(75,r.snapshot().stream().mapToLong(Row::wallNanos).sum());
    }
    @Test void crossThreadCpuNotAttributed()throws Exception{
        var r=new Recorder();var p=new Clock();var s=new Scope(r,p,Stage.CONTENT_HASH,Role.OTHER);
        p.wall=10;var t=new Thread(s::close);t.start();t.join();
        assertEquals(0,r.snapshot().getFirst().cpuSamples());
    }
    @Test void concurrentAggregationIsBounded()throws Exception{
        var r=new Recorder();var workers=new java.util.ArrayList<Thread>();
        for(int i=0;i<4;i++){var t=new Thread(()->{for(int j=0;j<1000;j++)r.record(Stage.CONTENT_HASH,Role.OTHER,2,1,8,1,64);});workers.add(t);t.start();}
        for(var t:workers)t.join();
        assertEquals(1,r.snapshot().size());var row=r.snapshot().getFirst();
        assertEquals(4000,row.calls());assertEquals(8000,row.wallNanos());assertEquals(2,row.maxWallNanos());
    }
    @Test void disabledQueueKeepsIdentity(){
        assertFalse(ENABLED);Runnable r=()->{};assertSame(r,queued(r));assertTrue(snapshot().isEmpty());
    }
}
