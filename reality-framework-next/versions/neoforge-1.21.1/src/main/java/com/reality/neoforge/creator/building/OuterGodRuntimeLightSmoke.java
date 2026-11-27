package com.reality.neoforge.creator.building;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Shadow calculation for the actual switch. No disk input, pre-baked light or world writes. */
final class OuterGodRuntimeLightSmoke {
    static final boolean ENABLED="1".equals(System.getenv("RF_OUTER_GOD_RUNTIME_LIGHT"));
    private static final int WINDOW=64;
    static final boolean UNTIMED_CAPTURE = "window".equals(System.getenv("RF_OUTER_GOD_LIGHT_CAPTURE"));
    private static final int REPLAY_SAMPLE=2048;
    private static final int CELLS=4096;
    private static List<SectionPos> changed=List.of();
    private static Trial active;
    static void select(Collection<SectionPos> sections) {
        if(ENABLED)changed=sections.stream().sorted(Comparator.comparingLong(SectionPos::asLong)).toList();
    }
    static void start(ClientLevel level) { if(ENABLED)active=new Trial(level); }
    static void tick(ClientLevel world) {
        if(active!=null){if(active.world!=world)throw new IllegalStateException("Probe world changed");active.tick();}
    }
    static boolean verified(Path report,int trial) throws IOException {
        if(active==null)return true;
        active.verifying=true;
        if(active.returnedNanos==0 || active.validationIndex!=changed.size())return false;
        active.finish(report,trial);active=null;return true;
    }
    private static boolean simple(BlockState state){
        var block=state.getBlock();
        return !state.hasBlockEntity() && !state.useShapeForLightOcclusion() && !block.hasDynamicShape()
                && !block.hasDynamicLightEmission(state)
                && net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft");
    }
    private static final class Trial {
        final ClientLevel world;
        final int ceiling=Math.clamp(Runtime.getRuntime().availableProcessors()/4,1,8);
        final int workers=Math.clamp(Integer.parseInt(System.getenv().getOrDefault("RF_OUTER_GOD_LIGHT_WORKERS",Integer.toString(ceiling))),1,ceiling);
        final boolean fixedCount="16".equals(System.getenv("RF_OUTER_GOD_LIGHT_RETURN"));
        final List<Thread> threads=new CopyOnWriteArrayList<>();
        final ThreadPoolExecutor pool=new ThreadPoolExecutor(workers,workers,0,TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(WINDOW),r->{var t=new Thread(r,"RF isolated runtime light");t.setDaemon(true);threads.add(t);return t;});
        volatile RuntimeException workerFailure;
        final Queue<OuterGodLightTilesSmoke.Result> finished=new ConcurrentLinkedQueue<>();
        final Map<Long,OuterGodLightTilesSmoke.Result> received=new HashMap<>();
        final Map<Long,byte[]> replayInputs=new LinkedHashMap<>();
        final List<OuterGodLightTilesSmoke.Tile> replay=new ArrayList<>();
        final List<OuterGodLightTilesSmoke.Tile> settledReplay=new ArrayList<>();
        final List<Long> waits=new ArrayList<>();
        final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
        final Map<BlockState,Boolean> allowed=new IdentityHashMap<>();
        final long started=System.nanoTime();
        long captureNanos,drainNanos,computeCpu,returnedNanos;
        long blockErrors,skyErrors;
        int next,submitted,returned,unloaded,unsupported,validationIndex,validated,vanished,exact,peakPending;
        boolean verifying;
        Trial(ClientLevel world){this.world=world;}
        void tick(){
            if(workerFailure!=null)throw workerFailure;
            long start=System.nanoTime();
            for(int n=0;n<(fixedCount?16:WINDOW);n++){
                var result=finished.poll();if(result==null)break;
                received.put(result.key(),result);waits.add(System.nanoTime()-result.ended());
                computeCpu+=result.cpu();returned++;
                if(System.nanoTime()-start>=250_000L)break;
            }
            drainNanos+=System.nanoTime()-start;
            if(next==changed.size()&&returned==submitted){
                if(returnedNanos==0)returnedNanos=System.nanoTime()-started;
                if(verifying && validationIndex<changed.size())verify();
                return;
            }
            long captureStart=System.nanoTime();
            for(int n=0;n<64&&next<changed.size()&&submitted-returned<WINDOW;n++){
                int index=next++;
                var s=changed.get(index);
                var tile=capture(s);
                if(tile!=null){
                    if(((long)(index+1)*REPLAY_SAMPLE/changed.size())!=((long)index*REPLAY_SAMPLE/changed.size()))
                        replayInputs.put(tile.key(),tile.input());
                    submitted++;
                    peakPending=Math.max(peakPending,submitted-returned);
                    pool.execute(()->{
                        try{finished.add(OuterGodLightTilesSmoke.solve(tile));}
                        catch(RuntimeException failed){workerFailure=failed;}
                    });
                }
                if(!UNTIMED_CAPTURE && System.nanoTime()-captureStart>=3_000_000L)break;
            }
            captureNanos+=System.nanoTime()-captureStart;
        }
        boolean loaded(SectionPos s){
            if(s.y()<world.getMinSection()||s.y()>=world.getMaxSection())return false;
            if(world.getChunkSource().getChunkNow(s.x(),s.z())==null)return false;
            for(var d:Direction.Plane.HORIZONTAL)
                if(world.getChunkSource().getChunkNow(s.x()+d.getStepX(),s.z()+d.getStepZ())==null)return false;
            return true;
        }
        boolean allowed(BlockState state){return allowed.computeIfAbsent(state,OuterGodRuntimeLightSmoke::simple);}
        OuterGodLightTilesSmoke.Tile capture(SectionPos s){
            if(!loaded(s)){unloaded++;return null;}
            var chunk=world.getChunkSource().getChunkNow(s.x(),s.z());
            var palette=chunk.getSection(world.getSectionIndexFromSectionY(s.y())).getStates();
            byte[] input=new byte[3*CELLS];
            for(int x=0;x<16;x++)for(int z=0;z<16;z++){
                int direct=world.dimensionType().hasSkyLight()?chunk.getSkyLightSources().getLowestSourceY(x,z):Integer.MAX_VALUE;
                for(int y=0;y<16;y++){
                    var state=palette.get(x,y,z);
                    if(!allowed(state)){unsupported++;return null;}
                    pos.set(s.minBlockX()+x,s.minBlockY()+y,s.minBlockZ()+z);
                    int i=(x<<8)|(z<<4)|y;
                    input[i]=(byte)Math.clamp(state.getLightBlock(world,pos),1,15);
                    input[CELLS+i]=(byte)state.getLightEmission(world,pos);
                    input[2*CELLS+i]=(byte)(pos.getY()>=direct?15:0);
                }
            }
            for(var face:Direction.values())for(int a=0;a<16;a++)for(int b=0;b<16;b++){
                int dx=face.getStepX(),dy=face.getStepY(),dz=face.getStepZ();
                int x=dx==0?a:dx<0?-1:16, y=dy==0?(dx==0?b:a):dy<0?-1:16,z=dz==0?b:dz<0?-1:16;
                pos.set(s.minBlockX()+x,s.minBlockY()+y,s.minBlockZ()+z);
                if(!allowed(world.getBlockState(pos))){unsupported++;return null;}
                int i=(Math.clamp(x,0,15)<<8)|(Math.clamp(z,0,15)<<4)|Math.clamp(y,0,15);
                input[CELLS+i]=(byte)Math.max(input[CELLS+i],world.getBrightness(LightLayer.BLOCK,pos)-input[i]);
                input[2*CELLS+i]=(byte)Math.max(input[2*CELLS+i],world.getBrightness(LightLayer.SKY,pos)-input[i]);
            }
            return new OuterGodLightTilesSmoke.Tile(s.asLong(),input,null,null);
        }
        boolean verify(){
            if(returnedNanos==0)return false;
            long start=System.nanoTime();
            while(validationIndex<changed.size()){
                var s=changed.get(validationIndex++);var result=received.remove(s.asLong());if(result==null)continue;
                if(!loaded(s)){vanished++;continue;}
                boolean retain=replayInputs.containsKey(s.asLong());
                byte[] block=retain?new byte[2048]:null,sky=retain?new byte[2048]:null;
                int badB=0,badS=0;
                for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=0;y<16;y++){
                    int i=x<<8|z<<4|y,shift=(i&1)*4;
                    pos.set(s.minBlockX()+x,s.minBlockY()+y,s.minBlockZ()+z);
                    int b=world.getBrightness(LightLayer.BLOCK,pos),h=world.getBrightness(LightLayer.SKY,pos);
                    if(((result.block()[i/2]>>>shift)&15)!=b)badB++;
                    if(((result.sky()[i/2]>>>shift)&15)!=h)badS++;
                    if(retain){block[i/2]|=(byte)(b<<shift);sky[i/2]|=(byte)(h<<shift);}
                }
                if(retain){
                    replay.add(new OuterGodLightTilesSmoke.Tile(s.asLong(),replayInputs.remove(s.asLong()),block,sky));
                    // Same native reference, with neighbouring input recaptured *after* propagation.
                    // Keep the reference experiment outside both the production path and the measured window.
                    var stable=capture(s);
                    if(stable==null)throw new IllegalStateException("Stable sample lost its optical eligibility");
                    settledReplay.add(new OuterGodLightTilesSmoke.Tile(s.asLong(),stable.input(),block,sky));
                }
                blockErrors+=badB;skyErrors+=badS;if(badB+badS==0)exact++;validated++;
                if(System.nanoTime()-start>=4_000_000L)break;
            }
            return validationIndex==changed.size();
        }
        void finish(Path report,int trial)throws IOException{
            var bean=java.lang.management.ManagementFactory.getThreadMXBean();
            long workerLifetimeCpu=threads.stream().mapToLong(t->bean.getThreadCpuTime(t.threadId())).sum();
            pool.shutdown();Collections.sort(waits);
            if(next!=unloaded+unsupported+submitted||returned!=submitted||validated+vanished!=returned)
                throw new IOException("Section accounting mismatch");
            OuterGodLightTilesSmoke.save(report.resolve("runtime-"+trial+".tiles"),replay);
            OuterGodLightTilesSmoke.save(report.resolve("settled-runtime-"+trial+".tiles"),settledReplay);
            Files.writeString(report.resolve("runtime-"+trial+".csv"),
                    "target,submitted,returned,unloaded,unsupported,vanished,verified,fullyCorrect,blockErrors,skyErrors,workers,peakPending,captureMs,workerCpuMs,drainMs,doneToDrainP95Ms,startToLastDrainMs,replayTiles,workerLifetimeCpuMs\n"+
                    changed.size()+","+submitted+","+returned+","+unloaded+","+unsupported+","+vanished+","+validated+","+exact+","+blockErrors+","+skyErrors+
                    ","+pool.getLargestPoolSize()+","+peakPending+","+captureNanos/1e6+","+computeCpu/1e6+","+drainNanos/1e6+","+
                    (waits.isEmpty()?0:waits.get((waits.size()-1)*95/100)/1e6)+","+returnedNanos/1e6+","+replay.size()+","+workerLifetimeCpu/1e6+"\n");
        }
    }
    private OuterGodRuntimeLightSmoke(){}
}
