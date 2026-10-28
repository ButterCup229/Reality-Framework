package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingCacheBudget;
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
    private static final Map<Raw,Encoded> encoded=new LinkedHashMap<>(64,.75f,true);
    private static final Map<String,Encoded> blobs=new HashMap<>();
    private record Watcher(UUID player,UUID session,ResourceLocation dimension,String owner,SectionPos section){}
    private static final Map<Raw,List<Watcher>> encoding=new HashMap<>();
    private static ThreadPoolExecutor worker;private static long retained;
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
    private record Offer(String hash,String owner){}
    private record Used(ResourceLocation dimension,long section,String hash,boolean manifest){}
    private record SectionKey(ResourceLocation dimension,long section){}
    private static final class Session {
        final UUID id=UUID.randomUUID();final BuildingCacheBudget requests=new BuildingCacheBudget(64,128,System.nanoTime());
        final BuildingCacheBudget bytes=new BuildingCacheBudget(512*1024,512*1024,System.nanoTime());
        final Map<String,Offer> offered=new LinkedHashMap<>();final Map<String,Offer> outgoing=new LinkedHashMap<>();
        final Set<String> known=new LinkedHashSet<>();volatile boolean ready;long cleanUntil,cleanToken;int cleanCount;
        final Map<Long,Used> used=new LinkedHashMap<>();
        final Map<SectionKey,Long> latestUses=new HashMap<>();
        final Set<SectionKey> nativeFallback=new LinkedHashSet<>();
        final java.util.concurrent.atomic.AtomicInteger queued=new java.util.concurrent.atomic.AtomicInteger();
    }
    private BuildingCacheServer(){}
    public static void start(MinecraftServer current,Path data){
        stop();server=current;queued=new java.util.concurrent.atomic.AtomicInteger();requests=new BuildingCacheBudget(400,800,System.nanoTime());bytes=new BuildingCacheBudget(4*1048576,4*1048576,System.nanoTime());
        try{
            Path file=data.resolve("building-cache-world.id");for(Path ancestor=data;ancestor!=null;ancestor=ancestor.getParent())if(Files.exists(ancestor,LinkOption.NOFOLLOW_LINKS)){var attrs=Files.readAttributes(ancestor,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);if(attrs.isSymbolicLink()||attrs.isOther())throw new java.io.IOException("Unsafe cache identity path");}
            Files.createDirectories(data);if(Files.isSymbolicLink(file))throw new java.io.IOException("Unsafe cache identity");
            String id;if(Files.exists(file)){if(Files.size(file)>64)throw new java.io.IOException("Invalid cache identity");id=Files.readString(file).trim();UUID.fromString(id);}else{id=UUID.randomUUID().toString();Files.writeString(file,id,StandardOpenOption.CREATE_NEW);}
            scope=BuildingCacheBlob.hash(("building-cache-v1:"+id).getBytes(StandardCharsets.UTF_8));
            worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),r->{var t=new Thread(r,"Reality-building-cache-encode");t.setDaemon(true);t.setPriority(Thread.NORM_PRIORITY-1);return t;},new ThreadPoolExecutor.AbortPolicy());
            for(var player:current.getPlayerList().getPlayers())hello(player);
        }catch(Exception e){scope="";RealityMod.LOGGER.warn("Building cache disabled; ordinary synchronization retained",e);}
    }
    public static void stop(){generation++;if(worker!=null)worker.shutdownNow();worker=null;server=null;scope="";sessions.clear();encoded.clear();blobs.clear();encoding.clear();retained=0;sequence=0;cleanCooldown.clear();sliceIds.clear();plans.clear();planning.clear();unsupportedPlans.clear();sliceSequence=planBytes=manifestUses=0;queuedLayers=0;}
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){if(e.getEntity() instanceof ServerPlayer p)hello(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){sessions.remove(e.getEntity().getUUID());}
    private static void hello(ServerPlayer p){if(scope.isEmpty()||p.getServer()!=server)return;var session=new Session();sessions.put(p.getUUID(),session);send(p,session,BuildingCachePayload.HELLO,0,p.level().dimension().location(),0,"","",new byte[0]);}
    private static void send(ServerPlayer p,Session s,int action,long seq,ResourceLocation dim,long section,String hash,String owner,byte[] data){PacketDistributor.sendToPlayer(p,new BuildingCachePayload(action,s.id,scope,seq,dim,section,hash,owner,data));}
    private static void acknowledge(ServerPlayer p,Session s,BuildingCacheRequest r){send(p,s,BuildingCachePayload.ACK,r.sequence(),p.level().dimension().location(),r.action(),r.hash(),"",new byte[0]);}
    public static Runnable admit(ServerPlayer p,BuildingCacheRequest request){
        var s=sessions.get(p.getUUID());long now=System.nanoTime();if(s==null||!s.id.equals(request.session())||!s.requests.take(1,now)||!requests.take(1,now))return null;
        var global=queued;if(s.queued.incrementAndGet()>4){s.queued.decrementAndGet();return null;}if(global.incrementAndGet()>64){global.decrementAndGet();s.queued.decrementAndGet();return null;}
        var released=new java.util.concurrent.atomic.AtomicBoolean();return ()->{if(released.compareAndSet(false,true)){s.queued.decrementAndGet();global.decrementAndGet();}};
    }
    public static void request(ServerPlayer p,BuildingCacheRequest r){
        var s=sessions.get(p.getUUID());if(s==null||p.getServer()!=server||!s.id.equals(r.session()))return;
        if(r.action()==BuildingCacheRequest.READY){if(!s.ready){s.ready=true;BuildingSceneService.cacheReady(p);}acknowledge(p,s,r);return;}if(!s.ready)return;
        if(r.action()==BuildingCacheRequest.START_CLEAN){long now=System.nanoTime();if(now<cleanCooldown.getOrDefault(p.getUUID(),Long.MIN_VALUE)){send(p,s,BuildingCachePayload.CLEAN_START,0,p.level().dimension().location(),0,"","",new byte[0]);return;}cleanCooldown.put(p.getUUID(),now+60_000_000_000L);while(cleanCooldown.size()>4096)cleanCooldown.remove(cleanCooldown.keySet().iterator().next());s.cleanUntil=now+300_000_000_000L;s.cleanCount=0;s.cleanToken=++sequence;send(p,s,BuildingCachePayload.CLEAN_START,s.cleanToken,p.level().dimension().location(),0,"","",new byte[0]);return;}
        if(!BuildingCacheBlob.validHash(r.hash()))return;
        if(r.action()==BuildingCacheRequest.FALLBACK){var use=s.used.get(r.sequence());if(use!=null&&use.hash.equals(r.hash())){s.used.remove(r.sequence());var key=new SectionKey(use.dimension,use.section);s.latestUses.remove(key,r.sequence());s.known.remove(r.hash());if(use.manifest){s.nativeFallback.add(key);while(s.nativeFallback.size()>4096)s.nativeFallback.remove(s.nativeFallback.iterator().next());}BuildingSceneService.cacheFallback(p,use.dimension,use.section);}acknowledge(p,s,r);return;}
        if(r.action()==BuildingCacheRequest.CLEAN){if(System.nanoTime()>s.cleanUntil||r.sequence()!=s.cleanToken||++s.cleanCount>8192)return;boolean obsolete=BuildingSceneService.cacheOwnersObsolete(r.owner());send(p,s,BuildingCachePayload.CLEAN_REPLY,s.cleanToken,p.level().dimension().location(),0,r.hash(),r.owner(),new byte[]{(byte)(obsolete?1:0)});return;}
        var offer=s.offered.get(r.hash());if(offer==null||!BuildingSceneService.cacheOwners(p).equals(offer.owner))return;
        if(r.action()==BuildingCacheRequest.HAVE){s.known.add(r.hash());while(s.known.size()>4096)s.known.remove(s.known.iterator().next());s.outgoing.remove(r.hash());acknowledge(p,s,r);}
        if(r.action()==BuildingCacheRequest.NEED){s.known.remove(r.hash());if(s.outgoing.size()<128)s.outgoing.putIfAbsent(r.hash(),offer);}
    }
    /** False keeps the ordinary packet. Nothing blocks a join or a cold section on disk/network work. */
    public static boolean useOrOffer(ServerPlayer p,SectionPos section,Map<BlockPos,BlockState> changes,Map<BlockPos,Boolean> light){
        var fallbackSession=sessions.get(p.getUUID());if(fallbackSession!=null&&fallbackSession.nativeFallback.remove(new SectionKey(p.level().dimension().location(),section.asLong())))return false;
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
    private static void use(ServerPlayer p,Session s,SectionPos section,String hash,String owner,int action,byte[] data){
        long seq=++sequence;var dimension=p.level().dimension().location();s.used.put(seq,new Used(dimension,section.asLong(),hash,action==BuildingCachePayload.MANIFEST));s.latestUses.put(new SectionKey(dimension,section.asLong()),seq);
        while(s.used.size()>4096){long first=s.used.keySet().iterator().next();var old=s.used.remove(first);s.latestUses.remove(new SectionKey(old.dimension,old.section),first);}
        send(p,s,action,seq,dimension,section.asLong(),hash,owner,data);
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
    enum ComposeResult { UNUSED, PREPARING, APPLIED }
    static ComposeResult useOrCompose(ServerPlayer p,SectionPos section,BitSet pending){
        var s=sessions.get(p.getUUID());if(s==null||!s.ready||worker==null||pending.cardinality()<MIN_CACHE_CELLS||s.nativeFallback.contains(new SectionKey(p.level().dimension().location(),section.asLong())))return ComposeResult.UNUSED;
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
        Offer before=s.offered.put(blob.hash,new Offer(blob.hash,owner));while(s.offered.size()>2048)s.offered.remove(s.offered.keySet().iterator().next());
        if(before==null||!before.owner.equals(owner))send(p,s,BuildingCachePayload.OFFER,++sequence,p.level().dimension().location(),section.asLong(),blob.hash,owner,new byte[0]);
    }
    public static void invalidate(ServerPlayer p,SectionPos section){var s=sessions.get(p.getUUID());if(s!=null&&s.ready&&s.latestUses.remove(new SectionKey(p.level().dimension().location(),section.asLong()))!=null)send(p,s,BuildingCachePayload.INVALIDATE,++sequence,p.level().dimension().location(),section.asLong(),"","",new byte[0]);}
    public static void invalidateColumn(ServerPlayer p,int x,int z){var s=sessions.get(p.getUUID());if(s==null||!s.ready)return;boolean invalidated=s.latestUses.keySet().removeIf(key->{var section=SectionPos.of(key.section);return key.dimension.equals(p.level().dimension().location())&&section.x()==x&&section.z()==z;});if(invalidated)send(p,s,BuildingCachePayload.INVALIDATE_COLUMN,++sequence,p.level().dimension().location(),net.minecraft.world.level.ChunkPos.asLong(x,z),"","",new byte[0]);}
    public static void tick(){
        if(server==null||scope.isEmpty())return;var online=server.getPlayerList().getPlayers();long deadline=System.nanoTime()+1_000_000L;
        for(int i=0;i<online.size()&&System.nanoTime()<deadline;i++){
            var p=online.get((i+Math.floorMod(server.getTickCount(),online.size()))%online.size());var s=sessions.get(p.getUUID());if(s==null||s.outgoing.isEmpty())continue;
            var it=s.outgoing.entrySet().iterator();var entry=it.next();var offer=entry.getValue();if(!offer.owner.equals(BuildingSceneService.cacheOwners(p))){it.remove();continue;}
            var content=blobs.get(offer.hash);if(content==null){it.remove();continue;}int size=content.data.length;long now=System.nanoTime();if(!s.bytes.take(size,now)||!bytes.take(size,now))continue;
            it.remove();send(p,s,BuildingCachePayload.DATA,++sequence,p.level().dimension().location(),0,entry.getKey(),offer.owner,content.data);
        }
    }
}
