package com.reality.neoforge.creator.render;

import com.google.gson.GsonBuilder;
import com.reality.neoforge.client.refresh.NativeRenderMetrics;
import com.reality.common.diagnostics.PipelineMetrics;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.io.BufferedWriter;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Measurement-only helper. Disabled unless the isolated pressure runner supplies an output directory.
 * No blocking GPU readback, glFinish, production executor changes, or per-frame disk writes.
 * GPU timestamp span is elapsed GPU command-timeline time, NOT exclusively GPU busy time.
 */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class RenderPressureTelemetry {
    private record Phase(String name,int trial,int budget) {}
    private record Query(int begin,int end,long epoch,Phase phase) {}
    private static final boolean ENABLED=(Boolean.getBoolean("reality.buildingRefreshPressure")
            ||Boolean.getBoolean("reality.sodiumRefreshSmoke")||Boolean.getBoolean("reality.sodiumPeekCompare")||Boolean.getBoolean("reality.outerGodBenchmark"))
            &&System.getProperty("reality.renderTelemetryDir")!=null;
    private static final long ORIGIN_NANO=System.nanoTime(),ORIGIN_MS=System.currentTimeMillis();
    private static final ConcurrentLinkedQueue<String> phases=new ConcurrentLinkedQueue<>(),ticks=new ConcurrentLinkedQueue<>();
    private static final java.util.concurrent.ArrayBlockingQueue<String> uploads=new java.util.concurrent.ArrayBlockingQueue<>(4096);
    private static final ConcurrentLinkedQueue<String> pipeline=new ConcurrentLinkedQueue<>();
    private record StageCheckpoint(long epoch_ms,String phase,int trial,int budget,List<PipelineMetrics.Row> stages){}
    private static final ConcurrentLinkedQueue<StageCheckpoint> stages=new ConcurrentLinkedQueue<>();
    private static final ArrayDeque<Query> pending=new ArrayDeque<>();
    private static final List<String> gpuRows=new ArrayList<>();
    private static final java.lang.management.ThreadMXBean threads=ManagementFactory.getThreadMXBean();
    private static final HashMap<Long,Long> previousCpu=new HashMap<>();
    private static final HashMap<Long,Integer> threadRoles=new HashMap<>();
    private static final HashMap<Long,java.util.Set<String>> threadNames=new HashMap<>();
    private static final boolean DETAILED=Boolean.getBoolean("reality.renderTelemetryDetailed");
    private static volatile Phase phase=new Phase("LOAD",-1,0);
    private static volatile boolean active;
    private static volatile Throwable samplingError;
    private static Path directory;
    private static BufferedWriter jvmWriter,phaseWriter,tickWriter,threadWriter,uploadWriter,pipelineWriter,stageWriter;
    private static NativeRenderMetrics.Snapshot lastUploadFrame;
    private static int droppedUploadFrames;
    private static jdk.jfr.Recording recording;
    private static ScheduledExecutorService sampler;
    private static long previousNanos,tickStart,lastTick,lastQuery,renderThread;
    private static Phase tickPhase;
    private static Query current;
    private static boolean gpuSupported;
    private static int skippedQueries,unresolvedQueries;

    private RenderPressureTelemetry() {}
    private static long epoch(){return ORIGIN_MS+(System.nanoTime()-ORIGIN_NANO)/1_000_000;}
    private static String f(double value){return String.format(Locale.ROOT,"%.6f",value);}
    private static String tag(long time,Phase p){return time+","+p.name+","+p.trial+","+p.budget;}

    public static void open(Minecraft mc,boolean sparse)throws Exception {
        if(!ENABLED||active)return;
        String fixture=Boolean.getBoolean("reality.outerGodBenchmark")?"run-outer-god-benchmark":Boolean.getBoolean("reality.sodiumRefreshSmoke")?"run-sodium-refresh-smoke"
                :Boolean.getBoolean("reality.sodiumPeekCompare")?"run-sodium-peek-benchmark":"run-building-scene-smoke";
        if(!mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals(fixture))
            throw new IllegalStateException("Telemetry requires isolated fixture");
        directory=Path.of(System.getProperty("reality.renderTelemetryDir"));
        Files.createDirectories(directory);
        // CREATE_NEW prevents accidental reuse or mixing of separate measurement runs.
        jvmWriter=Files.newBufferedWriter(directory.resolve("jvm.csv"),java.nio.file.StandardOpenOption.CREATE_NEW);
        phaseWriter=Files.newBufferedWriter(directory.resolve("phases.csv"),java.nio.file.StandardOpenOption.CREATE_NEW);
        tickWriter=Files.newBufferedWriter(directory.resolve("ticks.csv"),java.nio.file.StandardOpenOption.CREATE_NEW);
        threadWriter=Files.newBufferedWriter(directory.resolve("threads.csv"),java.nio.file.StandardOpenOption.CREATE_NEW);
        if(PipelineMetrics.ENABLED)stageWriter=Files.newBufferedWriter(directory.resolve("mod-stage-checkpoints.jsonl"),java.nio.file.StandardOpenOption.CREATE_NEW);
        if(NativeRenderMetrics.ENABLED){
            uploadWriter=Files.newBufferedWriter(directory.resolve("vertex-uploads.csv"),java.nio.file.StandardOpenOption.CREATE_NEW);
            uploadWriter.write("epoch_ms,phase,trial,budget,upload_calls,failed_calls,bytes,driver_call_ms\n");
            pipelineWriter=Files.newBufferedWriter(directory.resolve("render-pipeline.csv"),java.nio.file.StandardOpenOption.CREATE_NEW);
            pipelineWriter.write("epoch_ms,phase,trial,budget,started,completed,failed,in_flight,compile_nanos,upload_calls,failed_uploads,bytes,upload_nanos\n");
            lastUploadFrame=NativeRenderMetrics.TOTALS.snapshot();
        }
        jvmWriter.write("epoch_ms,phase,trial,budget,interval_ms,process_cpu_ms,heap_used_mib,heap_committed_mib,heap_max_mib,gc_count,gc_time_ms,render_cpu_ms,server_cpu_ms,workers_cpu_ms,sampler_cpu_ms,other_cpu_ms\n");
        phaseWriter.write("epoch_ms,phase,trial,budget\n");
        tickWriter.write("epoch_ms,phase,trial,budget,body_ms,interval_ms\n");
        threadWriter.write("epoch_ms,phase,trial,budget,interval_ms,id,name,role,state,cpu_ms\n");
        renderThread=Thread.currentThread().threadId();
        if(threads.isThreadCpuTimeSupported()&&!threads.isThreadCpuTimeEnabled())threads.setThreadCpuTimeEnabled(true);
        gpuSupported=GL.getCapabilities().OpenGL33;
        var metadata=new LinkedHashMap<String,Object>();
        metadata.put("pid",ProcessHandle.current().pid());metadata.put("start_epoch_ms",epoch());
        boolean mixed=Boolean.getBoolean("reality.refreshMixedView");
        metadata.put("workload",mixed?"mixed_front_back_512_sections":sparse?"sparse_one_cell_per_section":"dense_512_cells_per_section");
        if(Boolean.getBoolean("reality.sodiumRefreshSmoke"))metadata.put("workload","sodium_refresh_128_sections_five_palettes");
        if(Boolean.getBoolean("reality.sodiumPeekCompare"))metadata.put("workload",Boolean.getBoolean("reality.peekRenderFollowup")?"sodium_peek_empty_pass_AB_64_sections":"peek_backend_AB_64_sections");
        metadata.put("refresh_order",com.reality.neoforge.client.refresh.ClientRenderConfig.order().name());
        metadata.put("background_sections",com.reality.neoforge.client.refresh.ClientRenderConfig.backgroundSections());
        metadata.put("refresh_sections",com.reality.neoforge.client.refresh.ClientRenderConfig.sections());
        metadata.put("refresh_count_zero_means_unlimited",true);
        metadata.put("sampler_reuse_requested",Boolean.getBoolean("reality.reuseShaderSamplerLocations"));
        metadata.put("sampler_verification",com.reality.neoforge.client.refresh.SamplerLocationDiagnostics.VERIFY);
        metadata.put("native_render_metrics_requested",NativeRenderMetrics.ENABLED);
        metadata.put("pipeline_metrics_requested",PipelineMetrics.ENABLED);
        metadata.put("native_render_metrics_scope","Native SectionCompiler wall spans; all VertexBuffer glBufferData calls, not terrain-only. Excludes shared sequential index growth, immediate buffers and replacement renderers. Driver call span is not GPU execution time.");
        metadata.put("visibility_layout",mixed?"256 front + 256 back; actual view checked after each turn; schedule varies by trial"
                :"all_512_targets_visible; not a mixed offscreen priority benchmark");
        if(Boolean.getBoolean("reality.sodiumRefreshSmoke")||Boolean.getBoolean("reality.sodiumPeekCompare"))
            metadata.put("visibility_layout","Sodium fixture-specific sections; see workload and per-trial readiness checks");
        metadata.put("java",System.getProperty("java.version"));metadata.put("java_home",System.getProperty("java.home"));
        if(Boolean.getBoolean("reality.outerGodBenchmark")){
            metadata.put("workload","outer_god_actual_building_switch");
            metadata.put("visibility_layout",Boolean.getBoolean("reality.outerGodMotion")
                    ?"Copied world, deterministic flight and turns, 32 render distance; see actual phase and focus records"
                    :"Copied world, fixed camera, 32 render distance; see actual phase and focus records");
        }
        metadata.put("logical_cpus",Runtime.getRuntime().availableProcessors());
        metadata.put("gl_vendor",GL11.glGetString(GL11.GL_VENDOR));metadata.put("gl_renderer",GL11.glGetString(GL11.GL_RENDERER));
        metadata.put("gl_version",GL11.glGetString(GL11.GL_VERSION));metadata.put("gpu_timestamps",gpuSupported);
        metadata.put("game_directory",mc.gameDirectory.getAbsolutePath());
        metadata.put("gpu_interval_note","Elapsed command span, may contain CPU submission gaps; not pure GPU busy time");
        metadata.put("thread_role_note","Stable thread IDs retain Worker role across vanilla rend_chk_rebuild/rend_chk_sort task renames");
        boolean vmRecording=Boolean.getBoolean("reality.outerGodJfr");
        metadata.put("jfr",DETAILED||vmRecording);
        metadata.put("jfr_source",DETAILED?"telemetry":vmRecording?"vm-start":"disabled");
        Files.writeString(directory.resolve("game.json"),new GsonBuilder().setPrettyPrinting().create().toJson(metadata));
        if(DETAILED) {
            recording=new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
            recording.setName("Reality isolated render pressure");
            recording.setMaxSize(128L*1024*1024);
            recording.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(10));
            recording.enable("jdk.NativeMethodSample").withPeriod(java.time.Duration.ofMillis(10));
            recording.enable("jdk.ThreadPark").withThreshold(java.time.Duration.ofMillis(1)).withStackTrace();
            recording.enable("jdk.JavaMonitorEnter").withThreshold(java.time.Duration.ofMillis(1)).withStackTrace();
            recording.enable("jdk.JavaMonitorWait").withThreshold(java.time.Duration.ofMillis(1)).withStackTrace();
            recording.start();
        }
        active=true;phases.add(tag(epoch(),phase));pipelineCheckpoint();
        sampler=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"Render telemetry sampler");t.setDaemon(true);return t;});
        sampler.scheduleAtFixedRate(()->{try{sample();}catch(Throwable e){samplingError=e;}},0,250,TimeUnit.MILLISECONDS);
    }

    public static void phase(String name,int trial,int budget) {
        if(!active)return;
        var next=new Phase(name,trial,budget);
        if(next.equals(phase))return;
        phase=next;phases.add(tag(epoch(),next));pipelineCheckpoint();
    }
    private static void pipelineCheckpoint(){
        if(PipelineMetrics.ENABLED)stages.add(new StageCheckpoint(epoch(),phase.name,phase.trial,phase.budget,PipelineMetrics.snapshot()));
        if(!NativeRenderMetrics.ENABLED)return;
        var s=NativeRenderMetrics.TOTALS.snapshot();
        pipeline.add(tag(epoch(),phase)+","+s.started()+","+s.completed()+","+s.failed()+","+s.inFlight()+","+
                s.compileNanos()+","+s.uploads()+","+s.failedUploads()+","+s.bytes()+","+s.uploadNanos());
    }
    private static long processCpu() {
        return ((com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }
    private static void sample()throws Exception {
        long now=System.nanoTime();double elapsed=previousNanos==0?0:(now-previousNanos)/1e6;previousNanos=now;
        double[] cpu=new double[5];long timestamp=epoch();Phase samplePhase=phase;
        var ids=threads.getAllThreadIds();var infos=threads.getThreadInfo(ids);
        for(int i=0;i<ids.length;i++) {
            if(infos[i]==null)continue;
            long value=threads.getThreadCpuTime(ids[i]);if(value<0)continue;
            String name=infos[i].getThreadName();
            threadNames.computeIfAbsent(ids[i],key->new java.util.TreeSet<>()).add(name);
            int role=ids[i]==renderThread?0:name.equals("Server thread")?1:
                    name.startsWith("Worker-")||name.contains("Chunk Render")||name.startsWith("rend_chk_")||name.equals("Section Renderer")
                            ||name.startsWith("Reality-building-compose-")||name.equals("Reality-building-cache-disk")||name.equals("Reality-building-cache-encode")?2:
                            name.equals("Render telemetry sampler")?3:4;
            if(role!=4)threadRoles.put(ids[i],role);
            int group=threadRoles.getOrDefault(ids[i],4);
            Long before=previousCpu.put(ids[i],value);if(before==null)continue;
            double used=Math.max(0,value-before)/1e6;cpu[group]+=used;
            threadWriter.write(tag(timestamp,samplePhase)+","+f(elapsed)+","+ids[i]+",\""+name.replace("\"","\"\"")+"\","
                    +new String[]{"render","server","worker","sampler","other"}[group]+","+infos[i].getThreadState()+","+f(used));
            threadWriter.newLine();
        }
        // Small, bounded test process; remove terminated thread IDs.
        var live=new java.util.HashSet<Long>();for(long id:ids)live.add(id);previousCpu.keySet().retainAll(live);
        var heap=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();long count=0,gcMs=0;
        for(var bean:ManagementFactory.getGarbageCollectorMXBeans()){count+=Math.max(0,bean.getCollectionCount());gcMs+=Math.max(0,bean.getCollectionTime());}
        jvmWriter.write(tag(timestamp,samplePhase)+","+f(elapsed)+","+f(processCpu()/1e6)+","+f(heap.getUsed()/1048576d)+","+
                f(heap.getCommitted()/1048576d)+","+f(heap.getMax()/1048576d)+","+count+","+gcMs);
        for(double value:cpu)jvmWriter.write(","+f(value));jvmWriter.newLine();
        drain(phases,phaseWriter);drain(ticks,tickWriter);jvmWriter.flush();phaseWriter.flush();tickWriter.flush();threadWriter.flush();
        if(uploadWriter!=null){drain(uploads,uploadWriter);drain(pipeline,pipelineWriter);uploadWriter.flush();pipelineWriter.flush();}
        drainStages();
    }
    private static void drainStages()throws Exception{
        if(stageWriter==null)return;
        var gson=new GsonBuilder().create();StageCheckpoint checkpoint;
        while((checkpoint=stages.poll())!=null){stageWriter.write(gson.toJson(checkpoint));stageWriter.newLine();}
        stageWriter.flush();
    }
    private static void drain(java.util.Queue<String> queue,BufferedWriter writer)throws Exception {
        String line;while((line=queue.poll())!=null){writer.write(line);writer.newLine();}
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void serverPre(ServerTickEvent.Pre event) {
        if(!active)return;tickStart=System.nanoTime();tickPhase=phase;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void serverPost(ServerTickEvent.Post event) {
        if(!active||tickStart==0)return;
        long now=System.nanoTime();
        ticks.add(tag(epoch(),tickPhase)+","+f((now-tickStart)/1e6)+","+(lastTick==0?"":f((now-lastTick)/1e6)));
        lastTick=now;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void framePre(RenderFrameEvent.Pre event) {
        if(!active||!gpuSupported)return;
        collectQueries();
        long now=System.nanoTime();
        if(now-lastQuery<50_000_000L)return; // At most 20 measured frames/s; no synchronization.
        if(pending.size()>=32){skippedQueries++;return;}
        lastQuery=now;
        current=new Query(GL15.glGenQueries(),GL15.glGenQueries(),epoch(),phase);
        GL33.glQueryCounter(current.begin,GL33.GL_TIMESTAMP);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void framePost(RenderFrameEvent.Post event) {
        if(active&&NativeRenderMetrics.ENABLED){
            var next=NativeRenderMetrics.TOTALS.snapshot();
            long count=next.uploads()-lastUploadFrame.uploads();
            if(count>0&&!uploads.offer(tag(epoch(),phase)+","+count+","+
                    (next.failedUploads()-lastUploadFrame.failedUploads())+","+(next.bytes()-lastUploadFrame.bytes())+","+
                    f((next.uploadNanos()-lastUploadFrame.uploadNanos())/1e6)))droppedUploadFrames++;
            lastUploadFrame=next;
        }
        if(current==null)return;
        GL33.glQueryCounter(current.end,GL33.GL_TIMESTAMP);pending.add(current);current=null;
    }
    private static void collectQueries() {
        while(!pending.isEmpty()) {
            var query=pending.peek();
            if(GL15.glGetQueryObjecti(query.end,GL15.GL_QUERY_RESULT_AVAILABLE)==0)break;
            long begin=GL33.glGetQueryObjectui64(query.begin,GL15.GL_QUERY_RESULT);
            long end=GL33.glGetQueryObjectui64(query.end,GL15.GL_QUERY_RESULT);
            gpuRows.add(tag(query.epoch,query.phase)+","+f((end-begin)/1e6));
            GL15.glDeleteQueries(query.begin);GL15.glDeleteQueries(query.end);pending.remove();
        }
    }
    public static void close(boolean passed) {
        if(!active)return;
        phase("END",phase.trial,phase.budget);active=false;
        try {
            sampler.shutdown();
            if(!sampler.awaitTermination(5,TimeUnit.SECONDS))throw new IllegalStateException("Telemetry writer did not stop");
            drain(phases,phaseWriter);drain(ticks,tickWriter);
            jvmWriter.close();phaseWriter.close();tickWriter.close();threadWriter.close();
            if(stageWriter!=null){drainStages();stageWriter.close();writeStages(directory);}
            if(uploadWriter!=null){
                drain(uploads,uploadWriter);drain(pipeline,pipelineWriter);uploadWriter.close();pipelineWriter.close();
                Files.writeString(directory.resolve("native-render-metrics.json"),new GsonBuilder().setPrettyPrinting().create()
                        .toJson(java.util.Map.of("process_lifetime_totals",NativeRenderMetrics.TOTALS.snapshot(),
                                "dropped_upload_frames",droppedUploadFrames)));
            }
            Files.writeString(directory.resolve("thread-names.json"),new GsonBuilder().setPrettyPrinting().create().toJson(threadNames));
            if(recording!=null){recording.stop();recording.dump(directory.resolve("render-profile.jfr"));recording.close();}
            if(gpuSupported)collectQueries();
            unresolvedQueries=pending.size();
            for(var q:pending){GL15.glDeleteQueries(q.begin);GL15.glDeleteQueries(q.end);}pending.clear();
            if(current!=null){GL15.glDeleteQueries(current.begin);GL15.glDeleteQueries(current.end);current=null;unresolvedQueries++;}
            Files.writeString(directory.resolve("gpu-timeline.csv"),"epoch_ms,phase,trial,budget,command_span_ms\n"+String.join("\n",gpuRows)+"\n");
            Files.writeString(directory.resolve("telemetry-status.json"),new GsonBuilder().setPrettyPrinting().create().toJson(
                    java.util.Map.of("passed",passed&&samplingError==null,"skipped_gpu_queries",skippedQueries,
                            "unresolved_gpu_queries",unresolvedQueries,"sampling_error",samplingError==null?"":samplingError.toString())));
        }catch(Exception error){throw new IllegalStateException("Telemetry finalization failed",error);}
    }
    /** Used by the separate real cache-path smoke; no production file writes. */
    public static void writeStages(Path target)throws java.io.IOException {
        if(!PipelineMetrics.ENABLED)return;
        Files.createDirectories(target);
        var report=new LinkedHashMap<String,Object>();
        report.put("enabled",true);
        report.put("scope","Process-lifetime aggregate inclusive stages. CPU/allocation belong to the executing thread. "
                +"Queue wait is elapsed time, not CPU. Calls include exceptional exits; units/bytes count successful work. "
                +"CACHE_READ/WRITE include validation and OS file cache; not physical disk latency. "
                +"LIGHT_PROCESS covers Reality's relight work, not every vanilla light-engine task. Nested spans must not be summed.");
        report.put("expected_stages",PipelineMetrics.Stage.values());
        report.put("rows",PipelineMetrics.snapshot());
        Files.writeString(target.resolve("mod-stages.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report),
                java.nio.file.StandardOpenOption.CREATE_NEW);
    }
}
