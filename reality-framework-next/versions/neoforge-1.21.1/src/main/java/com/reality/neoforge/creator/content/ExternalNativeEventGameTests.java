package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.effect.ExternalPotionGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintEquipmentRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_native_events_qa") @PrefixGameTestTemplate(false)
public final class ExternalNativeEventGameTests {
    private static final List<String> EVENTS=List.of("equipment_tick","block_hit","potion_drink","potion_hit","potion_pulse","use_air","use","interact");
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject rules(){
        var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[],\"canvas\":{\"boards\":[{\"id\":\"native-events\",\"name\":\"原生入口\",\"scope\":\"event\",\"nodes\":[{\"id\":\"root\",\"type\":\"object\",\"kind\":\"world\",\"props\":{}}],\"edges\":[]}]}}}}").getAsJsonObject();
        var studio=document.getAsJsonObject("privateContent").getAsJsonObject("studio");var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        for(String event:EVENTS){
            studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"nativeqa:"+event+"\",\"domain\":\"world\",\"initial\":0}"));
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\""+event+"\",\"type\":\"trigger\",\"event\":\""+event+"\"}"));
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out-"+event+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"nativeqa:"+event+"\",\"value\":1}"));
            for(String[] edge:List.of(new String[]{"root",event},new String[]{event,"out-"+event}))board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+edge[0]+"\",\"to\":\""+edge[1]+"\",\"port\":\"next\"}"));
        }return document;
    }
    private static ItemStack brew(Item item){var stack=new ItemStack(item);stack.set(DataComponents.POTION_CONTENTS,new PotionContents(Optional.empty(),Optional.empty(),List.of(new MobEffectInstance(MobEffects.DAMAGE_BOOST,200),new MobEffectInstance(MobEffects.MOVEMENT_SPEED,200))));return stack;}
    @GameTest(template="empty",batch="native_events",timeoutTicks=60)
    public static void vanilla_equipment_shield_drink_splash_cloud_and_unsubscribed_blueprint(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var path=data.resolve("native-events-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var leave=ExternalEditorGameTests.onlineForTest(server,actor);
        var targets=new ArrayList<Entity>();var center=h.absoluteVec(new Vec3(1,2,1));var difficulty=level.getDifficulty();
        try{
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL,true);
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());CreatorWorkbenchService.start(server,path);ExternalRuleService.start(server,path);ExternalRuleService.publish(actor,rules(),"native-events");var world=mod.getHolderBridge().ofLevel(level);
            for(String e:EVENTS)world.set(VariableId.parse("nativeqa:"+e),0);
            actor.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));BlueprintEquipmentRuntime.refresh(actor,true);BlueprintEquipmentRuntime.refresh(actor,true);
            check(world.get(VariableId.parse("nativeqa:equipment_tick"))==1,"native slot delivers once per tick without allocating blueprint identity");actor.setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);
            actor.setPos(center.add(10,0,0));actor.setYRot(0);actor.setYHeadRot(0);actor.damageable=true;var spawn=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");spawn.setAccessible(true);spawn.setInt(actor,0);
            // Test-server difficulty/PvP are not read from dedicated server.properties.
            var attacker=new net.minecraft.world.entity.monster.Zombie(level);targets.add(attacker);attacker.setPos(actor.position().add(0,0,2));var shield=new ItemStack(Items.SHIELD);actor.setItemInHand(InteractionHand.OFF_HAND,shield);shield.use(level,actor,InteractionHand.OFF_HAND);for(int i=0;i<6;i++)actor.stepUse();
            check(!actor.getAbilities().invulnerable&&!actor.isInvulnerableTo(level.damageSources().mobAttack(attacker)),"fixture must accept native damage");actor.hurt(level.damageSources().mobAttack(attacker),4);
            check(world.get(VariableId.parse("nativeqa:block_hit"))==1,"real native shield block reaches global rule: blocking="+actor.isBlocking()+", health="+actor.getHealth()+", use="+actor.getUseItem()+", ticks="+actor.getTicksUsingItem()+", value="+world.get(VariableId.parse("nativeqa:block_hit")));actor.stopUsingItem();actor.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
            actor.setItemInHand(InteractionHand.MAIN_HAND,brew(Items.POTION));actor.getMainHandItem().use(level,actor,InteractionHand.MAIN_HAND);for(int i=0;i<33;i++)actor.stepUse();check(world.get(VariableId.parse("nativeqa:potion_drink"))==1,"finished native drink delivers once");
            for(int i=0;i<2;i++){var cow=h.spawn(EntityType.COW,new BlockPos(1+i,2,1));cow.setNoAi(true);targets.add(cow);}var far=h.spawn(EntityType.COW,new BlockPos(7,2,1));far.setNoAi(true);targets.add(far);
            var splash=new ThrownPotion(level,actor);targets.add(splash);splash.setItem(brew(Items.SPLASH_POTION));ExternalPotionGameTests.hit(splash,center);
            check(world.get(VariableId.parse("nativeqa:potion_hit"))==2,"two actual targets, not four effects or a distant third target");
            var cloud=new AreaEffectCloud(level,center.x,center.y,center.z);targets.add(cloud);cloud.setOwner(actor);cloud.setWaitTime(0);cloud.setRadius(3);cloud.setDuration(80);cloud.setPotionContents(brew(Items.LINGERING_POTION).get(DataComponents.POTION_CONTENTS));
            for(int i=0;i<5;i++){cloud.tickCount++;cloud.tick();}check(world.get(VariableId.parse("nativeqa:potion_pulse"))==2,"native cloud first pulse counts targets, including unchanged existing statuses");
            for(int i=0;i<15;i++){cloud.tickCount++;cloud.tick();}check(world.get(VariableId.parse("nativeqa:potion_pulse"))==2,"native reapplication delay does not fake repeated hits");
            for(int i=0;i<5;i++){cloud.tickCount++;cloud.tick();}check(world.get(VariableId.parse("nativeqa:potion_pulse"))==4,"next native delivery emits once per target");
            var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"canvas\":{\"boards\":[{\"id\":\"plain-shield\",\"name\":\"仅能力无局部输出\",\"nodes\":[{\"id\":\"root\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:shield\"}},{\"id\":\"eq\",\"type\":\"function\",\"ability\":\"equipment\",\"parentId\":\"root\",\"params\":{\"slot\":\"offhand\",\"blocking\":true}}],\"edges\":[{\"from\":\"root\",\"to\":\"eq\",\"port\":\"next\",\"mount\":true}]}]}}}}").getAsJsonObject();
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(actor,doc,"plain-shield");var custom=actor.getMainHandItem();actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);actor.setItemInHand(InteractionHand.OFF_HAND,custom);custom.use(level,actor,InteractionHand.OFF_HAND);for(int i=0;i<6;i++)actor.stepUse();actor.invulnerableTime=0;actor.hurt(level.damageSources().mobAttack(attacker),4);
            check(world.get(VariableId.parse("nativeqa:block_hit"))==2,"blueprint with no local event program still emits a global actual block");
            RealityMod.LOGGER.info("NATIVE_EVENT_MATRIX_PASS native equipment, shield, drink, actual splash/cloud recipients, per-target dedup, native reapplication and blueprint without local subscription");h.succeed();
        }finally{targets.forEach(Entity::discard);actor.stopUsingItem();actor.discard();leave.run();server.setDifficulty(difficulty,true);CreatorWorkbenchService.start(server,data);ExternalRuleService.start(server,data);}
    }
    @GameTest(template="empty",batch="native_actions",timeoutTicks=60)
    public static void actual_item_block_and_entity_inputs_respect_final_protection_votes(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var path=data.resolve("native-actions-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var leave=ExternalEditorGameTests.onlineForTest(server,actor);var targets=new ArrayList<Entity>();
        try{
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());CreatorWorkbenchService.start(server,path);ExternalRuleService.start(server,path);ExternalRuleService.publish(actor,rules(),"native-events");var world=mod.getHolderBridge().ofLevel(level);for(String e:EVENTS)world.set(VariableId.parse("nativeqa:"+e),0);
            actor.setPos(h.absoluteVec(new Vec3(1,2,1)));actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SNOWBALL,2));
            actor.gameMode.useItem(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND);
            check(world.get(VariableId.parse("nativeqa:use_air"))==1&&world.get(VariableId.parse("nativeqa:use"))==1,"accepted native instant use emits air-use and completion once");
            java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem> cancelItem=e->{if(e.getEntity()==actor){e.setCanceled(true);e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);}};
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,cancelItem);
            try{actor.gameMode.useItem(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND);}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancelItem);}
            check(world.get(VariableId.parse("nativeqa:use_air"))==1&&actor.getMainHandItem().getCount()==1,"cancelled SUCCESS is not a real use");
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var pos=h.absolutePos(new BlockPos(1,1,1));level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState());var hit=new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false);
            actor.gameMode.useItemOn(actor,level,ItemStack.EMPTY,InteractionHand.MAIN_HAND,hit);check(world.get(VariableId.parse("nativeqa:interact"))==1,"native lever interaction reaches global rule");
            java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock> cancelBlock=e->{if(e.getEntity()==actor){e.setCanceled(true);e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);}};
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,cancelBlock);
            try{actor.gameMode.useItemOn(actor,level,ItemStack.EMPTY,InteractionHand.MAIN_HAND,hit);}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancelBlock);}
            check(world.get(VariableId.parse("nativeqa:interact"))==1,"late-cancelled block cannot produce an interaction");
            var itemDoc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"nativeqa:held_interact","domain":"world","initial":0}],"canvas":{"boards":[{"id":"click-item","name":"右键方块入口","nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:paper"}},
                {"id":"t","type":"trigger","event":"interact"},
                {"id":"out","type":"effect","effect":"add","target":"world","ref":"nativeqa:held_interact","value":1}],
                "edges":[{"from":"root","to":"t","port":"next"},{"from":"t","to":"out","port":"next"}]}]}}}}
                """).getAsJsonObject();
            ExternalContentDelivery.give(actor,itemDoc,"click-item");world.set(VariableId.parse("nativeqa:held_interact"),0);
            actor.gameMode.useItemOn(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            check(world.get(VariableId.parse("nativeqa:held_interact"))==1&&world.get(VariableId.parse("nativeqa:interact"))==2,"held local block click and global input each run once");
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,cancelBlock);
            try{actor.gameMode.useItemOn(actor,level,actor.getMainHandItem(),InteractionHand.MAIN_HAND,hit);}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancelBlock);}
            check(world.get(VariableId.parse("nativeqa:held_interact"))==1&&world.get(VariableId.parse("nativeqa:interact"))==2,"final protection cancels both held and global programs");actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var cow=h.spawn(EntityType.COW,new BlockPos(2,2,1));targets.add(cow);actor.interactOn(cow,InteractionHand.MAIN_HAND);check(world.get(VariableId.parse("nativeqa:interact"))==3,"accepted native entity click reaches rule even with no built-in empty-hand action");
            var other=h.spawn(EntityType.COW,new BlockPos(3,2,1));targets.add(other);
            java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract> cancelEntity=e->{if(e.getEntity()==actor)e.setCanceled(true);};net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,cancelEntity);
            try{actor.interactOn(other,InteractionHand.MAIN_HAND);}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancelEntity);}
            check(world.get(VariableId.parse("nativeqa:interact"))==3,"final entity cancellation prevents local and global input");
            RealityMod.LOGGER.info("NATIVE_ACTION_INPUT_PASS native air use, completion, block/entity interactions and late cancellation including cancelled SUCCESS");h.succeed();
        }finally{targets.forEach(Entity::discard);actor.discard();leave.run();CreatorWorkbenchService.start(server,data);ExternalRuleService.start(server,data);}
    }
    private ExternalNativeEventGameTests(){}
}
