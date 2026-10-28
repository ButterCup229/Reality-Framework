package com.reality.neoforge.creator.building;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.editor.ExternalEditorService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Authenticated network request/reply path on a disposable server, never a play-client test. */
@GameTestHolder("reality_building_load_qa") @PrefixGameTestTemplate(false)
public final class BuildingLoadGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static String body(ExternalEditorReplyPayload reply){return new String(reply.body(),StandardCharsets.UTF_8);}

    @GameTest(template="empty",timeoutTicks=200)
    public static void storage_failure_reports_file_but_does_not_disable_authorized_coordinates(GameTestHelper h)throws Exception {
        var server=h.getLevel().getServer();var original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=original.resolve("building-load-qa-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var replies=new ArrayList<ExternalEditorReplyPayload>();
        actor.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),actor,net.minecraft.server.network.CommonListenerCookie.createInitial(actor.getGameProfile(),false)){
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet){capture(packet);}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){capture(packet);}
            private void capture(net.minecraft.network.protocol.Packet<?> packet){if(packet instanceof ClientboundCustomPayloadPacket custom&&custom.payload() instanceof ExternalEditorReplyPayload reply)replies.add(reply);}
        };
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);
        try {
            ExternalEditorService.start(server,isolated);
            var target=h.absolutePos(new BlockPos(2,1,2));h.getLevel().setBlockAndUpdate(target,Blocks.STONE.defaultBlockState());
            actor.setPos(target.getX()+.5,target.getY()+2,target.getZ()+.5);actor.setXRot(90);actor.setYRot(0);
            check(send(actor,replies,"read").success(),"OP reads normal store over the actual editor protocol");
            var locate=send(actor,replies,"locate");check(locate.success(),"OP can locate without a saved UI draft");
            var position=JsonParser.parseString(body(locate)).getAsJsonObject().getAsJsonObject("position");
            check(position.get("x").getAsInt()==target.getX()&&position.get("y").getAsInt()==target.getY()&&position.get("z").getAsInt()==target.getZ(),"locate returns the actual ray-hit block");
            var directory=isolated.resolve("building-scenes");Files.createDirectories(directory);
            String name=UUID.randomUUID()+".json";var file=directory.resolve(name);byte[] broken="{\"revision\":1,\"draft\":".getBytes(StandardCharsets.UTF_8);Files.write(file,broken);
            BuildingSceneService.start(server,isolated);
            var read=send(actor,replies,"read");check(!read.success()&&body(read).contains(name)&&body(read).contains("原文件保留"),"failed store returns actionable filename, not a success or empty list");
            locate=send(actor,replies,"locate");check(locate.success(),"storage failure does not disable coordinate lookup");
            actor.setPos(target.getX()+.5,h.getLevel().getMaxBuildHeight()+8,target.getZ()+.5);actor.setXRot(-90);locate=send(actor,replies,"locate");check(locate.success()&&body(locate).contains("脚下"),"miss still reports player's own position: "+body(locate));
            actor.admin=false;check(!send(actor,replies,"locate").success(),"OP revocation still blocks coordinates");check(!send(actor,replies,"read").success(),"OP revocation does not expose server path");actor.admin=true;
            check(Arrays.equals(broken,Files.readAllBytes(file)),"no repair deletes or rewrites the failed recording");
            BuildingSceneService.start(server,isolated.resolve("healthy"));check(send(actor,replies,"read").success(),"fresh server state clears previous failure");
            BuildingSceneService.stop();check(!send(actor,replies,"locate").success(),"stopped world cannot provide stale coordinates");
            RealityMod.LOGGER.info("BUILDING_LOAD_PROTOCOL_PASS OP read/locate, ray hit and miss, storage error details, unchanged original, permission revocation, lifecycle reset");h.succeed();
        } finally {unregister.run();ExternalEditorService.start(server,original);actor.discard();}
    }

    private static ExternalEditorReplyPayload send(ExternalEditorGameTests.Actor actor,List<ExternalEditorReplyPayload> replies,String operation){
        UUID id=UUID.randomUUID();var json=new JsonObject();json.addProperty("kind","building");json.addProperty("operation",operation);
        var payload=new ExternalEditorRequestPayload(id,ExternalEditorRequestPayload.Action.INSTANCE_CONTENT,0,0,1,json.toString().getBytes(StandardCharsets.UTF_8));
        var wire=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try{ExternalEditorRequestPayload.STREAM_CODEC.encode(wire,payload);payload=ExternalEditorRequestPayload.STREAM_CODEC.decode(wire);}finally{wire.release();}
        ExternalEditorService.handle(actor,payload);ExternalEditorReplyPayload found=null;
        for(var reply:replies)if(reply.id().equals(id))found=reply;replies.clear();check(found!=null,"server must acknowledge request");return found;
    }
}
