package com.reality.neoforge.creator.editor;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.common.creator.editor.EditorDocumentFormat;
import com.reality.common.creator.editor.EditorTransfer;
import com.reality.common.creator.editor.ExternalEditorDraftStore;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalGroundGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.mojang.authlib.GameProfile;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.ExternalEditorRequestPayload;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalEditorGameTests {
    public static final class Actor extends FakePlayer {
        public boolean admin;
        public boolean damageable;
        public boolean playerCombat;
        public float attackScale=1;
        public Actor(net.minecraft.server.level.ServerLevel level){super(level,new GameProfile(UUID.randomUUID(),"EditorTest"));}
        @Override public boolean hasPermissions(int level){return admin||level<=0;}
        @Override public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source){return damageable?getAbilities().invulnerable:super.isInvulnerableTo(source);}
        // FakePlayer unconditionally refuses PvP. Opt in only for native player-damage
        // fixtures, retaining the actual server PvP and team friendly-fire checks.
        @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player player){return playerCombat?getServer().isPvpAllowed()&&(getTeam()==null||!getTeam().isAlliedTo(player.getTeam())||getTeam().isAllowFriendlyFire()):super.canHarmPlayer(player);}
        @Override public float getAttackStrengthScale(float partialTick){return attackScale;}
        public void stepUse(){if(isUsingItem())updateUsingItem(getUseItem());}
        public void finishUse(){completeUsingItem();}
        public void stepNativeEffects(){tickEffects();}
    }
    @GameTest(template="empty",batch="external_deferred_range",timeoutTicks=120)
    public static void delay_cancel_continue_unavailable_item_and_destroyed_drop(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("delay-range-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;var unregister=onlineForTest(server,actor);CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        Runnable cleanup=()->{unregister.run();CreatorWorkbenchService.start(server,data);actor.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"delayrange:w","name":"世界","domain":"world","initial":0},{"id":"delayrange:i","name":"自身","domain":"item","initial":10}],"canvas":{"boards":[{"id":"delayed-range","name":"延迟范围","values":{"delayrange:i":10},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
        {"id":"trigger","type":"trigger","event":"use_air","mounts":{"range":{"enabled":true,"mode":"inside","region":{"subject":"actor","shape":"sphere","origin":"fixed","dimension":"minecraft:overworld","centerX":300,"centerY":80,"centerZ":300,"radius":2}},"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":6,"exit":"cancel"}}},
        {"id":"w","type":"effect","effect":"add","target":"world","ref":"delayrange:w","value":1},{"id":"i","type":"effect","effect":"add","target":"self","ref":"delayrange:i","value":1}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"w","port":"next"},{"from":"trigger","to":"i","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"delayed-range");var stack=actor.getMainHandItem();var w=com.reality.core.id.VariableId.parse("delayrange:w");var i=com.reality.core.id.VariableId.parse("delayrange:i");var bridge=mod.getHolderBridge();bridge.ofLevel(level).set(w,0);actor.setPos(300,80,300);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,com.reality.core.event.EventType.ON_USE_AIR,"range-start");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,com.reality.core.event.EventType.ON_USE_AIR,"range-repeat");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==1,"pending wait does not queue repeated use");actor.setPos(310,80,300);
            h.runAfterDelay(3,()->{try{
                check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty()&&bridge.ofLevel(level).get(w)==0,"leaving range cancels before deadline");
                var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("exit","continue");
                var product=com.reality.common.creator.authoring.ExternalContentCompiler.compile(doc,"delayed-range");CreatorWorkbenchService.publishExternalItem(actor,product.item(),product.definitions());actor.setPos(300,80,300);
                com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,com.reality.core.event.EventType.ON_USE_AIR,"range-continue");actor.setPos(310,80,300);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(12,()->{try{
                check(bridge.ofLevel(level).get(w)==1&&bridge.ofItemStack(stack).get(i)==11,"continue uses original accepted range gate");actor.setPos(300,80,300);
                com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,com.reality.core.event.EventType.ON_USE_AIR,"range-unavailable");actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(23,()->{try{
                check(bridge.ofLevel(level).get(w)==1&&com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==1,"unavailable is not treated as destroyed or redirected");actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(44,()->{try{
                check(bridge.ofLevel(level).get(w)==2&&bridge.ofItemStack(stack).get(i)==12,"restoring exact item resumes once");
                com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,com.reality.core.event.EventType.ON_USE_AIR,"range-destroyed");actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
                var ground=new net.minecraft.world.entity.item.ItemEntity(level,300,80,300,stack);check(level.addFreshEntity(ground),"ground item added");ground.hurt(level.damageSources().lava(),100);check(ground.isRemoved(),"ground item truly destroyed");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().getFirst().destroyed(),"damage destruction captured before section unload callback");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(55,()->{try{
                check(bridge.ofLevel(level).get(w)==3&&bridge.ofItemStack(stack).get(i)==12,"destroyed dropped item skips self but world runs: world="+bridge.ofLevel(level).get(w)+", self="+bridge.ofItemStack(stack).get(i)+", queue="+com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows());check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"all completed/cancelled waits removed");h.succeed();RealityMod.LOGGER.info("EXTERNAL_DEFERRED_RANGE_PASS cancel/continue, repeat suppression, unavailable wait, exact item return and real dropped-item destruction");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void draft_permissions_chunks_conflicts_and_reload(GameTestHelper h) throws Exception {
        var level=h.getLevel();var server=level.getServer();
        var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=data.resolve("external-editor-test-"+UUID.randomUUID());
        var actor=new Actor(level);
        byte[] body=("{\"privateContent\":{\"studio\":{\"version\":4,\"canvas\":{\"schemaVersion\":1,\"boards\":[]},\"name\":\""+"中文草稿".repeat(6000)+"\"}}}").getBytes(StandardCharsets.UTF_8);
        var parts=EditorTransfer.split(body);
        ExternalEditorService.start(server,isolated);
        try {
            send(actor,parts,0);check(!Files.exists(isolated.resolve(EditorDocumentFormat.FILE_NAME)),"non-OP must not write");
            actor.admin=true;send(actor,parts,0);
            check(new ExternalEditorDraftStore(isolated).snapshot().revision()==1,"multi-packet save reaches disk");
            send(actor,parts,0);check(new ExternalEditorDraftStore(isolated).snapshot().revision()==1,"stale revision cannot overwrite");
            UUID id=UUID.randomUUID();ExternalEditorService.handle(actor,new ExternalEditorRequestPayload(id,ExternalEditorRequestPayload.Action.SAVE_DRAFT,1,0,parts.size(),parts.getFirst()));
            actor.admin=false;
            for(int i=1;i<parts.size();i++)ExternalEditorService.handle(actor,new ExternalEditorRequestPayload(id,ExternalEditorRequestPayload.Action.SAVE_DRAFT,1,i,parts.size(),parts.get(i)));
            check(new ExternalEditorDraftStore(isolated).snapshot().revision()==1,"revocation during upload cancels save");
            ExternalEditorService.stop();ExternalEditorService.start(server,isolated);actor.admin=true;send(actor,parts,1);
            check(new ExternalEditorDraftStore(isolated).snapshot().revision()==2,"restart preserves revision and accepts next save");
            RealityMod.LOGGER.info("EXTERNAL_EDITOR_INTEGRATION_PASS: permissions, chunked Unicode, revision conflict, revocation, reload");
            h.succeed();
        } finally {ExternalEditorService.start(server,data);actor.discard();}
    }
    private static void send(Actor actor,List<byte[]> parts,long revision){UUID id=UUID.randomUUID();for(int i=0;i<parts.size();i++)ExternalEditorService.handle(actor,new ExternalEditorRequestPayload(id,ExternalEditorRequestPayload.Action.SAVE_DRAFT,revision,i,parts.size(),parts.get(i)));}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    /** Disposable GameTest server only: FakePlayer normally is absent from online lookup. */
    @SuppressWarnings("unchecked")
    public static Runnable onlineForTest(net.minecraft.server.MinecraftServer server,net.minecraft.server.level.ServerPlayer... actors)throws Exception{
        var listField=net.minecraft.server.players.PlayerList.class.getDeclaredField("players");listField.setAccessible(true);
        var mapField=net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");mapField.setAccessible(true);
        var list=(List<net.minecraft.server.level.ServerPlayer>)listField.get(server.getPlayerList());var map=(Map<UUID,net.minecraft.server.level.ServerPlayer>)mapField.get(server.getPlayerList());
        var channelField=net.minecraft.network.Connection.class.getDeclaredField("channel");channelField.setAccessible(true);var channels=new ArrayList<io.netty.channel.embedded.EmbeddedChannel>();
        for(var actor:actors){var channel=new io.netty.channel.embedded.EmbeddedChannel();channelField.set(actor.connection.getConnection(),channel);channels.add(channel);list.add(actor);map.put(actor.getUUID(),actor);}return ()->{for(var actor:actors){list.remove(actor);map.remove(actor.getUUID(),actor);}channels.forEach(io.netty.channel.embedded.EmbeddedChannel::finishAndReleaseAll);};
    }
    @GameTest(template="empty",batch="external_deferred_offline",timeoutTicks=100)
    public static void delayed_offline_actor_and_ambiguous_identity_pause_without_retargeting(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new Actor(level);a.admin=true;var b=new Actor(level);var offline=new Runnable[]{onlineForTest(server,a)};var unregisterB=onlineForTest(server,b);
        CreatorWorkbenchService.start(server,data.resolve("delay-offline-"+UUID.randomUUID()));
        var service=mod.getPlayerStateManager().getPlayerStateService();service.getOrCreate(a.getUUID());service.getOrCreate(b.getUUID());
        Runnable cleanup=()->{offline[0].run();unregisterB.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"delayoffline:p","name":"玩家","domain":"player","initial":0},{"id":"delayoffline:i","name":"物品","domain":"item","initial":0}],"canvas":{"boards":[{"id":"delay-offline","name":"离线等待","values":{"delayoffline:i":0},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
        {"id":"trigger","type":"trigger","event":"use_air","mounts":{"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":2,"exit":"continue"}}},
        {"id":"p","type":"effect","effect":"add","target":"actor","ref":"delayoffline:p","value":1},
        {"id":"i","type":"effect","effect":"add","target":"self","ref":"delayoffline:i","value":1}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"p","port":"next"},{"from":"trigger","to":"i","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(a,doc,"delay-offline");var stack=a.getMainHandItem();var bridge=mod.getHolderBridge();
            var p=com.reality.core.id.VariableId.parse("delayoffline:p");var i=com.reality.core.id.VariableId.parse("delayoffline:i");bridge.ofPlayer(a).set(p,0);bridge.ofPlayer(b).set(p,0);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,a,stack,com.reality.core.event.EventType.ON_USE_AIR,"offline-use");
            a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);b.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);
            offline[0].run();offline[0]=()->{};
            h.runAfterDelay(8,()->{try{
                check(bridge.ofPlayer(a).get(p)==0&&bridge.ofPlayer(b).get(p)==0&&bridge.ofItemStack(stack).get(i)==0,"offline original actor pauses entire effect without targeting B");
                check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==1,"offline wait retained");
                offline[0]=onlineForTest(server,a);b.getInventory().setItem(1,stack.copy());
                var netherActor=new Actor(server.getLevel(net.minecraft.world.level.Level.NETHER));
                try{var context=new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,netherActor,List.of());check(context.position("actor").dimension().equals("minecraft:the_nether"),"actor range uses actor current dimension, not event world");}finally{netherActor.discard();}
            }catch(Exception error){cleanup.run();throw new RuntimeException(error);}catch(Error error){cleanup.run();throw error;}});
            h.runAfterDelay(30,()->{try{
                check(bridge.ofPlayer(a).get(p)==0&&bridge.ofItemStack(stack).get(i)==0,"duplicate physical identity pauses without choosing arbitrary copy");
                check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==1,"ambiguous wait retained");b.getInventory().setItem(1,net.minecraft.world.item.ItemStack.EMPTY);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(55,()->{try{
                check(bridge.ofPlayer(a).get(p)==1&&bridge.ofPlayer(b).get(p)==0&&bridge.ofItemStack(stack).get(i)==1,"exact original resumes once for original actor");
                check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"successful retry removed");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_OFFLINE_PASS offline original actor, ambiguous identity, bounded retry, exact resume, current actor dimension");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_deferred",timeoutTicks=100)
    public static void delayed_item_effect_keeps_original_actor_after_transfer_and_consumption(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("delay-"+UUID.randomUUID());
        var a=new Actor(level);a.admin=true;var b=new Actor(level);var unregister=onlineForTest(server,a,b);
        CreatorWorkbenchService.start(server,isolated);var service=mod.getPlayerStateManager().getPlayerStateService();service.getOrCreate(a.getUUID());service.getOrCreate(b.getUUID());
        Runnable cleanup=()->{unregister.run();CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(a);a.discard();b.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"delay:p","name":"玩家计数","domain":"player","initial":0},{"id":"delay:w","name":"世界计数","domain":"world","initial":0},{"id":"delay:i","name":"物品计数","domain":"item","initial":10}],"canvas":{"boards":[{"id":"delay","name":"延迟归属","values":{"delay:i":10},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
        {"id":"air","type":"function","ability":"use_air","enabled":true,"parentId":"root","params":{}},
        {"id":"trigger","type":"trigger","event":"use_air","mounts":{"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":2,"exit":"continue"}}},
        {"id":"p","type":"effect","effect":"add","target":"actor","ref":"delay:p","value":1},
        {"id":"w","type":"effect","effect":"add","target":"world","ref":"delay:w","value":1},
        {"id":"i","type":"effect","effect":"add","target":"self","ref":"delay:i","value":1}],
        "edges":[{"from":"root","to":"air","port":"next","mount":true},{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"p","port":"next"},{"from":"trigger","to":"w","port":"next"},{"from":"trigger","to":"i","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            var parallelBoard=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var parallel=parallelBoard.getAsJsonArray("nodes").get(2).deepCopy().getAsJsonObject();parallel.addProperty("id","parallel");parallelBoard.getAsJsonArray("nodes").add(parallel);
            for(var raw:parallelBoard.getAsJsonArray("edges").deepCopy()){var edge=raw.getAsJsonObject();if(!edge.get("from").getAsString().equals("trigger")&&!edge.get("to").getAsString().equals("trigger"))continue;if(edge.get("from").getAsString().equals("trigger"))edge.addProperty("from","parallel");if(edge.get("to").getAsString().equals("trigger"))edge.addProperty("to","parallel");parallelBoard.getAsJsonArray("edges").add(edge);}
            ExternalContentDelivery.give(a,doc,"delay");var stack=a.getMainHandItem();var p=com.reality.core.id.VariableId.parse("delay:p");var w=com.reality.core.id.VariableId.parse("delay:w");var i=com.reality.core.id.VariableId.parse("delay:i");var bridge=mod.getHolderBridge();bridge.ofPlayer(a).set(p,0);bridge.ofPlayer(b).set(p,0);bridge.ofLevel(level).set(w,0);
            stack.getItem().use(level,a,net.minecraft.world.InteractionHand.MAIN_HAND);check(bridge.ofLevel(level).get(w)==0,"delay never executes immediately");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().size()==2,"real air-use retains both delayed branches");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::group).distinct().count()==1,"native item event key groups parallel branches into one durable pulse");
            a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);b.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);
            CreatorWorkbenchService.start(server,isolated);check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().getFirst().actor().equals(a.getUUID()),"queue reload preserves original actor");
            h.onEachTick(()->{if(a.isUsingItem())a.stepUse();});
            h.runAfterDelay(5,()->{try{
                check(bridge.ofPlayer(a).get(p)==1&&bridge.ofPlayer(b).get(p)==0,"transfer cannot retarget player output to B");check(bridge.ofLevel(level).get(w)==1&&bridge.ofItemStack(stack).get(i)==11,"original physical item receives self output in B's hand");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"successful wait removed");
                var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();for(var raw:board.getAsJsonArray("nodes")){var trigger=raw.getAsJsonObject();if(trigger.get("type").getAsString().equals("trigger"))trigger.addProperty("event","eat");}
                board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("{\"id\":\"food\",\"type\":\"function\",\"ability\":\"eat\",\"enabled\":true,\"parentId\":\"root\",\"params\":{\"food\":1,\"useTicks\":2,\"alwaysEdible\":true,\"consumeItem\":true}}"));board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"root\",\"to\":\"food\",\"port\":\"next\",\"mount\":true}"));
                ExternalContentDelivery.give(a,doc,"delay");var food=a.getMainHandItem();food.getItem().use(level,a,net.minecraft.world.InteractionHand.MAIN_HAND);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(13,()->{try{
                check(a.getMainHandItem().isEmpty(),"food really consumed");check(bridge.ofPlayer(a).get(p)==2&&bridge.ofPlayer(b).get(p)==0&&bridge.ofLevel(level).get(w)==2,"consumption retains player/world delayed outputs");check(bridge.ofItemStack(stack).get(i)==11,"consumed self output never writes into another same-definition item");check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"consumed item wait completes");
                h.succeed();RealityMod.LOGGER.info("EXTERNAL_DEFERRED_PASS real air use, durable pulse and shared-output dedup, restart, transfer A to B, original actor, exact item, actual food consumption, player/world continue and missing self skipped");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_delivery",timeoutTicks=100)
    public static void external_content_give_and_spawn_egg(GameTestHelper h) throws Exception {
        var level=h.getLevel();var server=level.getServer();
        var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=data.resolve("external-delivery-test-"+UUID.randomUUID());
        CreatorWorkbenchService.start(server,isolated);ExternalEditorService.start(server,isolated);
        var actor=new Actor(level);actor.admin=true;
        var document=com.google.gson.JsonParser.parseString("""
            {"privateContent":{"studio":{"canvas":{"boards":[{"id":"delivery-test","name":"测试泥土","kind":"item","form":"held","values":{},"nodes":[{"id":"root","type":"object","kind":"item","name":"泥土","entry":true,"props":{"appearance":"minecraft:dirt","handSkin":"minecraft:dirt"}}],"edges":[]}]}}}}
            """).getAsJsonObject();
        try {
            send(actor,EditorTransfer.split(document.toString().getBytes(StandardCharsets.UTF_8)),0);
            UUID request=UUID.randomUUID();giveRequest(actor,1,request);giveRequest(actor,1,request);
            var stack=actor.getMainHandItem();check(stack.getCount()==1,"replay cannot give twice");
            check(com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).isPresent(),"actual blueprint carrier given");
            giveRequest(actor,1,UUID.randomUUID());check(stack.getCount()==2,"same definition stacks");
            giveRequest(actor,0,UUID.randomUUID());check(stack.getCount()==2,"stale draft cannot give");
            actor.admin=false;giveRequest(actor,1,UUID.randomUUID());check(stack.getCount()==2,"non-admin cannot give");actor.admin=true;
            actor.getInventory().clearContent();for(int slot=0;slot<9;slot++)actor.getInventory().setItem(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));
            giveRequest(actor,1,UUID.randomUUID());check(com.reality.neoforge.item.blueprint.BlueprintItem.id(actor.getMainHandItem()).isPresent(),"full hotbar still receives into hand");
            check(actor.getInventory().items.stream().filter(s->s.is(net.minecraft.world.item.Items.COBBLESTONE)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum()==576,"previous hand item moved without loss");
            var b=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            var root=b.getAsJsonArray("nodes").get(0).getAsJsonObject();root.addProperty("kind","entity");root.getAsJsonObject("props").addProperty("appearance","minecraft:sheep");root.getAsJsonObject("props").remove("handSkin");b.addProperty("name","外部测试羊");
            actor.getInventory().clearContent();send(actor,EditorTransfer.split(document.toString().getBytes(StandardCharsets.UTF_8)),1);giveRequest(actor,2,UUID.randomUUID());
            var egg=actor.getMainHandItem();check(egg.is(net.minecraft.world.item.Items.SHEEP_SPAWN_EGG),"entity delivered as correct spawn egg");
            var pos=h.absolutePos(new net.minecraft.core.BlockPos(1,1,1));level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            actor.setPos(pos.getX(),pos.getY()+1,pos.getZ());
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false);
            var result=egg.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.MAIN_HAND,hit));
            check(result.consumesAction(),"spawn egg use succeeds");
            var spawned=level.getEntitiesOfClass(net.minecraft.world.entity.animal.Sheep.class,new net.minecraft.world.phys.AABB(pos).inflate(4)).stream().filter(e->e.getName().getString().equals("外部测试羊")).findFirst();
            check(spawned.isPresent()&&spawned.get().getTags().stream().anyMatch(t->t.startsWith("reality:external/")),"spawned entity retains content identity and name");spawned.get().discard();
            // Unsupported configuration must not be downgraded to a vanilla egg.
            root.getAsJsonObject("props").addProperty("modelAsset","custom");
            actor.getInventory().clearContent();send(actor,EditorTransfer.split(document.toString().getBytes(StandardCharsets.UTF_8)),2);giveRequest(actor,3,UUID.randomUUID());
            check(actor.getInventory().isEmpty(),"unsupported model gives nothing");
            root.getAsJsonObject("props").remove("modelAsset");send(actor,EditorTransfer.split(document.toString().getBytes(StandardCharsets.UTF_8)),3);
            for(int slot=0;slot<36;slot++)actor.getInventory().setItem(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));
            giveRequest(actor,4,UUID.randomUUID());check(actor.getInventory().items.stream().allMatch(s->s.is(net.minecraft.world.item.Items.COBBLESTONE)&&s.getCount()==64),"full inventory preserves all existing stacks");
            RealityMod.LOGGER.info("EXTERNAL_DELIVERY_PASS: actual item, stacking, replay, revision, permission, egg use/identity, unsupported and full inventory");h.succeed();
        }finally{ExternalEditorService.start(server,data);CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_conditions",timeoutTicks=100)
    public static void conditional_external_item_persists_and_changes(GameTestHelper h) throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("external-conditions-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;
        var document=com.google.gson.JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"externaltest:energy","name":"能量","domain":"item","initial":8},{"id":"externaltest:weather","name":"世界测试","domain":"world","initial":0},{"id":"externaltest:player","name":"玩家测试","domain":"player","initial":50}],"canvas":{"boards":[{"id":"conditional-game","name":"异变果实","values":{"externaltest:energy":8},"nodes":[
            {"id":"root","type":"object","kind":"item","groupId":"root","props":{"appearance":"minecraft:stone"}},
            {"id":"check","type":"check","priority":10,"mode":"all","conditions":[{"source":"self","ref":"externaltest:energy","op":">","right":"number","value":0}]},
            {"id":"apple","name":"苹果","type":"object","kind":"item","groupId":"root","props":{"appearance":"minecraft:apple"}},
            {"id":"bread","name":"面包","type":"object","kind":"item","groupId":"root","props":{"appearance":"minecraft:bread"}},
            {"id":"eat","type":"function","ability":"eat","enabled":true,"parentId":"apple","params":{"food":7}}],
            "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"apple","port":"yes"},{"from":"check","to":"bread","port":"no"},{"from":"apple","to":"eat","port":"next","mount":true}]}]}}}}
            """).getAsJsonObject();
        CreatorWorkbenchService.start(server,isolated);
        try{
            ExternalContentDelivery.give(actor,document,"conditional-game");var stack=actor.getMainHandItem();var id=com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).orElseThrow();
            var definition=CreatorWorkbenchService.findItem(server,id).orElseThrow();
            check(definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor)).appearance().equals("minecraft:apple"),"initial item data selects apple");
            var holder=mod.getHolderBridge().ofItemStack(stack);holder.set(com.reality.core.id.VariableId.parse("externaltest:energy"),0);
            var result=definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor));
            check(result.appearance().equals("minecraft:bread")&&result.capabilities().food()==null,"changing own value switches appearance and removes food");
            check(stack.getMaxStackSize()==1,"own-state item is individual");
            CreatorWorkbenchService.start(server,isolated);definition=CreatorWorkbenchService.findItem(server,id).orElseThrow();
            check(definition.canvas()!=null&&definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor)).appearance().equals("minecraft:bread"),"compiled canvas survives disk reload");
            holder.set(com.reality.core.id.VariableId.parse("externaltest:energy"),8);actor.getFoodData().setFoodLevel(10);
            check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"selected object's edible ability starts real use");actor.stopUsingItem();
            var board=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("props").addProperty("appearance","minecraft:carrot");
            ExternalContentDelivery.give(actor,document,"conditional-game");definition=CreatorWorkbenchService.findItem(server,id).orElseThrow();
            check(definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor)).appearance().equals("minecraft:carrot"),"previously given item uses republished definition without reset");
            check(holder.get(com.reality.core.id.VariableId.parse("externaltest:energy"))==8,"publishing does not reset existing item values");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_CONDITIONS_PASS: real delivery, variable change, capability change, reload, hot update");
        }finally{CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_eat",timeoutTicks=100)
    public static void external_eating_applies_outputs_once(GameTestHelper h) throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("external-eat-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.getFoodData().setFoodLevel(10);
        var doc=com.google.gson.JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"externaleat:player","name":"玩家值","domain":"player","initial":10},{"id":"externaleat:world","name":"世界值","domain":"world","initial":10},{"id":"externaleat:item","name":"物品值","domain":"item","initial":10}],"canvas":{"boards":[{"id":"eat-game","name":"外部食用效果","values":{"externaleat:item":10},"nodes":[
            {"id":"root","name":"食物","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
            {"id":"eat","type":"function","parentId":"root","ability":"eat","enabled":true,"params":{"food":4}},
            {"id":"trigger","type":"trigger","event":"eat"},
            {"id":"p","type":"effect","effect":"add","target":"actor","ref":"externaleat:player","value":-2},
            {"id":"w","type":"effect","effect":"add","target":"world","ref":"externaleat:world","value":-3},
            {"id":"i","type":"effect","effect":"add","target":"self","ref":"externaleat:item","value":-4}],
            "edges":[{"from":"root","to":"eat","port":"next","mount":true},{"from":"eat","to":"trigger","port":"next"},{"from":"trigger","to":"p","port":"next"},{"from":"trigger","to":"w","port":"next"},{"from":"trigger","to":"i","port":"next"}]}]}}}}
            """).getAsJsonObject();
        CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        var bridge=mod.getHolderBridge();var pv=com.reality.core.id.VariableId.parse("externaleat:player");var wv=com.reality.core.id.VariableId.parse("externaleat:world");
        Runnable cleanup=()->{CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(actor);actor.discard();};
        try{
            ExternalContentDelivery.give(actor,doc,"eat-game");check(!bridge.ofPlayer(actor).has(pv),"publishing definition never grants a player value");
            bridge.ofPlayer(actor).set(pv,10);bridge.ofLevel(level).set(wv,10);var stack=actor.getMainHandItem();
            stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND);
            h.onEachTick(()->{if(actor.isUsingItem())actor.stepUse();});
            h.runAfterDelay(40,()->{try{
                check(actor.getFoodData().getFoodLevel()==14,"real eating restores configured nutrition");check(actor.getMainHandItem().isEmpty(),"survival food consumed");
                check(bridge.ofPlayer(actor).get(pv)==8&&bridge.ofLevel(level).get(wv)==7,"real completion applies player/world outputs once");
                h.succeed();RealityMod.LOGGER.info("EXTERNAL_EAT_PASS: real item use completion, custom outputs, no publication auto-grant");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_food_options",timeoutTicks=100)
    public static void configured_food_duration_saturation_and_retained_self(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.getFoodData().setFoodLevel(20);actor.getFoodData().setSaturation(0);
        CreatorWorkbenchService.start(server,data.resolve("food-options-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        Runnable cleanup=()->{CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(actor);actor.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"foodoptions:energy","domain":"item","name":"能量","initial":10}],"canvas":{"boards":[{"id":"food-options","name":"可反复食用的泥土","values":{"foodoptions:energy":10},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},{"id":"eat","type":"function","parentId":"root","ability":"eat","enabled":true,"params":{"food":4,"saturation":1.5,"useTicks":4,"alwaysEdible":true,"consumeItem":false}},{"id":"output","type":"effect","effect":"add","target":"self","ref":"foodoptions:energy","value":-1}],"edges":[{"from":"root","to":"eat","port":"next","mount":true},{"from":"eat","to":"output","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"food-options");var stack=actor.getMainHandItem();var id=com.reality.core.id.VariableId.parse("foodoptions:energy");
            check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"always-edible starts with full hunger");check(stack.getUseDuration(actor)==4,"external duration reaches native item use");
            h.onEachTick(()->{if(actor.isUsingItem())actor.stepUse();});
            h.runAfterDelay(8,()->{try{
                check(actor.getMainHandItem()==stack&&!stack.isEmpty(),"non-consuming use retains exact physical item");check(actor.getFoodData().getSaturationLevel()==1.5f,"configured saturation applied directly");
                check(mod.getHolderBridge().ofItemStack(stack).get(id)==9,"completion modifies surviving self once");h.succeed();RealityMod.LOGGER.info("EXTERNAL_FOOD_OPTIONS_PASS full hunger, duration, saturation, retained item and self output");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_direct_trigger",timeoutTicks=100)
    public static void direct_triggers_follow_selected_object_and_real_food_completion(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("direct-trigger-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        Runnable cleanup=()->{CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(actor);actor.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"directgame:energy","name":"能量","domain":"item","initial":2}],"canvas":{"boards":[{"id":"direct-game","name":"条件食物","values":{"directgame:energy":2},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stone"}},
        {"id":"select","type":"check","mode":"all","priority":10,"conditions":[{"source":"self","ref":"directgame:energy","op":">","right":"number","value":0}]},
        {"id":"apple","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"food","type":"function","parentId":"apple","ability":"eat","enabled":true,"params":{"food":1,"useTicks":2,"alwaysEdible":true,"consumeItem":false}},
        {"id":"pre","type":"check","mode":"all","priority":4,"conditions":[{"source":"self","ref":"directgame:energy","op":">","right":"number","value":0}]},
        {"id":"trigger","type":"trigger","event":"eat"},
        {"id":"post","type":"check","mode":"all","priority":7,"conditions":[{"source":"self","ref":"directgame:energy","op":"<","right":"number","value":3}]},
        {"id":"shared","type":"effect","effect":"add","target":"self","ref":"directgame:energy","value":-1},
        {"id":"old-trigger","type":"trigger","event":"eat"},
        {"id":"wrong","type":"effect","effect":"add","target":"self","ref":"directgame:energy","value":100}],
        "edges":[{"from":"root","to":"select","port":"next"},{"from":"select","to":"apple","port":"yes"},{"from":"apple","to":"food","port":"next","mount":true},{"from":"apple","to":"pre","port":"next"},{"from":"pre","to":"trigger","port":"yes"},{"from":"trigger","to":"post","port":"next"},{"from":"post","to":"shared","port":"yes"},{"from":"food","to":"shared","port":"next"},{"from":"root","to":"old-trigger","port":"next"},{"from":"old-trigger","to":"wrong","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"direct-game");var stack=actor.getMainHandItem();var energy=com.reality.core.id.VariableId.parse("directgame:energy");
            var id=com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).orElseThrow();CreatorWorkbenchService.start(server,isolated);
            var definition=CreatorWorkbenchService.findItem(server,id).orElseThrow();
            for(int i=0;i<10000;i++)definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor,definition.references()));
            check(mod.getHolderBridge().ofItemStack(stack).get(energy)==2,"render/condition reads do not execute direct effects");
            check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"food capability remains independently mounted");
            h.onEachTick(()->{if(actor.isUsingItem())actor.stepUse();});
            h.runAfterDelay(6,()->{
                try{
                    check(mod.getHolderBridge().ofItemStack(stack).get(energy)==1,"direct and mounted paths share one effect; previous form is inactive");
                    check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"second actual use starts");
                }catch(Throwable e){cleanup.run();throw e;}
            });
            h.runAfterDelay(12,()->{try{
                check(actor.getMainHandItem()==stack&&mod.getHolderBridge().ofItemStack(stack).get(energy)==0,"second event applies once to same physical instance");
                var selected=definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor));
                check(selected.appearance().equals("minecraft:stone")&&selected.capabilities().food()==null,"value change selects non-edible default without replay");
                check(!stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"root eat listener does not grant food ability");
                check(mod.getHolderBridge().ofItemStack(stack).get(energy)==0,"failed use emits no event");
                h.succeed();RealityMod.LOGGER.info("EXTERNAL_DIRECT_TRIGGER_PASS real food twice, shared output once, selected owner, pure reads, reload and no implicit capability");
            }finally{cleanup.run();}});
        }catch(Throwable e){cleanup.run();throw e;}
    }
    @GameTest(template="empty",batch="external_item_range",timeoutTicks=100)
    public static void item_mounted_range_gates_real_food_completion(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        CreatorWorkbenchService.start(server,data.resolve("mounted-range-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        Runnable cleanup=()->{CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(actor);actor.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"itemrange:energy","name":"能量","domain":"item","initial":3}],"canvas":{"boards":[{"id":"range-food","name":"范围食物","values":{"itemrange:energy":3},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"food","type":"function","parentId":"root","ability":"eat","enabled":true,"params":{"food":1,"useTicks":2,"alwaysEdible":true,"consumeItem":false}},
        {"id":"trigger","type":"trigger","event":"eat","mounts":{"range":{"enabled":true,"mode":"inside","region":{"subject":"actor","shape":"sphere","origin":"fixed","dimension":"minecraft:overworld","centerX":300,"centerY":80,"centerZ":300,"radius":2}}}},
        {"id":"effect","type":"effect","effect":"add","target":"self","ref":"itemrange:energy","value":-1}],
        "edges":[{"from":"root","to":"food","port":"next","mount":true},{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"effect","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"range-food");var stack=actor.getMainHandItem();var id=com.reality.core.id.VariableId.parse("itemrange:energy");
            actor.setPos(310,80,300);check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"outside range still allows eating, only effect is gated");
            h.onEachTick(()->{if(actor.isUsingItem())actor.stepUse();});
            h.runAfterDelay(6,()->{try{
                check(mod.getHolderBridge().ofItemStack(stack).get(id)==3,"real food outside mounted range emits no variable effect");
                actor.setPos(300,80,300);check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"inside use starts");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(12,()->{try{
                check(mod.getHolderBridge().ofItemStack(stack).get(id)==2,"real food inside mounted range applies exactly one effect");
                actor.setPos(310,80,300);check(stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"outside again use starts");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(18,()->{try{
                check(mod.getHolderBridge().ofItemStack(stack).get(id)==2,"moving away does not retain previous in-range result");
                h.succeed();RealityMod.LOGGER.info("EXTERNAL_ITEM_RANGE_PASS real eating outside/inside/outside; effect only inside, no cached position leak");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_item_interval_range",timeoutTicks=100)
    public static void item_interval_and_range_share_persistent_clock(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);actor.admin=true;CreatorWorkbenchService.start(server,data.resolve("interval-range-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        Runnable cleanup=()->{CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(actor);actor.discard();};
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"itemclock:count","name":"计数","domain":"world","initial":0}],"canvas":{"boards":[{"id":"interval-range","name":"范围计时器","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:clock"}},
        {"id":"trigger","type":"trigger","event":"tick","mounts":{"range":{"enabled":true,"mode":"inside","region":{"subject":"self","shape":"sphere","origin":"fixed","dimension":"minecraft:overworld","centerX":300,"centerY":80,"centerZ":300,"radius":2}},"timer":{"enabled":true,"mode":"interval","unit":"tick","ticks":2,"exit":"cancel"}}},
        {"id":"effect","type":"effect","effect":"add","target":"world","ref":"itemclock:count","value":1}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"effect","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"interval-range");var stack=new net.minecraft.world.item.ItemStack[]{actor.getMainHandItem()};var id=com.reality.core.id.VariableId.parse("itemclock:count");var world=mod.getHolderBridge().ofLevel(level);world.set(id,0);actor.setPos(300,80,300);
            check(stack[0].getMaxStackSize()==1,"clock-bearing item has independent physical state");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack[0]);check(world.get(id)==0,"fresh interval does not fire immediately");
            h.onEachTick(()->{com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack[0]);com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack[0]);});
            h.runAfterDelay(7,()->{try{
                check(world.get(id)==3,"2/4/6 ticks fire exactly once despite repeated polling");actor.setPos(310,80,300);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(13,()->{try{
                check(world.get(id)==3,"outside range still advances clock but emits no outputs");
                stack[0]=net.minecraft.world.item.ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)stack[0].save(level.registryAccess()));
                actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);actor.getInventory().setItem(12,stack[0]);actor.setPos(300,80,300);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(17,()->{try{
                check(world.get(id)==5,"reload/move keeps original cadence: ticks 14 and 16");
                long snapshots=com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.timerSnapshots();var before=stack[0].get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                for(int i=0;i<10000;i++)com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack[0]);
                check(snapshots==com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.timerSnapshots()&&stack[0].get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)==before,"10000 non-due polls neither snapshot holders nor rewrite state");
                h.succeed();RealityMod.LOGGER.info("EXTERNAL_ITEM_INTERVAL_RANGE_PASS combined mounts, no initial/repeat firing, spatial gate, persisted cadence and 10000 idle polls");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_combinations",timeoutTicks=100)
    public static void item_event_combinations_persist_gate_and_commit_once(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new Actor(level);actor.admin=true;CreatorWorkbenchService.start(server,data.resolve("event-combinations-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"combo:count","name":"计数","domain":"world","initial":0}],"canvas":{"boards":[{"id":"combo","name":"事件组合","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
        {"id":"trigger","type":"trigger","event":"use_air","events":["use_air","attack","drop"],"eventMode":"all","eventWindow":0,
          "mounts":{"range":{"enabled":true,"mode":"inside","region":{"subject":"self","shape":"sphere","origin":"fixed","dimension":"minecraft:overworld","centerX":300,"centerY":80,"centerZ":300,"radius":2}}}},
        {"id":"effect","type":"effect","effect":"add","target":"world","ref":"combo:count","value":1}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"effect","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"combo");var stack=actor.getMainHandItem();var id=com.reality.core.id.VariableId.parse("combo:count");var world=mod.getHolderBridge().ofLevel(level);world.set(id,0);
            check(stack.getMaxStackSize()==1,"persistent combination has physical identity");actor.setPos(310,80,300);
            var types=List.of(com.reality.core.event.EventType.ON_USE_AIR,com.reality.core.event.EventType.ON_DAMAGE,com.reality.core.event.EventType.ON_DROP);
            for(int i=0;i<3;i++)com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(i),"combo-out:"+i);
            check(world.get(id)==0&&!stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).getUnsafe().contains("reality:canvas_combinations"),"outside gate collects no progress");
            actor.setPos(300,80,300);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(2),"combo-drop");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(2),"combo-drop-again");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(0),"combo-air");check(world.get(id)==0,"two distinct events do not complete three");
            var saved=stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);var definition=com.reality.neoforge.item.blueprint.BlueprintItem.definition(stack,level).orElseThrow();
            for(int i=0;i<10000;i++){definition.resolve(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor,definition.references()));com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack);}
            check(saved==stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA),"reads and idle ticks never rewrite combination state");
            stack=net.minecraft.world.item.ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)stack.save(level.registryAccess()));actor.getInventory().setItem(12,stack);actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(1),"combo-attack");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(1),"combo-attack");check(world.get(id)==1,"reload and slot movement preserve progress; duplicate event fires once");
            // A second real item cannot borrow the first item's incomplete cycle.
            ExternalContentDelivery.give(actor,doc,"combo");var second=actor.getMainHandItem();
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(2),"cycle2-drop");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,second,types.get(0),"second-air");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,second,types.get(1),"second-attack");check(world.get(id)==1,"physical items do not share progress");
            // Failed numeric output must leave pre-completion progress intact, never consume it.
            world.removeExplicit(id);var beforeFailure=second.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,second,types.get(2),"second-fail");
            check(beforeFailure.equals(second.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)),"failed output does not commit completion");world.set(id,1);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,second,types.get(2),"second-retry");check(world.get(id)==2,"next real completion event can retry after binding restored");
            // Editing a combination invalidates old progress rather than interpreting old mask bits.
            var b=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject();
            trigger.addProperty("eventMode","ordered");trigger.add("events",com.google.gson.JsonParser.parseString("[\"use_air\",\"attack\"]"));ExternalContentDelivery.give(actor,doc,"combo");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(1),"ordered-wrong");check(world.get(id)==2,"edit resets prior unordered progress");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(0),"ordered-start");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(2),"ordered-unrelated");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(level,actor,stack,types.get(1),"ordered-end");check(world.get(id)==3,"ordered completes only in order; unrelated events ignored");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_COMBINATIONS_PASS all/ordered, spatial gate, duplicate, NBT reload, slot move, physical isolation, failed output rollback, edit reset and 10000 pure reads");
        }finally{CreatorWorkbenchService.start(server,data);com.reality.neoforge.item.blueprint.BlueprintItem.clear(actor);actor.discard();}
    }
    @GameTest(template="empty",batch="external_placement",timeoutTicks=100)
    public static void external_placement_collision_drop_and_save(GameTestHelper h) throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("external-place-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);CreatorWorkbenchService.start(server,isolated);
        var doc=com.google.gson.JsonParser.parseString("""
    {"privateContent":{"studio":{"variables":[{"id":"place:energy","name":"方块能量","domain":"block","initial":10}],"canvas":{"boards":[{"id":"place-test","name":"放置测试","values":{},"nodes":[
    {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
    {"id":"place","type":"function","ability":"place","enabled":true,"parentId":"root","routeChoice":"block","params":{}},
    {"id":"block","type":"object","kind":"block","values":{"place:energy":10},"props":{"appearance":"minecraft:stone"}},
    {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"self","ref":"place:energy","op":">","right":"number","value":5}]},
    {"id":"changed","type":"object","kind":"block","props":{"appearance":"minecraft:dirt"}},
    {"id":"loot","type":"function","ability":"loot","enabled":true,"parentId":"changed","params":{"drop":"minecraft:diamond"}},
    {"id":"physics","type":"function","ability":"physics","enabled":true,"parentId":"changed","params":{"visible":true,"interactable":true,"passable":true}}],
    "edges":[{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},{"from":"block","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"},{"from":"changed","to":"loot","port":"next","mount":true},{"from":"changed","to":"physics","port":"next","mount":true}]}]}}}}
    """).getAsJsonObject();
        try{
            ExternalContentDelivery.give(actor,doc,"place-test");var stack=actor.getMainHandItem();var id=com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).orElseThrow();
            var base=h.absolutePos(new net.minecraft.core.BlockPos(1,1,1));level.setBlockAndUpdate(base,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());actor.setPos(base.getX()+3,base.getY()+1,base.getZ());
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(base),net.minecraft.core.Direction.UP,base,false);
            check(stack.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.MAIN_HAND,hit)).consumesAction(),"real item placement succeeds");
            var pos=base.above();check(actor.getMainHandItem().isEmpty(),"successful placement consumes one survival item");
            check(level.getBlockEntity(pos) instanceof com.reality.neoforge.item.blueprint.BlueprintBlockEntity,"real block entity created");
            var block=(com.reality.neoforge.item.blueprint.BlueprintBlockEntity)level.getBlockEntity(pos);var state=level.getBlockState(pos);
            check(block.resolve(actor).appearance().equals("minecraft:dirt"),"placed root immediately resolves downstream form");
            check(state.getCollisionShape(level,pos,net.minecraft.world.phys.shapes.CollisionContext.of(actor)).isEmpty(),"selected passable flag affects collision");
            var loot=new net.minecraft.world.level.storage.loot.LootParams.Builder(level).withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,net.minecraft.world.phys.Vec3.atCenterOf(pos)).withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.TOOL,net.minecraft.world.item.ItemStack.EMPTY).withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY,actor).withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY,block);
            var drops=state.getDrops(loot);check(drops.size()==1&&drops.getFirst().is(net.minecraft.world.item.Items.DIAMOND),"custom diamond drop is used instead of appearance");
            block.setVariable(com.reality.core.id.VariableId.parse("place:energy"),0);
            check(block.resolve(actor).appearance().equals("minecraft:stone"),"own block variable changes placed flow");check(!state.getCollisionShape(level,pos,net.minecraft.world.phys.shapes.CollisionContext.of(actor)).isEmpty(),"collision immediately follows changed condition");
            var tag=block.saveWithFullMetadata(level.registryAccess());var restored=(com.reality.neoforge.item.blueprint.BlueprintBlockEntity)net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos,state,tag,level.registryAccess());check(restored!=null,"block saved and decoded");restored.setLevel(level);check(restored.resolve(actor).appearance().equals("minecraft:stone"),"restored placed root and values survive save");
            CreatorWorkbenchService.start(server,isolated);check(block.resolve(actor).appearance().equals("minecraft:stone"),"definition reload preserves placement entry");
            ExternalContentDelivery.give(actor,doc,"place-test");var second=actor.getMainHandItem();
            var protectedBase=base.offset(2,0,0);level.setBlockAndUpdate(protectedBase,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> cancel=e->{if(e.getPos().equals(protectedBase.above()))e.setCanceled(true);};
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(cancel);
            try{var protectedHit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(protectedBase),net.minecraft.core.Direction.UP,protectedBase,false);second.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.MAIN_HAND,protectedHit));check(level.getBlockState(protectedBase.above()).isAir(),"protection cancellation restores world");check(actor.getMainHandItem().getCount()==1,"protection cancellation preserves item");}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancel);}
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_PLACEMENT_PASS: real placement, identity, immediate change, dynamic collision, custom loot, NBT reload, protection cancellation");
        }finally{CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_variables",timeoutTicks=100)
    public static void live_database_publish_and_explicit_bindings(GameTestHelper h) throws Exception {
        var actor=new Actor(h.getLevel());actor.admin=true;var mod=RealityMod.getInstance();mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        var doc=com.google.gson.JsonParser.parseString(""" 
            {"privateContent":{"studio":{"variables":[{"id":"live:player","name":"在线数值","domain":"player","initial":10},{"id":"live:item","name":"物品数值","domain":"item","initial":3}]}}}
            """).getAsJsonObject();var request=new com.google.gson.JsonObject();request.addProperty("operation","publish");
        try{
            ExternalVariableService.execute(actor,doc,request);var id=com.reality.core.id.VariableId.parse("live:player");var holder=mod.getHolderBridge().ofPlayer(actor);check(!holder.has(id),"database publish does not grant");
            request.addProperty("operation","set");request.addProperty("variable",id.toString());request.addProperty("value",7);
            try{ExternalVariableService.execute(actor,doc,request);throw new AssertionError("set unexpectedly created variable");}catch(IllegalArgumentException expected){}check(!holder.has(id),"set without grant preserves missing");
            request.addProperty("operation","grant");ExternalVariableService.execute(actor,doc,request);check(holder.get(id)==10,"explicit grant uses default");
            request.addProperty("operation","set");ExternalVariableService.execute(actor,doc,request);check(holder.get(id)==7,"set changes existing");
            request.addProperty("operation","grant");ExternalVariableService.execute(actor,doc,request);check(holder.get(id)==7,"replayed grant preserves existing");
            actor.admin=false;request.addProperty("operation","remove");try{ExternalVariableService.execute(actor,doc,request);throw new AssertionError("non-admin changed values");}catch(IllegalStateException expected){}check(holder.has(id),"permission revoked preserves state");
            actor.admin=true;ExternalVariableService.execute(actor,doc,request);check(!holder.has(id),"remove actually removes binding");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_VARIABLES_PASS publish, missing-set refusal, grant, set, repeated grant, permission, remove");
        }finally{actor.discard();}
    }
    @GameTest(template="empty",batch="external_place_outputs",timeoutTicks=100)
    public static void placement_outputs_wait_for_final_protection_and_keep_hand_identity(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        CreatorWorkbenchService.start(server,data.resolve("place-outputs-"+UUID.randomUUID()));var actor=new Actor(level);actor.admin=true;
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());actor.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"settlement:world","name":"世界计数","domain":"world","initial":0},{"id":"settlement:player","name":"玩家计数","domain":"player","initial":0},{"id":"settlement:item","name":"物品能量","domain":"item","initial":5}],"canvas":{"boards":[{"id":"place-outputs","name":"放置输出","values":{"settlement:item":5},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"place","type":"function","parentId":"root","ability":"place","enabled":true,"params":{}},
        {"id":"block","type":"object","kind":"block","props":{"appearance":"minecraft:stone"}},
        {"id":"trigger","type":"trigger","event":"place"},
        {"id":"world","type":"effect","effect":"add","target":"world","ref":"settlement:world","value":1},
        {"id":"player","type":"effect","effect":"add","target":"actor","ref":"settlement:player","value":1},
        {"id":"item","type":"effect","effect":"add","target":"self","ref":"settlement:item","value":-1}],
        "edges":[{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},{"from":"place","to":"world","port":"next"},{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"world","port":"next"},{"from":"trigger","to":"player","port":"next"},{"from":"trigger","to":"item","port":"next"}]}]}}}}
        """).getAsJsonObject();
        var worldId=com.reality.core.id.VariableId.parse("settlement:world");var playerId=com.reality.core.id.VariableId.parse("settlement:player");var ownId=com.reality.core.id.VariableId.parse("settlement:item");
        String legacy="placement-settlement-test-"+UUID.randomUUID();boolean[] cancel={true};double[] during={-1};
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> protect=event->{if(event.getEntity()==actor){during[0]=mod.getHolderBridge().ofPlayer(actor).get(playerId);if(cancel[0])event.setCanceled(true);}};
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,protect);
        try{
            ExternalContentDelivery.give(actor,doc,"place-outputs");var stack=actor.getMainHandItem();actor.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,stack);actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));
            var playerHolder=mod.getHolderBridge().ofPlayer(actor);var worldHolder=mod.getHolderBridge().ofLevel(level);playerHolder.set(playerId,0);worldHolder.set(worldId,0);
            mod.getEventDispatcher().registerRule(com.reality.core.event.EventActionRule.builder(legacy,"*",com.reality.core.event.EventType.ON_PLACE_COMPLETE)
                .withTargetSelector(com.reality.core.selector.TargetSelectorDefinition.currentPlayer()).withActions(List.of(com.reality.core.action.ActionDefinition.addVariable(playerId,10))).build());
            var base=h.absolutePos(new net.minecraft.core.BlockPos(1,1,1));level.setBlockAndUpdate(base,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());actor.setPos(base.getX()+5,base.getY()+1,base.getZ()+5);
            var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(base),net.minecraft.core.Direction.UP,base,false);
            var result=stack.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.OFF_HAND,hit));
            check(!result.consumesAction()&&level.getBlockState(base.above()).isAir(),"late protection cancels and restores placement");
            check(playerHolder.get(playerId)==0&&worldHolder.get(worldId)==0&&mod.getHolderBridge().ofItemStack(stack).get(ownId)==5,"canceled placement runs neither canvas nor legacy outputs");
            cancel[0]=false;result=stack.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.OFF_HAND,hit));
            check(result.consumesAction()&&level.getBlockEntity(base.above()) instanceof com.reality.neoforge.item.blueprint.BlueprintBlockEntity,"offhand success is an actual placed block");
            check(during[0]==0,"completion does not run while listeners can still cancel");
            check(playerHolder.get(playerId)==11&&worldHolder.get(worldId)==1&&mod.getHolderBridge().ofItemStack(stack).get(ownId)==4,"creative survivor and shared output are updated once after protection");
            check(actor.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND),"offhand placement never modifies or consumes mainhand");
            actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            ExternalContentDelivery.give(actor,doc,"place-outputs");var consumed=actor.getMainHandItem();var next=base.offset(0,0,3);level.setBlockAndUpdate(next,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            var nextHit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(next),net.minecraft.core.Direction.UP,next,false);
            check(consumed.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.MAIN_HAND,nextHit)).consumesAction(),"survival placement completes");
            check(actor.getMainHandItem().isEmpty()&&playerHolder.get(playerId)==22&&worldHolder.get(worldId)==2,"consumed source still allows one atomic completion");
            check(mod.getHolderBridge().ofItemStack(stack).get(ownId)==4,"consumed self output never leaks to the other instance");
            var vanilla=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT);actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,vanilla);var last=base.offset(3,0,0);level.setBlockAndUpdate(last,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            var lastHit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(last),net.minecraft.core.Direction.UP,last,false);
            cancel[0]=true;vanilla.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.MAIN_HAND,lastHit));check(playerHolder.get(playerId)==22,"vanilla cancellation also emits no completion");
            cancel[0]=false;vanilla.useOn(new net.minecraft.world.item.context.UseOnContext(actor,net.minecraft.world.InteractionHand.MAIN_HAND,lastHit));check(playerHolder.get(playerId)==32&&worldHolder.get(worldId)==2,"vanilla successful placement still reaches legacy rules once");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_PLACE_OUTPUTS_PASS late cancellation, committed once, shared effect, offhand, consumed self isolation and vanilla completion");
        }finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(protect);mod.getEventDispatcher().unregisterRule(legacy);CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_break_outputs",timeoutTicks=100)
    public static void break_outputs_require_actual_removal(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        CreatorWorkbenchService.start(server,data.resolve("break-outputs-"+UUID.randomUUID()));var actor=new Actor(level);actor.admin=true;
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());actor.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"breaktest:score","name":"破坏计数","domain":"player","initial":0}],"canvas":{"boards":[{"id":"break-tool","name":"事件工具","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
        {"id":"trigger","type":"trigger","event":"break"},
        {"id":"score","type":"effect","effect":"add","target":"actor","ref":"breaktest:score","value":1}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"score","port":"next"}]}]}}}}
        """).getAsJsonObject();
        var id=com.reality.core.id.VariableId.parse("breaktest:score");String legacy="break-settlement-test-"+UUID.randomUUID();
        int[] mode={0};double[] during={-1};
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.BreakEvent> protect=event->{if(event.getPlayer()==actor){during[0]=mod.getHolderBridge().ofPlayer(actor).get(id);if(mode[0]==0)event.setCanceled(true);if(mode[0]==2)level.setBlockAndUpdate(event.getPos(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());}};
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,protect);
        try{
            ExternalContentDelivery.give(actor,doc,"break-tool");var holder=mod.getHolderBridge().ofPlayer(actor);holder.set(id,0);
            mod.getEventDispatcher().registerRule(com.reality.core.event.EventActionRule.builder(legacy,"*",com.reality.core.event.EventType.ON_BREAK_COMPLETE)
                .withTargetSelector(com.reality.core.selector.TargetSelectorDefinition.currentPlayer()).withActions(List.of(com.reality.core.action.ActionDefinition.addVariable(id,10))).build());
            var pos=h.absolutePos(new net.minecraft.core.BlockPos(1,1,1));level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            check(!actor.gameMode.destroyBlock(pos)&&!level.getBlockState(pos).isAir()&&holder.get(id)==0,"late protection cancels removal and all effects");
            mode[0]=1;check(actor.gameMode.destroyBlock(pos)&&level.getBlockState(pos).isAir(),"actual removal succeeds");
            check(during[0]==0&&holder.get(id)==11,"direct and legacy effects run exactly once after permission listeners");
            mode[0]=2;level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            check(actor.gameMode.destroyBlock(pos)&&holder.get(id)==11,"native true without actual removal is not a completion");
            mode[0]=1;actor.admin=false;level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.COMMAND_BLOCK.defaultBlockState());
            check(!actor.gameMode.destroyBlock(pos)&&holder.get(id)==11,"native refusal after permission event emits no completion");
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
            level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            check(actor.gameMode.destroyBlock(pos)&&holder.get(id)==21,"vanilla tool still emits legacy completion without a blueprint owner");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_BREAK_OUTPUTS_PASS late cancellation, actual removal, native refusal, false removal and vanilla tool");
        }finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(protect);mod.getEventDispatcher().unregisterRule(legacy);CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_rules",timeoutTicks=100)
    public static void published_external_rules_stop_and_survive_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("external-rules-test-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());CreatorWorkbenchService.start(server,isolated);
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"externalrules:score","name":"分数","domain":"player","initial":10}],"canvas":{"boards":[{"id":"join","name":"外部加入规则","nodes":[{"id":"root","type":"object","kind":"world","props":{}},{"id":"trigger","type":"trigger","event":"join"},{"id":"grant","type":"effect","effect":"grant","target":"actor","ref":"externalrules:score","value":5}],"edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"grant","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{ExternalRuleService.publish(actor,doc,"join");var id=com.reality.core.id.VariableId.parse("externalrules:score");var holder=mod.getHolderBridge().ofPlayer(actor);check(!holder.has(id),"publication doesn't execute rule");ExternalRuleService.dispatch("join",actor,level.dimension().location().toString());check(holder.get(id)==5,"published event grants value");holder.removeExplicit(id);
            long revision=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong();CreatorWorkbenchService.setRuleEnabled(server,"外部加入规则",false,revision);ExternalRuleService.dispatch("join",actor,level.dimension().location().toString());check(!holder.has(id),"disabled rule doesn't execute");
            CreatorWorkbenchService.start(server,isolated);ExternalRuleService.dispatch("join",actor,level.dimension().location().toString());check(!holder.has(id),"disabled survives reload");
            server.getCommands().performPrefixedCommand(actor.createCommandSourceStack().withPermission(2),"reality rules enable 外部加入规则");ExternalRuleService.dispatch("join",actor,level.dimension().location().toString());check(holder.get(id)==5,"command re-enables external rule");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_RULES_PASS publish, event, disable, reload, command enable");
        }finally{CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_temporal",timeoutTicks=100)
    public static void temporary_grants_and_mounted_timer_work_on_server(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("temporal-test-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());CreatorWorkbenchService.start(server,isolated);
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"temporal:score","name":"临时分数","domain":"player","initial":5},{"id":"temporal:clock","name":"世界计数","domain":"world","initial":0}],"canvas":{"boards":[{"id":"temporary","name":"入境给予","nodes":[{"id":"root","type":"object","kind":"world","props":{}},{"id":"trigger","type":"trigger","event":"enter","dimension":"minecraft:the_nether"},{"id":"out","type":"effect","effect":"grant","target":"actor","ref":"temporal:score","value":5}],"edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"out","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            ExternalRuleService.publish(actor,doc,"temporary");var id=com.reality.core.id.VariableId.parse("temporal:score");var holder=mod.getHolderBridge().ofPlayer(actor);
            ExternalRuleService.dispatch("enter",actor,"minecraft:the_nether");check(holder.get(id)==5&&"minecraft:the_nether".equals(holder.grantSource(id)),"enter creates binding and provenance");
            board.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("event","leave");board.getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("effect","revoke");ExternalRuleService.publish(actor,doc,"temporary");
            CreatorWorkbenchService.start(server,isolated);ExternalRuleService.dispatch("leave",actor,"minecraft:the_nether");check(!holder.has(id),"paired leave removes only its own binding after reload");
            holder.set(id,77);ExternalRuleService.dispatch("leave",actor,"minecraft:the_nether");check(holder.get(id)==77,"preexisting binding survives revoke");
            board.addProperty("scope","world");var trigger=board.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("event","tick");trigger.addProperty("dimension","*");trigger.add("mounts",com.google.gson.JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"tick\",\"ticks\":1,\"exit\":\"cancel\"}}"));
            var output=board.getAsJsonArray("nodes").get(2).getAsJsonObject();output.addProperty("effect","add");output.addProperty("target","world");output.addProperty("ref","temporal:clock");output.addProperty("value",1);ExternalRuleService.publish(actor,doc,"temporary");
            var clock=com.reality.core.id.VariableId.parse("temporal:clock");var world=mod.getHolderBridge().ofLevel(level);world.set(clock,0);var tick=new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,server);
            ExternalRuleService.tick(tick);ExternalRuleService.tick(tick);check(world.get(clock)==1,"mounted timer fires once per tick even if called twice");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_TEMPORAL_PASS enter grant, leave revoke, preexisting preservation, mounted timer and dedup");
        }finally{CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_hot_update",timeoutTicks=100)
    public static void stacked_items_survive_stateful_definition_hot_update(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        CreatorWorkbenchService.start(server,data.resolve("hot-update-"+UUID.randomUUID()));var actor=new Actor(level);actor.admin=true;
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        try{
            var doc=com.google.gson.JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"hotupdate:clock","name":"时钟","domain":"world","initial":0}],"canvas":{"boards":[{"id":"hot-update","name":"可升级物品","nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}}],"edges":[]}]}}}}
            """).getAsJsonObject();
            ExternalContentDelivery.give(actor,doc,"hot-update");var old=actor.getMainHandItem();old.setCount(32);
            var before=old.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("""
            {"id":"clock","type":"function","ability":"tick","enabled":true,"parentId":"root","params":{"timerMode":"once","delay":0}}
            """));
            board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("""
            {"id":"durability","type":"function","ability":"durability","enabled":true,"parentId":"root","params":{"durability":2,"attackCost":1,"breakCost":1}}
            """));
            board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("""
            {"id":"out","type":"effect","effect":"add","target":"world","ref":"hotupdate:clock","value":1}
            """));
            for(String id:List.of("clock","durability"))board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"root\",\"to\":\""+id+"\",\"port\":\"next\",\"mount\":true}"));
            board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"clock\",\"to\":\"out\",\"port\":\"next\"}"));
            ExternalContentDelivery.give(actor,doc,"hot-update");actor.getInventory().clearContent();actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,old);
            for(int slot=1;slot<36;slot++)actor.getInventory().setItem(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE,64));
            var clock=com.reality.core.id.VariableId.parse("hotupdate:clock");var world=mod.getHolderBridge().ofLevel(level);world.set(clock,0);
            long snapshots=com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.timerSnapshots();
            for(int i=0;i<10000;i++)com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,old);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.durability(old,level,actor,true);
            check(world.get(clock)==0&&old.getCount()==32&&old.getMaxStackSize()==64,"aggregate item cannot acquire per-piece timer or damage");
            check(old.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)==before,"old stack data is untouched, even with no free slots");
            check(snapshots==com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.timerSnapshots(),"pending split performs no holder snapshots");
            check(mod.getHolderBridge().ofItemStack(old)==null,"aggregate stack has no single-piece holder");
            check(!old.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND).getResult().consumesAction(),"usage waits for explicit split");
            var one=old.split(1);com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,one);
            check(one.getMaxStackSize()==1&&world.get(clock)==1&&old.getCount()==31,"split piece migrates and fires independently, no loss");
            var two=old.split(1);com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,two);
            check(world.get(clock)==2&&!com.reality.neoforge.item.blueprint.BlueprintStacks.sameInstance(one,two),"two split pieces have distinct clocks and identities");
            var restored=net.minecraft.world.item.ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)one.save(level.registryAccess()));
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,restored);check(world.get(clock)==2,"split clock survives save/load");
            var invalid=one.copyWithCount(2);check(mod.getHolderBridge().ofItemStack(invalid)==null,"malformed overstack cannot become one holder");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_HOT_UPDATE_PASS old stack preserved, full inventory safe, no per-stack timers, single-piece migration and save/load");
        }finally{CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    @GameTest(template="empty",batch="external_functions",timeoutTicks=100)
    public static void item_function_events_damage_durability_and_timer(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("functions-test-"+UUID.randomUUID());
        var actor=new Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());CreatorWorkbenchService.start(server,isolated);
        var doc=com.google.gson.JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"functions:score","name":"分数","domain":"player","initial":0},{"id":"functions:energy","name":"能量","domain":"item","initial":10},{"id":"functions:clock","name":"计数","domain":"world","initial":0}],"canvas":{"boards":[{"id":"functions","name":"功能物品","values":{"functions:energy":10},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}}],"edges":[]}]}}}}
        """).getAsJsonObject();
        var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        for(String ability:List.of("use_air","attack","drop","pickup","tick","durability","equip","unequip")){
            var f=new com.google.gson.JsonObject();f.addProperty("id",ability);f.addProperty("type","function");f.addProperty("ability",ability);f.addProperty("enabled",true);f.addProperty("parentId","root");var params=new com.google.gson.JsonObject();
            if(ability.equals("attack"))params.addProperty("damage",6);if(ability.equals("durability")){params.addProperty("durability",10.5);params.addProperty("attackCost",0.5);params.addProperty("breakCost",2);}
            if(ability.equals("tick")){params.addProperty("timerMode","once");params.addProperty("delay",0);}f.add("params",params);board.getAsJsonArray("nodes").add(f);
            board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"root\",\"to\":\""+ability+"\",\"port\":\"next\",\"mount\":true}"));
            if(!ability.equals("durability")){
                String target=ability.equals("tick")?"world":Set.of("pickup","equip","unequip").contains(ability)?"self":"actor",ref=ability.equals("tick")?"clock":Set.of("pickup","equip","unequip").contains(ability)?"energy":"score";
                board.getAsJsonArray("nodes").add(com.google.gson.JsonParser.parseString("{\"id\":\"out_"+ability+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\""+target+"\",\"ref\":\"functions:"+ref+"\",\"value\":1}"));
                board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\""+ability+"\",\"to\":\"out_"+ability+"\",\"port\":\"next\"}"));
            }
        }
        net.minecraft.world.entity.animal.Cow target=null;
        try{
            ExternalContentDelivery.give(actor,doc,"functions");var stack=actor.getMainHandItem();var bridge=mod.getHolderBridge();var player=bridge.ofPlayer(actor);var score=com.reality.core.id.VariableId.parse("functions:score");var clock=com.reality.core.id.VariableId.parse("functions:clock");player.set(score,0);bridge.ofLevel(level).set(clock,0);
            check(stack.getMaxStackSize()==1,"stateful function item is independent");stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND);check(player.get(score)==1,"air right click runs once");stack.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND);check(player.get(score)==1,"same-tick duplicate use suppressed");
            target=net.minecraft.world.entity.EntityType.COW.create(level);target.setHealth(10);actor.setOnGround(true);actor.attack(target);check(target.getHealth()==4,"configured attack damage reaches native player attack pipeline");check(player.get(score)==2,"successful attack dispatch finds held definition rather than victim ID");
            target.setPos(actor.getX()+30,actor.getY(),actor.getZ());
            var spatial=new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor).withPosition("target",target);
            check(spatial.position("target").x()==target.getX()&&spatial.position("actor").x()==actor.getX(),"target and actor positions are distinct");
            check(new com.reality.neoforge.item.blueprint.BlueprintContext(stack,level,actor).position("target")==null,"missing event target never aliases player");
            check(com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.spent(stack)==0.5,"native attack retains fractional durability cost");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack);com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,stack);check(bridge.ofLevel(level).get(clock)==1,"once timer stays once");
            var restored=net.minecraft.world.item.ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)stack.save(level.registryAccess()));
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,restored);check(bridge.ofLevel(level).get(clock)==1,"timer survives stack save/reload");
            long snapshots=com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.timerSnapshots();var unchanged=restored.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            for(int i=0;i<10000;i++)com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,actor,restored);
            check(com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.timerSnapshots()==snapshots,"completed timer performs no holder snapshots in 10000 idle polls");check(restored.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)==unchanged,"idle timer never rewrites components");
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            var dropped=net.neoforged.neoforge.common.CommonHooks.onPlayerTossEvent(actor,restored,false);check(dropped!=null&&player.get(score)==3,"native toss hook applies drop effects");dropped.setNoPickUpDelay();dropped.playerTouch(actor);
            var received=actor.getInventory().items.stream().filter(s->s.getItem() instanceof com.reality.neoforge.item.blueprint.BlueprintItem).findFirst().orElseThrow();check(bridge.ofItemStack(received).get(com.reality.core.id.VariableId.parse("functions:energy"))==11,"pickup modifies real received stack");
            var energy=com.reality.core.id.VariableId.parse("functions:energy");var before=received.copy();
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent(actor,net.minecraft.world.entity.EquipmentSlot.MAINHAND,net.minecraft.world.item.ItemStack.EMPTY,received));
            check(bridge.ofItemStack(received).get(energy)==12,"equip writes actual instance");
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent(actor,net.minecraft.world.entity.EquipmentSlot.MAINHAND,before,received));
            check(bridge.ofItemStack(received).get(energy)==12,"component change is not another equip or unequip");
            var oldEquipment=received.copy();actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);actor.getInventory().setItem(9,received);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent(actor,net.minecraft.world.entity.EquipmentSlot.MAINHAND,oldEquipment,net.minecraft.world.item.ItemStack.EMPTY));
            check(bridge.ofItemStack(received).get(energy)==13,"unequip finds surviving inventory item");check(bridge.ofItemStack(oldEquipment).get(energy)==12,"unequip never mutates old equipment snapshot");
            // The same hand can hold two genuinely different pieces in one server tick.
            var other=com.reality.neoforge.item.blueprint.BlueprintItem.create(com.reality.neoforge.item.blueprint.BlueprintItem.definition(received,level).orElseThrow());
            actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,other);double previousScore=player.get(score);other.getItem().use(level,actor,net.minecraft.world.InteractionHand.MAIN_HAND);check(player.get(score)==previousScore+1,"new physical item isn't suppressed by previous same-hand use");
            // Missing surviving equipment must reject the entire self-output, not mutate a stale copy.
            var absent=other.copy();actor.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent(actor,net.minecraft.world.entity.EquipmentSlot.OFFHAND,absent,net.minecraft.world.item.ItemStack.EMPTY));
            check(bridge.ofItemStack(absent).get(energy)==10,"missing moved instance preserves snapshot");
            // Exhausted/unrepresentable arithmetic is an action rejection, never a server exception.
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,other,tag->tag.putDouble("reality:durability_spent",Double.NaN));
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.durability(other,level,actor,true);check(!other.isEmpty(),"invalid durability input never crashes or destroys item");
            // Merely inheriting the held appearance must not run held timers while off-body.
            // Explicit independent ground timers are exercised by ExternalGroundGameTests.
            var timerRange=com.google.gson.JsonParser.parseString("{\"id\":\"ground-range\",\"type\":\"range\",\"priority\":1,\"region\":{\"subject\":\"self\",\"shape\":\"sphere\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\",\"centerX\":300,\"centerY\":80,\"centerZ\":300,\"radius\":2}}");board.getAsJsonArray("nodes").add(timerRange);
            for(var e:board.getAsJsonArray("edges")){var edge=e.getAsJsonObject();if(edge.get("from").getAsString().equals("tick"))edge.addProperty("to","ground-range");}
            board.getAsJsonArray("edges").add(com.google.gson.JsonParser.parseString("{\"from\":\"ground-range\",\"to\":\"out_tick\",\"port\":\"yes\"}"));ExternalContentDelivery.give(actor,doc,"functions");
            var groundStack=actor.getMainHandItem();var ground=new net.minecraft.world.entity.item.ItemEntity(level,300,80,300,groundStack);
            double clockBeforeGround=bridge.ofLevel(level).get(clock);com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,null,groundStack,ground);check(bridge.ofLevel(level).get(clock)==clockBeforeGround,"inherited ground appearance does not execute held timer");ground.discard();
            // Configured weapon damage must still pass through native cooldown and attribute modifiers.
            target.invulnerableTime=0;target.setHealth(10);actor.attackScale=.5f;actor.attack(target);check(Math.abs(target.getHealth()-7.6f)<.001,"attack cooldown scales configured damage");
            var attributes=actor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);var bonus=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("reality","test_damage_bonus");
            attributes.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(bonus,2,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            try{target.invulnerableTime=0;target.setHealth(10);actor.attackScale=1;actor.attack(target);check(target.getHealth()==2,"native additive damage bonuses preserved");check(attributes.getValue()==3,"authored weapon modifier never leaks into player attributes");}finally{attributes.removeModifier(bonus);}
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_FUNCTIONS_PASS air use, damage, durability, timer reload, 10000 idle polls without snapshots/writes, toss, pickup, equip identity and real unequip target");
        }finally{if(target!=null)target.discard();CreatorWorkbenchService.start(server,data);actor.discard();}
    }
    private static void giveRequest(Actor actor,long revision,UUID id){
        var body=new com.google.gson.JsonObject();body.addProperty("boardId","delivery-test");body.addProperty("requestId",id.toString());
        ExternalEditorService.handle(actor,new ExternalEditorRequestPayload(UUID.randomUUID(),ExternalEditorRequestPayload.Action.GIVE_CONTENT,revision,0,1,body.toString().getBytes(StandardCharsets.UTF_8)));
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void rule_commands_stop_and_resume_actual_events(GameTestHelper h) throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=data.resolve("rule-switch-test-"+UUID.randomUUID());
        var id=com.reality.core.id.VariableId.parse("editor_test:switch_value");
        var definition=new com.reality.core.variable.VariableDefinition(id,"开关测试数值",com.reality.core.variable.VariableType.FLOAT,0,0,10,"",com.reality.core.variable.VariableDomain.PLAYER,false,false);
        mod.getPlayerStateManager().saveDefinition(definition);
        var trigger=new com.reality.core.creator.graph.CardGraph.Node(UUID.randomUUID(),com.reality.core.creator.graph.CardGraph.Kind.TRIGGER,com.reality.core.creator.graph.CardGraph.Subject.PLAYER,"",com.reality.core.rule.condition.ComparisonOperator.GREATER_THAN,0,0,0);
        var effect=new com.reality.core.creator.graph.CardGraph.Node(UUID.randomUUID(),com.reality.core.creator.graph.CardGraph.Kind.ADD,com.reality.core.creator.graph.CardGraph.Subject.PLAYER,id.toString(),com.reality.core.rule.condition.ComparisonOperator.GREATER_THAN,-1,0,0);
        var graph=new com.reality.core.creator.graph.CardGraph(UUID.randomUUID(),"范围测试规则",com.reality.core.event.EventType.PLAYER_JOIN,"*",true,List.of(trigger,effect),List.of(new com.reality.core.creator.graph.CardGraph.Edge(trigger.id(),effect.id())));
        var catalog=new CreatorWorkspaceStore(isolated);catalog.replace(0,List.of(graph),Set.of(),mod.getPlayerStateManager().getVariableRegistry()::find);
        CreatorWorkbenchService.start(server,isolated);var actor=new Actor(level);
        var holder=com.reality.core.holder.SimpleVariableHolder.player(actor.getUUID().toString());holder.set(id,10);
        var event=com.reality.core.event.EventContext.builder(com.reality.core.event.EventType.PLAYER_JOIN,"test").withExecutor(holder).build();
        try {
            CreatorWorkbenchService.event(event);check(holder.get(id)==9,"enabled rule executes");
            server.getCommands().performPrefixedCommand(actor.createCommandSourceStack().withPermission(0),"reality rules disable "+graph.id());
            CreatorWorkbenchService.event(event);check(holder.get(id)==8,"non-OP cannot disable rule");
            server.getCommands().performPrefixedCommand(actor.createCommandSourceStack().withPermission(2),"reality rules disable 范围测试规则");
            CreatorWorkbenchService.event(event);check(holder.get(id)==8,"disabled rule stops subsequent effects");
            check(!new CreatorWorkspaceStore(isolated).catalog().graphs().getFirst().enabled(),"disabled state persists");
            CreatorWorkbenchService.start(server,isolated);CreatorWorkbenchService.event(event);check(holder.get(id)==8,"restart keeps rule disabled");
            server.getCommands().performPrefixedCommand(actor.createCommandSourceStack().withPermission(2),"reality rules enable "+graph.id());
            CreatorWorkbenchService.event(event);check(holder.get(id)==7,"enable resumes rule");
            long current=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong();
            try{CreatorWorkbenchService.setRuleEnabled(server,graph.id().toString(),false,current-1);throw new AssertionError("stale browser switch accepted");}catch(IllegalStateException expected){}
            check(CreatorWorkbenchService.ruleStatus(server).getAsJsonArray("rules").get(0).getAsJsonObject().get("enabled").getAsBoolean(),"stale switch preserves live state");
            RealityMod.LOGGER.info("RULE_SWITCH_INTEGRATION_PASS: denied player command, disable, persistence, enable, conflict");h.succeed();
        }finally{CreatorWorkbenchService.start(server,data);actor.discard();}
    }
}
