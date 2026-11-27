package com.reality.neoforge.creator.building;
import com.reality.common.diagnostics.BuildingFlowTrace;
import java.io.IOException;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingCacheBudget;
import com.reality.common.creator.building.cache.BuildingCacheInventoryHint;
import com.reality.common.creator.building.cache.BuildingLayerCompiler;
import com.reality.common.creator.building.cache.BuildingSectionManifest;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Background, authorized content offers. Cold paths keep vanilla updates; verified warm paths send hashes. */
@EventBusSubscriber(modid="reality")
public final class BuildingCacheServer {
    // A one/few-block native packet is smaller than a hash + owner + session envelope.
    // Do not allocate a 4096-cell snapshot or schedule compression for these cheap local edits.
    static final int MIN_CACHE_CELLS=64;
    private static MinecraftServer server;private static String scope="";private static long sequence;private static volatile long generation;
    private static final Map<UUID,Session> sessions=new ConcurrentHashMap<>();
    private static final Map<UUID,Long> cleanCooldown=new LinkedHashMap<>();
    // 复用的编码字节不等于公开下载权限；每名玩家仍由自己的会话、offer 和流量预算限制。
    private static final Map<Raw,Encoded> encoded=new LinkedHashMap<>(64,.75f,true);
    private static final Map<String,Encoded> blobs=new HashMap<>();
    private static final Map<String,Encoded> bulkBlobs=new LinkedHashMap<>(64,.75f,true);
    private static long bulkBytes;
    // Constant content is connection-independent text + ownership, not player authorization.
    // Keep a small bounded cache; every USE still validates the recipient's live view.
    private static final Map<BuildingBulkSection.Uniform,BuildingBulkSection.Prepared> uniformBulk=new LinkedHashMap<>(64,.75f,true);
    private static final Map<BuildingBulkSection.Uniform,BuildingBulkSection.Prepared> constantFiles=new LinkedHashMap<>(64,.75f,true);
    private static final Map<String,BuildingBulkSection.Prepared> preparedSources=new LinkedHashMap<>(64,.75f,true);
    private static int preparedSourceBytes;
    private record Watcher(UUID player,UUID session,ResourceLocation dimension,String owner,SectionPos section){}
    private static final Map<Raw,List<Watcher>> encoding=new HashMap<>();
    private static ThreadPoolExecutor worker;private static long retained;
    private static BuildingTransferWorkers encodeAllocation;
    // Weak descriptor identities do not pin recordings after a card edit/deletion.
    private record PlanKey(List<Long> slices){}
    private static final Map<com.reality.common.creator.building.BuildingScene.ProjectionSlice,Long> sliceIds=new WeakHashMap<>();
    private static final Map<PlanKey,BuildingLayerCompiler.Compiled> plans=new LinkedHashMap<>(64,.75f,true);
    private static final Map<PlanKey,List<Watcher>> planning=new HashMap<>();
    private static final Set<PlanKey> unsupportedPlans=new LinkedHashSet<>();
    private static long sliceSequence,planBytes,manifestUses;private static int queuedLayers;
    private static BuildingCacheBudget requests=new BuildingCacheBudget(400,800,System.nanoTime());
    private static BuildingCacheBudget bytes=new BuildingCacheBudget(4*1048576,4*1048576,System.nanoTime());
    private static java.util.concurrent.atomic.AtomicInteger queued=new java.util.concurrent.atomic.AtomicInteger();
    private static final class Raw {
        final BlockState[] states;final BitSet managed;final int hash;
        Raw(BlockState[] states,BitSet managed){this.states=states;this.managed=managed;hash=31*Arrays.hashCode(states)+managed.hashCode();}
        @Override public int hashCode(){return hash;}
        @Override public boolean equals(Object other){return other==this||other instanceof Raw r&&hash==r.hash&&managed.equals(r.managed)&&Arrays.equals(states,r.states);}
    }
    private record Encoded(String hash,byte[] data){}
    private record Offer(String hash,String owner,long viewRevision){
        boolean current(ServerPlayer p){
            return viewRevision==BuildingSceneService.cacheRevision(p)&&owner.equals(BuildingSceneService.cacheOwners(p));
        }
    }
    private record Used(ResourceLocation dimension,long section,String hash,boolean manifest){}
    private record SectionKey(ResourceLocation dimension,long section){}
    private static final class BulkJob {
        final long traceId=BuildingFlowTrace.id();
        final long revision; final int started;
        final net.minecraft.world.level.chunk.PalettedContainer<BlockState> original;
        BuildingBulkSection.Prepared result; boolean failed;
        BulkJob(long revision,int started,net.minecraft.world.level.chunk.PalettedContainer<BlockState> original){this.revision=revision;this.started=started;this.original=original;}
    }
    private static final class Session {
        final Set<String> sentLight=new LinkedHashSet<>();
        final UUID id=UUID.randomUUID();final BuildingCacheBudget requests=new BuildingCacheBudget(64,128,System.nanoTime());
        final BuildingCacheBudget bytes=new BuildingCacheBudget(512*1024,512*1024,System.nanoTime());
        final Map<String,Offer> offered=new LinkedHashMap<>();final Map<String,Offer> outgoing=new LinkedHashMap<>();
        final Set<String> known=new LinkedHashSet<>();volatile boolean ready;long cleanUntil,cleanToken;int cleanCount;
        final Map<SectionKey,Long> latestUses=new HashMap<>();
        final BuildingUseHistory<Used> used=new BuildingUseHistory<>(4096,
                (id,use)->latestUses.remove(new SectionKey(use.dimension,use.section),id));
        final Set<SectionKey> nativeFallback=new LinkedHashSet<>();
        final Map<SectionKey,BulkJob> bulk=new HashMap<>();
        final NavigableSet<Long> bulkInFlight=new TreeSet<>(),airInFlight=new TreeSet<>(),batchAirInFlight=new TreeSet<>();volatile boolean bulkWindow;
        final BuildingProgressMailbox progress=new BuildingProgressMailbox();
        final BuildingProgressMailbox admitted=new BuildingProgressMailbox();
        final NavigableSet<Long> awaitingApply=new TreeSet<>();
        final List<com.reality.neoforge.network.creator.BuildingAirBatchPayload.Entry> airBatch=new ArrayList<>();
        ResourceLocation airDimension;String airHash,airOwner;byte[] airData;
        boolean clientSources, pipelinedSource, fileSources;
        final List<BuildingReferenceBatchPayload.Entry> references=new ArrayList<>();
        final Set<String> referenceHashes=new HashSet<>();
        ResourceLocation referenceDimension;String referenceOwner;
        boolean sameReferences(ResourceLocation dimension,String owner){
            return !references.isEmpty()&&dimension.equals(referenceDimension)&&owner.equals(referenceOwner);
        }
        final java.util.concurrent.atomic.AtomicReference<BuildingCacheInventoryHint> inventoryHint=new java.util.concurrent.atomic.AtomicReference<>();
        final Set<String> missingOnDisk=new HashSet<>();
        boolean ignoreInventory;
        // Slot 9 is the historical dispatch-deadline counter in saved benchmark reports.
        final long[] bulkStats=new long[18];
        final java.util.concurrent.atomic.AtomicInteger queued=new java.util.concurrent.atomic.AtomicInteger();
    }
    private BuildingCacheServer(){}
    record BulkDiagnostics(long sent,long uniformHits,long jobs,long waitCompute,long waitSlots,long waitWindow,long waitBytes,long sendLimit,long prepareNanos,long deadlineStops,long airSent,long airBatches,long sourceUses,long sourceFills,long diskReferences,long sourceJobs,long sourceNanos,long referenceBatches){}
    static BulkDiagnostics bulkDiagnostics(ServerPlayer p){var s=sessions.get(p.getUUID());var a=s==null?new long[18]:s.bulkStats;return new BulkDiagnostics(a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10],a[11],a[12],a[13],a[14],a[15],a[16],a[17]);}
    record FlowDiagnostics(int preparing,int ready,int inFlight,int air,int known,int outgoing,int workerQueued,int workerActive,int workerPeak){}
    static FlowDiagnostics flowDiagnostics(ServerPlayer p){var s=sessions.get(p.getUUID());int ready=0;if(s!=null)for(var job:s.bulk.values())if(job.result!=null)ready++;return new FlowDiagnostics(s==null?0:s.bulk.size(),ready,s==null?0:s.bulkInFlight.size(),s==null?0:s.airInFlight.size(),s==null?0:s.known.size(),s==null?0:s.outgoing.size(),worker==null?0:worker.getQueue().size(),worker==null?0:worker.getActiveCount(),worker==null?0:worker.getLargestPoolSize());}
    public static void start(MinecraftServer current,Path data){
        stop();server=current;queued=new java.util.concurrent.atomic.AtomicInteger();requests=new BuildingCacheBudget(400,800,System.nanoTime());bytes=new BuildingCacheBudget(4*1048576,4*1048576,System.nanoTime());
        try{
            Path file=data.resolve("building-cache-world.id");for(Path ancestor=data;ancestor!=null;ancestor=ancestor.getParent())if(Files.exists(ancestor,LinkOption.NOFOLLOW_LINKS)){var attrs=Files.readAttributes(ancestor,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);if(attrs.isSymbolicLink()||attrs.isOther())throw new java.io.IOException("Unsafe cache identity path");}
            Files.createDirectories(data);if(Files.isSymbolicLink(file))throw new java.io.IOException("Unsafe cache identity");
            String id;if(Files.exists(file)){if(Files.size(file)>64)throw new java.io.IOException("Invalid cache identity");id=Files.readString(file).trim();UUID.fromString(id);}else{id=UUID.randomUUID().toString();Files.writeString(file,id,StandardOpenOption.CREATE_NEW);}
            scope=BuildingCacheBlob.hash(("building-cache-v1:"+id).getBytes(StandardCharsets.UTF_8));
            int workers=BuildingTransferTuning.encodeThreads();
            boolean singleEncoder=Boolean.getBoolean("reality.outerGodBenchmark")&&"1".equals(System.getenv("RF_OUTER_GOD_SINGLE_ENCODER"));
            encodeAllocation = workers == 1 && !singleEncoder ? new BuildingTransferWorkers(Runtime.getRuntime().availableProcessors(),
                    BuildingTransferTuning.queuedPerEncoder()) : null;
            worker=new ThreadPoolExecutor(workers,workers,1,TimeUnit.SECONDS,new ArrayBlockingQueue<>(BuildingTransferTuning.encodeQueue()),r->{var t=new Thread(r,"Reality-building-cache-encode");t.setDaemon(true);t.setPriority(Thread.NORM_PRIORITY-1);return t;},new ThreadPoolExecutor.AbortPolicy());
            for(var player:current.getPlayerList().getPlayers())hello(player);
        }catch(Exception e){scope="";RealityMod.LOGGER.warn("Building cache disabled; ordinary synchronization retained",e);}
    }
    // 先推进服务代际再关闭执行器，迟到的编码结果即使完成也不能回填新世界／新会话。
    public static void stop(){generation++;if(worker!=null)worker.shutdownNow();worker=null;server=null;scope="";sessions.clear();encoded.clear();blobs.clear();bulkBlobs.clear();uniformBulk.clear();constantFiles.clear();preparedSources.clear();preparedSourceBytes=0;bulkBytes=0;encoding.clear();retained=0;sequence=0;cleanCooldown.clear();sliceIds.clear();plans.clear();planning.clear();unsupportedPlans.clear();sliceSequence=planBytes=manifestUses=0;queuedLayers=0;}
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){if(e.getEntity() instanceof ServerPlayer p)hello(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){sessions.remove(e.getEntity().getUUID());}
    private static void hello(ServerPlayer p){if(scope.isEmpty()||p.getServer()!=server)return;var session=new Session();sessions.put(p.getUUID(),session);send(p,session,BuildingCachePayload.HELLO,0,p.level().dimension().location(),0,"",BuildingCacheRequest.PIPELINED_SOURCE,new byte[0]);}
    private static void send(ServerPlayer p,Session s,int action,long seq,ResourceLocation dim,long section,String hash,String owner,byte[] data){
        if(action==BuildingCachePayload.USE||action==BuildingCachePayload.MANIFEST)BuildingFlowTrace.point("S_SEND",seq,section,hash,0);
        if(action==BuildingCachePayload.USE||action==BuildingCachePayload.MANIFEST){s.progress.sent(seq);s.admitted.sent(seq);}
        PacketDistributor.sendToPlayer(p,new BuildingCachePayload(action,s.id,scope,seq,dim,section,hash,owner,data));
    }
    private static void acknowledge(ServerPlayer p,Session s,BuildingCacheRequest r){send(p,s,BuildingCachePayload.ACK,r.sequence(),p.level().dimension().location(),r.action(),r.hash(),"",new byte[0]);}
    /** Scheduling hints share the existing byte limits instead of opening an unmetered channel. */
    private static boolean reservePreset(Session session,int size){
        if(!session.outgoing.isEmpty())return false;
        long now=System.nanoTime();
        int reserve=com.reality.common.creator.building.cache.BuildingCacheBlob.MAX_COMPRESSED;
        return session.bytes.takeLeaving(size,reserve,now)&&bytes.takeLeaving(size,reserve,now);
    }
    static boolean reserveScheduling(ServerPlayer player,int size){var s=sessions.get(player.getUUID());long now=System.nanoTime();return (s==null||s.bytes.take(size,now))&&bytes.take(size,now);}
    /** Network-thread entry: no world access, no token shared with downloads, no queued game task. */
    public static void progress(ServerPlayer p,BuildingProgressPayload receipt){
        BuildingFlowTrace.point("S_PROGRESS_RECEIVE",receipt.sequence(),0,"",0);
        var s=sessions.get(p.getUUID());
        if(s!=null&&s.ready&&s.bulkWindow&&s.id.equals(receipt.session()))s.progress.offer(receipt.sequence());
    }
    public static void inventoryHint(ServerPlayer p,BuildingCacheInventoryHintPayload packet){
        var session=sessions.get(p.getUUID());
        if(session!=null&&session.id.equals(packet.session()))session.inventoryHint.compareAndSet(null,packet.hint());
    }
    public static void admission(ServerPlayer p,BuildingAdmissionPayload receipt){
        var s=sessions.get(p.getUUID());
        if(s!=null&&s.ready&&s.clientSources&&s.id.equals(receipt.session()))s.admitted.offer(receipt.sequence());
    }
    private static void releaseWindow(Session s,long completed){
        s.bulkInFlight.headSet(completed,true).clear();
        s.airInFlight.headSet(completed,true).clear();
        s.batchAirInFlight.headSet(completed,true).clear();
    }
    private static void completeThrough(Session s,long completed){
        // A receive credit only frees bandwidth. Repair history ages on the actual
        // completion fence; legacy peers keep that fence in bulkInFlight.
        var pending=s.clientSources?s.awaitingApply:s.bulkInFlight;
        s.used.completed(pending.headSet(completed,true));
        releaseWindow(s,completed);
        s.awaitingApply.headSet(completed,true).clear();
    }
    private static void drainProgress(ServerPlayer p,Session s){
        long admitted=s.admitted.take();
        // Keep outstanding repair identities until placement is confirmed. A stalled
        // client can never pin an unbounded sequence history by sending receipts.
        int repairLimit=s.pipelinedSource?2*(BuildingCacheRequest.STRUCTURE_WINDOW+BuildingCacheRequest.AIR_WINDOW):2048;
        if(admitted>0&&s.awaitingApply.size()<repairLimit){
            BuildingFlowTrace.point("S_ADMITTED",admitted,0,"",s.bulkInFlight.size());
            releaseWindow(s,admitted);
        }
        long completed=s.progress.take();if(completed==0)return;
        BuildingFlowTrace.point("S_PROGRESS_DRAIN",completed,0,"",s.bulkInFlight.size());
        completeThrough(s,completed);
        send(p,s,BuildingCachePayload.ACK,completed,p.level().dimension().location(),BuildingCacheRequest.READY,BuildingCacheRequest.BULK_WINDOW,"",new byte[0]);
    }
    public static Runnable admit(ServerPlayer p,BuildingCacheRequest request){
        var s=sessions.get(p.getUUID());long now=System.nanoTime();if(s==null||!s.id.equals(request.session())||!s.requests.take(1,now)||!requests.take(1,now))return null;
        var global=queued;if(s.queued.incrementAndGet()>4){s.queued.decrementAndGet();return null;}if(global.incrementAndGet()>64){global.decrementAndGet();s.queued.decrementAndGet();return null;}
        var released=new java.util.concurrent.atomic.AtomicBoolean();return ()->{if(released.compareAndSet(false,true)){s.queued.decrementAndGet();global.decrementAndGet();}};
    }
    public static void request(ServerPlayer p,BuildingCacheRequest r){
        var s=sessions.get(p.getUUID());if(s==null||p.getServer()!=server||!s.id.equals(r.session()))return;
        if(r.action()==BuildingCacheRequest.READY){
            if(!s.ready){s.bulkWindow=BuildingCacheRequest.BULK_WINDOW.equals(r.hash());
                    s.pipelinedSource=s.bulkWindow&&BuildingCacheRequest.PIPELINED_SOURCE.equals(r.owner())
                            &&p.connection.hasChannel(BuildingAdmissionPayload.TYPE);
                    s.clientSources=(s.pipelinedSource||BuildingCacheRequest.PREPARED_SOURCE.equals(r.owner()))
                    && !(Boolean.getBoolean("reality.outerGodBenchmark")&&"1".equals(System.getenv("RF_OUTER_GOD_SERVER_COMPOSE")));
                    s.fileSources=s.clientSources&&s.pipelinedSource&&p.connection.hasChannel(BuildingReferenceBatchPayload.TYPE);
                    s.ready=true;BuildingSceneService.cacheReady(p);}
            if(s.bulkWindow&&BuildingCacheRequest.BULK_WINDOW.equals(r.hash())&&r.sequence()>0){
                completeThrough(s,Math.min(sequence,r.sequence()));
            }
            acknowledge(p,s,r);return;
        }if(!s.ready)return;
        if(r.action()==BuildingCacheRequest.START_CLEAN){long now=System.nanoTime();if(now<cleanCooldown.getOrDefault(p.getUUID(),Long.MIN_VALUE)){send(p,s,BuildingCachePayload.CLEAN_START,0,p.level().dimension().location(),0,"","",new byte[0]);return;}cleanCooldown.put(p.getUUID(),now+60_000_000_000L);while(cleanCooldown.size()>4096)cleanCooldown.remove(cleanCooldown.keySet().iterator().next());s.cleanUntil=now+300_000_000_000L;s.cleanCount=0;s.cleanToken=++sequence;send(p,s,BuildingCachePayload.CLEAN_START,s.cleanToken,p.level().dimension().location(),0,"","",new byte[0]);return;}
        if(!BuildingCacheBlob.validHash(r.hash()))return;
        if(r.action()==BuildingCacheRequest.FALLBACK){var use=s.used.get(r.sequence());if(use!=null&&use.hash.equals(r.hash())){s.bulkInFlight.remove(r.sequence());s.airInFlight.remove(r.sequence());s.batchAirInFlight.remove(r.sequence());s.awaitingApply.remove(r.sequence());s.used.remove(r.sequence());var key=new SectionKey(use.dimension,use.section);s.latestUses.remove(key,r.sequence());s.known.remove(r.hash());if(use.manifest){s.nativeFallback.add(key);while(s.nativeFallback.size()>4096)s.nativeFallback.remove(s.nativeFallback.iterator().next());}BuildingSceneService.cacheFallback(p,use.dimension,use.section);}acknowledge(p,s,r);return;}
        if(r.action()==BuildingCacheRequest.CLEAN){if(System.nanoTime()>s.cleanUntil||r.sequence()!=s.cleanToken||++s.cleanCount>8192)return;boolean obsolete=BuildingSceneService.cacheOwnersObsolete(r.owner());send(p,s,BuildingCachePayload.CLEAN_REPLY,s.cleanToken,p.level().dimension().location(),0,r.hash(),r.owner(),new byte[]{(byte)(obsolete?1:0)});return;}
        var offer=s.offered.get(r.hash());if(offer==null||!offer.current(p))return;
        if(r.action()==BuildingCacheRequest.HAVE){s.known.add(r.hash());while(s.known.size()>4096)s.known.remove(s.known.iterator().next());s.outgoing.remove(r.hash());acknowledge(p,s,r);}
        if(r.action()==BuildingCacheRequest.NEED){s.known.remove(r.hash());
            if(s.inventoryHint.get()!=null&&!s.ignoreInventory){
                s.missingOnDisk.add(r.hash());if(s.missingOnDisk.size()>=1024){s.ignoreInventory=true;s.missingOnDisk.clear();}
            }
            if(s.outgoing.size()<128||s.outgoing.containsKey(r.hash()))s.outgoing.put(r.hash(),offer);}
    }
    /** False keeps the ordinary packet. Nothing blocks a join or a cold section on disk/network work. */
    public static boolean useOrOffer(ServerPlayer p,SectionPos section,Map<BlockPos,BlockState> changes,Map<BlockPos,Boolean> light){
        var fallbackSession=sessions.get(p.getUUID());if(fallbackSession!=null&&fallbackSession.nativeFallback.remove(new SectionKey(p.level().dimension().location(),section.asLong())))return false;
        if(fallbackSession!=null&&fallbackSession.fileSources)return false;
        if(changes.size()<MIN_CACHE_CELLS)return false;
        var s=sessions.get(p.getUUID());if(s==null||!s.ready||worker==null||changes.values().stream().anyMatch(BlockState::hasBlockEntity))return false;String owner=BuildingSceneService.cacheOwners(p);if(owner.isEmpty())return false;
        var array=new BlockState[4096];var bits=new BitSet(4096);changes.forEach((pos,state)->{int local=SectionPos.sectionRelativePos(pos)&4095;array[local]=state;if(Boolean.TRUE.equals(light.get(pos)))bits.set(local);});
        var key=new Raw(array,bits);var data=encoded.get(key);
        if(data!=null){
            offer(p,s,data,owner,section);
            if(s.known.contains(data.hash)){use(p,s,section,data.hash,owner,BuildingCachePayload.USE,new byte[0]);return true;}
            return false;
        }
        var watcher=new Watcher(p.getUUID(),s.id,p.level().dimension().location(),owner,section);var waiters=encoding.get(key);
        if(waiters!=null){if(waiters.size()<128&&!waiters.contains(watcher))waiters.add(watcher);return false;}
        if(encoding.size()>=32)return false;encoding.put(key,new ArrayList<>(List.of(watcher)));
        MinecraftServer current=server;long run=generation;
        try{worker.execute(()->{
            if(run!=generation||Thread.currentThread().isInterrupted())return;
            Encoded result=null;try{var names=new String[4096];var palette=new IdentityHashMap<BlockState,String>();for(int i=0;i<4096;i++)if(array[i]!=null)names[i]=palette.computeIfAbsent(array[i],BlockStateParser::serialize);var packed=new BuildingCacheBlob(names,bits).encode();result=new Encoded(BuildingCacheBlob.hash(packed),packed);}catch(Exception ignored){/* Cache is optional; ordinary packets already sent. */}
            if(run!=generation||Thread.currentThread().isInterrupted())return;
            final Encoded done=result;current.execute(()->{if(server!=current||generation!=run)return;var watchers=encoding.remove(key);if(done==null||watchers==null)return;encoded.put(key,done);blobs.put(done.hash,done);retained+=32768L+done.data.length;trim();if(encoded.get(key)!=done)return;for(var w:watchers){var live=current.getPlayerList().getPlayer(w.player);var session=sessions.get(w.player);if(live!=null&&session!=null&&session.id.equals(w.session)&&live.level().dimension().location().equals(w.dimension)&&w.owner.equals(BuildingSceneService.cacheOwners(live)))offer(live,session,done,w.owner,w.section);}});
        });}catch(RejectedExecutionException ignored){encoding.remove(key);}return false;
    }
    private static void retainBulk(Encoded blob){
        if(bulkBlobs.put(blob.hash,blob)==null)bulkBytes+=blob.data.length;
        blobs.put(blob.hash,blob);
        while(bulkBlobs.size()>2048||bulkBytes>16L*1048576){var it=bulkBlobs.entrySet().iterator();var old=it.next().getValue();bulkBytes-=old.data.length;blobs.remove(old.hash,old);it.remove();}
    }
    private static void use(ServerPlayer p,Session s,SectionPos section,String hash,String owner,int action,byte[] data){
        use(p,s,section,hash,owner,action,data,false,false);
    }
    private static void use(ServerPlayer p,Session s,SectionPos section,String hash,String owner,int action,byte[] data,boolean bulk,boolean batchAir){
        var dimension=p.level().dimension().location();
        // Uniform baked light already has an exact one-value representation on the client.
        // Only send non-uniform layers, once per geometry, when the existing channel has capacity.
        if(!s.sentLight.contains(hash) && p.connection.hasChannel(com.reality.neoforge.network.creator.BuildingBlockPresetPayload.TYPE)){
            byte[] frame=BuildingSceneService.importedBlockLight(hash);
            if(frame!=null && (frame.length==1 || reservePreset(s,frame.length+64))){
                if(frame.length>1)PacketDistributor.sendToPlayer(p,new com.reality.neoforge.network.creator.BuildingBlockPresetPayload(s.id,hash,frame));
                s.sentLight.add(hash);
                if(s.sentLight.size()>8192)s.sentLight.remove(s.sentLight.iterator().next());
            }
        }
        boolean reference=bulk&&data.length==0&&s.fileSources;
        if(reference){
            if(!s.airBatch.isEmpty()||!s.references.isEmpty()&&!s.sameReferences(dimension,owner))flushAirBatch(p);
        }else if(!s.references.isEmpty()||!batchAir)flushAirBatch(p);
        long seq=++sequence;
        s.latestUses.put(new SectionKey(dimension,section.asLong()),seq);
        s.used.put(seq,new Used(dimension,section.asLong(),hash,bulk||action==BuildingCachePayload.MANIFEST),bulk);
        if(reference){
            s.referenceDimension=dimension;s.referenceOwner=owner;s.referenceHashes.add(hash);
            s.references.add(new BuildingReferenceBatchPayload.Entry(seq,section.asLong(),hash,batchAir));
            if(s.references.size()==BuildingReferenceBatchPayload.LIMIT)flushAirBatch(p);
        }else if(batchAir){
            // Flush on every identity boundary: never share bytes/ownership across views.
            if(!s.airBatch.isEmpty()&&(!dimension.equals(s.airDimension)||!hash.equals(s.airHash)||!owner.equals(s.airOwner)))flushAirBatch(p);
            if(s.airBatch.isEmpty()){s.airDimension=dimension;s.airHash=hash;s.airOwner=owner;s.airData=data;}
            s.airBatch.add(new com.reality.neoforge.network.creator.BuildingAirBatchPayload.Entry(seq,section.asLong()));
            if(s.airBatch.size()==com.reality.neoforge.network.creator.BuildingAirBatchPayload.MAX_ENTRIES)flushAirBatch(p);
        }else send(p,s,action,seq,dimension,section.asLong(),hash,owner,data);
    }
    /** Server-thread only, flushed within the same send pass, before native packets or invalidations. */
    static void flushAirBatch(ServerPlayer p){
        var s=sessions.get(p.getUUID());if(s==null)return;
        if(!s.references.isEmpty()){
            var batch=new BuildingReferenceBatchPayload(s.id,scope,s.referenceDimension,s.referenceOwner,s.references);
            if(BuildingFlowTrace.active())for(var e:batch.entries())BuildingFlowTrace.point(e.air()?"S_SEND_AIR":"S_SEND",e.sequence(),e.section(),e.hash(),0);
            long last=s.references.getLast().sequence();s.progress.sent(last);s.admitted.sent(last);
            s.references.clear();s.referenceHashes.clear();PacketDistributor.sendToPlayer(p,batch);s.bulkStats[17]++;
        }
        if(s.airBatch.isEmpty())return;
        var message=new com.reality.neoforge.network.creator.BuildingAirBatchPayload(s.id,scope,s.airDimension,s.airHash,s.airOwner,s.airBatch,s.airData);
        if(BuildingFlowTrace.active())for(var entry:message.entries())BuildingFlowTrace.point("S_SEND_AIR",entry.sequence(),entry.section(),message.hash(),0);
        s.progress.sent(s.airBatch.getLast().sequence());
        s.admitted.sent(s.airBatch.getLast().sequence());
        s.airBatch.clear();s.airData=null;
        PacketDistributor.sendToPlayer(p,message);s.bulkStats[11]++;
    }
    static boolean batchWindowAllows(int total,int air,int batchAir,boolean nextAirBatch,boolean nextAir){
        if(batchAir<0||batchAir>air||air>total)return false;
        if(nextAirBatch)return batchAir<com.reality.neoforge.network.creator.BuildingAirBatchPayload.SERVER_WINDOW;
        return BuildingBulkSection.windowAllows(total-batchAir,air-batchAir,nextAir);
    }
    /** Reuse the published highest layer only after the caller verifies its whole-section
     * ownership for this player. Cached content never grants permission to download it. */
    private static BuildingBulkSection.Prepared fromSource(BuildingLayerCompiler.Compiled source){
        var content=source.contents().getFirst();
        var hit=preparedSources.get(content.hash());
        if(hit!=null)return hit;
        var mask=source.coverage();
        byte[] data=content.bytes();
        String hash=content.hash();
        var palette=source.palette();
        if(mask.cardinality()<BuildingCacheBlob.CELLS){
            if(data.length>BuildingCacheBlob.MAX_COMPRESSED-4||palette.size()>=256&&!palette.contains("minecraft:air"))return null;
            data=BuildingCacheBlob.withOwnedAir(data);
            hash=BuildingCacheBlob.hash(data);
            var filled=new HashSet<>(palette);filled.add("minecraft:air");palette=Set.copyOf(filled);
            mask.set(0,BuildingCacheBlob.CELLS);
        }
        var result=new BuildingBulkSection.Prepared(hash,data,mask,palette);
        preparedSources.put(content.hash(),result);preparedSourceBytes+=data.length;
        while(preparedSources.size()>2048||preparedSourceBytes>4*1048576){
            var it=preparedSources.values().iterator();preparedSourceBytes-=it.next().bytes().length;it.remove();
        }
        return result;
    }
    /** Dense sections use one versioned cached snapshot, including native restoration outside coverage.
     * Jobs share the existing bounded encoder. A preparing section stays queued; tiny edits never enter here. */
    static ComposeResult useBulk(ServerPlayer p,SectionPos section,BitSet pending){
        return useBulk(p,section,pending,true);
    }
    static ComposeResult useBulk(ServerPlayer p,SectionPos section,BitSet pending,boolean allowSend){
        return useBulk(p,section,pending,allowSend,false);
    }
    static ComposeResult useBulk(ServerPlayer p,SectionPos section,BitSet pending,boolean allowSend,boolean largeBatch){
        var s=sessions.get(p.getUUID());
        int minimum=largeBatch?BuildingBulkSection.LARGE_BATCH_SECTION_CELLS:BuildingBulkSection.MIN_CELLS;
        if(s==null||!s.ready||!s.bulkWindow||worker==null||pending.cardinality()<minimum)return ComposeResult.UNUSED;
        var key=new SectionKey(p.level().dimension().location(),section.asLong());
        if(s.nativeFallback.contains(key))return ComposeResult.UNUSED;
        String owner=BuildingSceneService.cacheOwners(p);
        var layers=BuildingSceneService.bulkLayers(p,section);
        if(owner.length()>8192||layers==null||!BuildingSceneService.cacheSectionSafe(p,section)){s.bulk.remove(key);return ComposeResult.UNUSED;}
        long revision=BuildingSceneService.cacheRevision(p);
        var job=s.bulk.get(key);
        if(job!=null&&job.revision!=revision){s.bulk.remove(key);job=null;}
        var live=p.serverLevel().getChunkSource().getChunkNow(section.x(),section.z());
        if(live==null)return ComposeResult.UNUSED;
        var palette=live.getSection(p.serverLevel().getSectionIndex(section.minBlockY())).getStates();
        var uniform=BuildingBulkSection.uniform(layers,palette,section);
        var reused=uniform==null?null:(s.fileSources?constantFiles:uniformBulk).get(uniform);
        if(uniform!=null&&reused==null&&s.fileSources){
            try{reused=BuildingBulkSection.constantInput(uniform);}catch(IOException unsupported){return ComposeResult.UNUSED;}
            constantFiles.put(uniform,reused);
            if(constantFiles.size()>128)constantFiles.remove(constantFiles.keySet().iterator().next());
        }
        var source=s.clientSources&&reused==null&&!layers.isEmpty()?layers.getFirst().preparedForClient(
                new com.reality.common.creator.building.BuildingScene.Pos(section.x(),section.y(),section.z())):null;
        var direct=source==null?null:fromSource(source);
        if(direct!=null)reused=direct;
        if(job!=null&&reused==null){
            if(job.failed||job.result==null&&server.getTickCount()-job.started>100){s.bulk.remove(key);return ComposeResult.UNUSED;}
            if(job.result==null){s.bulkStats[3]++;return ComposeResult.PREPARING;}
        }
        var result=reused!=null?reused:job==null?null:job.result;
        if(result!=null){
            boolean air=BuildingBulkSection.air(result);
            boolean batchAir=air&&p.connection.hasChannel(com.reality.neoforge.network.creator.BuildingAirBatchPayload.TYPE);
            if(!allowSend&&!air){s.bulkStats[7]++;return ComposeResult.PREPARING;}
            int inFlight=s.bulkInFlight.size(), batchInFlight=s.batchAirInFlight.size();
            boolean capacity=s.pipelinedSource
                    ? (batchAir ? batchInFlight<BuildingCacheRequest.AIR_WINDOW
                                : inFlight-batchInFlight<BuildingCacheRequest.STRUCTURE_WINDOW)
                    : batchWindowAllows(inFlight,s.airInFlight.size(),batchInFlight,batchAir,air);
            if(!capacity){s.bulkStats[5]++;return ComposeResult.PREPARING;}
            if(!BuildingSceneService.cachePaletteSafe(p,result.palette())){s.bulk.remove(key);return ComposeResult.UNUSED;}
            // A constant cache hit was proved against this CURRENT native palette/view above.
            // A normal completed snapshot still needs exact uncovered-cell validation.
            if(reused==null&&!BuildingBulkSection.nativeMatches(job.original,palette,result.managed())){s.bulk.remove(key);return ComposeResult.PREPARING;}
            // USE already has a byte body in protocol v1. Older clients ignore it and retain NEED/DATA fallback.
            // Count the complete envelope as well as its compressed body against existing per-player/global budgets.
            var hint=s.inventoryHint.get();
            boolean diskRef=(direct!=null||s.fileSources)&&!s.ignoreInventory&&hint!=null&&!s.known.contains(result.hash())
                    &&!s.missingOnDisk.contains(result.hash())&&hint.mightContain(result.hash());
            byte[] body=diskRef||s.known.contains(result.hash())?new byte[0]:result.bytes();
            int size=BuildingCachePayload.useBudgetBytes(key.dimension,owner,body.length);
            if(s.fileSources&&body.length==0){
                boolean first=!s.sameReferences(key.dimension,owner);
                size=BuildingReferenceBatchPayload.budgetBytes(first,first||!s.referenceHashes.contains(result.hash()),key.dimension,owner);
            }else if(batchAir){
                boolean sameBatch=!s.airBatch.isEmpty()&&key.dimension.equals(s.airDimension)&&result.hash().equals(s.airHash)&&owner.equals(s.airOwner);
                size=sameBatch?16:com.reality.neoforge.network.creator.BuildingAirBatchPayload.firstEntryBudgetBytes(key.dimension,owner,body.length);
            }
            long now=System.nanoTime();
            if(!s.bytes.take(size,now)||!bytes.take(size,now)){s.bulkStats[6]++;return ComposeResult.PREPARING;}
            var encoded=new Encoded(result.hash(),result.bytes());retainBulk(encoded);
            s.offered.put(encoded.hash,new Offer(encoded.hash,owner,revision));while(s.offered.size()>2048)s.offered.remove(s.offered.keySet().iterator().next());
            use(p,s,section,encoded.hash,owner,BuildingCachePayload.USE,body,true,batchAir);
            BuildingFlowTrace.point("S_ASSIGN",sequence,section.asLong(),encoded.hash,reused!=null||job==null?0:job.traceId);
            // Both complete snapshots and manifests need a native repair after a failed cached application.
            s.bulkInFlight.add(sequence);
            if(s.clientSources)s.awaitingApply.add(sequence);
            if(air){s.airInFlight.add(sequence);s.bulkStats[10]++;}
            if(batchAir)s.batchAirInFlight.add(sequence);
            s.bulkStats[0]++;
            if(direct!=null){s.bulkStats[12]++;if(!direct.hash().equals(source.manifest().result()))s.bulkStats[13]++;}
            else if(reused!=null)s.bulkStats[1]++;
            if(diskRef)s.bulkStats[14]++;
            s.bulk.remove(key);return air?ComposeResult.APPLIED_AIR:ComposeResult.APPLIED;
        }
        s.bulk.entrySet().removeIf(e->e.getValue().revision!=revision||!e.getKey().dimension.equals(key.dimension));
        if(s.bulk.size()>=BuildingBulkSection.MAX_PREPARING||worker.getQueue().remainingCapacity()==0){s.bulkStats[4]++;return ComposeResult.PREPARING;}
        var captured=new BulkJob(revision,server.getTickCount(),palette.copy());s.bulk.put(key,captured);
        BuildingFlowTrace.point("S_PREPARE_QUEUE",captured.traceId,section.asLong(),"",revision);
        var current=server;long run=generation;
        if (encodeAllocation != null) encodeAllocation.beforeSubmit(worker, current.getTickCount(), BuildingCacheServer::encoderHeadroom);
        try{worker.execute(()->{
            if(run!=generation||Thread.currentThread().isInterrupted())return;
            long started=System.nanoTime();
            BuildingFlowTrace.point("S_PREPARE_START",captured.traceId,section.asLong(),"",0);
            BuildingBulkSection.Prepared prepared=null;try{
                prepared=s.fileSources?BuildingBulkSection.authorizedInputs(layers,captured.original,section)
                        :BuildingBulkSection.prepare(layers,captured.original,section);
            }catch(Exception ignored){}
            var completed=prepared;long nanos=System.nanoTime()-started;if(run!=generation||Thread.currentThread().isInterrupted())return;
            BuildingFlowTrace.point("S_PREPARE_DONE",captured.traceId,section.asLong(),"",0);
            current.execute(()->{if(run!=generation||server!=current||sessions.get(p.getUUID())!=s||s.bulk.get(key)!=captured)return;captured.result=completed;captured.failed=completed==null;s.bulkStats[s.fileSources?16:8]+=nanos;
                BuildingFlowTrace.point("S_PREPARE_COMMIT",captured.traceId,section.asLong(),"",0);
                if(uniform!=null&&completed!=null){uniformBulk.put(uniform,completed);while(uniformBulk.size()>128)uniformBulk.remove(uniformBulk.keySet().iterator().next());}
            });
        });}catch(RejectedExecutionException rejected){s.bulk.remove(key);}
        if(s.bulk.get(key)==captured)s.bulkStats[s.fileSources?15:2]++;
        return ComposeResult.PREPARING;
    }
    private static PlanKey planKey(List<com.reality.common.creator.building.BuildingScene.ProjectionSlice> layers){return new PlanKey(layers.stream().map(layer->sliceIds.computeIfAbsent(layer,key->++sliceSequence)).toList());}
    private static void trim(){
        while(retained+planBytes>64L*1048576&&!encoded.isEmpty()){var first=encoded.entrySet().iterator();var old=first.next();retained-=32768L+old.getValue().data.length;blobs.remove(old.getValue().hash,old.getValue());first.remove();}
        while((retained+planBytes>64L*1048576||plans.size()>4096)&&!plans.isEmpty()){var it=plans.entrySet().iterator();var old=it.next().getValue();planBytes-=old.estimatedBytes();for(var content:old.contents())blobs.remove(content.hash());it.remove();}
    }
    private static void offerPlan(ServerPlayer p,Session s,BuildingLayerCompiler.Compiled plan,String owner,SectionPos section){
        for(var content:plan.contents()){var encoded=blobs.get(content.hash());if(encoded==null){encoded=new Encoded(content.hash(),content.bytes());blobs.put(content.hash(),encoded);}offer(p,s,encoded,owner,section);}
    }
    /** Whole authorized layer recipes bypass per-player per-cell visual resolution on warm switches. */
    enum ComposeResult { UNUSED, PREPARING, APPLIED, APPLIED_AIR }
    static ComposeResult useOrCompose(ServerPlayer p,SectionPos section,BitSet pending){
        var s=sessions.get(p.getUUID());if(s==null||!s.ready||worker==null||pending.cardinality()<MIN_CACHE_CELLS||s.nativeFallback.contains(new SectionKey(p.level().dimension().location(),section.asLong())))return ComposeResult.UNUSED;
        if(s.fileSources)return ComposeResult.UNUSED;
        var sources=BuildingSceneService.cacheLayers(p,section);if(sources.isEmpty()||sources.size()>BuildingSectionManifest.MAX_LAYERS)return ComposeResult.UNUSED;
        String owner=BuildingSceneService.cacheOwners(p);if(owner.isEmpty()||owner.length()>8192)return ComposeResult.UNUSED;
        var key=planKey(sources);if(unsupportedPlans.contains(key))return ComposeResult.UNUSED;var plan=plans.get(key);
        if(plan!=null){
            var missing=(BitSet)pending.clone();missing.andNot(plan.coverage());
            // Removed coverage, functional blocks, live edits and dynamic overrides keep native authority.
            if(!missing.isEmpty()||!BuildingSceneService.cachePaletteSafe(p,plan.palette())||!BuildingSceneService.cacheSectionSafe(p,section))return ComposeResult.UNUSED;
            offerPlan(p,s,plan,owner,section);
            if(!s.known.containsAll(plan.manifest().layers()))return ComposeResult.PREPARING;
            use(p,s,section,plan.manifest().result(),owner,BuildingCachePayload.MANIFEST,plan.manifest().encode());manifestUses++;return ComposeResult.APPLIED;
        }
        var watcher=new Watcher(p.getUUID(),s.id,p.level().dimension().location(),owner,section);var waiters=planning.get(key);
        if(waiters!=null){if(waiters.size()<128&&!waiters.contains(watcher))waiters.add(watcher);return ComposeResult.PREPARING;}
        // A bounded number of immutable slice references, not complete recordings, crosses the worker boundary.
        if(queuedLayers+sources.size()>64||planning.size()>=32)return ComposeResult.UNUSED;
        planning.put(key,new ArrayList<>(List.of(watcher)));queuedLayers+=sources.size();var current=server;long run=generation;
        try{worker.execute(()->{
            if(run!=generation||Thread.currentThread().isInterrupted())return;
            BuildingLayerCompiler.Compiled result=null;try{result=BuildingLayerCompiler.compile(sources);}catch(Exception ignored){}
            if(run!=generation||Thread.currentThread().isInterrupted())return;var done=result;
            current.execute(()->{
                if(run!=generation||current!=server)return;queuedLayers-=sources.size();var watchers=planning.remove(key);
                if(done==null){unsupportedPlans.add(key);while(unsupportedPlans.size()>512)unsupportedPlans.remove(unsupportedPlans.iterator().next());return;}
                plans.put(key,done);planBytes+=done.estimatedBytes();trim();
                if(watchers==null||!plans.containsKey(key))return;
                for(var w:watchers){var live=current.getPlayerList().getPlayer(w.player);var session=sessions.get(w.player);
                    if(live!=null&&session!=null&&session.id.equals(w.session)&&live.level().dimension().location().equals(w.dimension)&&w.owner.equals(BuildingSceneService.cacheOwners(live))&&key.equals(planKey(BuildingSceneService.cacheLayers(live,w.section)))&&BuildingSceneService.cachePaletteSafe(live,done.palette())&&BuildingSceneService.cacheSectionSafe(live,w.section))offerPlan(live,session,done,w.owner,w.section);
                }
            });
        });}catch(RejectedExecutionException rejected){planning.remove(key);queuedLayers-=sources.size();return ComposeResult.UNUSED;}return ComposeResult.PREPARING;
    }
    private static void offer(ServerPlayer p,Session s,Encoded blob,String owner,SectionPos section){
        blobs.put(blob.hash,blob); // Another cache entry with identical content may have been evicted.
        var current=new Offer(blob.hash,owner,BuildingSceneService.cacheRevision(p));
        Offer before=s.offered.put(blob.hash,current);while(s.offered.size()>2048)s.offered.remove(s.offered.keySet().iterator().next());
        if(!current.equals(before))send(p,s,BuildingCachePayload.OFFER,++sequence,p.level().dimension().location(),section.asLong(),blob.hash,owner,new byte[0]);
    }
    public static void invalidate(ServerPlayer p,SectionPos section){flushAirBatch(p);var s=sessions.get(p.getUUID());if(s!=null&&s.ready&&s.latestUses.remove(new SectionKey(p.level().dimension().location(),section.asLong()))!=null)send(p,s,BuildingCachePayload.INVALIDATE,++sequence,p.level().dimension().location(),section.asLong(),"","",new byte[0]);}
    public static void invalidateColumn(ServerPlayer p,int x,int z){flushAirBatch(p);var s=sessions.get(p.getUUID());if(s==null||!s.ready)return;boolean invalidated=s.latestUses.keySet().removeIf(key->{var section=SectionPos.of(key.section);return key.dimension.equals(p.level().dimension().location())&&section.x()==x&&section.z()==z;});if(invalidated)send(p,s,BuildingCachePayload.INVALIDATE_COLUMN,++sequence,p.level().dimension().location(),net.minecraft.world.level.ChunkPos.asLong(x,z),"","",new byte[0]);}
    private static boolean encoderHeadroom() {
        return server.getCurrentSmoothedTickTime() < server.tickRateManager().millisecondsPerTick() * 0.7f;
    }
    public static void tick(){
        if(server==null||scope.isEmpty())return;var online=server.getPlayerList().getPlayers();
        if (worker != null && encodeAllocation != null && server.getTickCount() % 5 == 0)
            encodeAllocation.maintain(worker, server.getTickCount(), BuildingCacheServer::encoderHeadroom);
        // Completion is consumed before the send pass, independently of download time/byte budgets.
        // Floods occupy only one long per live session and cause at most one ACK here per tick.
        for(var p:online){var s=sessions.get(p.getUUID());if(s!=null)drainProgress(p,s);}
        long deadline=System.nanoTime()+1_000_000L;
        for(int i=0;i<online.size()&&System.nanoTime()<deadline;i++){
            var p=online.get((i+Math.floorMod(server.getTickCount(),online.size()))%online.size());var s=sessions.get(p.getUUID());if(s==null)continue;
            long revision=BuildingSceneService.cacheRevision(p);var dimension=p.level().dimension().location();
            s.bulk.entrySet().removeIf(e->e.getValue().revision!=revision||!e.getKey().dimension.equals(dimension)||!BuildingSceneService.cachePending(p,SectionPos.of(e.getKey().section)));
            if(s.outgoing.isEmpty())continue;
            var it=s.outgoing.entrySet().iterator();var entry=it.next();var offer=entry.getValue();if(!offer.current(p)){it.remove();continue;}
            var content=blobs.get(offer.hash);if(content==null){it.remove();continue;}int size=content.data.length;long now=System.nanoTime();if(!s.bytes.take(size,now)||!bytes.take(size,now))continue;
            it.remove();send(p,s,BuildingCachePayload.DATA,++sequence,p.level().dimension().location(),0,entry.getKey(),offer.owner,content.data);
        }
    }
}
