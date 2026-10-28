package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalEquipmentGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"equipmentqa:phase","domain":"world","initial":0},{"id":"equipmentqa:ticks","domain":"world","initial":0}],"canvas":{"boards":[{"id":"equipment","name":"装备联调","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond_chestplate"}},
        {"id":"eq","type":"function","ability":"equipment","parentId":"root","params":{"slot":"chest","armor":8,"toughness":2,"knockbackResistance":0.1}},
        {"id":"tick","type":"trigger","event":"equipment_tick"},{"id":"out","type":"effect","effect":"add","target":"world","ref":"equipmentqa:ticks","value":1},
        {"id":"check","type":"check","mode":"all","priority":1,"conditions":[{"source":"world","ref":"equipmentqa:phase","op":">=","right":"number","value":1}]},
        {"id":"head","type":"object","kind":"item","props":{"appearance":"minecraft:diamond_helmet"}},
        {"id":"hat","type":"function","ability":"equipment","parentId":"head","params":{"slot":"head","armor":4,"toughness":1}},
        {"id":"plain","type":"check","mode":"all","priority":2,"conditions":[{"source":"world","ref":"equipmentqa:phase","op":">=","right":"number","value":2}]},
        {"id":"none","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}}],
        "edges":[{"from":"root","to":"eq","port":"next","mount":true},{"from":"eq","to":"tick","port":"next"},{"from":"tick","to":"out","port":"next"},{"from":"root","to":"check","port":"next"},{"from":"check","to":"head","port":"yes"},{"from":"head","to":"hat","port":"next","mount":true},{"from":"root","to":"plain","port":"next"},{"from":"plain","to":"none","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="external_equipment",timeoutTicks=80)
    public static void equipment_changes_suspend_wrong_slots_without_moving_or_rewriting_items(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var player=new ExternalEditorGameTests.Actor(level);player.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,player);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());CreatorWorkbenchService.start(server,data.resolve("equipment-"+UUID.randomUUID()));
        try{
            ExternalContentDelivery.give(player,document(),"equipment");var stack=player.getMainHandItem();var bridge=mod.getHolderBridge();var world=bridge.ofLevel(level);var phase=VariableId.parse("equipmentqa:phase");var ticks=VariableId.parse("equipmentqa:ticks");world.set(phase,0);world.set(ticks,0);
            String identity=bridge.ofItemStack(stack).holderId();check(stack.getMaxStackSize()==1,"equipment is individual");
            check(player.getEquipmentSlotForItem(stack)==EquipmentSlot.CHEST&&stack.canEquip(EquipmentSlot.CHEST,player)&&!stack.canEquip(EquipmentSlot.HEAD,player),"native slot and inventory validator agree");
            stack.use(level,player,InteractionHand.MAIN_HAND);check(player.getItemBySlot(EquipmentSlot.CHEST)==stack&&player.getMainHandItem().isEmpty(),"actual item use equips exact physical stack");
            BlueprintEquipmentRuntime.refresh(player,true);check(player.getArmorValue()==8&&player.getAttributeValue(Attributes.ARMOR_TOUGHNESS)==2,"real armor attributes apply");check(world.get(ticks)==1,"equipped tick output executes once");
            long changes=BlueprintEquipmentRuntime.modifierChanges();var patch=stack.getComponentsPatch();for(int n=0;n<10000;n++)BlueprintEquipmentRuntime.refresh(player,true);
            check(changes==BlueprintEquipmentRuntime.modifierChanges()&&patch.equals(stack.getComponentsPatch())&&world.get(ticks)==1,"10000 same-tick refreshes do not rewrite modifiers/items or repeat events");
            world.set(phase,1);BlueprintEquipmentRuntime.refresh(player,false);check(player.getItemBySlot(EquipmentSlot.CHEST)==stack&&player.getArmorValue()==0,"wrong slot is retained but disabled");
            world.set(phase,0);BlueprintEquipmentRuntime.refresh(player,true);check(world.get(ticks)==1&&player.getArmorValue()==8,"same-tick disable/re-enable does not repeat equipment tick");
            world.set(phase,1);BlueprintEquipmentRuntime.refresh(player,false);
            check(player.getEquipmentSlotForItem(stack)==EquipmentSlot.HEAD&&stack.canEquip(EquipmentSlot.HEAD,player)&&!stack.canEquip(EquipmentSlot.CHEST,player),"condition updates native slot immediately");
            player.setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);player.setItemSlot(EquipmentSlot.HEAD,stack);BlueprintEquipmentRuntime.refresh(player,false);check(player.getArmorValue()==4,"manual slot move reactivates matching ability");
            world.set(phase,2);BlueprintEquipmentRuntime.refresh(player,false);check(player.getItemBySlot(EquipmentSlot.HEAD)==stack&&player.getArmorValue()==0&&!stack.canEquip(EquipmentSlot.HEAD,player),"non-equipment form stays in place without armor");
            check(bridge.ofItemStack(stack).holderId().equals(identity),"form changes never replace identity");world.set(phase,1);BlueprintEquipmentRuntime.refresh(player,false);check(player.getArmorValue()==4,"returning form resumes ability");
            player.setItemSlot(EquipmentSlot.HEAD,ItemStack.EMPTY);BlueprintEquipmentRuntime.refresh(player,false);check(player.getArmorValue()==0,"removal clears only own transient attributes");
            RealityMod.LOGGER.info("EXTERNAL_EQUIPMENT_PASS native equip/slot validation, dynamic armor, invalid-slot suspension, manual move, identity and 10000 stable refreshes");h.succeed();
        }finally{online.run();CreatorWorkbenchService.start(server,data);player.discard();}
    }
    @GameTest(template="empty",batch="external_shield",timeoutTicks=80)
    public static void offhand_shield_uses_native_direction_cancellation_and_custom_effect_cost(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var player=new ExternalEditorGameTests.Actor(level);player.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,player);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());CreatorWorkbenchService.start(server,data.resolve("shield-"+UUID.randomUUID()));
        var attacker=new net.minecraft.world.entity.monster.Zombie(level);
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent> cancel=e->{if(e.getEntity()==player)e.setCanceled(true);};boolean[] registered={false};
        try{
            var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"shieldqa:hits","domain":"world","initial":0}],"canvas":{"boards":[{"id":"shield","name":"副手盾牌","nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:shield"}},
            {"id":"eq","type":"function","ability":"equipment","parentId":"root","params":{"slot":"offhand","blocking":true,"reduction":0.75,"durabilityCost":2}},
            {"id":"life","type":"function","ability":"durability","parentId":"root","params":{"durability":10}},
            {"id":"out","type":"effect","effect":"add","target":"world","ref":"shieldqa:hits","value":1}],
            "edges":[{"from":"root","to":"eq","port":"next","mount":true},{"from":"root","to":"life","port":"next","mount":true},{"from":"eq","to":"out","port":"block"}]}]}}}}
            """).getAsJsonObject();
            ExternalContentDelivery.give(player,doc,"shield");var stack=player.getMainHandItem();player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);player.setItemInHand(InteractionHand.OFF_HAND,stack);player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            // NeoForge FakePlayer is invulnerable and never ages its 60-tick spawn protection.
            // Disable only those fixture protections; the actual LivingEntity damage path remains intact.
            player.damageable=true;var spawn=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");spawn.setAccessible(true);spawn.setInt(player,0);
            player.setPos(300,80,300);player.setYRot(0);player.setYHeadRot(0);attacker.setPos(300,80,302);var world=mod.getHolderBridge().ofLevel(level);var hits=VariableId.parse("shieldqa:hits");world.set(hits,0);
            stack.use(level,player,InteractionHand.OFF_HAND);for(int n=0;n<6;n++)player.stepUse();check(player.isBlocking(),"real offhand use enters native blocking");
            player.setHealth(20);boolean hit=player.hurt(level.damageSources().mobAttack(attacker),8);check(Math.abs(player.getHealth()-18)<0.001,"native frontal damage is reduced by 75 percent: health="+player.getHealth()+", hit="+hit+", blockedEffects="+world.get(hits)+", cost="+BlueprintFunctionRuntime.spent(stack)+", difficulty="+level.getDifficulty()+", armor="+player.getArmorValue());check(world.get(hits)==1&&BlueprintFunctionRuntime.spent(stack)==2,"accepted block produces one custom output and authored durability cost");
            player.invulnerableTime=0;player.setHealth(20);attacker.setPos(300,80,298);player.hurt(level.damageSources().mobAttack(attacker),8);check(Math.abs(player.getHealth()-12)<0.001&&world.get(hits)==1&&BlueprintFunctionRuntime.spent(stack)==2,"rear attack is not blocked or charged");
            attacker.setPos(300,80,302);player.invulnerableTime=0;player.setHealth(20);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,cancel);registered[0]=true;
            player.hurt(level.damageSources().mobAttack(attacker),8);check(world.get(hits)==1&&BlueprintFunctionRuntime.spent(stack)==2,"cancelled block cannot grant output or spend durability");net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancel);registered[0]=false;
            player.stopUsingItem();check(!player.isBlocking()&&!stack.canPerformAction(net.neoforged.neoforge.common.ItemAbilities.SHIELD_BLOCK),"release clears temporary shield mode");
            RealityMod.LOGGER.info("EXTERNAL_SHIELD_PASS actual offhand use, frontal/rear damage, cancellation, custom world output, authored cost and release");h.succeed();
        }finally{if(registered[0])net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(cancel);online.run();CreatorWorkbenchService.start(server,data);player.discard();attacker.discard();}
    }
}
