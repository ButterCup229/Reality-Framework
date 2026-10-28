package com.reality.neoforge.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.player.ExternalPlayerViewGameTests;
import com.reality.neoforge.creator.player.PlayerContacts;
import com.reality.neoforge.creator.player.PlayerViewTracker;
import com.reality.neoforge.creator.render.PublishedPeekGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.BlueprintEntityRuntime;
import com.reality.neoforge.network.peek.PeekRequestPayload;
import com.reality.neoforge.peek.PeekProjectionService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** One bounded batch for new read-only projections and the existing shared-body AI bridge. */
@GameTestHolder("reality_asset_closure_qa") @PrefixGameTestTemplate(false)
public final class ExternalAssetClosureGameTests {
    @GameTest(template="empty",batch="asset_original_peek",timeoutTicks=90)
    public static void existing_physical_peek_contract(GameTestHelper h)throws Exception{
        PublishedPeekGameTests.actual_survival_sources_project_without_mutating_gameplay(h);
    }
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject node(JsonObject doc,String id){return board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->id.equals(n.get("id").getAsString())).findFirst().orElseThrow();}
    private static void attitude(JsonObject doc,String owner,String value){
        board(doc).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\""+owner+"-attitude\",\"type\":\"function\",\"ability\":\"attitude\",\"parentId\":\""+owner+"\",\"params\":{\"attitude\":\""+value+"\"}}"));
        board(doc).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+owner+"\",\"to\":\""+owner+"-attitude\",\"port\":\"next\",\"mount\":true}"));
    }
    @GameTest(template="empty",batch="asset_extended_peek",timeoutTicks=120)
    public static void ground_player_equipment_and_attitude_share_only_real_gameplay(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("asset-closure-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);a.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);var spawned=new ArrayList<Entity>();CreatorWorkbenchService.start(server,data);
        try{
            for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);}
            var origin=h.absolutePos(new BlockPos(1,2,1)).getCenter();a.setPos(origin);b.setPos(origin.add(2,0,0));
            level.addNewPlayer(a);level.addNewPlayer(b);
            var entityDoc=ExternalEntityContentGameTests.document();attitude(entityDoc,"root","ignore");attitude(entityDoc,"changed","hostile");
            board(entityDoc).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ghost\",\"type\":\"function\",\"ability\":\"physics\",\"parentId\":\"changed\",\"params\":{\"passable\":true}}"));
            board(entityDoc).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"changed\",\"to\":\"ghost\",\"port\":\"next\",\"mount\":true}"));
            ExternalContentDelivery.give(a,entityDoc,"entity-content");var entityDef=ExternalContentCompiler.compile(entityDoc,"entity-content").entity();
            var mob=EntityType.PIG.create(level);mob.setPos(origin.add(0,0,2));mob.setNoGravity(true);mob.getPersistentData().putUUID(BlueprintEntityRuntime.ID,entityDef.id());check(level.addFreshEntity(mob),"native mob added");spawned.add(mob);
            var san=VariableId.parse("entitycontent:san");mod.getHolderBridge().ofPlayer(a).set(san,50);mod.getHolderBridge().ofPlayer(b).set(san,10);
            var speed=mob.getAttributeValue(Attributes.MOVEMENT_SPEED);var health=mob.getHealth();
            check(PlayerContacts.canCollide(a,mob)&&PlayerContacts.canCollide(mob,a),"normal observer retains native contact gate");
            check(!PlayerContacts.canCollide(b,mob)&&!PlayerContacts.canCollide(mob,b),"alternate observer disables both push directions only for this pair");
            mob.setTarget(a);check(mob.getTarget()==null,"ignored player cannot become native attack target");
            mob.setTarget(b);check(mob.getTarget()==b,"hostile player is accepted without separate body");
            var goal=mob.goalSelector.getAvailableGoals().stream().map(net.minecraft.world.entity.ai.goal.WrappedGoal::getGoal).filter(g->g.getClass().getSimpleName().equals("PerPlayerHostileGoal")).findFirst().orElseThrow();
            check(goal.canUse(),"authoring attitude participates in existing hostile search");goal.start();check(mob.getTarget()==b,"only eligible player is pursued");
            mod.getHolderBridge().ofPlayer(b).set(san,50);check(!goal.canContinueToUse(),"current values revoke pursuit");goal.stop();
            check(PlayerContacts.canCollide(b,mob),"current values restore contact without changing body");
            check(mob.getAttributeValue(Attributes.MOVEMENT_SPEED)==speed&&mob.getHealth()==health,"attitude never rewrites speed or life ratio");

            var dropDoc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"entitycontent:san","domain":"player","initial":50}],"canvas":{"boards":[{"id":"peek-drop","name":"drop","values":{},"nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
                {"id":"low","type":"check","mode":"all","priority":2,"conditions":[{"source":"actor","ref":"entitycontent:san","op":"<","value":20}]},
                {"id":"other","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}}],"edges":[{"from":"root","to":"low","port":"next"},{"from":"low","to":"other","port":"yes"}]}]}}}}
                """).getAsJsonObject();
            ExternalContentDelivery.give(a,dropDoc,"peek-drop");var carried=a.getMainHandItem().copy();
            b.setItemSlot(EquipmentSlot.OFFHAND,carried.copy());
            var drop=new net.minecraft.world.entity.item.ItemEntity(level,origin.x+1,origin.y,origin.z,carried.copy());drop.setNoGravity(true);check(level.addFreshEntity(drop),"native drop added");spawned.add(drop);
            ExternalRuleService.publish(a,ExternalPlayerViewGameTests.document(),"player-view-qa");
            mod.getHolderBridge().ofPlayer(a).set(VariableId.parse("playerviewqa:sight"),0);mod.getHolderBridge().ofPlayer(b).set(VariableId.parse("playerviewqa:san"),20);
            var window=PublishedPeekGameTests.document();var studio=window.getAsJsonObject("privateContent").getAsJsonObject("studio");
            studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"playerviewqa:sight\",\"domain\":\"player\",\"initial\":0}"));
            node(window,"peek").getAsJsonArray("peekOverrides").add(JsonParser.parseString("{\"source\":\"observer\",\"ref\":\"playerviewqa:sight\",\"value\":1}"));
            ExternalContentDelivery.give(a,window,"published-peek");
            var before=drop.getItem().copy();var equipment=b.getOffhandItem().copy();var entityData=mob.getPersistentData().copy();
            var reply=PeekProjectionService.project(a,new PeekRequestPayload(19,0,BlockPos.ZERO,List.of(),List.of(drop.getUUID(),b.getUUID(),mob.getUUID())));
            check(reply.items().get(drop.getUUID()).appearance().equals("minecraft:diamond"),"drop uses alternate visual input");
            var player=reply.players().get(b.getUUID());check(player.equipment().get("offhand").appearance().equals("minecraft:diamond"),"equipment uses the same observer overlay");
            check(player.entries().stream().anyMatch(e->e.kind().equals("value")&&e.value()==20),"alternate observer may see explicitly authorised target number");
            check(PlayerViewTracker.project(a,b).isEmpty(),"peek does not contaminate ordinary player display cache");
            check(ItemStack.matches(before,drop.getItem())&&ItemStack.matches(equipment,b.getOffhandItem())&&entityData.equals(mob.getPersistentData()),"query does not mutate stacks or entity NBT");
            check(mob.getTarget()==null&&mob.getAttributeValue(Attributes.MOVEMENT_SPEED)==speed,"alternate view does not run hostile AI");
            CreatorWorkbenchService.start(server,data);check(BlueprintEntityRuntime.definition(mob).hasAttitude(),"attitude survives saved catalog reload");
            RealityMod.LOGGER.info("ASSET_CLOSURE_PASS read-only player/drop/equipment, isolated display cache, current-value attitude, native pursuit and persisted definition; no GPU assertion");h.succeed();
        }finally{
            spawned.forEach(Entity::discard);for(var p:List.of(a,b)){PlayerViewTracker.logout(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(p));p.discard();}online.run();CreatorWorkbenchService.start(server,original);
        }
    }
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="asset_wait_recovery",timeoutTicks=30)
    public static void creator_recovery_is_explicit_and_revocation_blocks_mutation(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var data=original.resolve("recovery-closure-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;long now=server.overworld().getGameTime();
        var row=new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),actor.getUUID(),"minecraft:overworld",now,now+200,0,"recovery-test",false,null,"EXECUTING","uncertain");
        var store=new CanvasDeferredStore(data);store.replace(store.catalog(),List.of(row));
        try{
            CreatorWorkbenchService.start(server,data);var recovery=com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.recovery(server,row.id()).orElseThrow();
            actor.admin=false;try{com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.abandon(actor,row.id(),recovery.token(),"revoked");throw new GameTestAssertException("revoked author changed queue");}catch(IllegalStateException expected){check(expected.getMessage().contains("权限"),"revocation checked before mutation");}
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().equals(List.of(row)),"unauthorised operation leaves rows intact");
            actor.admin=true;long scans=com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.sourceScanCount();
            var receipt=com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.abandon(actor,row.id(),recovery.token(),"reviewed uncertain wait");
            check(receipt.branches()==1&&java.nio.file.Files.isRegularFile(data.resolve(receipt.archive())),"author gets durable audit receipt");
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"runtime index follows saved queue immediately");
            check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.sourceScanCount()==scans,"abandonment never searches inventory or replays");
            CreatorWorkbenchService.start(server,data);check(com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.rows().isEmpty(),"abandoned output cannot return after reload");
            RealityMod.LOGGER.info("WAIT_RECOVERY_NATIVE_PASS revoked OP rejected, uncertain group archived before abandonment, runtime index and reload agree, no source scan or replay");h.succeed();
        }finally{actor.discard();CreatorWorkbenchService.start(server,original);}
    }
}
