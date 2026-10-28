package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BoundedControlDrain;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingDiskCache;
import com.reality.common.creator.building.cache.BuildingSectionManifest;
import com.reality.common.creator.building.cache.GenerationalPaletteContainer;

import com.reality.common.diagnostics.PipelineMetrics;
import static com.reality.common.diagnostics.PipelineMetrics.Stage.*;
import com.reality.neoforge.network.creator.*;
import com.reality.neoforge.client.work.BoundedCompositionWork;
import com.reality.neoforge.client.work.ClientWorkAllocation;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import com.mojang.brigadier.StringReader;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Disk IO/decompression are background work. Only a bounded diff application touches the client world. */
public final class ClientBuildingCache {
    private record Section(ResourceLocation dimension,long pos){}
    private record Warm(BuildingCacheBlob blob,BlockState[] states){long bytes(){return blob.estimatedBytes()+16448;}}
    private static final class Use {final BuildingCachePayload message;final BuildingSectionManifest manifest;final long created=ticks;int index;String baseline;boolean tainted;Use(BuildingCachePayload message,String baseline){this(message,baseline,null);}Use(BuildingCachePayload message,String baseline,BuildingSectionManifest manifest){this.message=message;this.baseline=baseline;this.manifest=manifest;}}
    private static final Map<String,BuildingCachePayload> offers=new LinkedHashMap<>();
    private static final Map<String,Warm> hot=new LinkedHashMap<>(64,.75f,true);
    private static final Map<Section,Use> uses=new LinkedHashMap<>();
    // Hashes only: this index must not pin decoded sections outside the RAM-cache budget.
    private static final Map<Section,String> appliedHashes=new LinkedHashMap<>(64,.75f,true);
    private static final Map<Section,Long> sequences=new LinkedHashMap<>();
    private static final Map<String,Long> waiting=new LinkedHashMap<>();
    private static final Map<String,Integer> attempts=new HashMap<>();
    private static final Set<String> checking=new HashSet<>();
    private static final Set<String> composing=new HashSet<>();
    private static final Set<String> settled=new HashSet<>(),notified=new HashSet<>();
    // Any offer received during a cleanup pins its content; guard is shared with the deletion worker.
    private static final Set<String> protectedHashes=new HashSet<>();
    private static final GenerationalPaletteContainer<BlockState> paletteContainer=new GenerationalPaletteContainer<>(256);
    private static final ArrayDeque<BuildingCacheRequest> requests=new ArrayDeque<>();
    // Admission can reject legitimate bursts too. Retry important messages until acknowledged,
    // with a bounded queue and staggered deadlines; never turn rejection into a request loop.
    private record Retry(long next,int attempts){}
    private static final Map<BuildingCacheRequest,Retry> reliable=new LinkedHashMap<>();
    private static final Map<String,String> tagged=new LinkedHashMap<>();
    private static ThreadPoolExecutor io;private static BuildingDiskCache disk;
    private static BoundedCompositionWork<Warm> composer;
    private static UUID session;private static String scope="",status="尚未连接建筑缓存";
    private static volatile long generation;
    private static long retained,ticks,received,hits,cleanToken,cleanDeadline,deleted,applied,changed,skipped,applyNanos,maxApplyNanos,applyTicks;private static boolean scanning,scanDone;
    private static final class Scan {DirectoryStream<Path> inventory;Iterator<Path> files;volatile boolean closed; synchronized void close(){closed=true;try{if(inventory!=null)inventory.close();}catch(Exception ignored){}}}
    private static Scan scan;
    private static Object level;
    private static BlockPos applyingCell;private static BlockState applyingState;
    private static final long HOT_LIMIT=64L*1048576;
    private ClientBuildingCache(){}
    public record Diagnostics(long memoryBytes,long receivedBytes,long hits,long deleted,int pendingUses,int pendingDownloads){}
    public static Diagnostics diagnostics(){return new Diagnostics(retained,received,hits,deleted,uses.size(),waiting.size()+checking.size());}
    public record ApplyDiagnostics(long cells,long changed,long skipped,long ticks,double totalMillis,double maxMillis,long renderNotifications){}
    public static ApplyDiagnostics applyDiagnostics(){return new ApplyDiagnostics(applied,changed,skipped,applyTicks,applyNanos/1e6,maxApplyNanos/1e6,com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().batchedNotifications());}
    public static String status(){return status+" · 内存 "+(retained/1048576)+" MiB · 下载 "+(received/1024)+" KiB · 命中 "+hits+" · "+ClientWorkAllocation.status();}
    public static void clear(){
        paletteContainer.advanceGeneration();
        generation++;if(composer!=null)composer.close();composer=null;ClientWorkAllocation.reset();
        if(io!=null)io.shutdownNow();io=null;disk=null;session=null;scope="";offers.clear();hot.clear();uses.clear();sequences.clear();waiting.clear();attempts.clear();checking.clear();settled.clear();notified.clear();requests.clear();reliable.clear();tagged.clear();synchronized(protectedHashes){protectedHashes.clear();}
        if(scan!=null)scan.close();scan=null;scanning=false;scanDone=false;cleanToken=0;level=null;retained=received=hits=deleted=0;status="尚未连接建筑缓存";
        appliedHashes.clear();composing.clear();applyingCell=null;applyingState=null;applied=changed=skipped=applyNanos=maxApplyNanos=applyTicks=0;
    }
    private static boolean queue(int action,long seq,String hash,String owner){
        if(session==null||requests.size()>=4096)return false;var message=new BuildingCacheRequest(action,session,seq,hash,owner);
        if(reliable.containsKey(message))return true;
        if(action==BuildingCacheRequest.READY||action==BuildingCacheRequest.HAVE||action==BuildingCacheRequest.FALLBACK){if(reliable.size()>=4096)return false;reliable.put(message,new Retry(Long.MAX_VALUE,0));}
        requests.add(message);return true;
    }
    private static void rememberSequence(Section section,long sequence){sequences.put(section,sequence);while(sequences.size()>16384)sequences.remove(sequences.keySet().iterator().next());}
    /** Real packets/prediction may change cells after a cached application; never trust that baseline again. */
    public static void nativeChanged(BlockPos pos,BlockState next){
        if(appliedHashes.isEmpty()&&uses.isEmpty()||pos.equals(applyingCell)&&next==applyingState)return;
        var mc=Minecraft.getInstance();if(mc.level==null)return;var section=new Section(mc.level.dimension().location(),SectionPos.asLong(pos));
        appliedHashes.remove(section);var use=uses.get(section);if(use!=null){use.baseline=null;use.tainted=true;}
    }
    public static void unload(int x,int z){
        var mc=Minecraft.getInstance();if(mc.level==null)return;var dimension=mc.level.dimension().location();
        appliedHashes.keySet().removeIf(key->inColumn(key,dimension,x,z));uses.keySet().removeIf(key->inColumn(key,dimension,x,z));
    }
    /** A full vanilla chunk packet replaces palettes without setBlockState callbacks.
     * Even a still-loaded column must lose its old sparse-application baseline. */
    public static void nativeColumnLoaded(int x,int z){
        var mc=Minecraft.getInstance();if(mc.level==null)return;var dimension=mc.level.dimension().location();
        appliedHashes.keySet().removeIf(key->inColumn(key,dimension,x,z));
        for(var entry:List.copyOf(uses.entrySet())){
            if(inColumn(entry.getKey(),dimension,x,z)&&uses.remove(entry.getKey(),entry.getValue()))
                fallback(entry.getValue());
        }
    }
    private static boolean inColumn(Section key,ResourceLocation dimension,int x,int z){var section=SectionPos.of(key.pos);return key.dimension.equals(dimension)&&section.x()==x&&section.z()==z;}
    private static void fallback(Use use){queue(BuildingCacheRequest.FALLBACK,use.message.sequence(),use.message.hash(),"");}
    public static boolean presentationPending(){return !uses.isEmpty()||reliable.keySet().stream().anyMatch(r->r.action()==BuildingCacheRequest.FALLBACK);}
    private static boolean submit(Runnable action){if(io==null)return false;try{io.execute(PipelineMetrics.queued(action));return true;}catch(RejectedExecutionException e){return false;}}
    private static void pin(String hash){if(cleanToken!=0&&System.nanoTime()<cleanDeadline)synchronized(protectedHashes){protectedHashes.add(hash);}}
    public static void receive(BuildingCachePayload p){
        if(p.action()==BuildingCachePayload.HELLO){
            clear();if(!BuildingCacheBlob.validHash(p.scope()))return;session=p.session();scope=p.scope();long run=generation;var mc=Minecraft.getInstance();level=mc.level;
            String address=mc.getCurrentServer()==null?"local":mc.getCurrentServer().ip.toLowerCase(Locale.ROOT);
            String endpoint=BuildingCacheBlob.hash(address.getBytes(StandardCharsets.UTF_8));String world=scope;
            Path base=mc.gameDirectory.toPath().resolve("reality-cache").resolve("buildings-v1");
            io=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),r->{var t=new Thread(r,"Reality-building-cache-disk");t.setDaemon(true);t.setPriority(Thread.NORM_PRIORITY-1);return t;},new ThreadPoolExecutor.AbortPolicy());
            // Disk/tag/cleanup remain ordered on io. Only immutable, already-resolved inputs use these workers.
            composer=new BoundedCompositionWork<>(2,16L*1048576,mc::execute);
            status="后台检查建筑缓存，不阻塞游戏";
            submit(()->{BuildingDiskCache opened=null;try{opened=new BuildingDiskCache(base,endpoint,world);}catch(Exception ignored){}var ready=opened;mc.execute(()->{if(generation!=run)return;disk=ready;status=ready==null?"磁盘缓存不可用，使用内存与原同步":"建筑后台缓存已连接";queue(BuildingCacheRequest.READY,0,"","");});});return;
        }
        if(session==null||!session.equals(p.session())||!scope.equals(p.scope()))return;
        if(p.action()==BuildingCachePayload.ACK){if(p.section()==BuildingCacheRequest.READY||p.section()==BuildingCacheRequest.HAVE||p.section()==BuildingCacheRequest.FALLBACK)reliable.remove(new BuildingCacheRequest((int)p.section(),session,p.sequence(),p.hash(),""));return;}
        if(p.action()==BuildingCachePayload.CLEAN_START){if(p.sequence()==0){status="清理申请冷却中，每分钟最多一次";return;}if(scan!=null)scan.close();scan=new Scan();cleanToken=p.sequence();cleanDeadline=System.nanoTime()+290_000_000_000L;deleted=0;scanDone=false;synchronized(protectedHashes){protectedHashes.clear();protectedHashes.addAll(checking);protectedHashes.addAll(waiting.keySet());for(var use:uses.values()){protectedHashes.add(use.message.hash());if(use.manifest!=null)protectedHashes.addAll(use.manifest.layers());}}status="服务器已批准，后台核对可清理缓存";return;}
        if(p.action()==BuildingCachePayload.CLEAN_REPLY){cleanReply(p);return;}
        var section=new Section(p.dimension(),p.section());
        if(p.action()==BuildingCachePayload.INVALIDATE_COLUMN){int x=net.minecraft.world.level.ChunkPos.getX(p.section()),z=net.minecraft.world.level.ChunkPos.getZ(p.section());appliedHashes.keySet().removeIf(key->inColumn(key,p.dimension(),x,z));for(var key:List.copyOf(uses.keySet())){if(inColumn(key,p.dimension(),x,z)){rememberSequence(key,p.sequence());uses.remove(key);}}return;}
        if(p.action()==BuildingCachePayload.INVALIDATE){if(p.sequence()>=sequences.getOrDefault(section,Long.MIN_VALUE)){appliedHashes.remove(section);rememberSequence(section,p.sequence());var interrupted=uses.remove(section);if(interrupted!=null)fallback(interrupted);}return;}
        if(!BuildingCacheBlob.validHash(p.hash()))return;
        if(p.action()==BuildingCachePayload.MANIFEST){
            if(p.sequence()<=sequences.getOrDefault(section,Long.MIN_VALUE))return;
            BuildingSectionManifest manifest;try{manifest=BuildingSectionManifest.decode(p.data());if(!manifest.result().equals(p.hash()))throw new java.io.IOException("Mismatched manifest result");}catch(Exception invalid){queue(BuildingCacheRequest.FALLBACK,p.sequence(),p.hash(),"");return;}
            rememberSequence(section,p.sequence());var previous=uses.remove(section);
            // A superseded partial sparse update may own cells absent from this recipe.
            if(previous!=null){appliedHashes.remove(section);fallback(previous);return;}
            for(String hash:manifest.layers())pin(hash);
            var use=new Use(p,appliedHashes.get(section),manifest);uses.put(section,use);prepareManifest(use);return;
        }
        if(p.action()==BuildingCachePayload.DATA){if(offers.containsKey(p.hash()))prepare(p,p.data());return;}
        if(p.action()!=BuildingCachePayload.OFFER&&p.action()!=BuildingCachePayload.USE)return;
        offers.put(p.hash(),p);while(offers.size()>4096){String oldest=offers.keySet().iterator().next();offers.remove(oldest);settled.remove(oldest);notified.remove(oldest);attempts.remove(oldest);waiting.remove(oldest);tagged.remove(oldest);}pin(p.hash());
        if(p.action()==BuildingCachePayload.USE){if(p.sequence()<=sequences.getOrDefault(section,Long.MIN_VALUE))return;rememberSequence(section,p.sequence());var previous=uses.remove(section);
            // Sparse deltas may touch different cells. Dropping an unfinished older delta
            // would lose edits, so request the current complete section on supersession.
            if(previous!=null){appliedHashes.remove(section);fallback(previous);return;}uses.put(section,new Use(p,appliedHashes.get(section)));}
        var cached=hot.get(p.hash());if(cached!=null){hits++;have(p.hash());tag(p);return;}
        prepare(p,null);
    }
    private static void tag(BuildingCachePayload p){var target=disk;if(target==null||p.owner().equals(tagged.get(p.hash())))return;long run=generation;
        // A locally composed result may also be offered as a complete blob for another section.
        // HAVE is valid in RAM, but writing only its owner tag leaves no content after eviction.
        // Capture only the immutable blob, not registry states; use the existing bounded IO worker.
        var memory=hot.get(p.hash());var composed=!settled.contains(p.hash())&&memory!=null?memory.blob:null;
        if(submit(()->{if(run!=generation||Thread.currentThread().isInterrupted())return;try{storeTaggedContent(target,p.hash(),p.owner(),composed);}catch(Exception ignored){Minecraft.getInstance().execute(()->{if(run==generation)tagged.remove(p.hash(),p.owner());});}})){tagged.put(p.hash(),p.owner());while(tagged.size()>4096)tagged.remove(tagged.keySet().iterator().next());}}
    static void storeTaggedContent(BuildingDiskCache target,String hash,String owner,BuildingCacheBlob composed)throws java.io.IOException{
        if(composed!=null)target.put(hash,composed.encode()); // put verifies both identity and decoding.
        target.tag(hash,owner);
    }
    private static void prepare(BuildingCachePayload offer,byte[] supplied){
        if(!checking.add(offer.hash()))return;long run=generation;var mc=Minecraft.getInstance();var world=mc.level;var target=disk;
        if(world==null){checking.remove(offer.hash());return;}
        var registry=world.holderLookup(Registries.BLOCK);
        var activePalette=paletteContainer.snapshot();
        if(!submit(()->{
            if(run!=generation||Thread.currentThread().isInterrupted())return;
            Warm ready=null;boolean stored=false;try{
                byte[] data=supplied!=null?supplied:target==null?null:target.read(offer.hash());
                if(data!=null){BuildingCacheBlob.verify(offer.hash(),data);var blob=BuildingCacheBlob.decode(data);var states=new BlockState[4096];var palette=new HashMap<String,BlockState>();
                    try(var metric=PipelineMetrics.begin(STATE_RESOLVE)){
                        for(int i=blob.nextCell(0);i>=0;i=blob.nextCell(i+1)){
                            String state=blob.state(i);var parsed=palette.get(state);
                            if(parsed==null){
                                parsed=activePalette.get(state);
                                if(parsed==null){
                                    parsed=BlockStateParser.parseForBlock(registry,new StringReader(state),false).blockState();
                                    paletteContainer.putIfCurrent(activePalette,state,parsed);
                                }
                                palette.put(state,parsed);
                            }
                            states[i]=parsed;
                        }
                        if(PipelineMetrics.ENABLED)metric.units(blob.cellCount());
                    }
                    if(run!=generation||Thread.currentThread().isInterrupted())return;
                    ready=new Warm(blob,states);if(target!=null){try{if(supplied!=null)target.put(offer.hash(),data);target.tag(offer.hash(),offer.owner());stored=true;}catch(Exception ignored){/* Disk full: retain in RAM, never touch game data. */}}
                }
            }catch(Exception ignored){}
            Warm completed=ready;boolean saved=stored;
            mc.execute(()->{if(generation!=run)return;checking.remove(offer.hash());if(completed==null){requestMissing(offer.hash());return;}
                var previous=hot.put(offer.hash(),completed);if(previous!=null)retained-=previous.bytes();retained+=completed.bytes();evict();waiting.remove(offer.hash());attempts.remove(offer.hash());
                settled.add(offer.hash());if(supplied!=null)received+=supplied.length;else hits++;have(offer.hash());status=saved?"后台缓存已校验":"内存缓存已校验（磁盘未写入）";
            });
        }))checking.remove(offer.hash());
    }
    private static void have(String hash){if(notified.add(hash)&&!queue(BuildingCacheRequest.HAVE,0,hash,""))notified.remove(hash);}
    /** Client-local bounded pure composition; no disk, registry, world or GPU access on these workers. */
    private static void prepareManifest(Use use){
        String result=use.message.hash();var worker=composer;
        if(worker==null||hot.containsKey(result)||composing.contains(result))return;
        int allowance=ClientWorkAllocation.compositionLimit();if(worker.inFlight()>=allowance)return;
        var sources=new ArrayList<Warm>();long bytes=0;boolean missing=false;int submitted=0;
        for(String hash:use.manifest.layers()){
            var warm=hot.get(hash);
            if(warm==null){missing=true;var offer=offers.get(hash);if(offer!=null&&submitted<2&&!checking.contains(hash)&&!waiting.containsKey(hash)&&attempts.getOrDefault(hash,0)<3){prepare(offer,null);submitted++;}}
            else{sources.add(warm);bytes+=warm.bytes();}
        }
        if(missing)return;
        // The worker also bounds the combined retained inputs of both active/pending-commit tasks.
        if(bytes>16L*1048576)return;
        long run=generation;composing.add(result);
        if(!worker.submit(result,bytes,allowance,()->{
            if(run!=generation||Thread.currentThread().isInterrupted())return null;
            try(var metric=PipelineMetrics.begin(CLIENT_COMPOSE)){
                var blob=BuildingSectionManifest.compose(sources.stream().map(Warm::blob).toList());
                BuildingCacheBlob.verify(result,blob.encode());
                var states=new BlockState[4096];
                for(var source:sources)for(int i=source.blob.nextCell(0);i>=0;i=source.blob.nextCell(i+1))if(states[i]==null)states[i]=source.states[i];
                metric.units(sources.size());
                return new Warm(blob,states);
            }
        },(done,failure)->{
            if(run!=generation||composer!=worker)return;composing.remove(result);
            if(failure!=null||done==null){for(var entry:List.copyOf(uses.entrySet()))if(entry.getValue().message.hash().equals(result)){fallback(entry.getValue());uses.remove(entry.getKey(),entry.getValue());}status="建筑组装校验失败，已请求权威回退";return;}
            var old=hot.put(result,done);if(old!=null)retained-=old.bytes();retained+=done.bytes();evict();status="建筑切片已在本地组装并校验";
        }))composing.remove(result);
    }
    private static void requestMissing(String hash){if(waiting.containsKey(hash)||attempts.getOrDefault(hash,0)>=3)return;notified.remove(hash);waiting.put(hash,ticks);attempts.merge(hash,1,Integer::sum);queue(BuildingCacheRequest.NEED,0,hash,"");}
    private static void evict(){var it=hot.entrySet().iterator();while(retained>HOT_LIMIT&&it.hasNext()){var entry=it.next();retained-=entry.getValue().bytes();it.remove();}}
    public static void tick(){
        var mc=Minecraft.getInstance();if(session==null||mc.getConnection()==null)return;ticks++;
        if(mc.level!=level){level=mc.level;uses.clear();sequences.clear();appliedHashes.clear();}
        // 40 control messages/s at normal tick rate, below the server's 64/s per-player
        // admission. Two in-flight envelopes also fit its four-entry queue. Body byte
        // limits, retries, hash checks and cleanup authority remain unchanged.
        BoundedControlDrain.drain(requests,2,65536,250_000L,
                message->34+3*(message.hash().length()+message.owner().length()),message->{
            PacketDistributor.sendToServer(message);var retry=reliable.get(message);
            if(retry!=null)reliable.put(message,new Retry(ticks+100L*(1L<<Math.min(3,retry.attempts))+Math.floorMod(message.hashCode(),80),retry.attempts+1));
        },System::nanoTime);
        if(ticks%20==0&&requests.size()<16){var pending=reliable.entrySet().iterator();while(pending.hasNext()){var entry=pending.next();var retry=entry.getValue();if(ticks<retry.next)continue;
            if(retry.attempts>=6&&entry.getKey().action()!=BuildingCacheRequest.READY){notified.remove(entry.getKey().hash());pending.remove();continue;}
            requests.addLast(entry.getKey());entry.setValue(new Retry(Long.MAX_VALUE,retry.attempts));break;}}
        for(var entry:List.copyOf(waiting.entrySet()))if(ticks-entry.getValue()>100L*(1L<<Math.min(3,attempts.getOrDefault(entry.getKey(),1)))){waiting.remove(entry.getKey());requestMissing(entry.getKey());}
        if(checking.size()<8){int submitted=0;for(var offer:offers.values())if(!settled.contains(offer.hash())&&!hot.containsKey(offer.hash())&&!checking.contains(offer.hash())&&!waiting.containsKey(offer.hash())&&attempts.getOrDefault(offer.hash(),0)<3){prepare(offer,null);if(++submitted==2)break;}}
        if(mc.level==null)return;long start=System.nanoTime(),deadline=start+2_000_000L,previousApplied=applied+skipped;int budget=4096;
        var refresh=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance();
        refresh.beginBuildingBatch();
        try (var metric=PipelineMetrics.begin(STRUCTURE_APPLY)) {
        var iterator=uses.entrySet().iterator();while(iterator.hasNext()&&budget>0&&System.nanoTime()<deadline){
            var entry=iterator.next();var use=entry.getValue();var message=use.message;
            if(!entry.getKey().dimension.equals(mc.level.dimension().location())){iterator.remove();continue;}
            var section=SectionPos.of(message.section());if(mc.level.getChunkSource().getChunk(section.x(),section.z(),false)==null){iterator.remove();continue;}
            var warm=hot.get(message.hash());if(warm==null){if(ticks-use.created>100||attempts.getOrDefault(message.hash(),0)>=3&&!waiting.containsKey(message.hash())&&!checking.contains(message.hash())){fallback(use);iterator.remove();status="缓存准备失败，已请求原同步回退";continue;}if(use.manifest!=null)prepareManifest(use);else if(!checking.contains(message.hash())&&!waiting.containsKey(message.hash()))prepare(message,null);continue;}
            var baseline=use.baseline==null?null:hot.get(use.baseline);
            if(use.index==0&&baseline==warm){skipped+=warm.blob.cellCount();budget--;iterator.remove();continue;}
            // The existing Use remains authoritative. Stage only captured render notifications;
            // removing/replacing this exact Use releases them next tick, while a different world discards them.
            var applyingWorld=mc.level;
            var applyingKey=entry.getKey();
            refresh.beginSectionApplication(use,()->mc.level==applyingWorld,
                    ()->uses.get(applyingKey)==use&&use.index<4096);
            boolean applyFailed=true;
            try {
            while(use.index<4096&&budget-->0&&(budget%32!=0||System.nanoTime()<deadline)){
                int index=warm.blob.nextCell(use.index);if(index<0){use.index=4096;break;}use.index=index+1;
                var state=warm.states[index];
                if(use.baseline!=null&&baseline!=null&&baseline.states[index]==state&&baseline.blob.managed(index)==warm.blob.managed(index)){skipped++;continue;}
                var pos=section.relativeToBlockPos((short)index);var before=mc.level.getBlockState(pos);
                applied++;if(before!=state){applyingCell=pos;applyingState=state;try{mc.level.setBlock(pos,state,19);changed++;}finally{applyingCell=null;applyingState=null;}}
                com.reality.neoforge.client.render.block.ClientBuildingScenes.cachedCell(pos,warm.blob.managed(index));
            }
            applyFailed=false;
            } finally { refresh.endSectionApplication(use,applyFailed||use.index==4096); }
            if(use.index==4096){if(!use.tainted)appliedHashes.put(entry.getKey(),message.hash());else appliedHashes.remove(entry.getKey());while(appliedHashes.size()>4096)appliedHashes.remove(appliedHashes.keySet().iterator().next());iterator.remove();}
        }
        metric.units(applied+skipped-previousApplied);
        } finally { refresh.endBuildingBatch();if(applied+skipped!=previousApplied){long elapsed=System.nanoTime()-start;applyNanos+=elapsed;maxApplyNanos=Math.max(maxApplyNanos,elapsed);applyTicks++;} }
        if(cleanToken!=0&&System.nanoTime()<cleanDeadline&&!scanDone&&!scanning&&requests.size()<16)scan();
        if(cleanToken!=0&&(scanDone||System.nanoTime()>=cleanDeadline)&&requests.isEmpty())status="缓存清理核对结束，已删除 "+deleted+" 个废弃切片";
    }
    public static void clean(){if(session==null||disk==null){status="请连接服务器后清理";return;}if(cleanToken!=0&&System.nanoTime()<cleanDeadline&&!scanDone){status="清理核对正在进行";return;}status="正在向服务器申请清理（每分钟最多一次）";queue(BuildingCacheRequest.START_CLEAN,0,"","");}
    private static void scan(){
        var target=disk;var current=scan;if(target==null||current==null)return;scanning=true;long run=generation,token=cleanToken;UUID connection=session;
        if(!submit(()->{var candidates=new ArrayList<BuildingCacheRequest>();boolean done=false;try{
            synchronized(current){if(current.closed||run!=generation)return;if(current.inventory==null){current.inventory=target.inventory();current.files=current.inventory.iterator();}
            for(int i=0;i<16;i++){if(!current.files.hasNext()){done=true;current.close();break;}var file=current.files.next();String hash=file.getFileName().toString().substring(0,64);String owners=target.owners(hash);if(!owners.isBlank()&&!owners.equals("*"))candidates.add(new BuildingCacheRequest(BuildingCacheRequest.CLEAN,connection,token,hash,owners));}}
        }catch(Exception e){done=true;current.close();}boolean end=done;Minecraft.getInstance().execute(()->{if(generation!=run||scan!=current)return;scanning=false;scanDone=end;requests.addAll(candidates);});}))scanning=false;
    }
    private static void cleanReply(BuildingCachePayload reply){
        if(reply.sequence()!=cleanToken||System.nanoTime()>cleanDeadline||reply.data().length!=1||reply.data()[0]!=1||disk==null)return;
        long run=generation;var target=disk;submit(()->{boolean removed=false;try{synchronized(protectedHashes){if(run==generation&&!protectedHashes.contains(reply.hash())&&target.owners(reply.hash()).equals(reply.owner()))removed=target.removeApproved(reply.hash(),protectedHashes);}}catch(Exception ignored){}boolean done=removed;Minecraft.getInstance().execute(()->{if(run==generation&&done)deleted++;});});
    }
}
