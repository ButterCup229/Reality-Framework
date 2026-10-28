package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_target_lists_qa") @PrefixGameTestTemplate(false)
public final class PlayerTargetListGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static final class Probe extends Arrow{Probe(Level level){super(EntityType.ARROW,level);}boolean accepts(Entity target){return canHitEntity(target);}}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[
          {"id":"targetqa:eligible","name":"目标资格","domain":"player","initial":0},
          {"id":"targetqa:blocked","name":"目标禁入","domain":"player","initial":0}],
          "canvas":{"boards":[{"id":"target-policy","name":"目标名单","nodes":[
            {"id":"root","type":"object","kind":"player","props":{}},
            {"id":"policy","type":"effect","effect":"behavior","target":"actor","behaviorAction":"hurt_player","behaviorDecision":"deny",
             "behaviorTargets":{"whitelist":{"enabled":true,"mode":"all","ids":[],"conditions":[{"source":"target","ref":"targetqa:eligible","op":"has","right":"number","value":0}]},
                                "blacklist":{"enabled":true,"mode":"all","ids":[],"conditions":[{"source":"target","ref":"targetqa:blocked","op":"has","right":"number","value":0}]}}}],
            "edges":[{"from":"root","to":"policy","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    private static JsonObject policy(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject();}
    @GameTest(template="empty",batch="player_target_lists",timeoutTicks=60)
    public static void target_values_block_picking_interaction_and_blacklist_priority(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var b=new ExternalEditorGameTests.Actor(level);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);var doc=document();var arrow=new Probe(level);arrow.setOwner(a);
        try{
            ExternalRuleService.start(server,data.resolve("target-list-"+UUID.randomUUID()));
            var published=ExternalRuleService.publish(a,doc,"target-policy");String rule="external:"+published.get("id").getAsString();
            var states=mod.getPlayerStateManager().getPlayerStateService();var registry=mod.getPlayerStateManager().getVariableRegistry();var eligible=registry.find(VariableId.parse("targetqa:eligible")).orElseThrow();var blocked=registry.find(VariableId.parse("targetqa:blocked")).orElseThrow();
            var own=states.getOrCreate(a.getUUID());own.set(eligible,1);
            check(!PlayerContacts.canAttack(a,b)&&!arrow.accepts(b)&&states.get(b.getUUID()).isEmpty(),"actor qualification cannot substitute for target or create target variables");
            var target=states.getOrCreate(b.getUUID());target.set(eligible,0);
            check(PlayerContacts.canAttack(a,b)&&arrow.accepts(b),"has accepts an explicitly bound zero on the target");
            PlayerBehaviorEvents.syncContactState(a);var state=(PlayerContactState)(Object)a;
            check(state.reality$contactPolicy().allows(CanvasPlayerBehavior.Action.HURT_PLAYER,"minecraft:player",b.getUUID()),"resolved target whitelist reaches native metadata");
            check(!state.reality$contactPolicy().toTag().toString().contains("targetqa:"),"metadata contains no variable IDs, predicates or private values");
            target.set(blocked,0);check(!PlayerContacts.canAttack(a,b)&&!arrow.accepts(b),"blacklist wins over matching whitelist, even bound zero");
            PlayerBehaviorEvents.syncContactState(a);check(!state.reality$contactPolicy().allows(CanvasPlayerBehavior.Action.HURT_PLAYER,"minecraft:player",b.getUUID()),"target-only change refreshes client eligibility");
            target.remove(blocked.id());var condition=policy(doc).getAsJsonObject("behaviorTargets").getAsJsonObject("whitelist").getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("op",">=");condition.addProperty("value",20);ExternalRuleService.publish(a,doc,"target-policy");
            check(!PlayerContacts.canAttack(a,b),"threshold reads target current number");target.set(eligible,21);check(PlayerContacts.canAttack(a,b),"same-tick target change takes effect without a permanent grant");
            ExternalRuleService.start(server,data.resolve("target-list-block-"+UUID.randomUUID()));
            var node=policy(doc);node.addProperty("behaviorAction","block_contact");node.addProperty("behaviorDecision","allow");
            node.add("behaviorTargets",JsonParser.parseString("""
                {"whitelist":{"enabled":true,"ids":["minecraft:stone","minecraft:chest"],"conditions":[],"mode":"all"},
                 "blacklist":{"enabled":true,"ids":["minecraft:chest"],"conditions":[],"mode":"all"}}
                """));
            published=ExternalRuleService.publish(a,doc,"target-policy");rule="external:"+published.get("id").getAsString();
            var dirt=h.absolutePos(new BlockPos(1,3,1));var chest=dirt.east();var stone=chest.east();level.setBlockAndUpdate(dirt,Blocks.DIRT.defaultBlockState());level.setBlockAndUpdate(chest,Blocks.CHEST.defaultBlockState());level.setBlockAndUpdate(stone,Blocks.STONE.defaultBlockState());
            var start=Vec3.atCenterOf(dirt).add(-1,0,0);var end=start.add(5,0,0);a.setPos(start.add(0,-.5,0));
            var hit=level.clip(new ClipContext(start,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,a));check(hit.getBlockPos().equals(stone),"selection skips both non-whitelisted dirt and blacklisted chest");
            check(level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,a)).getBlockPos().equals(dirt),"physical collision ray still sees dirt");
            check(!a.gameMode.destroyBlock(dirt)&&!a.gameMode.destroyBlock(chest)&&a.gameMode.destroyBlock(stone),"real break respects block whitelist and blacklist");
            var click=new BlockHitResult(Vec3.atCenterOf(chest),Direction.WEST,chest,false);
            check(a.gameMode.useItemOn(a,level,ItemStack.EMPTY,InteractionHand.MAIN_HAND,click)==InteractionResult.FAIL,"blacklisted chest cannot be opened by a direct use packet path");
            check(!level.noCollision(a,new AABB(dirt).deflate(.05))&&!a.noPhysics,"block target filtering does not enable phasing");
            PlayerBehaviorEvents.syncContactState(a);var client=state.reality$contactPolicy();
            check(client.allows(CanvasPlayerBehavior.Action.BLOCK_CONTACT,"minecraft:stone",null)&&!client.allows(CanvasPlayerBehavior.Action.BLOCK_CONTACT,"minecraft:chest",null),"client static ID policy matches server");
            ExternalRuleService.setEnabled(rule,false);check(PlayerContacts.canUseBlock(a,level,dirt,true)&&level.clip(new ClipContext(start,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,a)).getBlockPos().equals(dirt),"rule switch restores selection and operations");
            RealityMod.LOGGER.info("PLAYER_TARGET_LIST_PASS actual target values, zero binding, whitelist/blacklist priority, current changes, resolved-only metadata, outline versus collider, native break/use and rule switch");h.succeed();
        }finally{arrow.discard();a.discard();b.discard();unregister.run();ExternalRuleService.start(server,data);}
    }
    private PlayerTargetListGameTests(){}
}
