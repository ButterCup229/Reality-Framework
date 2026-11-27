package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Isolated server protocol/abuse test. Simulated connections are NOT 100 real rendering clients. */
@GameTestHolder("reality_building_cache_qa") @PrefixGameTestTemplate(false)
public final class BuildingCacheGameTests {
    private static Object field(Class<?> type,Object object,String name)throws Exception{var field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object);}
    @SuppressWarnings("unchecked") private static Object session(ServerPlayer p)throws Exception{return ((Map<UUID,?>)field(BuildingCacheServer.class,null,"sessions")).get(p.getUUID());}
    private static UUID id(ServerPlayer p)throws Exception{Object s=session(p);return (UUID)field(s.getClass(),s,"id");}
    @SuppressWarnings("unchecked") private static Map<String,?> offers(ServerPlayer p)throws Exception{Object s=session(p);return (Map<String,?>)field(s.getClass(),s,"offered");}
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static void receive(ServerPlayer p,BuildingCacheRequest message)throws Exception{
        var buffer=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{BuildingCacheRequest.CODEC.encode(buffer,message);var decoded=BuildingCacheRequest.CODEC.decode(buffer);check(message.equals(decoded)&&!buffer.isReadable(),"bounded request codec roundtrip");var release=BuildingCacheServer.admit(p,decoded);check(release!=null,"normal request admitted");try{BuildingCacheServer.request(p,decoded);}finally{release.run();}}finally{buffer.release();}
    }
    // Owns global cache/service lifecycle; cannot share a batch with manifest fixtures.
    @GameTest(template="empty",timeoutTicks=1200,batch="cache")
    public static void background_cache_nine_views_and_hundred_session_flood(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var actors=new ArrayList<ExternalEditorGameTests.Actor>();
        for(int i=0;i<100;i++){var p=new ExternalEditorGameTests.Actor(h.getLevel());p.admin=true;p.setGameMode(GameType.CREATIVE);actors.add(p);}
        var unregister=ExternalEditorGameTests.onlineForTest(server,actors.toArray(ExternalEditorGameTests.Actor[]::new));
        var closed=new java.util.concurrent.atomic.AtomicBoolean();Runnable cleanup=()->{if(closed.compareAndSet(false,true)){unregister.run();actors.forEach(ServerPlayer::discard);BuildingSceneService.start(server,root);}};
        try{
            BuildingSceneService.start(server,root.resolve("building-cache-qa-"+UUID.randomUUID()));
            String scene=UUID.randomUUID().toString();var at=h.absolutePos(new BlockPos(2,2,2));var position=new BuildingScene.Pos(at.getX(),at.getY(),at.getZ());
            var config=new BuildingScene.Config(scene,"缓存隔离测试",h.getLevel().dimension().location().toString(),new BuildingScene.Box(position,position),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var recording=BuildingScene.Recording.empty(config).capture("base",Map.of(position.key(),new BuildingScene.Cell("minecraft:air")),Map.of(position.key(),new BuildingScene.Cell("minecraft:stone"))).markInitialized("base");
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");store.record(recording,0);store.publish(scene,1);
            for(var p:actors){BuildingSceneService.refresh(p);receive(p,new BuildingCacheRequest(BuildingCacheRequest.READY,id(p),0,p==actors.getFirst()?BuildingCacheRequest.BULK_WINDOW:"",p==actors.getFirst()?BuildingCacheRequest.PREPARED_SOURCE:""));}
            var variants=List.of(Blocks.STONE,Blocks.GLASS,Blocks.GOLD_BLOCK,Blocks.IRON_BLOCK,Blocks.DIAMOND_BLOCK,Blocks.DIRT,Blocks.COPPER_BLOCK,Blocks.OAK_PLANKS,Blocks.BLACK_CONCRETE);
            var section=SectionPos.of(at);var updates=new ArrayList<Map<BlockPos,BlockState>>();var lights=new ArrayList<Map<BlockPos,Boolean>>();
            check(!BuildingCacheServer.useOrOffer(actors.getFirst(),section,Map.of(at,Blocks.GLASS.defaultBlockState()),Map.of(at,true)),"tiny local edit keeps smaller native packet");
            check(((Map<?,?>)field(BuildingCacheServer.class,null,"encoding")).isEmpty(),"tiny edit must not enqueue background work");
            for(int i=0;i<9;i++){var cells=new LinkedHashMap<BlockPos,BlockState>();var mask=new LinkedHashMap<BlockPos,Boolean>();for(int j=0;j<64;j++){var cell=section.relativeToBlockPos((short)j);cells.put(cell,variants.get(i).defaultBlockState());mask.put(cell,true);}updates.add(cells);lights.add(mask);check(!BuildingCacheServer.useOrOffer(actors.get(i),section,updates.get(i),lights.get(i)),"cold cache keeps ordinary sync");}
            h.startSequence().thenWaitUntil(()->{try{for(int i=0;i<9;i++)if(offers(actors.get(i)).isEmpty())throw new GameTestAssertException("background encoder pending");}catch(GameTestAssertException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}).thenExecute(()->{try{
                for(int i=0;i<9;i++){
                    var p=actors.get(i);String hash=offers(p).keySet().iterator().next();receive(p,new BuildingCacheRequest(BuildingCacheRequest.NEED,id(p),0,hash,""));BuildingCacheServer.tick();
                    receive(p,new BuildingCacheRequest(BuildingCacheRequest.HAVE,id(p),0,hash,""));check(BuildingCacheServer.useOrOffer(p,section,updates.get(i),lights.get(i)),"warm section uses hash reference");
                }
                var first=actors.getFirst();String owner=BuildingSceneService.cacheOwners(first);check(!owner.isBlank()&&!BuildingSceneService.cacheOwnersObsolete(owner),"valid inactive states retained");check(BuildingSceneService.cacheOwnersObsolete(UUID.randomUUID()+"@1"),"removed owner can be cleaned");check(!BuildingSceneService.cacheOwnersObsolete("../../world"),"malformed cleanup never approved");
                String unknown="f".repeat(64);var s=session(first);int before=((Map<?,?>)field(s.getClass(),s,"outgoing")).size();receive(first,new BuildingCacheRequest(BuildingCacheRequest.NEED,id(first),0,unknown,""));check(((Map<?,?>)field(s.getClass(),s,"outgoing")).size()==before,"unoffered hash cannot fetch data");
                var uses=(BuildingUseHistory<?>)field(s.getClass(),s,"used");
                long usedSequence=((Map<?,Long>)field(s.getClass(),s,"latestUses")).values().iterator().next();
                receive(first,new BuildingCacheRequest(BuildingCacheRequest.FALLBACK,id(first),usedSequence,unknown,""));
                check(uses.get(usedSequence)!=null,"mismatched hash cannot consume a legitimate fallback token");
                var leases=new ArrayList<Runnable>();int maxPerPlayer=0;for(var p:actors){int admitted=0;for(int j=0;j<100;j++){var lease=BuildingCacheServer.admit(p,new BuildingCacheRequest(BuildingCacheRequest.READY,id(p),0,"",""));if(lease!=null){leases.add(lease);admitted++;}}maxPerPlayer=Math.max(maxPerPlayer,admitted);}
                check(leases.size()<=64&&maxPerPlayer<=4,"global/per-player pending work bounded under 10000 requests");leases.forEach(Runnable::run);leases.forEach(Runnable::run);
                // The completion lane is usable even after exhausting ordinary request tokens.
                var inFlight=(NavigableSet<Long>)field(s.getClass(),s,"bulkInFlight");inFlight.add(usedSequence);
                var awaiting=(NavigableSet<Long>)field(s.getClass(),s,"awaitingApply");awaiting.add(usedSequence);
                BuildingCacheServer.admission(first,new BuildingAdmissionPayload(UUID.randomUUID(),usedSequence));
                BuildingCacheServer.admission(first,new BuildingAdmissionPayload(id(first),Long.MAX_VALUE));
                BuildingCacheServer.tick();check(inFlight.contains(usedSequence),"foreign/unsent admission must not free credit");
                BuildingCacheServer.admission(first,new BuildingAdmissionPayload(id(first),usedSequence));
                BuildingCacheServer.tick();
                check(!inFlight.contains(usedSequence)&&awaiting.contains(usedSequence)&&uses.get(usedSequence)!=null,"intake releases transport only; outstanding repair is still addressable");
                inFlight.add(usedSequence);
                var mailbox=(BuildingProgressMailbox)field(s.getClass(),s,"progress");
                BuildingCacheServer.progress(first,new BuildingProgressPayload(UUID.randomUUID(),usedSequence));
                BuildingCacheServer.progress(first,new BuildingProgressPayload(id(first),Long.MAX_VALUE));
                check(mailbox.take()==0,"wrong identity and unsent progress rejected before game-thread work");
                for(int i=0;i<10000;i++)BuildingCacheServer.progress(first,new BuildingProgressPayload(id(first),usedSequence));
                check(inFlight.contains(usedSequence),"network receipt must not mutate game-thread sets");
                BuildingCacheServer.tick();check(!inFlight.contains(usedSequence),"one merged receipt releases credits despite exhausted control budget");
                check(!awaiting.contains(usedSequence),"only completed placement retires the outstanding repair hold");
                check(mailbox.take()==0,"no queued work remains after receipt consumption");
                BuildingCacheServer.progress(first,new BuildingProgressPayload(id(first),usedSequence));
                check(mailbox.take()==usedSequence,"lost-ACK retry can be acknowledged again");
                check(BuildingCacheServer.admit(first,new BuildingCacheRequest(BuildingCacheRequest.READY,UUID.randomUUID(),0,"",""))==null,"wrong session rejected before queue");
                var states=new String[4096];states[0]="minecraft:air";var packed=new BuildingCacheBlob(states,new BitSet()).encode();var payload=new BuildingCachePayload(BuildingCachePayload.DATA,id(first),"a".repeat(64),10,h.getLevel().dimension().location(),section.asLong(),BuildingCacheBlob.hash(packed),owner,packed);
                var bytes=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{BuildingCachePayload.CODEC.encode(bytes,payload);var copy=BuildingCachePayload.CODEC.decode(bytes);check(Arrays.equals(copy.data(),packed)&&copy.hash().equals(payload.hash())&&!bytes.isReadable(),"content and hash packet roundtrip");}finally{bytes.release();}
                RealityMod.LOGGER.info("BUILDING_CACHE_PROTOCOL_PASS nine independent warm references; 100 simulated sessions/10000 requests admitted={} per_player_max={}; unsolicited hash and wrong session rejected; cleanup owner checks; cold native fallback",leases.size(),maxPerPlayer);h.succeed();
            }catch(Throwable e){throw new RuntimeException(e);}finally{cleanup.run();}});
            h.runAtTickTime(1190,cleanup);
        }catch(Throwable e){cleanup.run();throw e;}
    }
}
