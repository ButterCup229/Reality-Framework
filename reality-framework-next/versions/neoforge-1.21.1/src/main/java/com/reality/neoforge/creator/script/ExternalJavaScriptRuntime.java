package com.reality.neoforge.creator.script;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import com.google.gson.*;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.effect.CanvasEffectBatch;
import com.reality.common.creator.effect.NativeStatusTarget;
import com.reality.common.script.javascript.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import com.reality.neoforge.holder.NativeEffectOrigins;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.ItemStack;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

/** Server-private, asynchronous JS proposals. Only the owning server thread commits game effects. */
public final class ExternalJavaScriptRuntime {
    private static final String RESOURCE="/META-INF/reality/javascript/";
    private static final int MAX_BATCHES=32,MAX_SCRIPTS=16,MAX_EFFECTS=2048;
    private static final int MAX_SUBJECTS=64,MAX_BATCH_SCRIPTS=256;
    private static final UUID WORLD_ACTOR=new UUID(0,0);
    private static final Duration RUN_LIMIT=Duration.ofMillis(500),CHECK_LIMIT=Duration.ofSeconds(2);
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    private static volatile Session current;
    private ExternalJavaScriptRuntime(){}

    private static final class Session {
        final MinecraftServer server;final Path directory;final UUID id=UUID.randomUUID();
        final ConcurrentMap<UUID,CompletableFuture<Void>> pending=new ConcurrentHashMap<>();
        final ConcurrentMap<UUID,UUID> clockPending=new ConcurrentHashMap<>();
        final Map<UUID,ClockStamp> lastClock=new HashMap<>();
        final JavaScriptCausality causality=new JavaScriptCausality();
        final AtomicLong submitted=new AtomicLong(),committed=new AtomicLong(),rejected=new AtomicLong(),validations=new AtomicLong(),warnings=new AtomicLong();
        final AtomicLong skippedBusy=new AtomicLong();
        volatile boolean closed;volatile String phase="lazy",lastError="";volatile ProcessJavaScriptService service;
        CompletableFuture<ProcessJavaScriptService> initialization;
        Session(MinecraftServer server,Path data){this.server=Objects.requireNonNull(server);directory=data.toAbsolutePath().normalize().resolve("javascript-runtime");}
        synchronized CompletableFuture<ProcessJavaScriptService> service(){
            if(closed)return CompletableFuture.failedFuture(new IllegalStateException("JavaScript 会话已关闭"));
            if(initialization!=null)return initialization;
            phase="loading";var executor=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"reality-js-install");t.setDaemon(true);return t;});
            initialization=CompletableFuture.supplyAsync(()->{
                try{
                    if(!System.getProperty("os.name","").startsWith("Windows"))throw new IOException("当前只提供 Windows x64 受限 JavaScript 服务；不会降级到无限额执行");
                    String hash;
                    try(var resource=ExternalJavaScriptRuntime.class.getResourceAsStream(RESOURCE+"runtime-manifest.sha256")){
                        if(resource==null)throw new IOException("发行包缺少 JavaScript 可信清单");byte[] bytes=resource.readNBytes(129);if(bytes.length>128)throw new IOException("INVALID_TRUSTED_MANIFEST_HASH");hash=new String(bytes,StandardCharsets.US_ASCII).strip();
                    }
                    WorkerDistribution distribution;
                    try(var resource=ExternalJavaScriptRuntime.class.getResourceAsStream(RESOURCE+"runtime.zip")){
                        if(resource==null)throw new IOException("发行包缺少独立 JavaScript Worker");distribution=WorkerBundleInstaller.install(directory,resource,hash);
                    }
                    var ready=new ProcessJavaScriptService(distribution,ProcessJavaScriptService.Options.defaults(directory.resolve("scratch").resolve(id.toString())));
                    synchronized(this){if(closed){ready.close();throw new IllegalStateException("JavaScript 会话已关闭");}service=ready;phase="ready";}
                    return ready;
                }catch(Exception failure){phase="unavailable";lastError=message(failure);throw new CompletionException(failure);}
            },executor);
            executor.shutdown();return initialization;
        }
    }
    private record ClockStamp(long generation,long tick){}
    /** Cheap even for worlds with no script cards: extraction, threads, and JVM start are all lazy. */
    public static void start(MinecraftServer server,Path data){stop();var session=new Session(server,data);current=session;NativeEffectOrigins.start(server,data,session.causality);}
    public static void stop(){
        Session old=current;current=null;NativeEffectOrigins.stop();if(old==null)return;
        synchronized(old){old.closed=true;old.phase="closed";}
        for(var entry:List.copyOf(old.pending.entrySet()))finish(old,entry.getKey(),entry.getValue(),new IllegalStateException("世界已关闭；未完成的代码批次不会重放"),false);
        var service=old.service;if(service!=null)try{service.close();}catch(RuntimeException error){RealityMod.LOGGER.warn("JavaScript helper cleanup failed: {}",message(error));}
    }
    private static Session require(MinecraftServer server){var active=current;if(active==null||active.closed||active.server!=server)throw new IllegalStateException("JavaScript 世界会话未就绪");return active;}
    private static void serverThread(Session session){if(!session.server.isSameThread())throw new IllegalStateException("JavaScript 快照和提交必须在服务器线程");}
    private static UUID track(Session session,CompletableFuture<Void> future){
        synchronized(session){if(session.closed||current!=session)throw new IllegalStateException("JavaScript 会话已关闭");if(session.pending.size()>=MAX_BATCHES)throw new RejectedExecutionException("JavaScript 待处理批次已满；本次未执行");var id=UUID.randomUUID();session.pending.put(id,future);return id;}
    }
    /** Real server-side parse only, including when a draft claims its browser check passed. */
    public static CompletableFuture<Void> validate(List<CanvasJavaScript> scripts){
        Session session=current;
        try{
            Objects.requireNonNull(session,"JavaScript 世界会话未就绪");serverThread(session);scripts=List.copyOf(scripts);
            if(scripts.size()>MAX_SCRIPTS)throw new IllegalArgumentException("同一规则最多 16 张代码卡");
            for(var script:scripts)validateNativePermissions(script);
            if(scripts.isEmpty())return CompletableFuture.completedFuture(null);
            var programs=scripts.stream().map(script->JavaScriptProgram.of(script.source())).toList();
            var result=new CompletableFuture<Void>();UUID token=track(session,result);
            CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
            for(var program:programs)chain=chain.thenCompose(nothing->session.service().thenCompose(service->service.check(program,CHECK_LIMIT)).thenAccept(ExternalJavaScriptRuntime::requireSuccess));
            chain.whenComplete((ignored,error)->{if(error==null)session.validations.incrementAndGet();finish(session,token,result,error,false);});return result;
        }catch(Exception error){if(session!=null)reject(session,error);return CompletableFuture.failedFuture(error);}
    }
    /** Native callbacks covered by real instance provenance, including their later damage ticks. */
    private static void validateNativeId(String name){
        var id=ResourceLocation.parse(name);var effect=BuiltInRegistries.MOB_EFFECT.getHolder(id).orElseThrow(()->new IllegalArgumentException("游戏未注册药水效果："+id));
        var type=effect.value().getClass();
        if(!id.getNamespace().equals("minecraft")||type!=MobEffect.class&&!Set.of(
            "net.minecraft.world.effect.PoisonMobEffect","net.minecraft.world.effect.WitherMobEffect",
            "net.minecraft.world.effect.HealOrHarmMobEffect","net.minecraft.world.effect.RegenerationMobEffect",
            "net.minecraft.world.effect.AbsorptionMobEffect").contains(type.getName()))
            throw new IllegalArgumentException("此状态会通过尚未接入来源的原生或第三方路径产生后续事件："+id+"；未提交本次批次");
    }
    private static void validateNativePermissions(CanvasJavaScript script){for(var access:script.permissions().values())for(var id:access.nativeStatuses())validateNativeId(id);}
    public static void validateNativeStatuses(ExternalRule rule){
        validateNativeStatuses(rule.eventPrograms());
    }
    public static void validateNativeStatuses(List<CanvasEventProgram> programs){
        for(var program:programs)for(var node:program.nodes()){
            if(node.script()!=null)validateNativePermissions(node.script());
            if(node.effect()!=null&&node.effect().nativeStatus()!=null)validateNativeId(node.effect().nativeStatus().id());
        }
    }
    public static Runnable preserveCausality(Runnable task){var session=current;return session==null?task:session.causality.preserve(task);}
    public static BooleanSupplier preserveCausalStep(BooleanSupplier task){var session=current;return session==null?task:session.causality.preserveStep(task);}
    /** Applies the same temporary boundary to non-script effects spawned by a script's change cascade. */
    public static void validateNativeStatusInCurrentCascade(CanvasEventProgram.NativeStatus status){
        var session=current;if(session!=null&&session.causality.active())validateNativeId(status.id());
    }
    private record Value(Double raw,Double effective,String source){}
    private record HolderStamp(HolderType type,String identity,Map<VariableId,Value> values,List<TemporaryModifier> modifiers){
        static HolderStamp capture(VariableHolder holder,Set<VariableId> ids){var values=new HashMap<VariableId,Value>();for(var id:ids)values.put(id,new Value(box(holder.getRaw(id)),box(holder.effectiveRaw(id)),holder.grantSource(id)));return new HolderStamp(holder.type(),holder.holderId(),Map.copyOf(values),List.copyOf(holder.modifiers()));}
        boolean matches(VariableHolder holder){return equals(capture(holder,values.keySet()));}
    }
    private record Read(StudioDataInput reference,Double value){}
    private record SpatialRead(CanvasRegion region,Boolean inside){}
    private record Invocation(CanvasEventProgram.ScriptCall call,JavaScriptInvocation request){}
    private record Capture(Map<VariableDomain,VariableHolder> holders,Map<VariableDomain,HolderStamp> stamps,
                           Map<VariableId,VariableDefinition> definitions,List<Read> reads,List<SpatialRead> regions,List<Invocation> scripts,String dimension){}
    private record Request(ServerPlayer actor,CanvasEventProgram.Evaluation plan,BlueprintContext input){}
    private record Work(ServerPlayer actor,Capture capture,List<CanvasEventProgram.Effect> effects){}

    /** A ready output of the existing event planner. Audience and physical source are
     * supplied by that planner, never inferred by the script worker. All lanes commit together. */
    public record GraphOutput(UUID source,UUID participant,VariableDomain selfDomain,CanvasEventProgram program,
            CanvasEventProgram.Evaluation plan,StudioDataInput.Context input,
            java.util.function.Supplier<StudioDataInput.Context> fresh,CanvasEffectEngine.Holders holders,
            BooleanSupplier current,Set<JavaScriptRole> unavailable){
        public GraphOutput(UUID source,UUID participant,VariableDomain selfDomain,CanvasEventProgram program,CanvasEventProgram.Evaluation plan,StudioDataInput.Context input,java.util.function.Supplier<StudioDataInput.Context> fresh,CanvasEffectEngine.Holders holders,BooleanSupplier current){this(source,participant,selfDomain,program,plan,input,fresh,holders,current,Set.of());}
        public GraphOutput{Objects.requireNonNull(source);Objects.requireNonNull(participant);Objects.requireNonNull(program);Objects.requireNonNull(plan);Objects.requireNonNull(input);Objects.requireNonNull(fresh);Objects.requireNonNull(holders);Objects.requireNonNull(current);unavailable=Set.copyOf(unavailable);}
    }
    private record GraphCapture(GraphOutput output,Map<StudioDataInput.Subject,VariableHolder> holders,
            Map<StudioDataInput.Subject,HolderStamp> stamps,Map<VariableId,VariableDefinition> definitions,
            List<Read> reads,List<SpatialRead> regions,List<Invocation> scripts,Map<JavaScriptRole,VariableDomain> nativeDomains){}
    private record GraphWork(GraphCapture capture,List<CanvasEventProgram.Effect> effects){}

    /** Resolve code away from the game thread, then run one existing transactional settlement.
     * No progress, credit or ordinary output is committed while proposals are incomplete. */
    public static CompletableFuture<Void> executeGraph(List<GraphOutput> outputs,BooleanSupplier current,
            java.util.function.Consumer<List<List<CanvasEventProgram.Effect>>> settle){
        Session session=ExternalJavaScriptRuntime.current;
        try{
            if(session==null)throw new IllegalStateException("代码会话未就绪");serverThread(session);outputs=List.copyOf(outputs);
            if(outputs.size()>MAX_SUBJECTS)throw new IllegalArgumentException("同次代码结算最多 64 个输出上下文");
            if(!current.getAsBoolean())throw new IllegalStateException("代码来源已变化；本次未执行");
            var work=new ArrayList<GraphWork>();int scriptCount=0,effectCount=0;
            var participants=new LinkedHashMap<UUID,List<UUID>>();
            for(var output:outputs){
                if(!output.current().getAsBoolean())throw new IllegalStateException("原对象或执行上下文已变化；本次未执行");
                if(output.plan().scripts().size()>MAX_SCRIPTS)throw new IllegalArgumentException("单个输出最多 16 张代码卡");
                scriptCount+=output.plan().scripts().size();effectCount+=output.plan().effects().size();
                if(scriptCount>MAX_BATCH_SCRIPTS||effectCount>MAX_EFFECTS)throw new IllegalArgumentException("代码批次容量超限；整次未执行");
                var capture=captureGraph(output);work.add(new GraphWork(capture,new ArrayList<>(output.plan().effects())));
                var lane=UUID.nameUUIDFromBytes((output.source()+":"+output.participant()).getBytes(StandardCharsets.UTF_8));
                var ids=participants.computeIfAbsent(lane,k->new ArrayList<>());
                for(var call:output.plan().scripts())if(!ids.contains(call.script().id()))ids.add(call.script().id());
            }
            if(scriptCount==0){for(var lane:work)validateGraph(lane.capture());settle.accept(work.stream().map(w->List.copyOf(w.effects())).toList());return CompletableFuture.completedFuture(null);}
            var requests=new HashMap<String,JavaScriptInvocation>();
            for(var lane:work)for(var invocation:lane.capture().scripts()){
                String key=lane.capture().output().source()+":"+lane.capture().output().participant()+":"+invocation.call().script().id();
                var previous=requests.putIfAbsent(key,invocation.request());if(previous!=null&&!previous.equals(invocation.request()))throw new IllegalArgumentException("同一代码卡的共享来源出现不一致快照，整次未执行");
            }
            var accepted=session;var result=new CompletableFuture<Void>();
            var rule=UUID.nameUUIDFromBytes(outputs.stream().map(GraphOutput::source).distinct().sorted().toList().toString().getBytes(StandardCharsets.UTF_8));
            var cascade=session.causality.claimBatch(rule,participants);UUID token=track(session,result);session.submitted.incrementAndGet();
            var count=new AtomicInteger(effectCount);CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
            // Shared terminal code is evaluated once per source/participant and exact snapshot.
            var cache=new HashMap<String,CompletableFuture<JavaScriptResult>>();
            for(var lane:work)for(var invocation:lane.capture().scripts()){
                String key=lane.capture().output().source()+":"+lane.capture().output().participant()+":"+invocation.call().script().id();
                chain=chain.thenCompose(nothing->{
                    if(result.isDone())throw new CancellationException("代码结算已取消");
                    var future=cache.computeIfAbsent(key,k->accepted.service().thenCompose(service->service.submit(invocation.request(),RUN_LIMIT)));
                    return future.thenAccept(proposal->{requireSuccess(proposal);int index=0;
                        for(var action:proposal.actions()){
                            var effect=graphEffect(lane.capture(),invocation.call(),action,index++);
                            if(lane.capture().output().program().event()==com.reality.core.event.EventType.CONDITION_SUSTAINED
                                    &&(effect.status()==null&&effect.nativeStatus()==null||effect.status()!=null&&!effect.status().enabled()||effect.nativeStatus()!=null&&!effect.nativeStatus().enabled()))
                                throw new IllegalArgumentException("持续代码只能续加状态；普通加减与清除请用动作或周期");
                            lane.effects().add(effect);if(count.incrementAndGet()>MAX_EFFECTS)throw new IllegalArgumentException("代码批次输出超过 2048 项");
                        }
                    });
                });
            }
            chain.whenComplete((ignored,failure)->{
                if(failure!=null){cascade.fail();finish(accepted,token,result,failure,false);return;}
                if(accepted.closed||ExternalJavaScriptRuntime.current!=accepted){cascade.fail();finish(accepted,token,result,new IllegalStateException("世界会话已变化；本次未提交"),false);return;}
                try{accepted.server.execute(accepted.causality.wrap(cascade,()->{
                    try{
                        serverThread(accepted);cascade.requireValid();
                        if(result.isDone()||accepted.closed||ExternalJavaScriptRuntime.current!=accepted||!current.getAsBoolean())throw new IllegalStateException("代码已取消、停用或重发；本次未提交");
                        for(var lane:work)validateGraph(lane.capture());
                        settle.accept(work.stream().map(w->List.copyOf(w.effects())).toList());finish(accepted,token,result,null,true);
                    }catch(Exception error){cascade.fail();finish(accepted,token,result,error,false);}
                }));}catch(RuntimeException error){cascade.fail();finish(accepted,token,result,error,false);}
            });return result;
        }catch(Exception error){if(session!=null)reject(session,error);return CompletableFuture.failedFuture(error);}
    }
    private static GraphCapture captureGraph(GraphOutput output){
        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
        var ids=new LinkedHashMap<StudioDataInput.Subject,Set<VariableId>>();var holders=new LinkedHashMap<StudioDataInput.Subject,VariableHolder>();
        java.util.function.BiConsumer<StudioDataInput.Subject,VariableId> require=(subject,id)->{
            var holder=output.holders().resolve(subject);if(holder==null)throw new IllegalArgumentException("代码缺少实际角色："+subject);
            subject.domain().require(holder.type());holders.putIfAbsent(subject,holder);ids.computeIfAbsent(subject,k->new HashSet<>());if(id!=null)ids.get(subject).add(id);
        };
        var reads=new ArrayList<Read>();for(var ref:output.program().references()){
            reads.add(new Read(ref,box(ref.read(output.input()))));if(ref.kind()==StudioDataInput.Kind.VARIABLE&&output.holders().resolve(ref.subject())!=null)require.accept(ref.subject(),VariableId.parse(ref.key()));
        }
        for(var effect:output.plan().effects())if(effect.databaseValue()&&!effect.timingValue())require.accept(effect.subject(),VariableId.parse(effect.variable()));
        var invocations=new ArrayList<Invocation>();var nativeDomains=new EnumMap<JavaScriptRole,VariableDomain>(JavaScriptRole.class);
        for(var call:output.plan().scripts()){
            validateNativePermissions(call.script());var snapshots=new EnumMap<JavaScriptRole,JavaScriptSnapshot>(JavaScriptRole.class);var permissions=new EnumMap<JavaScriptRole,JavaScriptAccess>(JavaScriptRole.class);
            for(var entry:call.script().permissions().entrySet()){
                var role=JavaScriptRole.fromWire(entry.getKey());var access=entry.getValue();var values=new HashMap<String,Double>();var bound=new HashSet<String>();
                for(var variable:access.variables().entrySet()){
                    var b=variable.getValue();if(entry.getKey().equals("self")&&b.domain()!=output.selfDomain())throw new IllegalArgumentException("代码自身权限与原对象分区不符");var subject=CanvasJavaScript.subject(entry.getKey(),b.domain());var id=VariableId.parse(b.canonicalId());
                    if(output.unavailable().contains(role)){if(output.holders().resolve(subject)!=null)throw new IllegalArgumentException("已消失角色仍有实际来源，拒绝矛盾代码快照");continue;}require.accept(subject,id);
                    if(output.input().variable(subject,id).isPresent()){bound.add(variable.getKey());if(access.read().contains(variable.getKey()))values.put(variable.getKey(),output.input().variable(subject,id).getAsDouble());}
                }
                if(!access.nativeStatuses().isEmpty()&&!output.unavailable().contains(role)){
                    var subject=CanvasJavaScript.subject(entry.getKey(),VariableDomain.PLAYER);var holder=output.holders().nativeTarget(subject);
                    if(!(holder instanceof NativeStatusTarget))throw new IllegalArgumentException("代码药水权限没有实际生物角色："+entry.getKey());
                    var domain=holder.type()==HolderType.ENTITY?VariableDomain.ENTITY:VariableDomain.PLAYER;require.accept(CanvasJavaScript.subject(entry.getKey(),domain),null);nativeDomains.put(role,domain);
                }
                if(!access.buffs().isEmpty()&&access.variables().isEmpty())throw new IllegalArgumentException("临时数值状态权限需要明确数值分区");
                snapshots.put(role,new JavaScriptSnapshot(values,bound));permissions.put(role,new JavaScriptAccess(access.read(),access.write(),access.nativeStatuses(),access.buffs()));
            }
            invocations.add(new Invocation(call,new JavaScriptInvocation(JavaScriptProgram.of(call.script().source()),snapshots,permissions,output.unavailable())));
        }
        var definitions=new HashMap<VariableId,VariableDefinition>();var stamps=new HashMap<StudioDataInput.Subject,HolderStamp>();
        ids.forEach((subject,variables)->{stamps.put(subject,HolderStamp.capture(holders.get(subject),variables));for(var id:variables){var d=registry.find(id).orElseThrow(()->new IllegalArgumentException("缺少数值定义："+id));if(d.domain()!=subject.domain())throw new IllegalArgumentException("代码分区不匹配："+id);definitions.put(id,d);}});
        var regions=output.program().nodes().stream().map(CanvasEventProgram.Node::region).filter(Objects::nonNull).distinct().map(r->new SpatialRead(r,r.contains(output.input()))).toList();
        return new GraphCapture(output,Map.copyOf(holders),Map.copyOf(stamps),Map.copyOf(definitions),List.copyOf(reads),regions,List.copyOf(invocations),Map.copyOf(nativeDomains));
    }
    private static void validateGraph(GraphCapture capture){
        var output=capture.output();if(!output.current().getAsBoolean())throw new IllegalStateException("原对象、接收者或配置已变化；代码整次未提交");
        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
        for(var d:capture.definitions().entrySet())if(registry.find(d.getKey()).filter(d.getValue()::equals).isEmpty())throw new IllegalStateException("数值定义已变化；代码整次未提交");
        for(var entry:capture.stamps().entrySet()){
            var holder=output.holders().resolve(entry.getKey());if(holder==null||!entry.getValue().matches(holder))throw new IllegalStateException("实际角色、绑定或相关数值已变化；代码整次未提交");
        }
        var fresh=output.fresh().get();
        for(var read:capture.reads())if(read.reference().kind()!=StudioDataInput.Kind.TIMER&&!Objects.equals(read.value(),box(read.reference().read(fresh))))throw new IllegalStateException("代码条件输入已变化；整次未提交");
        for(var read:capture.regions())if(!Objects.equals(read.inside(),read.region().contains(fresh)))throw new IllegalStateException("代码范围检查结果已变化；整次未提交");
    }
    private static CanvasEventProgram.Effect graphEffect(GraphCapture capture,CanvasEventProgram.ScriptCall call,JavaScriptAction action,int index){
        var roleName=action.target().wireName();var access=call.script().permissions(roleName);VariableDomain domain;
        if(action.operation()==JavaScriptAction.Operation.STATUS){
            // This conversion runs on the worker completion thread. Never resolve a
            // live Player/Level/holder here; capture only the domain on the server thread.
            domain=capture.nativeDomains().get(action.target());if(domain==null)throw new IllegalArgumentException("代码没有实际药水目标");
        }else{var b=access.variables().get(action.variable());if(b==null)throw new IllegalArgumentException("代码输出没有授权数值映射");domain=b.domain();}
        var role=CanvasJavaScript.subject(roleName,domain).role();if(role==StudioDataInput.Role.DEFAULT)role=null;
        String source="javascript:"+call.script().id()+":"+index;
        if(action.operation()==JavaScriptAction.Operation.STATUS)return new CanvasEventProgram.Effect("status",domain,null,0,call.priority(),null,source,role,null,new CanvasEventProgram.NativeStatus(action.statusId(),action.durationTicks(),(int)action.value(),true));
        var binding=access.variables().get(action.variable());return new CanvasEventProgram.Effect(action.operation().name().toLowerCase(Locale.ROOT),domain,binding.canonicalId(),action.value(),call.priority(),null,source,role,action.operation()==JavaScriptAction.Operation.BUFF?new CanvasEventProgram.Status(action.statusId(),action.durationTicks(),true):null,null);
    }

    /** The future succeeds only after the whole batch commits, and fails for stale/rejected/failed batches. */
    public static CompletableFuture<Void> execute(ExternalRule rule,ServerPlayer actor,CanvasEventProgram.Evaluation plan,BlueprintContext input,BooleanSupplier stillCurrent){
        return executeBatch(rule,List.of(new Request(actor,plan,input)),stillCurrent);
    }
    /** Skip new clock pulses while this rule's previous batch is in flight. Never queue catch-up. */
    public static CompletableFuture<Void> executeScheduled(ExternalRule rule,List<ServerPlayer> players,BooleanSupplier stillCurrent){
        Session session=current;UUID lease=UUID.randomUUID();boolean acquired=false;
        try{
            if(session==null)throw new IllegalStateException("代码会话未就绪");serverThread(session);
            if(!rule.scheduledJavaScript())throw new IllegalArgumentException("此规则不是代码定时入口");
            long now=session.server.overworld().getGameTime();var stamp=new ClockStamp(rule.generation(),now);
            if(stamp.equals(session.lastClock.get(rule.id())))return CompletableFuture.completedFuture(null);
            session.lastClock.put(rule.id(),stamp);
            if(session.clockPending.putIfAbsent(rule.id(),lease)!=null){session.skippedBusy.incrementAndGet();return CompletableFuture.completedFuture(null);}
            acquired=true;
            if(players.size()>MAX_SUBJECTS)throw new IllegalArgumentException("单次代码定时批次最多选择 64 名玩家；本轮未执行");
            var requests=new ArrayList<Request>();
            for(var player:players){
                var input=new BlueprintContext(ItemStack.EMPTY,player==null?session.server.overworld():player.level(),player,rule.program().events().getFirst().references());
                requests.add(new Request(player,rule.program().events().getFirst().evaluatePlan(input),input));
            }
            var accepted=session;
            return executeBatch(rule,requests,stillCurrent,()->accepted.clockPending.remove(rule.id(),lease));
        }catch(Exception error){if(session!=null){if(acquired)session.clockPending.remove(rule.id(),lease);reject(session,error);}return CompletableFuture.failedFuture(error);}
    }
    /** Release clock stamps for deleted/replaced rules; in-flight leases release on their own callbacks. */
    public static void retainRules(Set<UUID> rules){var session=current;if(session==null)return;serverThread(session);session.lastClock.keySet().retainAll(rules);}
    private static CompletableFuture<Void> executeBatch(ExternalRule rule,List<Request> requests,BooleanSupplier stillCurrent){
        return executeBatch(rule,requests,stillCurrent,()->{});
    }
    private static CompletableFuture<Void> executeBatch(ExternalRule rule,List<Request> requests,BooleanSupplier stillCurrent,Runnable retired){
        Session session=current;
        try{
            if(session==null)throw new IllegalStateException("JavaScript 世界会话未就绪");session=require(session.server);serverThread(session);
            if(!rule.enabled()||rule.combination()!=null||rule.changeWatch()!=null||rule.budget()!=null)throw new IllegalArgumentException("代码批次需要启用的无累计、延迟、储量入口");
            ExternalRule.validateJavaScriptEntry(rule.event(),rule.scope(),rule.mounts(),rule.combination(),rule.changeWatch());
            if(requests.size()>MAX_SUBJECTS)throw new IllegalArgumentException("代码批次对象数量超限");
            if(!rule.scheduledJavaScript()&&requests.size()!=1||rule.scope().equals("world")&&requests.size()!=1)throw new IllegalArgumentException("代码事件执行对象无效");
            if(!stillCurrent.getAsBoolean())throw new IllegalStateException("规则版本已变化；本次未执行");
            validateNativeStatuses(rule);
            var work=new ArrayList<Work>();var participants=new LinkedHashMap<UUID,List<UUID>>();int scripts=0,staticEffects=0;
            for(var request:requests){
                var actor=request.actor();var plan=request.plan();
                if(rule.scope().equals("world")?actor!=null:actor==null||actor.getServer()!=session.server)throw new IllegalArgumentException("代码事件缺少原执行者或错误借用了玩家");
                if(plan.scripts().size()>MAX_SCRIPTS)throw new IllegalArgumentException("单个执行对象代码卡超过 16 张");
                scripts+=plan.scripts().size();staticEffects+=plan.effects().size();
                if(scripts>MAX_BATCH_SCRIPTS||staticEffects>MAX_EFFECTS)throw new IllegalArgumentException("代码批次容量超限；整批未执行");
                if(plan.scripts().isEmpty()&&plan.effects().isEmpty())continue;
                UUID identity=actor==null?WORLD_ACTOR:actor.getUUID();
                if(participants.putIfAbsent(identity,plan.scripts().stream().map(call->call.script().id()).toList())!=null)throw new IllegalArgumentException("代码批次不能重复选择同一执行者");
                work.add(new Work(actor,capture(session,rule,actor,plan,request.input()),new ArrayList<>(plan.effects())));
            }
            if(work.isEmpty()){retired.run();return CompletableFuture.completedFuture(null);}
            var result=new CompletableFuture<Void>();var accepted=session;
            var cascade=session.causality.claimBatch(rule.id(),participants);
            UUID token=track(session,result);session.submitted.incrementAndGet();
            var effectCount=new AtomicInteger(staticEffects);CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
            for(var subject:work)for(var invocation:subject.capture().scripts())chain=chain.thenCompose(nothing->{
                if(result.isDone())throw new CancellationException("调用方已取消代码批次");
                return accepted.service().thenCompose(service->{if(result.isDone())throw new CancellationException("调用方已取消代码批次");return service.submit(invocation.request(),RUN_LIMIT);}).thenAccept(output->{
                requireSuccess(output);int index=0;for(var action:output.actions()){subject.effects().add(effect(invocation.call(),action,index++));if(effectCount.incrementAndGet()>MAX_EFFECTS)throw new IllegalArgumentException("代码批次输出超过 2048 项");}
            });});
            chain.whenComplete((ignored,failure)->{
                if(failure!=null){cascade.fail();finish(accepted,token,result,failure,false);retired.run();return;}
                if(accepted.closed||current!=accepted){cascade.fail();finish(accepted,token,result,new IllegalStateException("会话已变化；本次未提交"),false);retired.run();return;}
                try{accepted.server.execute(accepted.causality.wrap(cascade,()->{
                    try{
                        if(result.isDone()){cascade.fail();finish(accepted,token,result,new CancellationException("调用方已取消代码批次；本次未提交"),false);return;}serverThread(accepted);cascade.requireValid();
                        if(accepted.closed||current!=accepted||!stillCurrent.getAsBoolean())throw new IllegalStateException("规则已停用、重发或世界会话已变化；本次未提交");
                        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
                        var batches=new ArrayList<List<CanvasEffectEngine.Write>>();
                        for(var subject:work){
                            validateCapture(accepted,subject);
                            for(var effect:subject.effects())if(effect.nativeStatus()!=null)validateNativeId(effect.nativeStatus().id());
                            batches.add(com.reality.common.creator.rule.ExternalRuleEffects.plan(rule,subject.effects(),subject.capture().holders(),registry::find));
                        }
                        ENGINE.apply(CanvasEffectBatch.merge(batches));
                        finish(accepted,token,result,null,true);
                    }catch(Exception error){cascade.fail();finish(accepted,token,result,error,false);}finally{retired.run();}
                }));}catch(RuntimeException error){cascade.fail();finish(accepted,token,result,error,false);retired.run();}
            });return result;
        }catch(Exception error){retired.run();if(session!=null)reject(session,error);return CompletableFuture.failedFuture(error);}
    }
    private static void validateCapture(Session session,Work subject){
        var actor=subject.actor();var capture=subject.capture();
        if(actor!=null&&(actor.getServer()!=session.server||session.server.getPlayerList().getPlayer(actor.getUUID())!=actor||actor.isRemoved()||!actor.isAlive()||!actor.level().dimension().location().toString().equals(capture.dimension())))throw new IllegalStateException("原执行者已离线、死亡、重生或换维度；整批未提交");
        var registry=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry();
        for(var definition:capture.definitions().entrySet())if(registry.find(definition.getKey()).filter(definition.getValue()::equals).isEmpty())throw new IllegalStateException("数值定义已变化；本次未提交");
        for(var stamp:capture.stamps().entrySet())if(!stamp.getValue().matches(capture.holders().get(stamp.getKey())))throw new IllegalStateException("相关数值、绑定或临时状态已变化；本次未提交");
        var fresh=new BlueprintContext(ItemStack.EMPTY,actor==null?session.server.overworld():actor.level(),actor,capture.reads().stream().map(Read::reference).toList());
        for(var read:capture.reads())if(!Objects.equals(read.value(),box(read.reference().read(fresh))))throw new IllegalStateException("条件输入已变化；本次未提交");
        // A move within the same region is not stale; changing the selected branch is.
        for(var read:capture.regions())if(!Objects.equals(read.inside(),read.region().contains(fresh)))throw new IllegalStateException("范围检查结果已变化；本次未提交");
    }
    private static Capture capture(Session session,ExternalRule rule,ServerPlayer actor,CanvasEventProgram.Evaluation plan,BlueprintContext input){
        var mod=RealityMod.getInstance();var registry=mod.getPlayerStateManager().getVariableRegistry();var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
        if(actor!=null)holders.put(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(actor));holders.put(VariableDomain.WORLD,mod.getHolderBridge().ofLevel(session.server.overworld()));
        var ids=new EnumMap<VariableDomain,Set<VariableId>>(VariableDomain.class);holders.keySet().forEach(domain->ids.put(domain,new HashSet<>()));
        var reads=new ArrayList<Read>();for(var program:rule.program().events())for(var ref:program.references()){
            if(!ids.containsKey(ref.source())||ref.role()!=null&&ref.role()!=StudioDataInput.Role.ACTOR)throw new IllegalArgumentException("全局代码条件仅支持发起者和世界");
            reads.add(new Read(ref,box(ref.read(input))));if(ref.kind()==StudioDataInput.Kind.VARIABLE)ids.get(ref.source()).add(VariableId.parse(ref.key()));
        }
        for(var effect:plan.effects()){
            if(!ids.containsKey(effect.target())||effect.role()!=null&&effect.role()!=StudioDataInput.Role.ACTOR)throw new IllegalArgumentException("全局代码输出仅支持发起者和世界");
            if(effect.databaseValue()&&!effect.timingValue())ids.get(effect.target()).add(VariableId.parse(effect.variable()));
        }
        var invocations=new ArrayList<Invocation>();
        for(var call:plan.scripts()){
            var snapshots=new EnumMap<JavaScriptRole,JavaScriptSnapshot>(JavaScriptRole.class);var permissions=new EnumMap<JavaScriptRole,JavaScriptAccess>(JavaScriptRole.class);
            for(var entry:call.script().permissions().entrySet()){
                JavaScriptRole role=JavaScriptRole.fromWire(entry.getKey());VariableDomain domain=switch(role){case ACTOR->VariableDomain.PLAYER;case WORLD->VariableDomain.WORLD;default->throw new IllegalArgumentException("全局代码只支持 actor/world");};
                var access=entry.getValue();var holder=holders.get(domain);var values=new HashMap<String,Double>();var bindings=new HashSet<String>();
                if(holder==null)throw new IllegalArgumentException("世界独立代码没有玩家权限对象");
                for(var binding:access.variables().entrySet()){
                    if(binding.getValue().domain()!=domain)throw new IllegalArgumentException("代码权限与数值分区不符");var id=VariableId.parse(binding.getValue().canonicalId());ids.get(domain).add(id);
                    if(holder.getRaw(id).isPresent()){bindings.add(binding.getKey());if(access.read().contains(binding.getKey()))holder.effectiveRaw(id).ifPresent(value->values.put(binding.getKey(),value));}
                }
                snapshots.put(role,new JavaScriptSnapshot(values,bindings));permissions.put(role,new JavaScriptAccess(access.read(),access.write(),access.nativeStatuses(),access.buffs()));
            }
            invocations.add(new Invocation(call,new JavaScriptInvocation(JavaScriptProgram.of(call.script().source()),snapshots,permissions)));
        }
        var stamps=new EnumMap<VariableDomain,HolderStamp>(VariableDomain.class);var definitions=new HashMap<VariableId,VariableDefinition>();
        ids.forEach((domain,variables)->{stamps.put(domain,HolderStamp.capture(holders.get(domain),variables));for(var id:variables){var definition=registry.find(id).orElseThrow(()->new IllegalArgumentException("缺少数值定义："+id));if(definition.domain()!=domain)throw new IllegalArgumentException("数值定义与代码分区不符："+id);definitions.put(id,definition);}});
        var regions=new LinkedHashSet<CanvasRegion>();
        for(var program:rule.program().events())for(var node:program.nodes())if(node.region()!=null)regions.add(node.region());
        var mount=rule.mounts()==null?null:rule.mounts().range();
        if(mount!=null&&mount.enabled()){
            if(!Boolean.TRUE.equals(mount.region().contains(input)))throw new IllegalStateException("事件发起者不在要求范围内；本次未执行");
            regions.add(mount.region());
        }
        var spatial=regions.stream().map(region->new SpatialRead(region,region.contains(input))).toList();
        return new Capture(Map.copyOf(holders),Map.copyOf(stamps),Map.copyOf(definitions),List.copyOf(reads),spatial,List.copyOf(invocations),(actor==null?session.server.overworld():actor.level()).dimension().location().toString());
    }
    private static CanvasEventProgram.Effect effect(CanvasEventProgram.ScriptCall call,JavaScriptAction action,int index){
        var domain=action.target()==JavaScriptRole.WORLD?VariableDomain.WORLD:action.target()==JavaScriptRole.ACTOR?VariableDomain.PLAYER:null;
        if(domain==null)throw new IllegalArgumentException("全局代码输出没有已授权目标");
        var role=domain==VariableDomain.PLAYER?StudioDataInput.Role.ACTOR:null;String source="javascript:"+call.script().id()+":"+index;
        if(action.operation()==JavaScriptAction.Operation.STATUS)return new CanvasEventProgram.Effect("status",domain,null,0,call.priority(),null,source,role,null,new CanvasEventProgram.NativeStatus(action.statusId(),action.durationTicks(),(int)action.value(),true));
        var binding=call.script().permissions(action.target().wireName()).variables().get(action.variable());if(binding==null||binding.domain()!=domain)throw new IllegalArgumentException("代码输出缺少规范数值映射");
        return new CanvasEventProgram.Effect(action.operation().name().toLowerCase(Locale.ROOT),domain,binding.canonicalId(),action.value(),call.priority(),null,source,role,
            action.operation()==JavaScriptAction.Operation.BUFF?new CanvasEventProgram.Status(action.statusId(),action.durationTicks(),true):null,null);
    }
    private static Double box(OptionalDouble value){return value.isPresent()?value.getAsDouble():null;}
    private static void requireSuccess(JavaScriptResult result){if(!result.successful())throw new IllegalStateException("JavaScript "+result.outcome()+"："+result.error());}
    private static String message(Throwable error){while((error instanceof CompletionException||error instanceof ExecutionException)&&error.getCause()!=null)error=error.getCause();String text=Objects.toString(error.getMessage(),error.getClass().getSimpleName());return text.substring(0,Math.min(512,text.length()));}
    private static void finish(Session session,UUID token,CompletableFuture<Void> result,Throwable error,boolean committed){
        if(!session.pending.remove(token,result))return;
        if(error==null){if(committed)session.committed.incrementAndGet();result.complete(null);}
        else{reject(session,error);result.completeExceptionally(error);}
    }
    private static void reject(Session session,Throwable error){session.rejected.incrementAndGet();session.lastError=message(error);long now=System.currentTimeMillis(),previous=session.warnings.get();if(now-previous>=5000&&session.warnings.compareAndSet(previous,now))RealityMod.LOGGER.warn("JavaScript batch rejected; no replay: {}",session.lastError);}
    public static void restart(MinecraftServer server){var session=require(server);serverThread(session);if(!session.pending.isEmpty())throw new IllegalStateException("代码批次尚未结束，不能重启");var service=session.service;if(service==null)throw new IllegalStateException("独立代码服务尚未加载成功；请先检查运行包或重新加载世界");service.restart();session.phase="ready";session.lastError="";}
    /** The caller must enforce OP permission; this contains creator diagnostics, never public resource data. */
    public static JsonObject status(MinecraftServer server){var session=require(server);var out=new JsonObject();out.addProperty("session",session.id.toString());out.addProperty("phase",session.phase);out.addProperty("pending",session.pending.size());out.addProperty("submitted",session.submitted.get());out.addProperty("committed",session.committed.get());out.addProperty("rejected",session.rejected.get());out.addProperty("validations",session.validations.get());out.addProperty("clockPending",session.clockPending.size());out.addProperty("skippedBusyClockPulses",session.skippedBusy.get());out.addProperty("lastError",session.lastError);if(session.service!=null)out.add("worker",new Gson().toJsonTree(session.service.snapshot()));return out;}
}
