package com.reality.neoforge.creator.effect;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.creator.effect.CanvasNativeAttributes.Action;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.NativeAttributeEffects;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_native_attributes_qa") @PrefixGameTestTemplate(false)
public final class NativeAttributeGameTests {
    static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    static void same(double expected,double actual,String message){check(Math.abs(expected-actual)<.00001,message+": expected="+expected+", actual="+actual);}
    static JsonObject document(String effect){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"native-buff","name":"Buff 交互测试","nodes":[
        {"id":"root","type":"object","kind":"block","props":{"appearance":"minecraft:stone"}},
        {"id":"click","type":"trigger","event":"interact","players":{"mode":"user"}},
        EFFECT],"edges":[{"from":"root","to":"click","port":"next"},{"from":"click","to":"out","port":"next"}]}]}}}}
        """.replace("EFFECT",effect)).getAsJsonObject();}
    static void place(net.minecraft.server.level.ServerLevel level,net.minecraft.server.level.ServerPlayer a,BlockPos pos,String effect){
        a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
        ExternalContentDelivery.give(a,document(effect),"native-buff");var stack=a.getMainHandItem();var item=BlueprintItem.definition(stack,level).orElseThrow();
        level.removeBlock(pos,false);level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());
        ((BlueprintBlockEntity)level.getBlockEntity(pos)).initialize(item,item.placements().values().iterator().next(),stack);
        a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
    }
    @GameTest(template="empty",batch="native_buff",timeoutTicks=80)
    public static void placed_right_click_values_attributes_and_two_actual_recipients(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.damageable=true;a.setGameMode(GameType.SURVIVAL);
        var b=new ExternalEditorGameTests.Actor(level);b.admin=true;b.damageable=true;b.setGameMode(GameType.SURVIVAL);
        var spawn=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");spawn.setAccessible(true);spawn.setInt(a,0);spawn.setInt(b,0);
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(1,2,1));
        CreatorWorkbenchService.start(server,data.resolve("native-buff-"+UUID.randomUUID()));
        try{
            for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            a.setPos(Vec3.atCenterOf(pos).add(2,0,0));b.setPos(Vec3.atCenterOf(pos).add(3,0,0));
            place(level,a,pos,"{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"native_value\",\"nativeOperation\":\"damage\",\"target\":\"actor\",\"value\":4}");
            var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
            check(level.getBlockState(pos).useWithoutItem(level,a,hit).consumesAction(),"real block right click consumed");
            same(16,a.getHealth(),"only actor hurt");same(20,b.getHealth(),"other player untouched");check(a.getActiveEffects().isEmpty(),"no potion applied");
            check(BlueprintBlockRuntime.interact((BlueprintBlockEntity)level.getBlockEntity(pos),b),"B can use same block");same(16,b.getHealth(),"actual second user hurt");same(16,a.getHealth(),"placer not reused");
            place(level,a,pos,"{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"native_value\",\"nativeOperation\":\"heal\",\"target\":\"actor\",\"value\":100}");
            level.getBlockState(pos).useWithoutItem(level,a,hit);same(20,a.getHealth(),"heal capped at max");same(16,b.getHealth(),"heal isolation");
            a.getFoodData().setFoodLevel(10);b.getFoodData().setFoodLevel(10);
            place(level,a,pos,"{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"native_value\",\"nativeOperation\":\"food_add\",\"target\":\"actor\",\"value\":-30}");
            level.getBlockState(pos).useWithoutItem(level,a,hit);same(0,a.getFoodData().getFoodLevel(),"food clamped");same(10,b.getFoodData().getFoodLevel(),"food isolated");
            a.getAttribute(Attributes.ATTACK_DAMAGE).addTransientModifier(new AttributeModifier(ResourceLocation.fromNamespaceAndPath("test","gear"),3,AttributeModifier.Operation.ADD_VALUE));
            place(level,a,pos,"{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"attribute\",\"attribute\":\"attack_damage\",\"attributeMode\":\"set\",\"target\":\"actor\",\"value\":9}");
            level.getBlockState(pos).useWithoutItem(level,a,hit);same(9,a.getAttribute(Attributes.ATTACK_DAMAGE).getBaseValue(),"base attack");same(12,a.getAttributeValue(Attributes.ATTACK_DAMAGE),"other modifier retained");
            NativeAttributeEffects.plan(a,List.of(new Action("attribute_set","max_health",40),new Action("attribute_set","block_interaction_range",8),new Action("attribute_set","entity_interaction_range",7))).apply();
            same(20,a.getHealth(),"max increase never heals");same(40,a.getMaxHealth(),"actual max");same(8,a.blockInteractionRange(),"actual block range");same(7,a.entityInteractionRange(),"actual entity range");
            NativeAttributeEffects.plan(a,List.of(new Action("attribute_set","max_health",10))).apply();same(10,a.getHealth(),"max decrease clamps");
            var saved=new net.minecraft.nbt.CompoundTag();a.saveWithoutId(saved);var restored=new ExternalEditorGameTests.Actor(level);try{restored.load(saved);same(10,restored.getMaxHealth(),"base persisted");same(8,restored.blockInteractionRange(),"range persisted");}finally{restored.discard();}
            RealityMod.LOGGER.info("NATIVE_BUFF_GAME_PASS actual placed interaction, two recipients, damage/heal/food, modifiers, ranges, max-health and save/load");h.succeed();
        }finally{level.removeBlock(pos,false);online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="native_buff_safety",timeoutTicks=40)
    public static void validation_rollback_and_irreversible_hooks(GameTestHelper h){
        var cow=h.spawn(EntityType.COW,new BlockPos(1,2,1));cow.setNoAi(true);
        double before=cow.getAttribute(Attributes.MAX_HEALTH).getBaseValue();
        try{NativeAttributeEffects.plan(cow,List.of(new Action("attribute_set","max_health",40),new Action("food_add",null,1)));throw new GameTestAssertException("cow accepted food");}catch(IllegalArgumentException expected){}
        same(before,cow.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"validation never partially applies");
        var change=NativeAttributeEffects.plan(cow,List.of(new Action("attribute_set","max_health",40)));change.apply();change.restore();same(before,cow.getMaxHealth(),"attribute rollback");
        var hurt=NativeAttributeEffects.plan(cow,List.of(new Action("damage",null,2)));hurt.apply();float hp=cow.getHealth();
        try{hurt.restore();throw new GameTestAssertException("hurt falsely marked reversible");}catch(IllegalStateException expected){}
        same(hp,cow.getHealth(),"no resurrection or replay of hurt hooks");
        cow.discard();RealityMod.LOGGER.info("NATIVE_BUFF_SAFETY_PASS plan atomicity, unsupported target, attribute rollback and irreversible life callback");h.succeed();
    }
    @GameTest(template="empty",batch="pickup_once_buff",timeoutTicks=80)
    public static void pick_up_this_item_once_per_player_not_per_copy(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);var ground=new ArrayList<net.minecraft.world.entity.item.ItemEntity>();
        CreatorWorkbenchService.start(server,data.resolve("pickup-once-buff-"+UUID.randomUUID()));
        try{
            for(var p:List.of(a,b)){mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());p.getFoodData().setFoodLevel(4);p.setPos(h.absoluteVec(new Vec3(1,2,1)));}
            var doc=document("{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"native_value\",\"nativeOperation\":\"food_add\",\"target\":\"actor\",\"value\":3}");
            var nodes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");
            nodes.get(0).getAsJsonObject().addProperty("kind","item");var trigger=nodes.get(1).getAsJsonObject();trigger.addProperty("event","pickup");trigger.remove("players");trigger.add("mounts",JsonParser.parseString("{\"once\":{\"enabled\":true,\"scope\":\"player\",\"minimum\":0,\"capacity\":1,\"initial\":1,\"reset\":\"keep\"}}"));
            ExternalContentDelivery.give(a,doc,"native-buff");var template=a.getMainHandItem().copy();a.getInventory().clearContent();
            java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer,net.minecraft.world.item.ItemStack> pickup=(p,stack)->{
                var item=new net.minecraft.world.entity.item.ItemEntity(level,p.getX(),p.getY(),p.getZ(),stack);ground.add(item);item.setNoPickUpDelay();level.addFreshEntity(item);item.playerTouch(p);check(item.isRemoved(),"actual inventory pickup completed");
            };
            pickup.accept(a,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));same(4,a.getFoodData().getFoodLevel(),"unrelated Y item never triggers X rule");
            pickup.accept(a,template.copy());same(7,a.getFoodData().getFoodLevel(),"first X pickup triggers");same(4,b.getFoodData().getFoodLevel(),"B count and values untouched");
            a.getInventory().clearContent();pickup.accept(a,template.copy());same(7,a.getFoodData().getFoodLevel(),"second copy of X cannot reset card count");
            pickup.accept(b,template.copy());same(7,b.getFoodData().getFoodLevel(),"B has independent first pickup");
            b.getInventory().clearContent();pickup.accept(b,template.copy());same(7,b.getFoodData().getFoodLevel(),"B also stops after once");
            RealityMod.LOGGER.info("PICKUP_BUFF_ONCE_PASS real item pickup, only X, different copies, independent A/B quota, once-only native value effect");h.succeed();
        }finally{ground.forEach(Entity::discard);online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);}
    }
}
