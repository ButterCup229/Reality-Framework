import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Async, bounded admission; one worker generation and one in-flight request. No game state access. */
public final class PersistentScriptService implements AutoCloseable {
    public record Result(long requestId,long generation,String outcome,JsonObject response,long totalMillis,long executionMillis,long workerPid){}
    public record Snapshot(long generation,int pending,boolean active,boolean closed,String broken,long workerPid,boolean childAlive){}
    public record ExitRecord(long generation,long pid,int exitCode,String reason,String malformedFrame,WindowsJob.Snapshot memory){}
    private record Request(long id,JsonObject payload,Duration deadline,long admitted,CompletableFuture<Result> future){}
    private record Frame(JsonObject json,String error){}
    private static final int INPUT_LIMIT=131072,OUTPUT_LIMIT=131072;
    private final Object lock=new Object();
    private final Path root;
    private final String workerClass;
    private final int maxOutstanding;
    private final long processMemoryLimit,jobMemoryLimit;
    private final ArrayDeque<Request> pending=new ArrayDeque<>();
    private final List<State> generations=new ArrayList<>();
    private final ArrayDeque<Long> recentPids=new ArrayDeque<>();
    private final ScheduledThreadPoolExecutor watchdog=createWatchdog();
    private final Thread dispatcher;
    private Request active;
    private State worker;
    private boolean closed;
    private String broken;
    private long sequence,generation;
    private volatile WindowsJob.Snapshot lastMemorySnapshot;
    private volatile ExitRecord lastExit;

    private static ScheduledThreadPoolExecutor createWatchdog(){var timer=new ScheduledThreadPoolExecutor(1,r->new Thread(r,"probe-script-watchdog"));timer.setRemoveOnCancelPolicy(true);timer.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);return timer;}

    public PersistentScriptService(Path root,int maxQueued){this(root,maxQueued,"PersistentProbeWorker");}
    PersistentScriptService(Path root,int maxQueued,String workerClass){this(root,maxQueued,workerClass,WindowsJob.DEFAULT_BYTES,WindowsJob.DEFAULT_BYTES);}
    PersistentScriptService(Path root,int maxQueued,String workerClass,long processMemoryLimit,long jobMemoryLimit){
        if(maxQueued<0||maxQueued>32)throw new IllegalArgumentException("Queue limit 0-32");
        if(!Set.of("PersistentProbeWorker","ProtocolFaultWorker","NativeMemoryWorker").contains(workerClass))throw new IllegalArgumentException("Unknown probe worker");
        this.root=root.toAbsolutePath().normalize();this.workerClass=workerClass;maxOutstanding=maxQueued+1;this.processMemoryLimit=processMemoryLimit;this.jobMemoryLimit=jobMemoryLimit;
        dispatcher=new Thread(this::dispatch,"probe-script-dispatcher");dispatcher.start();
    }
    public CompletableFuture<Result> submit(JsonObject payload,Duration deadline){
        try {
            JsonObject copy=payload.deepCopy();ProbeController.validateRequest(copy);
            if(deadline.isNegative()||deadline.isZero()||deadline.compareTo(Duration.ofSeconds(5))>0)throw new IllegalArgumentException("Runtime deadline must be 1ns-5s");
            if(copy.toString().getBytes(StandardCharsets.UTF_8).length>INPUT_LIMIT-256)throw new IllegalArgumentException("INPUT_LIMIT");
            synchronized(lock){
                if(closed)return CompletableFuture.failedFuture(new RejectedExecutionException("SERVICE_CLOSED"));
                if(worker!=null&&worker.failure.get()!=null)broken=worker.failure.get();
                if(broken!=null)return CompletableFuture.failedFuture(new RejectedExecutionException("WORKER_BROKEN: explicit restart required: "+broken));
                if(pending.size()+(active==null?0:1)>=maxOutstanding)return CompletableFuture.failedFuture(new RejectedExecutionException("QUEUE_FULL"));
                var future=new CompletableFuture<Result>();pending.add(new Request(++sequence,copy,deadline,System.nanoTime(),future));lock.notifyAll();return future;
            }
        }catch(RuntimeException error){return CompletableFuture.failedFuture(error);}
    }
    /** Do not replay old requests. This only allows a subsequent new submit to start a fresh generation. */
    public void restart(){
        State failed;
        synchronized(lock){if(closed)throw new IllegalStateException("SERVICE_CLOSED");if(active!=null||!pending.isEmpty())throw new IllegalStateException("SERVICE_BUSY");if(worker!=null&&worker.failure.get()==null)throw new IllegalStateException("WORKER_HEALTHY");failed=worker;worker=null;broken="RESTARTING";}
        if(failed!=null)failed.stop();
        synchronized(lock){if(closed)throw new IllegalStateException("SERVICE_CLOSED");if(generations.stream().anyMatch(s->s.process.isAlive()||s.stdout.isAlive()||s.stderr.isAlive()))throw new IllegalStateException("WORKER_CLEANUP_INCOMPLETE");broken=null;}
    }
    public Snapshot snapshot(){synchronized(lock){return new Snapshot(generation,pending.size(),active!=null,closed,broken!=null?broken:worker==null?null:worker.failure.get(),worker==null?0:worker.process.pid(),worker!=null&&worker.process.isAlive());}}
    /** Bounded diagnostics: at most the latest 64 process IDs, not an unbounded lifecycle log. */
    public List<Long> childPids(){synchronized(lock){return List.copyOf(recentPids);}}
    public boolean backgroundThreadsAlive(){synchronized(lock){return dispatcher.isAlive()||!watchdog.isTerminated()||generations.stream().anyMatch(s->s.stdout.isAlive()||s.stderr.isAlive());}}
    public WindowsJob.Snapshot memorySnapshot()throws IOException {State state;synchronized(lock){state=worker;}if(state!=null&&!state.jobClosed.get())lastMemorySnapshot=state.job.snapshot();return lastMemorySnapshot;}
    public ExitRecord lastExit(){return lastExit;}

    private void dispatch(){
        while(true){
            Request request;
            synchronized(lock){
                while(pending.isEmpty()&&!closed)try{lock.wait();}catch(InterruptedException ignored){if(closed)return;}
                if(closed)return;request=pending.remove();active=request;
            }
            Result result;State state=null;long executionStart=0;ScheduledFuture<?> timeout=null;
            try {
                state=ensureWorker();final State current=state;state.arm(request.id());
                JsonObject envelope=new JsonObject();envelope.addProperty("type","run");envelope.addProperty("generation",state.generation);envelope.addProperty("id",request.id());envelope.add("payload",request.payload());
                byte[] input=(envelope+"\n").getBytes(StandardCharsets.UTF_8);if(input.length>INPUT_LIMIT)throw new IOException("INPUT_LIMIT");
                executionStart=System.nanoTime();long end=executionStart+request.deadline().toNanos();
                timeout=watchdog.schedule(()->current.expire(request.id()),request.deadline().toNanos(),TimeUnit.NANOSECONDS);
                state.input.write(input);state.input.flush();
                Frame frame=state.frames.poll(request.deadline().toNanos()+TimeUnit.SECONDS.toNanos(1),TimeUnit.NANOSECONDS);
                if(frame==null){state.fail("TIMEOUT");throw new IOException("TIMEOUT");}
                if(frame.error()!=null)throw new IOException(frame.error());
                JsonObject response=frame.json();
                if(!response.keySet().equals(Set.of("type","generation","id","payload"))||!response.get("type").getAsString().equals("result")||PersistentProbeWorker.protocolInteger(response,"generation")!=state.generation||PersistentProbeWorker.protocolInteger(response,"id")!=request.id())throw new IOException("PROTOCOL_ID_OR_ORDER");
                JsonObject output=response.getAsJsonObject("payload");
                try{ProbeController.validate(output,request.payload());}catch(RuntimeException invalid){throw new IOException("OUTPUT_REJECTED",invalid);}
                state.completeRequest(request.id(),end);
                result=result(request,state,output.get("ok").getAsBoolean()?"OK":"SCRIPT_ERROR",output,executionStart);
            }catch(Exception error){
                String reason=state!=null&&state.failure.get()!=null?state.failure.get():error.getMessage();if(reason==null)reason=error.getClass().getSimpleName();
                invalidate(state,reason);result=result(request,state,reason,error(reason),executionStart);
            }finally{if(timeout!=null)timeout.cancel(false);if(state!=null)state.currentId.compareAndSet(request.id(),0);}
            synchronized(lock){active=null;lock.notifyAll();}
            request.future().complete(result); // Callers should use *Async callbacks for expensive application work.
        }
    }
    private Result result(Request request,State state,String outcome,JsonObject response,long start){return new Result(request.id(),state==null?generation:state.generation,outcome,response,(System.nanoTime()-request.admitted())/1_000_000,start==0?0:(System.nanoTime()-start)/1_000_000,state==null?0:state.process.pid());}
    private static JsonObject error(String reason){var error=new JsonObject();error.addProperty("ok",false);error.addProperty("error",reason.substring(0,Math.min(512,reason.length())));return error;}
    private State ensureWorker()throws Exception {
        synchronized(lock){if(closed)throw new IOException("SERVICE_CLOSED");if(worker!=null)return worker;if(broken!=null)throw new IOException("WORKER_BROKEN");}
        Path scratch=root.resolve("scratch");Files.createDirectories(scratch);long next;synchronized(lock){next=++generation;}
        String classpath=root.resolve("classes")+File.pathSeparator+root.resolve("deps")+File.separator+"*";
        if(workerClass.equals("NativeMemoryWorker"))classpath+=File.pathSeparator+root.resolve("host-deps")+File.separator+"*"; // trusted test peer only; real guest never receives JNA.
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-Xmx96m","-XX:MaxMetaspaceSize=96m","-XX:MaxDirectMemorySize=8m","-XX:ReservedCodeCacheSize=32m","-Xss512k",
            "-XX:+ExitOnOutOfMemoryError","-Dfile.encoding=UTF-8","-Djava.io.tmpdir="+scratch,
            "-cp",classpath,workerClass,Long.toString(next)).directory(scratch.toFile());
        var env=builder.environment();String systemRoot=env.get("SystemRoot");env.clear();if(systemRoot!=null)env.put("SystemRoot",systemRoot);
        Process process=builder.start();synchronized(lock){recentPids.addLast(process.pid());if(recentPids.size()>64)recentPids.removeFirst();}WindowsJob job=null;
        try{job=WindowsJob.attach(process,processMemoryLimit,jobMemoryLimit);lastMemorySnapshot=job.snapshot();}
        catch(IOException|RuntimeException|LinkageError failure){if(job!=null)try{job.close();}catch(IOException cleanup){failure.addSuppressed(cleanup);}process.destroyForcibly();if(!process.waitFor(3,TimeUnit.SECONDS))failure.addSuppressed(new IOException("CHILD_NOT_REAPED"));throw new IOException("WINDOWS_JOB_REQUIRED: "+failure.getMessage(),failure);}
        State state=new State(process,next,job);
        synchronized(lock){generations.removeIf(s->!s.process.isAlive()&&!s.stdout.isAlive()&&!s.stderr.isAlive());generations.add(state);worker=state;if(closed)state.fail("SERVICE_CLOSED");}
        Frame ready=state.frames.poll(15,TimeUnit.SECONDS);
        if(ready==null||ready.error()!=null){state.fail(ready==null?"STARTUP_TIMEOUT":ready.error());throw new IOException(state.failure.get());}
        JsonObject frame=ready.json();
        if(!frame.keySet().equals(Set.of("type","generation","heapMaxBytes"))||!frame.get("type").getAsString().equals("ready")||PersistentProbeWorker.protocolInteger(frame,"generation")!=next||PersistentProbeWorker.protocolInteger(frame,"heapMaxBytes")<=0||PersistentProbeWorker.protocolInteger(frame,"heapMaxBytes")>96L*1024*1024){state.fail("INVALID_READY");throw new IOException("INVALID_READY");}
        return state;
    }
    private void invalidate(State known,String reason){
        State state;List<Request> cancelled;
        synchronized(lock){state=known!=null?known:worker;worker=null;broken=reason;cancelled=new ArrayList<>(pending);pending.clear();}
        try{if(state!=null)state.stop();}catch(RuntimeException cleanupFailure){synchronized(lock){broken=reason+"; "+cleanupFailure.getMessage();}}
        finally{for(Request request:cancelled)request.future().complete(result(request,state,"WORKER_LOST",error(reason),0));}
    }
    @Override public void close(){
        State state;List<Request> cancelled;
        synchronized(lock){if(closed)return;closed=true;state=worker;worker=null;cancelled=new ArrayList<>(pending);pending.clear();lock.notifyAll();}
        if(state!=null)state.fail("SERVICE_CLOSED");
        for(Request request:cancelled)request.future().complete(result(request,state,"SERVICE_CLOSED",error("SERVICE_CLOSED"),0));
        RuntimeException cleanupFailure=null;
        try{if(Thread.currentThread()!=dispatcher)join(dispatcher);}catch(RuntimeException failure){cleanupFailure=failure;}
        List<State> all;synchronized(lock){all=List.copyOf(generations);}for(State previous:all)try{previous.stop();}catch(RuntimeException failure){cleanupFailure=failure;}
        watchdog.shutdownNow();try{if(!watchdog.awaitTermination(3,TimeUnit.SECONDS))cleanupFailure=new IllegalStateException("WATCHDOG_NOT_STOPPED");}catch(InterruptedException error){Thread.currentThread().interrupt();cleanupFailure=new IllegalStateException(error);}
        if(cleanupFailure!=null)throw cleanupFailure;
    }
    private static void join(Thread thread){try{thread.join(5000);if(thread.isAlive())throw new IllegalStateException("THREAD_NOT_STOPPED: "+thread.getName());}catch(InterruptedException error){Thread.currentThread().interrupt();throw new IllegalStateException(error);}}
    private final class State {
        final Process process;final long generation;final OutputStream input;final WindowsJob job;final AtomicBoolean jobClosed=new AtomicBoolean();final Object jobCleanup=new Object();
        final ArrayBlockingQueue<Frame> frames=new ArrayBlockingQueue<>(2);
        final AtomicReference<String> failure=new AtomicReference<>();final AtomicLong currentId=new AtomicLong();
        volatile String malformedFrame="";
        final AtomicBoolean expectingFrame=new AtomicBoolean(true);
        final Thread stdout,stderr;
        State(Process process,long generation,WindowsJob job){
            this.process=process;this.generation=generation;this.job=job;input=process.getOutputStream();
            stdout=new Thread(()->{
                try{for(byte[] bytes;(bytes=PersistentProbeWorker.readFrame(process.getInputStream(),OUTPUT_LIMIT))!=null;){
                    JsonObject frame;String text=new String(bytes,StandardCharsets.UTF_8);
                    try{frame=JsonParser.parseString(text).getAsJsonObject();}catch(RuntimeException invalid){malformedFrame=text.substring(0,Math.min(512,text.length()));throw invalid;}
                    if(!expectingFrame.compareAndSet(true,false)){fail("PROTOCOL_UNSOLICITED");return;}
                    long id=currentId.get();String type=frame.get("type").getAsString();
                    if(PersistentProbeWorker.protocolInteger(frame,"generation")!=generation||(id==0&&!type.equals("ready"))||(id!=0&&(!type.equals("result")||PersistentProbeWorker.protocolInteger(frame,"id")!=id))){fail("PROTOCOL_ID_OR_ORDER");return;}
                    if(!frames.offer(new Frame(frame,null))){fail("PROTOCOL_OVERFLOW");return;}
                }fail("PROTOCOL_EOF");}catch(Exception error){fail(error.getMessage()!=null&&error.getMessage().contains("LIMIT")?"OUTPUT_LIMIT":"PROTOCOL_INVALID");}
            },"probe-script-stdout-"+generation);
            stderr=new Thread(()->{try{int count=0;while(process.getErrorStream().read()!=-1)if(++count>8192){fail("STDERR_LIMIT");return;}}catch(IOException ignored){}},"probe-script-stderr-"+generation);
            stdout.start();stderr.start();
        }
        synchronized void arm(long id)throws IOException{if(failure.get()!=null)throw new IOException(failure.get());currentId.set(id);expectingFrame.set(true);}
        synchronized void expire(long id){if(currentId.get()==id)fail("TIMEOUT");}
        synchronized void completeRequest(long id,long deadline)throws IOException{
            if(System.nanoTime()>deadline)fail("TIMEOUT");
            if(failure.get()!=null)throw new IOException(failure.get());
            if(!currentId.compareAndSet(id,0))throw new IOException("PROTOCOL_ID_OR_ORDER");
        }
        synchronized void fail(String reason){if(failure.compareAndSet(null,reason)){process.destroyForcibly();frames.clear();frames.offer(new Frame(null,reason));}}
        void stop(){
            RuntimeException cleanupFailure=null;
            fail("WORKER_STOPPED");process.destroyForcibly();try{if(!process.waitFor(3,TimeUnit.SECONDS))cleanupFailure=new IllegalStateException("CHILD_NOT_REAPED");}catch(InterruptedException error){Thread.currentThread().interrupt();cleanupFailure=new IllegalStateException(error);}
            try{input.close();process.getInputStream().close();process.getErrorStream().close();}catch(IOException ignored){}
            synchronized(jobCleanup){if(!jobClosed.get()){
                try{lastMemorySnapshot=job.snapshot();}catch(IOException error){cleanupFailure=new IllegalStateException("JOB_QUERY_FAILED",error);}
                try{job.close();jobClosed.set(true);}catch(IOException error){cleanupFailure=new IllegalStateException("JOB_CLOSE_FAILED",error);}
            }}
            if(!process.isAlive())lastExit=new ExitRecord(generation,process.pid(),process.exitValue(),failure.get(),malformedFrame,lastMemorySnapshot);
            try{if(Thread.currentThread()!=stdout)join(stdout);}catch(RuntimeException error){cleanupFailure=error;}
            try{if(Thread.currentThread()!=stderr)join(stderr);}catch(RuntimeException error){cleanupFailure=error;}
            if(cleanupFailure!=null)throw cleanupFailure;
        }
    }
}
