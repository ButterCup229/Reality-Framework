package com.reality.common.script.javascript;

import com.google.gson.*;
import com.reality.common.script.javascript.internal.WindowsProcessLauncher;
import com.reality.common.script.javascript.internal.WindowsProcessLauncher.GuardedProcess;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Bounded off-thread process service. Successful results are proposals, never gameplay commits. */
public final class ProcessJavaScriptService implements JavaScriptService {
    public record Options(Path scratchDirectory, int maxQueued, long processMemoryBytes, long jobMemoryBytes) {
        public Options {
            scratchDirectory = Objects.requireNonNull(scratchDirectory).toAbsolutePath().normalize();
            if (maxQueued < 0 || maxQueued > 32) throw new IllegalArgumentException("QUEUE_LIMIT_0_TO_32");
            if (processMemoryBytes < 128L*1024*1024 || processMemoryBytes > 1024L*1024*1024
                    || jobMemoryBytes < 128L*1024*1024 || jobMemoryBytes > 1024L*1024*1024) throw new IllegalArgumentException("MEMORY_LIMIT_128_TO_1024_MIB");
        }
        public static Options defaults(Path scratch) { return new Options(scratch, 4, 384L*1024*1024, 384L*1024*1024); }
    }
    public record Diagnostics(List<Long> recentPids, boolean backgroundThreadsAlive, WindowsProcessLauncher.MemoryUsage memory) {}
    private record Request(long id, JavaScriptInvocation invocation, JsonObject payload, Duration deadline,
                           long admitted, CompletableFuture<JavaScriptResult> future) {}
    private record Frame(JsonObject object, String failure) {}
    private final Object lock = new Object();
    private final WorkerDistribution distribution; private final Options options;
    private final ArrayDeque<Request> pending = new ArrayDeque<>();
    private final ArrayList<State> generations = new ArrayList<>(); private final ArrayDeque<Long> recentPids = new ArrayDeque<>();
    private final ScheduledThreadPoolExecutor watchdog;
    private final Thread dispatcher;
    private Request active; private State worker; private boolean closed; private String broken; private long sequence, generation;
    private volatile WindowsProcessLauncher.MemoryUsage lastMemory;

    public ProcessJavaScriptService(WorkerDistribution distribution, Options options) {
        this.distribution = Objects.requireNonNull(distribution); this.options = Objects.requireNonNull(options);
        watchdog = new ScheduledThreadPoolExecutor(1, runnable -> thread(runnable,"reality-js-watchdog"));
        watchdog.setRemoveOnCancelPolicy(true); watchdog.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        dispatcher = thread(this::dispatch,"reality-js-dispatcher"); dispatcher.start();
    }
    private static Thread thread(Runnable runnable, String name) { var thread = new Thread(runnable,name);thread.setDaemon(true);return thread; }
    @Override public CompletableFuture<JavaScriptResult> submit(JavaScriptInvocation invocation, Duration deadline) {
        return submit(invocation,deadline,JavaScriptMode.EXECUTE);
    }
    @Override public CompletableFuture<JavaScriptResult> check(JavaScriptProgram program,Duration deadline) {
        return submit(new JavaScriptInvocation(program,Map.of(),Map.of()),deadline,JavaScriptMode.SYNTAX_CHECK);
    }
    private CompletableFuture<JavaScriptResult> submit(JavaScriptInvocation invocation, Duration deadline,JavaScriptMode mode) {
        try {
            Objects.requireNonNull(invocation); Objects.requireNonNull(deadline);
            if (deadline.isNegative() || deadline.isZero() || deadline.compareTo(Duration.ofSeconds(5)) > 0) throw new IllegalArgumentException("RUNTIME_DEADLINE_1NS_TO_5S");
            JsonObject payload = JavaScriptProtocol.request(invocation,mode);
            synchronized (lock) {
                if (closed) return CompletableFuture.failedFuture(new RejectedExecutionException("SERVICE_CLOSED"));
                if (worker != null && worker.failure.get() != null) broken = worker.failure.get();
                if (broken != null) return CompletableFuture.failedFuture(new RejectedExecutionException("WORKER_BROKEN: explicit restart required"));
                pending.removeIf(request -> request.future().isCancelled());
                if (pending.size() + (active == null ? 0 : 1) >= options.maxQueued()+1) return CompletableFuture.failedFuture(new RejectedExecutionException("QUEUE_FULL"));
                var future = new CompletableFuture<JavaScriptResult>();
                pending.addLast(new Request(++sequence,invocation,payload,deadline,System.nanoTime(),future));lock.notifyAll();return future;
            }
        } catch (RuntimeException invalid) { return CompletableFuture.failedFuture(invalid); }
    }
    @Override public ServiceSnapshot snapshot() { synchronized(lock) { return new ServiceSnapshot(generation,pending.size(),active!=null,closed,broken!=null?broken:worker==null?null:worker.failure.get()); } }
    public Diagnostics diagnostics() { synchronized(lock) { return new Diagnostics(List.copyOf(recentPids),dispatcher.isAlive()||!watchdog.isTerminated()||generations.stream().anyMatch(s->s.stdout.isAlive()||s.stderr.isAlive()),lastMemory); } }
    @Override public void restart() {
        synchronized(lock) {
            if(closed)throw new IllegalStateException("SERVICE_CLOSED");if(active!=null||!pending.isEmpty())throw new IllegalStateException("SERVICE_BUSY");
            if(worker!=null&&worker.failure.get()==null)throw new IllegalStateException("WORKER_HEALTHY");State failed=worker;worker=null;broken="RESTARTING";
            if(failed!=null)failed.stop();
            if(generations.stream().anyMatch(s->s.process.isAlive()||s.stdout.isAlive()||s.stderr.isAlive()))throw new IllegalStateException("WORKER_CLEANUP_INCOMPLETE");broken=null;
        }
    }
    private void dispatch() {
        while(true) {
            Request request;
            synchronized(lock) {
                while(pending.isEmpty()&&!closed)try{lock.wait();}catch(InterruptedException interrupted){if(closed)return;}
                if(closed)return;request=pending.removeFirst();if(request.future().isCancelled())continue;active=request;
            }
            State state=null;long executionStarted=0;ScheduledFuture<?> timeout=null;JavaScriptResult result;
            try {
                state=ensureWorker();State current=state;state.arm(request.id(),request.invocation().program().sha256());
                var envelope=new JsonObject();envelope.addProperty("type","run");envelope.addProperty("protocol",JavaScriptProtocol.VERSION);
                envelope.addProperty("generation",state.generation);envelope.addProperty("id",request.id());envelope.addProperty("sourceHash",request.invocation().program().sha256());envelope.add("payload",request.payload());
                byte[] bytes=(envelope+"\n").getBytes(StandardCharsets.UTF_8);if(bytes.length>JavaScriptProtocol.FRAME_BYTES)throw new IOException("INPUT_LIMIT");
                executionStarted=System.nanoTime();long deadline=executionStarted+request.deadline().toNanos();
                timeout=watchdog.schedule(()->current.expire(request.id()),request.deadline().toNanos(),TimeUnit.NANOSECONDS);
                state.input.write(bytes);state.input.flush();
                Frame frame=state.frames.poll(request.deadline().toNanos()+TimeUnit.SECONDS.toNanos(1),TimeUnit.NANOSECONDS);
                if(frame==null){state.fail("TIMEOUT");throw new IOException("TIMEOUT");}if(frame.failure()!=null)throw new IOException(frame.failure());
                var response=frame.object();JavaScriptProtocol.exact(response,"type","protocol","generation","id","sourceHash","payload");
                if(!"result".equals(JavaScriptProtocol.text(response.get("type"),16))||JavaScriptProtocol.integer(response,"protocol")!=JavaScriptProtocol.VERSION
                        ||JavaScriptProtocol.integer(response,"generation")!=state.generation||JavaScriptProtocol.integer(response,"id")!=request.id()
                        ||!request.invocation().program().sha256().equals(JavaScriptProtocol.text(response.get("sourceHash"),64)))throw new IOException("PROTOCOL_ID_HASH_OR_VERSION");
                var output=response.getAsJsonObject("payload");List<JavaScriptAction> actions;
                try{actions=JavaScriptProtocol.actions(output,request.invocation());}catch(RuntimeException invalid){throw new IOException("OUTPUT_REJECTED",invalid);}
                state.complete(request.id(),deadline);lastMemory=state.process.memoryUsage();
                boolean ok=output.get("ok").getAsBoolean();result=result(request,state,ok?JavaScriptResult.Outcome.OK:JavaScriptResult.Outcome.SCRIPT_ERROR,actions,ok?"":output.get("error").getAsString(),executionStarted);
            } catch(Exception failure) {
                String reason=state!=null&&state.failure.get()!=null?state.failure.get():Objects.toString(failure.getMessage(),failure.getClass().getSimpleName());
                invalidate(state,reason);var outcome=closed?JavaScriptResult.Outcome.SERVICE_CLOSED:reason.equals("TIMEOUT")?JavaScriptResult.Outcome.TIMEOUT:reason.equals("OUTPUT_REJECTED")?JavaScriptResult.Outcome.OUTPUT_REJECTED:state==null?JavaScriptResult.Outcome.WORKER_UNAVAILABLE:reason.equals("PROTOCOL_EOF")?JavaScriptResult.Outcome.WORKER_LOST:JavaScriptResult.Outcome.PROTOCOL_ERROR;
                result=result(request,state,outcome,List.of(),reason,executionStarted);
            } finally { if(timeout!=null)timeout.cancel(false);if(state!=null)state.currentId.compareAndSet(request.id(),0); }
            synchronized(lock){active=null;lock.notifyAll();}
            request.future().complete(result); // Expensive callbacks must use the caller's own executor / game scheduler.
        }
    }
    private JavaScriptResult result(Request request,State state,JavaScriptResult.Outcome outcome,List<JavaScriptAction> actions,String error,long started) {
        return new JavaScriptResult(request.id(),state==null?generation:state.generation,outcome,actions,error.substring(0,Math.min(512,error.length())),(System.nanoTime()-request.admitted())/1_000_000,started==0?0:(System.nanoTime()-started)/1_000_000);
    }
    private State ensureWorker() throws Exception {
        synchronized(lock){if(closed)throw new IOException("SERVICE_CLOSED");if(worker!=null)return worker;if(broken!=null)throw new IOException("WORKER_BROKEN");}
        distribution.verify();Files.createDirectories(options.scratchDirectory());Path scratch=options.scratchDirectory().toRealPath();
        long next;synchronized(lock){if(closed)throw new IOException("SERVICE_CLOSED");next=++generation;}
        var command=List.of(Path.of(System.getProperty("java.home"),"bin","java.exe").toString(),"-Xmx96m","-XX:MaxMetaspaceSize=96m","-XX:MaxDirectMemorySize=8m","-XX:ReservedCodeCacheSize=32m","-Xss512k","-XX:+ExitOnOutOfMemoryError","-Dfile.encoding=UTF-8","-Djava.io.tmpdir="+scratch,"-cp",distribution.classpath(),WorkerDistribution.MAIN_CLASS,Long.toString(next));
        GuardedProcess process=WindowsProcessLauncher.launch(command,scratch,options.processMemoryBytes(),options.jobMemoryBytes());
        State state=new State(process,next);
        synchronized(lock){generations.removeIf(s->!s.process.isAlive()&&!s.stdout.isAlive()&&!s.stderr.isAlive());generations.add(state);recentPids.addLast(process.pid());if(recentPids.size()>64)recentPids.removeFirst();worker=state;if(closed)state.fail("SERVICE_CLOSED");}
        Frame frame=state.frames.poll(15,TimeUnit.SECONDS);if(frame==null){state.fail("STARTUP_TIMEOUT");throw new IOException("STARTUP_TIMEOUT");}if(frame.failure()!=null)throw new IOException(frame.failure());
        var ready=frame.object();JavaScriptProtocol.exact(ready,"type","protocol","generation","apiVersion","sourceVersion","engineVersion","heapMaxBytes");
        if(!"ready".equals(JavaScriptProtocol.text(ready.get("type"),16))||JavaScriptProtocol.integer(ready,"generation")!=next||JavaScriptProtocol.integer(ready,"protocol")!=JavaScriptProtocol.VERSION
                ||!JavaScriptProgram.API_VERSION.equals(JavaScriptProtocol.text(ready.get("apiVersion"),32))||JavaScriptProtocol.integer(ready,"sourceVersion")!=JavaScriptProgram.SOURCE_VERSION
                ||!"kubejs-rhino-2101".equals(JavaScriptProtocol.text(ready.get("engineVersion"),32))||JavaScriptProtocol.integer(ready,"heapMaxBytes")<=0||JavaScriptProtocol.integer(ready,"heapMaxBytes")>96L*1024*1024)throw new IOException("INCOMPATIBLE_WORKER_READY");
        lastMemory=process.memoryUsage();return state;
    }
    private void invalidate(State known,String reason) {
        State state;List<Request> cancelled;
        synchronized(lock){state=known!=null?known:worker;worker=null;broken=reason;cancelled=new ArrayList<>(pending);pending.clear();}
        try{if(state!=null)state.stop();}catch(RuntimeException failure){synchronized(lock){broken=reason+"; CLEANUP_FAILED";}}
        finally{for(var request:cancelled)request.future().complete(result(request,state,JavaScriptResult.Outcome.WORKER_LOST,List.of(),reason,0));}
    }
    @Override public void close() {
        State state;List<Request> cancelled;
        synchronized(lock){if(closed)return;closed=true;state=worker;worker=null;cancelled=new ArrayList<>(pending);pending.clear();lock.notifyAll();}
        if(state!=null)state.fail("SERVICE_CLOSED");for(var request:cancelled)request.future().complete(result(request,state,JavaScriptResult.Outcome.SERVICE_CLOSED,List.of(),"SERVICE_CLOSED",0));
        RuntimeException failure=null;try{if(Thread.currentThread()!=dispatcher)join(dispatcher,20000);}catch(RuntimeException error){failure=error;}
        List<State> all;synchronized(lock){all=List.copyOf(generations);}for(State old:all)try{old.stop();}catch(RuntimeException error){failure=error;}
        watchdog.shutdownNow();try{if(!watchdog.awaitTermination(3,TimeUnit.SECONDS))failure=new IllegalStateException("WATCHDOG_NOT_STOPPED");}catch(InterruptedException interrupted){Thread.currentThread().interrupt();failure=new IllegalStateException(interrupted);}
        if(failure!=null)throw failure;
    }
    private static void join(Thread thread,long millis){try{thread.join(millis);if(thread.isAlive())throw new IllegalStateException("THREAD_NOT_STOPPED: "+thread.getName());}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException(interrupted);}}
    private final class State {
        final GuardedProcess process;final long generation;final OutputStream input;
        final ArrayBlockingQueue<Frame> frames=new ArrayBlockingQueue<>(2);final AtomicReference<String> failure=new AtomicReference<>();
        final AtomicLong currentId=new AtomicLong();final AtomicBoolean expectedFrame=new AtomicBoolean(true);volatile String currentHash="";
        final Thread stdout,stderr;final Object cleanupLock=new Object();boolean stopped;
        State(GuardedProcess process,long generation){
            this.process=process;this.generation=generation;input=process.getOutputStream();
            stdout=thread(()->{
                try{for(byte[] bytes;(bytes=JavaScriptProtocol.readFrame(process.getInputStream()))!=null;){
                    var frame=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
                    if(!expectedFrame.compareAndSet(true,false)){fail("PROTOCOL_UNSOLICITED");return;}
                    long id=currentId.get();String type=JavaScriptProtocol.text(frame.get("type"),16);
                    if(JavaScriptProtocol.integer(frame,"protocol")!=JavaScriptProtocol.VERSION||JavaScriptProtocol.integer(frame,"generation")!=generation
                            ||(id==0&&!type.equals("ready"))||(id!=0&&(!type.equals("result")||JavaScriptProtocol.integer(frame,"id")!=id||!currentHash.equals(JavaScriptProtocol.text(frame.get("sourceHash"),64))))){fail("PROTOCOL_ID_HASH_OR_VERSION");return;}
                    if(!frames.offer(new Frame(frame,null))){fail("PROTOCOL_OVERFLOW");return;}
                }fail("PROTOCOL_EOF");}catch(Exception error){fail(Objects.toString(error.getMessage(),"").contains("LIMIT")?"OUTPUT_LIMIT":"PROTOCOL_INVALID");}
            },"reality-js-stdout-"+generation);
            stderr=thread(()->{try{int bytes=0;while(process.getErrorStream().read()!=-1)if(++bytes>8192){fail("STDERR_LIMIT");return;}}catch(IOException ignored){}},"reality-js-stderr-"+generation);
            stdout.start();stderr.start();
        }
        synchronized void arm(long id,String hash)throws IOException{if(failure.get()!=null)throw new IOException(failure.get());currentId.set(id);currentHash=hash;expectedFrame.set(true);}
        synchronized void expire(long id){if(currentId.get()==id)fail("TIMEOUT");}
        synchronized void complete(long id,long deadline)throws IOException{if(System.nanoTime()>deadline)fail("TIMEOUT");if(failure.get()!=null)throw new IOException(failure.get());if(!currentId.compareAndSet(id,0))throw new IOException("PROTOCOL_ORDER");}
        synchronized void fail(String reason){if(failure.compareAndSet(null,reason)){try{process.destroyForcibly();}catch(RuntimeException ignored){/* stop() still closes the kill-on-close Job. */}finally{frames.clear();frames.offer(new Frame(null,reason));}}}
        void stop(){synchronized(cleanupLock){if(stopped)return;RuntimeException cleanup=null;
            try{fail("WORKER_STOPPED");process.destroyForcibly();if(!process.waitFor(3,TimeUnit.SECONDS))throw new IllegalStateException("CHILD_NOT_REAPED");}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();cleanup=new IllegalStateException(interrupted);}catch(RuntimeException error){cleanup=error;}
            try{if(Thread.currentThread()!=stdout)join(stdout,5000);}catch(RuntimeException error){cleanup=error;}
            try{if(Thread.currentThread()!=stderr)join(stderr,5000);}catch(RuntimeException error){cleanup=error;}
            try{lastMemory=process.memoryUsage();}catch(IOException error){cleanup=new IllegalStateException("MEMORY_QUERY_FAILED",error);}catch(RuntimeException error){cleanup=error;}
            try{process.close();}catch(IOException error){cleanup=new IllegalStateException("NATIVE_CLEANUP_FAILED",error);}
            stopped=!process.isAlive()&&!stdout.isAlive()&&!stderr.isAlive();if(cleanup!=null)throw cleanup;
        }}
    }
}
