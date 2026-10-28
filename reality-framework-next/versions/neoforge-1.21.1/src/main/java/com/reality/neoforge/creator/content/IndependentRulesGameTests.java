package com.reality.neoforge.creator.content;

import com.reality.common.creator.authoring.ExternalBoardComponents;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.editor.ExternalEditorService;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Isolated real server service, wire requests and an actual blueprint item. */
@GameTestHolder("reality_independent_rules_qa") @PrefixGameTestTemplate(false)
public final class IndependentRulesGameTests {
    private static final String BOARD="42f1384f-c085-448f-9000-000000000001";
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"version":4,"variables":[{"id":"independentqa:player","domain":"world","initial":0},{"id":"independentqa:item","domain":"world","initial":0}],"canvas":{"schemaVersion":1,"boards":[{
      "id":"42f1384f-c085-448f-9000-000000000001","primaryEntryId":"p","name":"独立规则","enabled":false,"values":{},"nodes":[
      {"id":"p","type":"object","kind":"player","name":"玩家","props":{}},
      {"id":"jump","type":"trigger","event":"jump"},{"id":"p-out","type":"effect","effect":"add","target":"world","ref":"independentqa:player","value":1},
      {"id":"i","type":"object","kind":"item","name":"物品","props":{"appearance":"minecraft:stick"}},
      {"id":"use","type":"function","ability":"use","parentId":"i","enabled":true,"params":{}},
      {"id":"i-out","type":"effect","effect":"add","target":"world","ref":"independentqa:item","value":2}],
      "edges":[{"from":"p","to":"jump","port":"next"},{"from":"jump","to":"p-out","port":"next"},{"from":"i","to":"use","port":"next","mount":true},{"from":"use","to":"i-out","port":"next"}]}]}}}}
      """).getAsJsonObject();}
    private static final class Fixture implements AutoCloseable {
        final ExternalEditorGameTests.Actor actor;final java.nio.file.Path original;final Runnable unregister;
        final List<ExternalEditorReplyPayload> replies=new ArrayList<>();long revision=0;boolean closed;
        Fixture(GameTestHelper h)throws Exception{
            var server=h.getLevel().getServer();original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
            actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;
            actor.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),actor,net.minecraft.server.network.CommonListenerCookie.createInitial(actor.getGameProfile(),false)){
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet){capture(packet);}
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){capture(packet);}
                private void capture(net.minecraft.network.protocol.Packet<?> packet){if(packet instanceof ClientboundCustomPayloadPacket custom&&custom.payload() instanceof ExternalEditorReplyPayload reply)replies.add(reply);}
            };
            unregister=ExternalEditorGameTests.onlineForTest(server,actor);var isolated=original.resolve("independent-rules-"+UUID.randomUUID());
            CreatorWorkbenchService.start(server,isolated);ExternalEditorService.start(server,isolated);RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        }
        ExternalEditorReplyPayload send(ExternalEditorRequestPayload.Action action,JsonObject body){
            UUID id=UUID.randomUUID();var payload=new ExternalEditorRequestPayload(id,action,revision,0,1,body.toString().getBytes(StandardCharsets.UTF_8));var wire=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try{ExternalEditorRequestPayload.STREAM_CODEC.encode(wire,payload);payload=ExternalEditorRequestPayload.STREAM_CODEC.decode(wire);}finally{wire.release();}
            ExternalEditorService.handle(actor,payload);var result=replies.stream().filter(r->r.id().equals(id)).findFirst().orElseThrow();replies.clear();return result;
        }
        JsonObject ok(ExternalEditorRequestPayload.Action action,JsonObject body){var result=send(action,body);String message=new String(result.body(),StandardCharsets.UTF_8);check(result.success(),message);return JsonParser.parseString(message).getAsJsonObject();}
        void save(JsonObject d){ok(ExternalEditorRequestPayload.Action.SAVE_DRAFT,d);revision++;}
        JsonObject request(String entry,String operation,UUID request){var b=new JsonObject();b.addProperty("boardId",BOARD);b.addProperty("entryId",entry);b.addProperty("requestId",request.toString());b.addProperty("operation",operation);return b;}
        JsonObject action(String entry,String op){return ok(op.equals("give")?ExternalEditorRequestPayload.Action.GIVE_CONTENT:ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,request(entry,op,UUID.randomUUID()));}
        void enabled(String id,boolean enabled){try{CreatorWorkbenchService.setRuleEnabled(actor.getServer(),id,enabled,-1);}catch(Exception e){throw new RuntimeException(e);}}
        @Override public void close(){if(closed)return;closed=true;unregister.run();ExternalEditorService.start(actor.getServer(),original);CreatorWorkbenchService.start(actor.getServer(),original);actor.discard();}
    }
    @GameTest(template="empty",batch="independent_rules",timeoutTicks=100)
    public static void mixed_rules_apply_toggle_reload_give_and_withdraw_independently(GameTestHelper h)throws Exception{
        var f=new Fixture(h);try{
            var doc=document();f.save(doc);var p=f.action("p","apply");var i=f.action("i","apply");
            String pid="external:"+p.get("id").getAsString(),iid="content:"+i.get("id").getAsString();check(!pid.substring(9).equals(iid.substring(8)),"independent IDs");
            var rows=f.ok(ExternalEditorRequestPayload.Action.LIST_RULES,new JsonObject()).getAsJsonArray("rules");check(rows.size()==2,"two applied components");for(var r:rows){check(r.getAsJsonObject().get("boardId").getAsString().equals(BOARD),"authored board retained");check(r.getAsJsonObject().has("entryId"),"entry mapping");}
            f.enabled(pid,true);f.enabled(iid,true);var world=RealityMod.getInstance().getHolderBridge().ofLevel(h.getLevel());var pv=VariableId.parse("independentqa:player");var iv=VariableId.parse("independentqa:item");world.set(pv,0);world.set(iv,0);
            var give=f.request("i","give",UUID.randomUUID());f.ok(ExternalEditorRequestPayload.Action.GIVE_CONTENT,give);var stack=f.actor.getMainHandItem();var before=stack.save(f.actor.registryAccess());
            f.ok(ExternalEditorRequestPayload.Action.GIVE_CONTENT,give);check(stack.getCount()==1,"replayed request gives no duplicate");
            var wrongEntry=give.deepCopy();wrongEntry.addProperty("entryId","p");check(!f.send(ExternalEditorRequestPayload.Action.GIVE_CONTENT,wrongEntry).success(),"request identity cannot cross component boundary");
            ExternalRuleService.nativePlayerEvent(EventType.ON_JUMP,f.actor,"first");stack.use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);check(world.get(pv)==1&&world.get(iv)==2,"both independent paths execute");
            f.enabled(pid,false);ExternalRuleService.nativePlayerEvent(EventType.ON_JUMP,f.actor,"disabled");check(world.get(pv)==1,"only player rule stopped");
            var changed=doc.deepCopy();changed.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(5).getAsJsonObject().addProperty("value",7);f.save(changed);f.action("i","reload");
            check(before.equals(stack.save(f.actor.registryAccess())),"reload preserves physical item data");
            h.runAfterDelay(3,()->{try{
                stack.use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);check(world.get(iv)==9,"same item uses reloaded component");check(world.get(pv)==1,"other rule still stopped");
                f.action("p","withdraw");check(!ExternalRuleService.applied(BOARD),"player application removed");
                var selected=ExternalBoardComponents.select(changed,BOARD,"i");check(CreatorWorkbenchService.contentApplied(selected.boardId()),"item remains applied");
                var bad=f.request("i","reload",UUID.randomUUID());bad.addProperty("entryId","missing");check(!f.send(ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,bad).success(),"invalid entry refused");
                check(CreatorWorkbenchService.contentApplied(selected.boardId()),"failed publish preserves item");
                f.actor.admin=false;check(!f.send(ExternalEditorRequestPayload.Action.GIVE_CONTENT,f.request("i","give",UUID.randomUUID())).success(),"permissions retained");f.actor.admin=true;
                f.action("i","withdraw");check(!CreatorWorkbenchService.contentApplied(selected.boardId()),"item ability removed");check(!stack.isEmpty()&&before.equals(stack.save(f.actor.registryAccess())),"withdraw keeps physical data");
                RealityMod.LOGGER.info("INDEPENDENT_RULES_NATIVE_PASS mixed roots, wire selection, simultaneous events, separate hot switch/reload/withdraw, item retention, invalid entry and permissions");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
}
