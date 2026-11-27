package com.reality.neoforge.client.render.block;

import com.google.gson.*;
import com.reality.common.creator.building.storage.BuildingPreparedPak;
import com.reality.common.path.SafePathAncestors;
import com.reality.neoforge.creator.building.BuildingBlockLightIndex;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.DataLayer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import com.reality.neoforge.creator.building.BlockLightMask;
import com.reality.neoforge.creator.building.BlockLightShell;

/** Isolated evaluation of locally cooked, scope-checked PAKs. No network handler,
 * client-provided path or normal game session enables this experiment. */
public final class BlockLightPakTrial {
    private record Entry(long section,String frame,BlockLightMask mask,Long2ObjectMap<String> receipts){}
    private final Long2ObjectMap<List<Entry>> byColumn=new Long2ObjectOpenHashMap<>();
    private final CompletableFuture<Map<String,byte[]>> frames;
    private final long started=System.nanoTime();
    private volatile long readyAt;
    private long installed,alreadyCorrect,firstInstall,lastInstall,installNanos;
    private final LongSet uniqueInstalled=new LongOpenHashSet(),uniqueMixed=new LongOpenHashSet();
    private final LongAdder notReady=new LongAdder();
    private final LongAdder matches=new LongAdder(),rejected=new LongAdder(),readNs=new LongAdder(),
            validationNs=new LongAdder(),batches=new LongAdder();
    private static volatile BlockLightPakTrial active;
    private BlockLightPakTrial(Path source,String low,String high,BlockLightShell lowBox,BlockLightShell highBox,Function<SectionPos,BlockLightMask> lowerBlocked){
        var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var order=com.reality.neoforge.client.refresh.ClientRenderConfig.buildingOrder();
        // One read per unique frame in the requested view, overlapping structural IO.
        // Only the finite isolated trial index is admitted here. No next-view prewarm.
        frames=CompletableFuture.supplyAsync(()->{
            long begin=System.nanoTime();
            try{
                var loaded=new HashMap<String,byte[]>();
                var claimed=new Long2ObjectOpenHashMap<BlockLightMask>();
                var report=JsonParser.parseString(Files.readString(source.resolve("block-interior.json"))).getAsJsonArray();
                for(String card:List.of(high,low)){
                    var meta=java.util.stream.StreamSupport.stream(report.spliterator(),false).map(JsonElement::getAsJsonObject)
                            .filter(v->card.equals(v.get("card").getAsString())).findFirst().orElseThrow();
                    var pak=source.resolve(card.equals(high)?"block-high.pak":"block-low.pak");
                    try(var file=new BuildingPreparedPak(pak)){
                        var index=BuildingBlockLightIndex.read(file,meta.get("indexHash").getAsString());
                        var own=card.equals(high)?highBox:lowBox;
                        if(!own.equals(index.shell()))continue;
                        var ordered=new ArrayList<Entry>();
                        for(var row:index.entries()){
                            long s=row.section();
                            var mask=row.mask();
                            if(card.equals(low))mask=mask.minus(lowerBlocked.apply(SectionPos.of(s)));
                            else mask=lowBox.allowPrepared(SectionPos.of(s),mask);
                            mask=mask.minus(claimed.getOrDefault(s,BlockLightMask.NONE));
                            if(mask==BlockLightMask.NONE)continue;
                            claimed.merge(s,mask,BlockLightMask::union);
                            var entry=new Entry(s,row.frame(),mask,index.dependencies());ordered.add(entry);
                            byColumn.computeIfAbsent(ChunkPos.asLong(SectionPos.x(s),SectionPos.z(s)),k->new ArrayList<>()).add(entry);
                        }
                        ordered.sort((a,b)->order.compare(SectionPos.of(a.section),SectionPos.of(b.section),camera.x,camera.y,camera.z));
                        var keys=ordered.stream().map(Entry::frame).distinct().filter(k->!loaded.containsKey(k)).toList();
                        for(int i=0;i<keys.size();i+=32){
                            var read=file.read(keys.subList(i,Math.min(i+32,keys.size())));
                            for(var data:read.values())if(data.length!=2048&&(data.length!=1||data[0]<0||data[0]>15))
                                throw new IOException("Invalid baked block-light frame");
                            loaded.putAll(read);batches.increment();
                        }
                    }
                }
                return Map.copyOf(loaded);
            }catch(IOException|RuntimeException ex){
                com.reality.neoforge.RealityMod.LOGGER.warn("Block-light trial could not read the requested pack",ex);
                return Map.of();
            }finally{readyAt=System.nanoTime();readNs.add(readyAt-begin);}
        },net.minecraft.Util.ioPool());
    }
    static BlockLightPakTrial active(){return active;}
    CompletableFuture<?> framesReady(){return frames;}
    public static void disable(){var previous=active;active=null;if(previous!=null)previous.frames.cancel(false);}
    public static void begin(Path source,String low,String high,BlockLightShell lowBox,BlockLightShell highBox,Function<SectionPos,BlockLightMask> lowerBlocked)throws IOException{
        if(!Boolean.getBoolean("reality.outerGodBenchmark"))throw new IllegalStateException("Requires isolated benchmark");
        SafePathAncestors.validateRealAncestors(source);
        active=new BlockLightPakTrial(source,low,high,lowBox,highBox,lowerBlocked);
    }

    record Frame(BlockLightMask mask,DataLayer data){
        Frame add(Frame other){
            return new Frame(mask.union(other.mask),other.mask.apply(data,other.data));
        }
    }
    Long2ObjectMap<Frame> verified(BuildingLightVolume volume,LongSet output){
        var result=new Long2ObjectOpenHashMap<Frame>();
        if(active!=this||frames.isCancelled())return result;
        Map<String,byte[]> loaded;
        try{loaded=frames.getNow(null);}catch(java.util.concurrent.CancellationException ex){return result;}
        if(loaded==null){notReady.increment();return result;}
        long start=System.nanoTime();
        var known=new IdentityHashMap<Long2ObjectMap<String>,Long2ByteOpenHashMap>();
        for(var it=output.iterator();it.hasNext();){
            var rows=byColumn.get(it.nextLong());if(rows==null)continue;
            for(var e:rows){
                var s=SectionPos.of(e.section);
                byte[] data=loaded.get(e.frame);if(data==null)continue;
                boolean complete=true;var checked=known.computeIfAbsent(e.receipts,ignored->new Long2ByteOpenHashMap());
                for(int dx=-1;dx<=1&&complete;dx++)for(int dy=-1;dy<=1&&complete;dy++)for(int dz=-1;dz<=1;dz++){
                    int x=s.x()+dx,y=s.y()+dy,z=s.z()+dz;long key=SectionPos.asLong(x,y,z);
                    byte match=checked.get(key);
                    if(match==0){
                        String expected=e.receipts.get(key);
                        match=(byte)(expected!=null&&expected.equals(volume.receipt(x,y,z))?2:1);
                        checked.put(key,match);
                    }
                    if(match!=2){complete=false;break;}
                }
                if(complete){
                    var frame=new Frame(e.mask,data.length==1?new DataLayer(data[0]):new DataLayer(data));
                    result.merge(e.section,frame,Frame::add);matches.increment();
                }else rejected.increment();
            }
        }
        validationNs.add(System.nanoTime()-start);
        return result;
    }
    void published(LongSet changed,Long2ObjectMap<Frame> proofs,int correct,long nanos){
        alreadyCorrect+=correct;
        if(changed.isEmpty())return;
        installed+=changed.size();uniqueInstalled.addAll(changed);installNanos+=nanos;
        for(var it=changed.iterator();it.hasNext();){long key=it.nextLong();if(proofs.get(key).mask()!=BlockLightMask.ALL)uniqueMixed.add(key);}

        lastInstall=System.nanoTime();if(firstInstall==0)firstInstall=lastInstall;
    }
    public record Metrics(long workerHits,long staleOrUnfinished,long ioBatches,double readMs,double validationMs,
            long notReady,long directChanges,int uniqueDirectSections,long alreadyCorrect,double installMs,
            double pakReadyMs,double firstDirectMs,double lastDirectMs,int uniqueMixedDirectSections){}
    private double sinceStart(long stamp){return stamp==0?0:(stamp-started)/1e6;}
    public static Metrics metrics(){
        var a=active;return a==null?new Metrics(0,0,0,0,0,0,0,0,0,0,0,0,0,0):
                new Metrics(a.matches.sum(),a.rejected.sum(),a.batches.sum(),a.readNs.sum()/1e6,a.validationNs.sum()/1e6,
                        a.notReady.sum(),a.installed,a.uniqueInstalled.size(),a.alreadyCorrect,a.installNanos/1e6,
                        a.sinceStart(a.readyAt),a.sinceStart(a.firstInstall),a.sinceStart(a.lastInstall),a.uniqueMixed.size());
    }
}
