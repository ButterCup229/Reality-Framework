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
        final ExternalEditorGameTests.Actor actor;final java.nio.file.Path original,data;final Runnable unregister;
        final List<ExternalEditorReplyPayload> replies=new ArrayList<>();long revision=0;boolean closed;
        final List<String> notices=new ArrayList<>();
        final List<ItemBlueprintsPayload> itemPackets=new ArrayList<>();
        Fixture(GameTestHelper h)throws Exception{
            var server=h.getLevel().getServer();original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
            actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;
            actor.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),actor,net.minecraft.server.network.CommonListenerCookie.createInitial(actor.getGameProfile(),false)){
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet){capture(packet);}
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener){capture(packet);}
                private void capture(net.minecraft.network.protocol.Packet<?> packet){if(packet instanceof ClientboundCustomPayloadPacket custom&&custom.payload() instanceof ExternalEditorReplyPayload reply)replies.add(reply);if(packet instanceof ClientboundCustomPayloadPacket custom&&custom.payload() instanceof ItemBlueprintsPayload items)itemPackets.add(items);if(packet instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket chat)notices.add(chat.content().getString());}
            };
            unregister=ExternalEditorGameTests.onlineForTest(server,actor);var isolated=original.resolve("independent-rules-"+UUID.randomUUID());data=isolated;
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
        ExternalEditorReplyPayload boardToggle(boolean enabled,long controls){
            long draft=revision;revision=controls;try{var body=new JsonObject();body.addProperty("boardId",BOARD);body.addProperty("enabled",enabled);return send(ExternalEditorRequestPayload.Action.SET_RULE_ENABLED,body);}finally{revision=draft;}
        }
        void boardToggle(boolean enabled){var result=boardToggle(enabled,CreatorWorkbenchService.ruleStatus(actor.getServer()).get("revision").getAsLong());check(result.success(),new String(result.body(),StandardCharsets.UTF_8));}
        @Override public void close(){if(closed)return;closed=true;unregister.run();ExternalEditorService.start(actor.getServer(),original);CreatorWorkbenchService.start(actor.getServer(),original);actor.discard();}
    }

    private static JsonObject meals(){
        var doc=document();var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.addProperty("primaryEntryId","safe");
        board.add("nodes",JsonParser.parseString("""
          [{"id":"safe","type":"object","kind":"item","name":"安全餐","props":{"appearance":"minecraft:suspicious_stew"}},
           {"id":"safe-name","type":"function","ability":"name","parentId":"safe","params":{"displayName":"安全餐"}},
           {"id":"safe-eat","type":"function","ability":"eat","parentId":"safe","params":{"food":6,"saturation":7.2,"useTicks":2,"alwaysEdible":true,"consumeItem":true}},
           {"id":"danger","type":"object","kind":"item","name":"危险餐","props":{"appearance":"minecraft:suspicious_stew"}},
           {"id":"danger-name","type":"function","ability":"name","parentId":"danger","params":{"displayName":"危险餐"}},
           {"id":"danger-eat","type":"function","ability":"eat","parentId":"danger","params":{"food":-6,"saturation":-7.2,"useTicks":2,"alwaysEdible":true,"consumeItem":true}},
           {"id":"damage","type":"effect","effect":"native_value","nativeOperation":"damage","target":"actor","value":4},
           {"id":"speed","type":"effect","effect":"attribute","attribute":"movement_speed","attributeMode":"add","target":"actor","value":-0.25,"effectHostId":"damage"},
           {"id":"safe-stack","type":"function","ability":"stack","parentId":"safe","params":{"maxStackSize":1}},
           {"id":"danger-stack","type":"function","ability":"stack","parentId":"danger","params":{"maxStackSize":1}}]
          """));
        board.add("edges",JsonParser.parseString("""
          [{"from":"safe","to":"safe-name","port":"next","mount":true},{"from":"safe","to":"safe-eat","port":"next","mount":true},
           {"from":"danger","to":"danger-name","port":"next","mount":true},{"from":"danger","to":"danger-eat","port":"next","mount":true},
           {"from":"danger-eat","to":"damage","port":"next"},{"from":"danger-eat","to":"speed","port":"next"},
           {"from":"safe","to":"safe-stack","port":"next","mount":true},{"from":"danger","to":"danger-stack","port":"next","mount":true}]
          """));return doc;
    }
    @GameTest(template="empty",batch="independent_legacy_catalog",timeoutTicks=100)
    public static void unassigned_legacy_item_does_not_block_meal_publication_or_board_switches(GameTestHelper h)throws Exception{
        try(var fixture=new Fixture(h)){
            var server=h.getLevel().getServer();
            var legacy=com.reality.core.creator.content.ItemBlueprint.create();
            CreatorWorkbenchService.publishExternalItem(fixture.actor,legacy);
            fixture.save(meals());
            var catalog=fixture.ok(ExternalEditorRequestPayload.Action.LIST_RULES,new JsonObject());
            var legacyRow=catalog.getAsJsonArray("rules").asList().stream().map(JsonElement::getAsJsonObject)
                    .filter(row->row.get("id").getAsString().equals("content:"+legacy.id())).findFirst().orElseThrow();
            check(legacyRow.get("boardId").isJsonNull(),"legacy catalog exposes explicit null board ownership");

            var safe=UUID.fromString(fixture.action("safe","apply").get("id").getAsString());
            var danger=UUID.fromString(fixture.action("danger","apply").get("id").getAsString());
            check(!CreatorWorkbenchService.contentActive(server,safe)&&!CreatorWorkbenchService.contentActive(server,danger),"unassigned active content does not start a new board");
            fixture.boardToggle(true);
            fixture.action("safe","reload");
            fixture.action("danger","reload");
            fixture.action("safe","give");
            fixture.action("danger","give");
            for(var id:List.of(safe,danger)){
                long count=fixture.actor.getInventory().items.stream()
                        .filter(stack->com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).filter(id::equals).isPresent())
                        .mapToLong(net.minecraft.world.item.ItemStack::getCount).sum();
                check(count==1,"both meals generate once with unrelated legacy content present");
                check(CreatorWorkbenchService.findItem(server,id).orElseThrow().appearance().equals("minecraft:suspicious_stew"),"both meals retain their native appearance");
            }
            fixture.boardToggle(false);
            check(!CreatorWorkbenchService.contentActive(server,safe)&&!CreatorWorkbenchService.contentActive(server,danger),"board stop includes both meals");
            check(CreatorWorkbenchService.findItem(server,legacy.id()).orElseThrow().equals(legacy),"unassigned legacy item remains active and unchanged");
            fixture.action("safe","withdraw");
            fixture.action("danger","withdraw");
            check(!CreatorWorkbenchService.contentApplied(BOARD),"withdraw still works with null ownership elsewhere");

            fixture.save(document());
            fixture.action("p","apply");
            fixture.boardToggle(true);
            var world=RealityMod.getInstance().getHolderBridge().ofLevel(h.getLevel());
            var counter=VariableId.parse("independentqa:player");
            world.set(counter,0);
            ExternalRuleService.nativePlayerEvent(EventType.ON_JUMP,fixture.actor,"legacy-catalog-running");
            check(world.get(counter)==1,"player rule starts and executes with unassigned content present");
            fixture.boardToggle(false);
            ExternalRuleService.nativePlayerEvent(EventType.ON_JUMP,fixture.actor,"legacy-catalog-stopped");
            check(world.get(counter)==1,"player rule stops normally");
            fixture.action("p","reload");
            fixture.boardToggle(true);
            ExternalRuleService.nativePlayerEvent(EventType.ON_JUMP,fixture.actor,"legacy-catalog-restarted");
            check(world.get(counter)==2,"player rule reloads and restarts normally");
            check(CreatorWorkbenchService.findItem(server,legacy.id()).orElseThrow().equals(legacy),"player switches also preserve unassigned content");
            RealityMod.LOGGER.info("NULL_BOARD_OWNERSHIP_PASS legacy catalog, both meal apply/reload/give/stop/withdraw, player rule restart/execution, unrelated item preserved");
            h.succeed();
        }
    }
    @GameTest(template="empty",batch="independent_board_control",timeoutTicks=100)
    public static void whole_board_meals_generate_with_both_visuals_and_keep_new_components_in_sync(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            var doc=meals();f.save(doc);var safe=UUID.fromString(f.action("safe","apply").get("id").getAsString());var danger=UUID.fromString(f.action("danger","apply").get("id").getAsString());var server=h.getLevel().getServer();
            check(!CreatorWorkbenchService.contentActive(server,safe)&&!CreatorWorkbenchService.contentActive(server,danger),"first board application stays off");
            f.enabled("content:"+danger,true); // Reproduce the user's old split state, then repair using the real board request.
            long oldRevision=CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong();f.boardToggle(true);
            check(CreatorWorkbenchService.contentActive(server,safe)&&CreatorWorkbenchService.contentActive(server,danger),"one request starts both");
            check(!f.boardToggle(false,oldRevision).success(),"stale request cannot stop part of a board");
            f.action("safe","give");f.action("danger","give");
            for(var id:List.of(safe,danger)){
                var stacks=f.actor.getInventory().items.stream().filter(s->com.reality.neoforge.item.blueprint.BlueprintItem.id(s).filter(id::equals).isPresent()).toList();
                check(stacks.size()==1&&stacks.getFirst().getCount()==1,"one distinct physical meal per entry");
                var item=com.reality.neoforge.item.blueprint.BlueprintItem.definition(stacks.getFirst(),h.getLevel()).orElseThrow();
                check(item.appearance().equals("minecraft:suspicious_stew"),"both active definitions retain native texture");
                check(stacks.getFirst().getHoverName().getString().equals(id.equals(safe)?"安全餐":"危险餐"),"each meal retains its own name");
            }
            var synced=f.itemPackets.getLast();check(!synced.hints().inactive().contains(safe)&&!synced.hints().inactive().contains(danger),"client receives both active visual definitions");
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"new-item\",\"type\":\"object\",\"kind\":\"item\",\"name\":\"新增餐\",\"props\":{\"appearance\":\"minecraft:apple\"}}"));f.save(doc);
            var added=UUID.fromString(f.action("new-item","apply").get("id").getAsString());check(CreatorWorkbenchService.contentActive(server,added),"new component joins running board");
            f.boardToggle(false);for(var id:List.of(safe,danger,added))check(!CreatorWorkbenchService.contentActive(server,id),"stop covers all entries");
            f.action("safe","reload");f.action("danger","reload");check(!CreatorWorkbenchService.contentActive(server,safe)&&!CreatorWorkbenchService.contentActive(server,danger),"reload keeps stopped board stopped");
            f.actor.admin=false;check(!f.boardToggle(true,CreatorWorkbenchService.ruleStatus(server).get("revision").getAsLong()).success(),"board operation retains creator permission");f.actor.admin=true;
            f.boardToggle(true);check(CreatorWorkbenchService.contentActive(server,safe)&&CreatorWorkbenchService.contentActive(server,danger),"restart restores both visuals");
            RealityMod.LOGGER.info("WHOLE_BOARD_MEALS_PASS split-state repair, both physical identities/textures, one sync, stale revision, new component inheritance, stop/reload/restart and permissions");h.succeed();
        }
    }
    @GameTest(template="empty",batch="independent_board_mixed",timeoutTicks=100)
    public static void board_switch_includes_mixed_rule_types_and_rolls_back_a_failed_content_write(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h)){
            f.save(document());f.action("p","apply");f.boardToggle(true);
            var item=UUID.fromString(f.action("i","apply").get("id").getAsString());
            check(CreatorWorkbenchService.contentActive(f.actor.getServer(),item),"new item inherits running player rule");
            var file=f.data.resolve("content-applications.json");var saved=f.data.resolve("qa-applications.saved");
            java.nio.file.Files.move(file,saved);java.nio.file.Files.createDirectory(file);
            try{
                var failed=f.boardToggle(false,CreatorWorkbenchService.ruleStatus(f.actor.getServer()).get("revision").getAsLong());
                check(!failed.success(),"storage failure is reported");
                check(CreatorWorkbenchService.contentActive(f.actor.getServer(),item),"failed batch does not stop item");
                check(ExternalRuleService.rows().get(0).getAsJsonObject().get("enabled").getAsBoolean(),"player switch restored after content failure");
            }finally{java.nio.file.Files.delete(file);java.nio.file.Files.move(saved,file);}
            f.boardToggle(false);check(!CreatorWorkbenchService.contentActive(f.actor.getServer(),item),"item stopped");
            check(!ExternalRuleService.rows().get(0).getAsJsonObject().get("enabled").getAsBoolean(),"player stopped");
            f.action("p","withdraw");f.action("p","apply");check(!ExternalRuleService.rows().get(0).getAsJsonObject().get("enabled").getAsBoolean(),"reapplied player follows stopped board");
            f.boardToggle(true);f.action("p","withdraw");f.action("p","apply");check(ExternalRuleService.rows().get(0).getAsJsonObject().get("enabled").getAsBoolean(),"reapplied player follows running item");
            RealityMod.LOGGER.info("WHOLE_BOARD_MIXED_PASS player/item shared switch, new/reapplied branch inheritance, content IO failure restores switches");h.succeed();
        }
    }
    @GameTest(template="empty",batch="independent_meals",timeoutTicks=160)
    public static void two_meals_generate_and_settle_only_their_own_effects(GameTestHelper h)throws Exception{
        var f=new Fixture(h);var server=h.getLevel().getServer();var difficulty=h.getLevel().getDifficulty();
        Runnable cleanup=()->{server.setDifficulty(difficulty,true);com.reality.neoforge.item.blueprint.BlueprintItem.clear(f.actor);f.close();};
        try{
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL,true);f.actor.damageable=true;f.actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);f.actor.setNoGravity(true);
            // FakePlayer does not tick down the normal login damage protection.
            var spawn=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");spawn.setAccessible(true);spawn.setInt(f.actor,0);
            var doc=meals();f.save(doc);var safe=f.action("safe","apply");var danger=f.action("danger","apply");
            check(!safe.get("id").equals(danger.get("id")),"same appearance has independent content identity");
            f.enabled("content:"+safe.get("id").getAsString(),true);f.enabled("content:"+danger.get("id").getAsString(),true);
            var nodes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
            nodes.get(2).getAsJsonObject().getAsJsonObject("params").addProperty("food",19);f.save(doc);
            var request=f.request("safe","give",UUID.randomUUID());f.ok(ExternalEditorRequestPayload.Action.GIVE_CONTENT,request);var safeStack=f.actor.getMainHandItem();
            f.ok(ExternalEditorRequestPayload.Action.GIVE_CONTENT,request);f.action("danger","give");var dangerStack=f.actor.getMainHandItem();
            check(f.actor.getInventory().items.stream().filter(s->!s.isEmpty()).count()==2,"both generated, duplicate receipt did not give twice");
            check(!net.minecraft.world.item.ItemStack.isSameItemSameComponents(safeStack,dangerStack),"different meals do not merge");
            check(safeStack.getHoverName().getString().equals("安全餐")&&dangerStack.getHoverName().getString().equals("危险餐"),"independent names");
            var occupied=new ArrayList<Integer>();for(int slot=0;slot<f.actor.getInventory().items.size();slot++)if(f.actor.getInventory().getItem(slot).isEmpty()){occupied.add(slot);f.actor.getInventory().setItem(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE,64));}
            check(!f.send(ExternalEditorRequestPayload.Action.GIVE_CONTENT,f.request("danger","give",UUID.randomUUID())).success(),"full inventory refuses generation without overwriting");
            for(int slot:occupied)f.actor.getInventory().setItem(slot,net.minecraft.world.item.ItemStack.EMPTY);
            f.actor.getInventory().selected=f.actor.getInventory().items.indexOf(safeStack);f.actor.getFoodData().setFoodLevel(10);f.actor.getFoodData().setSaturation(0);f.actor.setHealth(20);
            safeStack.use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);
            h.onEachTick(()->{if(!f.closed){if(f.actor.isUsingItem())f.actor.stepUse();else{f.actor.tickCount++;f.actor.aiStep();f.actor.getFoodData().tick(f.actor);}}});
            h.runAfterDelay(6,()->{try{
                check(f.actor.getFoodData().getFoodLevel()==16,"safe meal uses applied +6, never unsaved +19 or other meal -6");check(f.actor.getHealth()==20,"safe meal never runs danger output");
                check(f.actor.getMainHandItem().isEmpty(),"safe consumed exactly once");f.actor.getInventory().selected=f.actor.getInventory().items.indexOf(dangerStack);
                f.actor.getFoodData().setFoodLevel(20);f.actor.getFoodData().setSaturation(7.2f);dangerStack.use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(12,()->{try{
                check(f.actor.getFoodData().getFoodLevel()==14&&f.actor.getFoodData().getSaturationLevel()<.00001,"negative food settles before separate outputs");
                check(f.actor.getHealth()==20,"invalid speed rejects the whole output plan, including damage");
                check(f.notices.stream().anyMatch(s->s.contains("当前基础值")&&s.contains("movement_speed")&&s.contains("结果 -")&&s.contains("整组效果未执行")),"author receives exact runtime rejection: "+f.notices);
                f.action("danger","give");f.actor.getMainHandItem().use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(18,()->{try{
                check(f.notices.stream().filter(s->s.contains("物品效果执行失败")).count()==1,"repeated errors do not spam author chat");
                com.reality.neoforge.item.blueprint.BlueprintEventTransaction.clear(); // Test permission independently of the throttle.
                f.action("danger","give");f.actor.admin=false;f.actor.getMainHandItem().use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(24,()->{try{
                check(f.notices.stream().filter(s->s.contains("物品效果执行失败")).count()==1,"non-author receives no rule diagnostics");f.actor.admin=true;
                nodes.get(7).getAsJsonObject().addProperty("value",-0.025);f.save(doc);f.action("danger","reload");f.action("danger","give");
                f.actor.getFoodData().setFoodLevel(20);f.actor.getFoodData().setSaturation(7.2f);f.actor.getMainHandItem().use(h.getLevel(),f.actor,InteractionHand.MAIN_HAND);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(32,()->{try{
                check(f.actor.getHealth()==16,"valid direct eat output damages exactly once after last item consumed; health="+f.actor.getHealth());
                check(Math.abs(f.actor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).getBaseValue()-.075)<.00001,"valid speed decrement commits alongside damage");
                check(f.actor.getFoodData().getFoodLevel()==14&&f.actor.getMainHandItem().isEmpty(),"danger nutrition and consumption remain independent");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(122,()->{try{
                check(f.actor.getFoodData().getFoodLevel()==14&&f.actor.getHealth()==16,"normal difficulty native ticks do not restore food or repeat outputs");
                check(Math.abs(f.actor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).getBaseValue()-.075)<.00001,"no repeated speed decrement");
                RealityMod.LOGGER.info("INDEPENDENT_MEALS_PASS two identities, same appearance, snapshots, no merge/replay, full inventory, real +/-food, invalid plan notice, corrected damage/speed and 90 subsequent native ticks");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="independent_peaceful",timeoutTicks=40)
    public static void peaceful_native_regeneration_restores_negative_food(GameTestHelper h)throws Exception{
        var f=new Fixture(h);var server=h.getLevel().getServer();var difficulty=h.getLevel().getDifficulty();var rules=h.getLevel().getGameRules();boolean regeneration=rules.getBoolean(net.minecraft.world.level.GameRules.RULE_NATURAL_REGENERATION);
        try{
            server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL,true);rules.getRule(net.minecraft.world.level.GameRules.RULE_NATURAL_REGENERATION).set(true,server);
            f.actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);f.actor.setNoGravity(true);f.actor.setHealth(20);f.actor.getFoodData().setFoodLevel(20);
            var result=com.reality.core.creator.content.FoodSettlement.apply(20,0,new com.reality.core.creator.content.ItemBlueprint.Food(-6,0,2,true,true));
            f.actor.getFoodData().setFoodLevel(result.hunger());check(result.hunger()==14,"negative food lowers hunger");
            for(int tick=1;tick<=60;tick++){f.actor.tickCount=tick;f.actor.aiStep();}
            check(f.actor.getFoodData().getFoodLevel()==20,"vanilla peaceful player ticks gradually restore hunger without eating again");
            RealityMod.LOGGER.info("PEACEFUL_FOOD_PASS negative settlement 20 to 14, vanilla aiStep restores to 20 in 60 ticks");h.succeed();
        }finally{rules.getRule(net.minecraft.world.level.GameRules.RULE_NATURAL_REGENERATION).set(regeneration,server);server.setDifficulty(difficulty,true);f.close();}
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
