package com.reality.neoforge.creator.content;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.editor.ExternalEditorService;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.entity.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_application_qa") @PrefixGameTestTemplate(false)
public final class ContentApplicationGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="application_protocol",timeoutTicks=100)
    public static void stopped_draft_can_apply_reload_and_reapply_without_implicit_activation(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=root.resolve("application-protocol-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;
        var replies=new ArrayList<com.reality.neoforge.network.creator.ExternalEditorReplyPayload>();
        actor.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),actor,net.minecraft.server.network.CommonListenerCookie.createInitial(actor.getGameProfile(),false)){
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet){capture(packet);}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){capture(packet);}
            private void capture(net.minecraft.network.protocol.Packet<?> packet){if(packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket custom&&custom.payload() instanceof com.reality.neoforge.network.creator.ExternalEditorReplyPayload reply)replies.add(reply);}
        };
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);
        try{
            CreatorWorkbenchService.start(server,isolated);ExternalEditorService.start(server,isolated);
            String board=UUID.randomUUID().toString();var id=CreatorWorkbenchService.contentId(board);
            var doc=com.google.gson.JsonParser.parseString("""
                {"privateContent":{"studio":{"version":4,"variables":[],"canvas":{"schemaVersion":1,"boards":[{"id":"BOARD","name":"停用草稿","enabled":false,"nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
                {"id":"eat","type":"function","ability":"eat","enabled":true,"parentId":"root","params":{"food":3}}],
                "edges":[{"from":"root","to":"eat","port":"next","mount":true}]}]}}}}
                """.replace("BOARD",board)).getAsJsonObject();
            var authored=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            var save=applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.SAVE_DRAFT,0,doc);check(save.success(),replyText(save));
            var applied=applicationOperation(actor,replies,board,1,"apply");check(applied.success(),"stopped draft applies: "+replyText(applied));
            check(CreatorWorkbenchService.contentApplied(board)&&!CreatorWorkbenchService.contentActive(server,id),"first application is installed but off");
            var item=CreatorWorkbenchService.storedItem(board).orElseThrow();check(item.capabilities().food()!=null,"stopped draft still compiles its enabled ability");
            check(actor.getInventory().isEmpty(),"applying does not create items");
            applicationToggle(actor,replies,id,true);check(CreatorWorkbenchService.contentActive(server,id),"applied content can hot start");
            authored.addProperty("name","更新后的草稿");save=applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.SAVE_DRAFT,1,doc);check(save.success(),replyText(save));
            check(applicationOperation(actor,replies,board,2,"reload").success(),"stopped draft reloads while live content is on");
            check(CreatorWorkbenchService.contentActive(server,id)&&CreatorWorkbenchService.storedItem(board).orElseThrow().name().equals("更新后的草稿"),"reload changes definition and keeps live on state");
            applicationToggle(actor,replies,id,false);check(!CreatorWorkbenchService.contentActive(server,id),"hot stop works");
            check(applicationOperation(actor,replies,board,2,"reload").success()&&!CreatorWorkbenchService.contentActive(server,id),"reload preserves live off state");
            var lastGood=CreatorWorkbenchService.storedItem(board).orElseThrow();
            var props=authored.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props");props.addProperty("appearance","minecraft:missing_application_qa");
            save=applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.SAVE_DRAFT,2,doc);check(save.success(),replyText(save));
            check(!applicationOperation(actor,replies,board,3,"reload").success(),"invalid stopped draft still fails validation");
            check(CreatorWorkbenchService.storedItem(board).orElseThrow().equals(lastGood)&&!CreatorWorkbenchService.contentActive(server,id),"failed reload preserves definition and off state");
            check(applicationOperation(actor,replies,board,3,"withdraw").success()&&!CreatorWorkbenchService.contentApplied(board),"withdraw uninstalls content");
            var toggle=new com.google.gson.JsonObject();toggle.addProperty("id","content:"+id);toggle.addProperty("enabled",true);
            check(!applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.SET_RULE_ENABLED,CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong(),toggle).success(),"withdrawn content cannot hot start before application");
            check(!applicationOperation(actor,replies,board,3,"reload").success(),"reload still requires application");
            props.addProperty("appearance","minecraft:apple");save=applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.SAVE_DRAFT,3,doc);check(save.success(),replyText(save));
            check(applicationOperation(actor,replies,board,4,"apply").success()&&CreatorWorkbenchService.contentApplied(board)&&!CreatorWorkbenchService.contentActive(server,id),"withdrawn stopped draft can be reapplied and stays off");
            var read=applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.READ_DRAFT,0,null);check(read.success(),replyText(read));
            var state=com.google.gson.JsonParser.parseString(replyText(read)).getAsJsonObject().getAsJsonObject("state");
            check(!state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().get("enabled").getAsBoolean(),"application never rewrites draft enabled state");
            RealityMod.LOGGER.info("CONTENT_STOPPED_DRAFT_APPLICATION_PASS wire requests: stopped apply, hot start/stop, reload preserves state, invalid reload preserves definition, withdraw/reapply, draft unchanged");h.succeed();
        }finally{unregister.run();actor.discard();ExternalEditorService.start(server,root);CreatorWorkbenchService.start(server,root);}
    }
    private static String replyText(com.reality.neoforge.network.creator.ExternalEditorReplyPayload reply){return new String(reply.body(),java.nio.charset.StandardCharsets.UTF_8);}
    private static com.reality.neoforge.network.creator.ExternalEditorReplyPayload applicationOperation(ExternalEditorGameTests.Actor actor,List<com.reality.neoforge.network.creator.ExternalEditorReplyPayload> replies,String board,long revision,String operation){
        var body=new com.google.gson.JsonObject();body.addProperty("boardId",board);body.addProperty("requestId",UUID.randomUUID().toString());body.addProperty("operation",operation);
        return applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.PUBLISH_CONTENT,revision,body);
    }
    private static void applicationToggle(ExternalEditorGameTests.Actor actor,List<com.reality.neoforge.network.creator.ExternalEditorReplyPayload> replies,UUID id,boolean enabled){
        var body=new com.google.gson.JsonObject();body.addProperty("id","content:"+id);body.addProperty("enabled",enabled);
        var result=applicationRequest(actor,replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action.SET_RULE_ENABLED,CreatorWorkbenchService.ruleStatus(actor.getServer()).get("revision").getAsLong(),body);check(result.success(),replyText(result));
    }
    private static com.reality.neoforge.network.creator.ExternalEditorReplyPayload applicationRequest(ExternalEditorGameTests.Actor actor,List<com.reality.neoforge.network.creator.ExternalEditorReplyPayload> replies,com.reality.neoforge.network.creator.ExternalEditorRequestPayload.Action action,long revision,com.google.gson.JsonObject body){
        var id=UUID.randomUUID();var payload=new com.reality.neoforge.network.creator.ExternalEditorRequestPayload(id,action,revision,0,1,body==null?new byte[0]:body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var wire=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try{com.reality.neoforge.network.creator.ExternalEditorRequestPayload.STREAM_CODEC.encode(wire,payload);payload=com.reality.neoforge.network.creator.ExternalEditorRequestPayload.STREAM_CODEC.decode(wire);}finally{wire.release();}
        ExternalEditorService.handle(actor,payload);var result=replies.stream().filter(r->r.id().equals(id)).findFirst().orElseThrow(()->new AssertionError("missing application reply"));replies.clear();return result;
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void withdrawing_objects_keeps_physical_identity_data_and_private_snapshots(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("application-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var unregister=ExternalEditorGameTests.onlineForTest(server,actor);var pig=EntityType.PIG.create(level);
        String board=UUID.randomUUID().toString(),entityBoard=UUID.randomUUID().toString();
        try{
            CreatorWorkbenchService.start(server,isolated);
            var food=new ItemBlueprint.Food(3,1f,32,false,false);var item=new ItemBlueprint(CreatorWorkbenchService.contentId(board),"应用物品","minecraft:apple","",new ItemBlueprint.Capabilities(food));CreatorWorkbenchService.publishExternalItem(actor,item);
            var stack=BlueprintItem.create(item);CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{t.putDouble("saved-value",37);t.putUUID("reality:holder_id",UUID.fromString("10000000-0000-0000-0000-000000000001"));});
            var ref=BlueprintItemOverrides.save(server,item);BlueprintItemOverrides.applyReference(stack,ref,item);var before=stack.copy();
            CreatorWorkbenchService.appliedContent(actor,board,"item",item.name());check(BlueprintItem.definition(stack,level).isEmpty(),"first application defaults off");
            CreatorWorkbenchService.setRuleEnabled(server,"content:"+item.id(),true,-1);check(BlueprintItem.definition(stack,level).orElseThrow().capabilities().food()!=null,"hot start restores effective private definition");
            var firstSource=CreatorWorkbenchService.contentSource(item.id());actor.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE,1200));
            com.reality.neoforge.holder.NativeRuleStatuses.add(actor,new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST,1200),actor,firstSource);
            CreatorWorkbenchService.withdrawContent(actor,board);check(BlueprintItem.definition(stack,level).isEmpty(),"withdraw cannot be bypassed by a per-piece snapshot");check(net.minecraft.world.item.ItemStack.isSameItemSameComponents(before,stack),"withdraw preserves complete stack components and identity");check(BlueprintItemOverrides.snapshots().containsKey(ref),"immutable configuration is retained for reapplication");
            check(!actor.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&actor.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE),"withdraw clears only this template's native effects");
            CreatorWorkbenchService.start(server,isolated);check(BlueprintItem.definition(stack,level).isEmpty(),"withdrawal persists after service restart");
            CreatorWorkbenchService.appliedContent(actor,board,"item",item.name());CreatorWorkbenchService.setRuleEnabled(server,"content:"+item.id(),true,-1);check(BlueprintItem.definition(stack,level).isPresent(),"reapply restores the same instance without regeneration");
            check(!ExternalRuleService.statusSourceActive(firstSource),"reapply cannot revive an old generation's effects or asynchronous work");
            var node=UUID.randomUUID();var entity=new EntityBlueprint(CreatorWorkbenchService.contentId(entityBoard),"应用生物","minecraft:pig",new CanvasItemProgram(List.of(new CanvasItemProgram.Node(node,"外观","minecraft:pig",null,true,List.of(),0,List.of()))),Map.of(node,EntityBlueprint.Properties.defaults()),Map.of());
            CreatorWorkbenchService.publishExternalEntity(actor,entity,List.of());pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,entity.id());pig.getPersistentData().putDouble("saved-value",19);var identity=pig.getUUID();pig.setHealth(7);
            CreatorWorkbenchService.appliedContent(actor,entityBoard,"entity",entity.name());CreatorWorkbenchService.setRuleEnabled(server,"content:"+entity.id(),true,-1);check(BlueprintEntityRuntime.definition(pig)!=null,"entity application active");CreatorWorkbenchService.withdrawContent(actor,entityBoard);
            check(BlueprintEntityRuntime.definition(pig)==null&&!pig.isRemoved()&&pig.getUUID().equals(identity)&&pig.getHealth()==7&&pig.getPersistentData().getDouble("saved-value")==19,"entity withdrawal unloads view without deleting body, identity, health or values");
            RealityMod.LOGGER.info("CONTENT_APPLICATION_PASS hot start/stop, withdrawal, restart, private item snapshot gate, unchanged stack and entity identity/data");h.succeed();
        }finally{pig.discard();unregister.run();actor.discard();CreatorWorkbenchService.start(server,root);}
    }
}
