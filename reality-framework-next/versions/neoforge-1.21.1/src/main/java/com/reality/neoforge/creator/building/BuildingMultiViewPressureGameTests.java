package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingSectionManifest;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

/** Five adjacent full-height cards; nine genuinely different combinations. Simulated receivers,
 * no GPU/WAN claims. Receiver hash/decode work happens before the measured server tick window.
 * GameTest normally runs without sleeping; pace this opt-in test at no more than 20 TPS. */
@GameTestHolder("reality_building_multiview_pressure") @PrefixGameTestTemplate(false)
@EventBusSubscriber(modid="reality")
public final class BuildingMultiViewPressureGameTests {
    private static final VariableId VALUE=VariableId.parse("pressure:view");
    private static final String[] MATERIALS={"minecraft:stone","minecraft:glass","minecraft:white_concrete","minecraft:iron_block","minecraft:gray_concrete"};
    private static final int WIDTH=180,HEIGHT=48,DEPTH=80;
    private static Run active;
    private static Object field(Class<?> type,Object owner,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static BuildingScene.Pos point(int x,int y,int z){return new BuildingScene.Pos(x,y,z);}
    private static int material(int view,int card){return (view/(card==0?1:card==1?3:card+1)+card)%5;}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void pre(ServerTickEvent.Pre event){if(active==null)return;
        long remaining;while((remaining=active.tickStart+50_000_000L-System.nanoTime())>0)java.util.concurrent.locks.LockSupport.parkNanos(remaining);
        try{for(var receiver:active.receivers)receiver.pump();}catch(Throwable e){active.failure=e;}active.tickStart=System.nanoTime();}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void post(ServerTickEvent.Post event){if(active!=null&&active.sampling)active.ticks.add((System.nanoTime()-active.tickStart)/1e6);}

    private static final class Receiver {
        final ServerPlayer player;final ArrayDeque<Packet<?>> incoming=new ArrayDeque<>();
        final Map<String,BuildingCacheBlob> content=new HashMap<>();final Map<BlockPos,String> observed=new HashMap<>();
        final Map<Long,Long> sequences=new HashMap<>();UUID session;long bodyBytes,dataBytes,nativeCells,recipes,uses;
        Receiver(ServerPlayer player){this.player=player;for(int i=0;i<5;i++)observed.put(new BlockPos(i*36+18,80,40),"minecraft:air");}
        void request(int action,String hash){BuildingCacheServer.request(player,new BuildingCacheRequest(action,session,0,hash,""));}
        void capture(Packet<?> packet){incoming.add(packet);var b=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{
            if(packet instanceof ClientboundCustomPayloadPacket custom){if(custom.payload() instanceof BuildingCachePayload p){BuildingCachePayload.CODEC.encode(b,p);if(p.action()==BuildingCachePayload.DATA)dataBytes+=p.data().length;if(p.action()==BuildingCachePayload.MANIFEST)recipes++;if(p.action()==BuildingCachePayload.USE)uses++;}else if(custom.payload() instanceof BuildingSceneLightPayload p)BuildingSceneLightPayload.STREAM_CODEC.encode(b,p);}
            else if(packet instanceof ClientboundSectionBlocksUpdatePacket update){ClientboundSectionBlocksUpdatePacket.STREAM_CODEC.encode(b,update);update.runUpdates((pos,state)->nativeCells++);}
            bodyBytes+=b.readableBytes();
        }finally{b.release();}}
        void pump()throws Exception{int n=incoming.size();for(int i=0;i<n;i++){var packet=incoming.remove();
            if(packet instanceof ClientboundSectionBlocksUpdatePacket update){update.runUpdates((pos,state)->{if(observed.containsKey(pos))observed.put(pos.immutable(),net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(state));});continue;}
            if(!(packet instanceof ClientboundCustomPayloadPacket custom)||!(custom.payload() instanceof BuildingCachePayload p))continue;
            switch(p.action()){
                case BuildingCachePayload.HELLO -> {session=p.session();request(BuildingCacheRequest.READY,"");}
                case BuildingCachePayload.OFFER -> request(content.containsKey(p.hash())?BuildingCacheRequest.HAVE:BuildingCacheRequest.NEED,p.hash());
                case BuildingCachePayload.DATA -> {BuildingCacheBlob.verify(p.hash(),p.data());content.put(p.hash(),BuildingCacheBlob.decode(p.data()));request(BuildingCacheRequest.HAVE,p.hash());}
                case BuildingCachePayload.USE,BuildingCachePayload.MANIFEST -> {
                    if(p.sequence()<=sequences.getOrDefault(p.section(),-1L))break;sequences.put(p.section(),p.sequence());
                    BuildingCacheBlob blob;
                    if(p.action()==BuildingCachePayload.MANIFEST){var manifest=BuildingSectionManifest.decode(p.data());var layers=manifest.layers().stream().map(content::get).toList();check(layers.stream().allMatch(Objects::nonNull),"unverified manifest dependency");blob=BuildingSectionManifest.compose(layers);check(BuildingCacheBlob.hash(blob.encode()).equals(p.hash()),"composed result hash");}
                    else blob=Objects.requireNonNull(content.get(p.hash()),"missing authorized cache content");
                    for(var pos:observed.keySet())if(SectionPos.asLong(pos)==p.section()){String state=blob.state(SectionPos.sectionRelativePos(pos)&4095);if(state!=null)observed.put(pos,state);}
                }
                default -> {}
            }
        }}
    }
    private static final class Run {
        final GameTestHelper h;final List<Receiver> receivers=new ArrayList<>();final List<Double> ticks=new ArrayList<>();
        final List<String> scenes=new ArrayList<>();final List<BuildingScene.Config> configs=new ArrayList<>();
        Runnable unregister;Path original;boolean sampling,closed;Throwable failure;long tickStart,started;int stage=-1,offset,stable,step;long bytes0,data0,cells0,recipes0,uses0;double refreshMs;
        Run(GameTestHelper h){this.h=h;}
        void setup()throws Exception{
            var server=h.getLevel().getServer();var mod=RealityMod.getInstance();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();
            var actors=new ArrayList<ExternalEditorGameTests.Actor>();for(int i=0;i<9;i++){var p=new ExternalEditorGameTests.Actor(h.getLevel());p.admin=i==0;p.setGameMode(GameType.CREATIVE);p.setPos(90,145,40);actors.add(p);var r=new Receiver(p);receivers.add(r);
                p.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),p,net.minecraft.server.network.CommonListenerCookie.createInitial(p.getGameProfile(),false)){
                    @Override public void send(Packet<?> packet){r.capture(packet);}@Override public void send(Packet<?> packet,net.minecraft.network.PacketSendListener listener){r.capture(packet);}
                };
                mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            }
            unregister=ExternalEditorGameTests.onlineForTest(server,actors.toArray(ExternalEditorGameTests.Actor[]::new));BuildingSceneService.start(server,original.resolve("multiview-pressure-"+UUID.randomUUID()));
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");
            for(int card=0;card<5;card++){
                String id=UUID.randomUUID().toString();scenes.add(id);var box=new BuildingScene.Box(point(card*36,80,0),point(card*36+35,127,79));var phases=new ArrayList<BuildingScene.Phase>();var checks=new ArrayList<BuildingScene.Check>();var links=new ArrayList<BuildingScene.Link>();
                for(int view=1;view<9;view++){String phase=UUID.randomUUID().toString(),test=UUID.randomUUID().toString();phases.add(new BuildingScene.Phase(phase,"variant "+view,view,"all",List.of(),box,true));checks.add(new BuildingScene.Check(test,"view "+view,view,"all",List.of(new BuildingScene.Condition("player",VALUE.toString(),"==",view))));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",test));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),test,phase));}
                var cfg=new BuildingScene.Config(id,"slice card "+card,h.getLevel().dimension().location().toString(),box,card,phases,new BuildingScene.Flow(checks,links),true);configs.add(cfg);
                var originalCells=new HashMap<String,BuildingScene.Cell>();var maps=new ArrayList<Map<String,BuildingScene.Cell>>();for(int k=0;k<5;k++)maps.add(new HashMap<>());
                for(int x=card*36;x<card*36+36;x++)for(int y=0;y<HEIGHT;y++)for(int z=0;z<DEPTH;z++){String key=point(x,80+y,z).key();var air=new BuildingScene.Cell("minecraft:air");originalCells.put(key,air);boolean solid=x==0||x==179||z==79||z==0||y%8==0||y==HEIGHT-1||x%30==0&&z%16>2;for(int k=0;k<5;k++)maps.get(k).put(key,solid?new BuildingScene.Cell(MATERIALS[k]):air);}
                var states=new HashMap<String,Map<String,BuildingScene.Cell>>();for(int view=1;view<9;view++)states.put(phases.get(view-1).id(),maps.get(material(view,card)));
                var initial=new HashMap<String,BuildingScene.Box>();initial.put("base",box);phases.forEach(p->initial.put(p.id(),box));store.publish(new BuildingScene.Recording(cfg,originalCells,maps.get(material(0,card)),states,initial),0);
            }
            var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"pressure:view\",\"domain\":\"player\",\"name\":\"Pressure view\",\"initial\":0}]}}}").getAsJsonObject();ExternalVariableService.execute(receivers.getFirst().player,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
            @SuppressWarnings("unchecked") var watching=(Map<UUID,Set<Long>>)field(BuildingSceneService.class,null,"watching");var chunks=new HashSet<Long>();for(int x=0;x<WIDTH;x+=16)for(int z=0;z<DEPTH;z+=16){h.getLevel().getChunk(x>>4,z>>4);chunks.add(ChunkPos.asLong(x>>4,z>>4));}for(var r:receivers)watching.put(r.player.getUUID(),new HashSet<>(chunks));
            for(var r:receivers)r.pump();
            RealityMod.LOGGER.info("MULTIVIEW_FIXTURE players=9 cards=5 width={} height={} depth={} cells_per_view={} simulated_receivers_no_gpu=true minimum_tick_interval_ms=50 max_heap_MiB={}",WIDTH,HEIGHT,DEPTH,WIDTH*HEIGHT*DEPTH,Runtime.getRuntime().maxMemory()/1048576);
            begin(0);
        }
        long sum(java.util.function.ToLongFunction<Receiver> f){return receivers.stream().mapToLong(f).sum();}
        void begin(int next)throws Exception{stage=next;offset=stage==1?1:0;stable=step=0;ticks.clear();bytes0=sum(r->r.bodyBytes);data0=sum(r->r.dataBytes);cells0=sum(r->r.nativeCells);recipes0=sum(r->r.recipes);uses0=sum(r->r.uses);started=System.nanoTime();sampling=true;
            long start=System.nanoTime();select(offset);refreshMs=(System.nanoTime()-start)/1e6;
        }
        void select(int offset){for(int i=0;i<receivers.size();i++){var p=receivers.get(i).player;RealityMod.getInstance().getHolderBridge().ofPlayer(p).set(VALUE,(i+offset)%9);BuildingSceneService.refresh(p);}}
        boolean drained()throws Exception{
            var views=(Map<?,?>)field(BuildingSceneService.class,null,"views");for(var r:receivers){var v=views.get(r.player.getUUID());if(v!=null&&!((Set<?>)field(v.getClass(),v,"pending")).isEmpty()||!r.incoming.isEmpty())return false;}
            if(!((Map<?,?>)field(BuildingCacheServer.class,null,"planning")).isEmpty()||!((Map<?,?>)field(BuildingCacheServer.class,null,"encoding")).isEmpty())return false;
            for(Object session:((Map<?,?>)field(BuildingCacheServer.class,null,"sessions")).values())if(!((Map<?,?>)field(session.getClass(),session,"outgoing")).isEmpty())return false;return true;
        }
        void advance()throws Exception{
            if(failure!=null)throw new AssertionError("Receiver failed",failure);if(System.nanoTime()-started>180_000_000_000L)throw new AssertionError("Pressure phase stalled "+stage);step++;
            if(stage==3&&step<=30){offset=step%9;select(offset);return;}
            if(!drained()){stable=0;return;}if(++stable<4)return;
            for(int i=0;i<receivers.size();i++)for(int card=0;card<5;card++)check(MATERIALS[material((i+offset)%9,card)].equals(receivers.get(i).observed.get(new BlockPos(card*36+18,80,40))),"nine-view isolation viewer="+i+" card="+card+" stage="+stage);
            sampling=false;Collections.sort(ticks);RealityMod.LOGGER.info(String.format(Locale.ROOT,"MULTIVIEW_PRESSURE stage=%s elapsed_ms=%.3f refresh_nine_ms=%.3f ticks=%d tick_p50_ms=%.3f tick_p95_ms=%.3f tick_max_ms=%.3f payload_body_bytes=%d data_bytes=%d native_cells=%d manifests=%d raw_uses=%d cache_retained_bytes=%d",new String[]{"cold","other_view","warm_return","rapid_recovery"}[stage],(System.nanoTime()-started)/1e6,refreshMs,ticks.size(),ticks.get(ticks.size()/2),ticks.get((int)Math.ceil(ticks.size()*.95)-1),ticks.getLast(),sum(r->r.bodyBytes)-bytes0,sum(r->r.dataBytes)-data0,sum(r->r.nativeCells)-cells0,sum(r->r.recipes)-recipes0,sum(r->r.uses)-uses0,(long)field(BuildingCacheServer.class,null,"retained")+(long)field(BuildingCacheServer.class,null,"planBytes")));
            if(stage<3){begin(stage+1);return;}
            check(sum(r->r.recipes)>0,"new manifest path not exercised");RealityMod.LOGGER.info("MULTIVIEW_PRESSURE_PASS nine distinct five-card compositions; cold/warm/rapid delivery; verified content hashes and independent receiver probes; actual network scheduling with simulated receivers, not WAN/GPU");cleanup();h.succeed();
        }
        void cleanup(){if(closed)return;closed=true;sampling=false;active=null;if(unregister!=null)unregister.run();receivers.forEach(r->r.player.discard());BuildingSceneService.start(h.getLevel().getServer(),original);}
    }
    @GameTest(template="empty",timeoutTicks=12000)
    public static void five_cards_nine_independent_views(GameTestHelper h)throws Exception{
        var run=new Run(h);try{run.setup();active=run;h.onEachTick(()->{if(run.closed)return;try{run.advance();}catch(Throwable error){run.cleanup();throw new RuntimeException(error);}});h.runAtTickTime(11990,run::cleanup);}catch(Throwable error){run.cleanup();throw error;}
    }
}
