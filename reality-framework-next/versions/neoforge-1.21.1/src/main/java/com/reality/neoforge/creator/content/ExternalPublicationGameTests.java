package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.editor.ExternalEditorService;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.network.creator.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Publication is a catalog update, never an implicit request for another physical instance. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalPublicationGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"publishqa:own","domain":"item","initial":9},{"id":"publishqa:block","domain":"block","initial":7}],"canvas":{"boards":[{"id":"publishqa","name":"发布测试","values":{"publishqa:own":9},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"place","type":"function","ability":"place","enabled":true,"parentId":"root","routeChoice":"block","params":{}},
        {"id":"block","type":"object","kind":"block","values":{"publishqa:block":7},"props":{"appearance":"minecraft:chest"}},
        {"id":"inventory","type":"function","ability":"container","parentId":"block","enabled":true,"params":{"container":true},"slots":[{"slot":0,"item":"minecraft:diamond","count":4}]}],
        "edges":[{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},{"from":"block","to":"inventory","port":"next","mount":true}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject board(JsonObject document){return document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject node(JsonObject document,String id){for(var raw:board(document).getAsJsonArray("nodes")){var node=raw.getAsJsonObject();if(id.equals(node.get("id").getAsString()))return node;}throw new AssertionError(id);}
    private static List<Tag> inventory(ExternalEditorGameTests.Actor actor){
        var result=new ArrayList<Tag>();for(int i=0;i<actor.getInventory().getContainerSize();i++)result.add(actor.getInventory().getItem(i).saveOptional(actor.registryAccess()));
        result.add(actor.containerMenu.getCarried().saveOptional(actor.registryAccess()));return result;
    }
    private static final class Fixture implements AutoCloseable {
        final ExternalEditorGameTests.Actor actor;
        final Path data,isolated;
        final List<ExternalEditorReplyPayload> replies=new ArrayList<>();
        final Runnable unregister;
        Fixture(GameTestHelper h)throws Exception{
            var server=h.getLevel().getServer();data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();isolated=data.resolve("publish-qa-"+UUID.randomUUID());
            actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;
            // FakePlayer deliberately discards packets; capture the actual service replies while
            // retaining a real listener/connection for NeoForge's channel capability checks.
            actor.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),actor,net.minecraft.server.network.CommonListenerCookie.createInitial(actor.getGameProfile(),false)){
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet){capture(packet);}
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){capture(packet);}
                private void capture(net.minecraft.network.protocol.Packet<?> packet){if(packet instanceof ClientboundCustomPayloadPacket custom&&custom.payload() instanceof ExternalEditorReplyPayload reply)replies.add(reply);}
            };
            unregister=ExternalEditorGameTests.onlineForTest(server,actor);
            CreatorWorkbenchService.start(server,isolated);ExternalEditorService.start(server,isolated);
        }
        ExternalEditorReplyPayload request(ExternalEditorRequestPayload.Action action,long revision,UUID request,String board){
            var body=new JsonObject();body.addProperty("boardId",board);body.addProperty("requestId",request.toString());return send(action,revision,body);
        }
        ExternalEditorReplyPayload send(ExternalEditorRequestPayload.Action action,long revision,JsonObject body){
            UUID id=UUID.randomUUID();var payload=new ExternalEditorRequestPayload(id,action,revision,0,1,body.toString().getBytes(StandardCharsets.UTF_8));
            var wire=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try{ExternalEditorRequestPayload.STREAM_CODEC.encode(wire,payload);payload=ExternalEditorRequestPayload.STREAM_CODEC.decode(wire);}finally{wire.release();}
            check(payload.action()==action,"wire action is preserved");ExternalEditorService.handle(actor,payload);
            ExternalEditorReplyPayload found=null;for(var reply:replies)if(reply.id().equals(id))found=reply;replies.clear();
            check(found!=null,"server sends request reply");return found;
        }
        void save(JsonObject document,long previous){check(send(ExternalEditorRequestPayload.Action.SAVE_DRAFT,previous,document).success(),"draft saved");}
        @Override public void close(){unregister.run();ExternalEditorService.start(actor.getServer(),data);CreatorWorkbenchService.start(actor.getServer(),data);actor.discard();}
    }
    private static String message(ExternalEditorReplyPayload reply){return new String(reply.body(),StandardCharsets.UTF_8);}

    @GameTest(template="empty",batch="external_publish_protocol",timeoutTicks=100)
    public static void publication_full_inventory_revision_permissions_replay_and_action_identity(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=document();f.save(doc,0);for(int slot=0;slot<f.actor.getInventory().getContainerSize();slot++)f.actor.getInventory().setItem(slot,new ItemStack(Items.COBBLESTONE,64));
            f.actor.containerMenu.setCarried(new ItemStack(Items.DIAMOND,3));var before=inventory(f.actor);int selected=f.actor.getInventory().selected;
            UUID request=UUID.randomUUID();var result=f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,1,request,"publishqa");
            check(result.success(),"full inventory publication succeeds: "+message(result));check(before.equals(inventory(f.actor))&&selected==f.actor.getInventory().selected,"publication never mutates any slot or cursor or selected hotbar");
            var product=ExternalContentCompiler.compile(doc,"publishqa");var published=CreatorWorkbenchService.findItem(f.actor.getServer(),product.id()).orElseThrow();
            check(f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,1,request,"publishqa").success(),"same publication request safely replays");
            check(CreatorWorkbenchService.findItem(f.actor.getServer(),product.id()).orElseThrow()==published,"replay does not republish catalog");
            var wrongAction=f.request(ExternalEditorRequestPayload.Action.GIVE_CONTENT,1,request,"publishqa");check(!wrongAction.success()&&message(wrongAction).contains("其他内容或操作"),"request UUID cannot be reused between publication and give");
            check(!f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,1,request,"another-board").success(),"request UUID cannot be reused across boards");
            board(doc).addProperty("name","新名称");f.save(doc,1);
            check(!f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,1,UUID.randomUUID(),"publishqa").success(),"stale publication refused");
            f.actor.admin=false;check(!f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,2,UUID.randomUUID(),"publishqa").success(),"non-creator cannot publish");
            check(!f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,1,request,"publishqa").success(),"permission rechecked even for replay");f.actor.admin=true;
            check(CreatorWorkbenchService.findItem(f.actor.getServer(),product.id()).orElseThrow()==published&&before.equals(inventory(f.actor)),"failed requests preserve catalog and full inventory");
            var full=f.request(ExternalEditorRequestPayload.Action.GIVE_CONTENT,2,UUID.randomUUID(),"publishqa");check(!full.success()&&message(full).contains("背包已满"),"give still refuses a full inventory");
            check(CreatorWorkbenchService.findItem(f.actor.getServer(),product.id()).orElseThrow()==published,"failed full-inventory give does not update template");
            check(f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,2,UUID.randomUUID(),"publishqa").success(),"latest revision publication updates with full inventory");
            check(CreatorWorkbenchService.findItem(f.actor.getServer(),product.id()).orElseThrow().name().equals("新名称")&&before.equals(inventory(f.actor)),"full-inventory update changes definition only");
            f.actor.getInventory().clearContent();f.actor.containerMenu.setCarried(ItemStack.EMPTY);UUID give=UUID.randomUUID();check(f.request(ExternalEditorRequestPayload.Action.GIVE_CONTENT,2,give,"publishqa").success(),"give still creates physical item");
            var given=inventory(f.actor);check(f.request(ExternalEditorRequestPayload.Action.GIVE_CONTENT,2,give,"publishqa").success()&&given.equals(inventory(f.actor)),"give replay creates no duplicate");
            check(!f.request(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,2,give,"publishqa").success(),"give request cannot masquerade as publication");
            RealityMod.LOGGER.info("EXTERNAL_PUBLISH_PROTOCOL_PASS full inventory, no slot mutations, distinct action, permissions, revision, replay, stable template, GIVE compatibility");h.succeed();
        }
    }

    @GameTest(template="empty",batch="external_publish_instances",timeoutTicks=100)
    public static void published_update_preserves_live_item_block_and_inventory_and_rejects_removed_flow(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=document();ExternalContentDelivery.give(f.actor,doc,"publishqa");f.actor.setGameMode(GameType.CREATIVE);var stack=f.actor.getMainHandItem();
            var bridge=RealityMod.getInstance().getHolderBridge();bridge.ofItemStack(stack).set(VariableId.parse("publishqa:own"),3);
            var base=h.absolutePos(new BlockPos(1,1,1));h.getLevel().setBlockAndUpdate(base,Blocks.STONE.defaultBlockState());f.actor.setPos(base.getX()+2,base.getY()+1,base.getZ()+2);
            var hit=new BlockHitResult(Vec3.atCenterOf(base),Direction.UP,base,false);check(stack.useOn(new UseOnContext(f.actor,InteractionHand.MAIN_HAND,hit)).consumesAction(),"actual placement succeeds");
            var block=(BlueprintBlockEntity)h.getLevel().getBlockEntity(base.above());check(block!=null,"placed instance exists");block.setVariable(VariableId.parse("publishqa:block"),2);
            var old=BlueprintItem.definition(stack,h.getLevel()).orElseThrow();var flow=block.definition().orElseThrow();
            var location=new com.reality.core.container.ContainerLocation(h.getLevel().dimension().location().toString(),block.getBlockPos().getX(),block.getBlockPos().getY(),block.getBlockPos().getZ());
            var container=BlueprintContainers.selected(block,f.actor);check(container!=null,"container ability available");var store=BlueprintContainers.store(f.actor.getServer());
            var contents=store.open(block.containerInstance(),location,container.branch(),f.actor.getUUID(),container::contents);
            store.update(block.containerInstance(),location,contents,List.of(new com.reality.core.container.ContainerItem(0,"minecraft:emerald",11,null)));
            var inventoryBefore=store.find(block.containerInstance()).orElseThrow();var blockBefore=block.saveWithFullMetadata(h.getLevel().registryAccess());var handBefore=stack.save(f.actor.registryAccess());
            node(doc,"root").getAsJsonObject("props").addProperty("appearance","minecraft:bread");node(doc,"block").getAsJsonObject("props").addProperty("appearance","minecraft:barrel");
            board(doc).getAsJsonObject("values").addProperty("publishqa:own",99);node(doc,"block").getAsJsonObject("values").addProperty("publishqa:block",99);node(doc,"inventory").getAsJsonArray("slots").get(0).getAsJsonObject().addProperty("count",32);
            ExternalContentDelivery.publish(f.actor,doc,"publishqa");var updated=BlueprintItem.definition(stack,h.getLevel()).orElseThrow();
            check(updated.id().equals(old.id())&&updated.canvas().nodes().stream().map(n->n.id()).toList().equals(old.canvas().nodes().stream().map(n->n.id()).toList()),"board and card identities remain stable");
            check(block.definition().orElseThrow().id().equals(flow.id()),"placement flow identity unchanged");
            check(updated.resolve(new BlueprintContext(stack,h.getLevel(),f.actor)).appearance().equals("minecraft:bread")&&block.resolve(f.actor).appearance().equals("minecraft:barrel"),"old held and placed objects use new definitions");
            check(handBefore.equals(stack.save(f.actor.registryAccess()))&&blockBefore.equals(block.saveWithFullMetadata(h.getLevel().registryAccess())),"publication does not rewrite instance NBT or reset values");
            check(store.find(block.containerInstance()).orElseThrow().equals(inventoryBefore),"existing branch inventory is not reseeded by changed template loot");
            var renamed=doc.deepCopy();node(renamed,"block").addProperty("id","replacement-block");node(renamed,"place").addProperty("routeChoice","replacement-block");node(renamed,"inventory").addProperty("parentId","replacement-block");
            for(var raw:board(renamed).getAsJsonArray("edges")){var edge=raw.getAsJsonObject();if(edge.get("from").getAsString().equals("block"))edge.addProperty("from","replacement-block");if(edge.get("to").getAsString().equals("block"))edge.addProperty("to","replacement-block");}
            rejectFlow(()->ExternalContentDelivery.publish(f.actor,renamed,"publishqa"));
            var removed=doc.deepCopy();var nodes=new JsonArray();nodes.add(node(removed,"root"));board(removed).add("nodes",nodes);board(removed).add("edges",new JsonArray());
            rejectFlow(()->ExternalContentDelivery.publish(f.actor,removed,"publishqa"));
            rejectFlow(()->ExternalContentDelivery.give(f.actor,renamed,"publishqa"));
            check(CreatorWorkbenchService.findItem(f.actor.getServer(),old.id()).orElseThrow()==updated,"removed or renamed placement entry leaves previous template intact");
            check(block.resolve(f.actor).appearance().equals("minecraft:barrel")&&blockBefore.equals(block.saveWithFullMetadata(h.getLevel().registryAccess()))&&store.find(block.containerInstance()).orElseThrow().equals(inventoryBefore),"rejected publication preserves placed object data and stored inventories");
            CreatorWorkbenchService.start(f.actor.getServer(),f.isolated);check(block.resolve(f.actor).appearance().equals("minecraft:barrel"),"updated stable flow survives catalog reload");
            RealityMod.LOGGER.info("EXTERNAL_PUBLISH_INSTANCE_PASS latest definition lookup, stable identities, physical values and inventory preservation, flow deletion/replacement refused, reload");h.succeed();
        }
    }
    private static void rejectFlow(Runnable action){try{action.run();throw new AssertionError("removed published flow accepted");}catch(IllegalArgumentException expected){check(expected.getMessage().contains("旧方块可能仍引用"),"clear conservative flow diagnostic: "+expected.getMessage());}}
}
