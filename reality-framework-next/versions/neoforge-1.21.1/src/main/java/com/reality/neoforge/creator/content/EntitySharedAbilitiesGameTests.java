package com.reality.neoforge.creator.content;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.EntitySharedAbilities;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.BlueprintEntityRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Isolated real-server tests. Excluded from release JAR by the existing GameTests rule. */
@GameTestHolder("reality_entity_abilities_qa") @PrefixGameTestTemplate(false)
public final class EntitySharedAbilitiesGameTests {
    private static void check(boolean ok,String label){if(!ok)throw new GameTestAssertException(label);}
    private static EntityBlueprint definition(String board,EntitySharedAbilities abilities){
        var node=UUID.nameUUIDFromBytes((board+":root").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new EntityBlueprint(CreatorWorkbenchService.contentId(board),"生物共享能力 QA","minecraft:pig",
                new CanvasItemProgram(List.of(new CanvasItemProgram.Node(node,"生物","minecraft:pig",null,true,List.of(),0,List.of()))),
                Map.of(node,EntityBlueprint.Properties.defaults()),Map.of(),List.of(),EntityBlueprint.SharedBody.inherit(),abilities);
    }
    private static void install(ExternalEditorGameTests.Actor actor,String board,EntitySharedAbilities abilities)throws Exception{
        var definition=definition(board,abilities);CreatorWorkbenchService.publishExternalEntity(actor,definition,List.of());
        CreatorWorkbenchService.appliedContent(actor,board,"entity",definition.name());
        CreatorWorkbenchService.setRuleEnabled(actor.getServer(),"content:"+definition.id(),true,-1);
    }
    @GameTest(template="empty",batch="entity_shared_abilities",timeoutTicks=80)
    public static void attributes_are_owned_transient_idempotent_and_restore(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var online=ExternalEditorGameTests.onlineForTest(server,actor);var pig=new Pig(EntityType.PIG,level);String board=UUID.randomUUID().toString();
        try{
            CreatorWorkbenchService.start(server,original.resolve("entity-shared-"+board));
            var config=new EntitySharedAbilities.Attributes(2,6,3,.25,16);install(actor,board,new EntitySharedAbilities(config,null));
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,CreatorWorkbenchService.contentId(board));pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"test mob joins");
            double nativeSpeed=pig.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue(),nativeRange=pig.getAttribute(Attributes.FOLLOW_RANGE).getBaseValue();
            var foreign=ResourceLocation.parse("othermod:entity_qa_armor");pig.getAttribute(Attributes.ARMOR).addTransientModifier(new AttributeModifier(foreign,3,AttributeModifier.Operation.ADD_VALUE));pig.setHealth(7);pig.getPersistentData().putInt("foreign_data",37);var uuid=pig.getUUID();
            for(int i=0;i<100;i++)NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(pig));
            check(Math.abs(pig.getAttributeValue(Attributes.MOVEMENT_SPEED)-nativeSpeed*2)<.00001,"movement multiplier applied once");
            check(pig.getAttributeValue(Attributes.ARMOR)==9&&pig.getAttributeValue(Attributes.ARMOR_TOUGHNESS)==3,"armor and toughness preserve foreign modifier");
            check(pig.getAttributeValue(Attributes.FOLLOW_RANGE)==nativeRange+16&&pig.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)==.25,"tracking and knockback modifiers active");
            check(pig.getHealth()==7&&pig.getUUID().equals(uuid)&&pig.getPersistentData().getInt("foreign_data")==37,"no healing, identity or foreign-data rewrite");
            var saved=new net.minecraft.nbt.CompoundTag();pig.save(saved);check(!saved.toString().contains("entity_shared/"),"owned modifiers are transient, not baked into saved attributes");
            install(actor,board,new EntitySharedAbilities(new EntitySharedAbilities.Attributes(.5,2,0,0,0),null));NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(pig));
            check(Math.abs(pig.getAttributeValue(Attributes.MOVEMENT_SPEED)-nativeSpeed*.5)<.00001&&pig.getAttributeValue(Attributes.ARMOR)==5,"hot replacement replaces own contribution");
            CreatorWorkbenchService.setRuleEnabled(server,"content:"+CreatorWorkbenchService.contentId(board),false,-1);NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(pig));
            check(pig.getAttributeValue(Attributes.MOVEMENT_SPEED)==nativeSpeed&&pig.getAttributeValue(Attributes.ARMOR)==3&&pig.getAttributeValue(Attributes.FOLLOW_RANGE)==nativeRange,"disable restores native values and leaves foreign modifier");
            CreatorWorkbenchService.setRuleEnabled(server,"content:"+CreatorWorkbenchService.contentId(board),true,-1);NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(pig));CreatorWorkbenchService.withdrawContent(actor,board);NeoForge.EVENT_BUS.post(new EntityTickEvent.Pre(pig));
            check(pig.getAttributeValue(Attributes.ARMOR)==3&&!pig.isRemoved()&&pig.getHealth()==7,"withdraw cleans ability, retains body and health");
            RealityMod.LOGGER.info("ENTITY_SHARED_ATTRIBUTES_PASS multiplier, additive attributes, idempotence, hot replacement, no persisted modifier, disable/withdraw restoration");h.succeed();
        }finally{pig.discard();online.run();actor.discard();CreatorWorkbenchService.start(server,original);}
    }
    @GameTest(template="empty",batch="entity_shared_abilities",timeoutTicks=80)
    public static void shared_navigation_modes_and_native_restore(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var online=ExternalEditorGameTests.onlineForTest(server,actor);var pig=new Pig(EntityType.PIG,level);String board=UUID.randomUUID().toString();
        try{
            CreatorWorkbenchService.start(server,original.resolve("entity-ai-"+board));install(actor,board,new EntitySharedAbilities(null,EntitySharedAbilities.Ai.defaults()));
            for(int x=-16;x<=16;x++)for(int z=-16;z<=16;z++)level.setBlock(h.absolutePos(new BlockPos(x,0,z)),Blocks.STONE.defaultBlockState(),3);
            actor.moveTo(h.absolutePos(new BlockPos(6,1,1)).getBottomCenter());level.addNewPlayer(actor);pig.moveTo(h.absolutePos(new BlockPos(1,1,1)).getBottomCenter());pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,CreatorWorkbenchService.contentId(board));check(level.addFreshEntity(pig),"AI test mob joins");
            // Spawn/moveTo does not run collision or establish onGround. Resolve a real downward
            // movement against the fixture floor before invoking GroundPathNavigation in this tick.
            pig.move(net.minecraft.world.entity.MoverType.SELF,new net.minecraft.world.phys.Vec3(0,-.1,0));
            check(pig.onGround(),"AI fixture has real ground contact before native navigation");
            Goal goal=pig.goalSelector.getAvailableGoals().stream().map(g->g.getGoal()).filter(g->g.getClass().getSimpleName().equals("SharedMovementGoal")).findFirst().orElseThrow();
            check(!goal.canUse(),"native mode leaves custom movement inactive");
            install(actor,board,new EntitySharedAbilities(null,new EntitySharedAbilities.Ai("follow",32,2,1.2,20)));pig.tickCount+=20;check(goal.canUse(),"follow selects nearby actual player");goal.start();goal.tick();
            check(pig.getNavigation().getPath()!=null,"follow creates native path, not teleport");check(goal.canContinueToUse(),"same shared mode continues");
            actor.moveTo(pig.position().add(1,0,0));goal.tick();check(pig.getNavigation().isDone(),"follow stops within configured distance");
            install(actor,board,new EntitySharedAbilities(null,new EntitySharedAbilities.Ai("stationary",32,2,1,20)));check(!goal.canContinueToUse(),"mode change invalidates old movement goal");goal.stop();pig.tickCount+=20;check(goal.canUse(),"stationary is active without choosing observer");goal.start();goal.tick();check(pig.getNavigation().isDone(),"stationary stops native navigation");pig.setTarget(actor);check(pig.getTarget()==null,"stationary suppresses native attack target without noAI flag");check(!pig.isNoAi(),"native noAI flag untouched");goal.stop();
            install(actor,board,new EntitySharedAbilities(null,new EntitySharedAbilities.Ai("flee",32,2,1,20)));actor.moveTo(pig.position().add(4,0,0));pig.tickCount+=20;check(goal.canUse(),"flee selects nearby player");goal.start();goal.tick();check(pig.getNavigation().getPath()!=null,"flee asks native navigation for an away path");goal.stop();
            CreatorWorkbenchService.setRuleEnabled(server,"content:"+CreatorWorkbenchService.contentId(board),false,-1);pig.tickCount+=20;check(!goal.canUse(),"disabled content no longer owns AI");pig.setTarget(actor);check(pig.getTarget()==actor,"native target assignment restored after disable");
            RealityMod.LOGGER.info("ENTITY_SHARED_AI_PASS native unchanged, follow path and stop distance, stationary target guard, flee path, hot mode cancellation, disable restores targeting");h.succeed();
        }finally{pig.discard();level.removePlayerImmediately(actor,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);online.run();actor.discard();CreatorWorkbenchService.start(server,original);}
    }
}
