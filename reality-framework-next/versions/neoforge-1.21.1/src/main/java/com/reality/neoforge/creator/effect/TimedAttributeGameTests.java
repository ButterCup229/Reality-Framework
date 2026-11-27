package com.reality.neoforge.creator.effect;

import com.reality.core.creator.effect.CanvasNativeAttributes.Action;
import com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus;
import com.reality.neoforge.holder.NativeAttributeEffects;
import com.reality.neoforge.holder.TimedNativeAttributes;
import com.reality.neoforge.holder.NativeStatusEffects;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_timed_attributes_qa") @PrefixGameTestTemplate(false)
public final class TimedAttributeGameTests {
    static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static void same(double expected,double actual,String message){check(Math.abs(expected-actual)<.00001,message+": "+actual+" != "+expected);}
    static Action timed(double value,int duration,String key){return new Action("attribute_set","max_health",value,duration,key);}
    @GameTest(template="empty",timeoutTicks=40)
    public static void actual_living_tick_restores_base_and_keeps_foreign_modifiers(GameTestHelper h){
        var cow=h.spawn(EntityType.COW,new BlockPos(1,2,1));cow.setNoAi(true);var attr=cow.getAttribute(Attributes.MAX_HEALTH);double base=attr.getBaseValue();
        var foreign=ResourceLocation.parse("test:equipment");attr.addTransientModifier(new AttributeModifier(foreign,3,AttributeModifier.Operation.ADD_VALUE));
        NativeAttributeEffects.plan(cow,List.of(timed(40,4,"card"))).apply();same(43,cow.getMaxHealth(),"temporary value plus equipment");
        h.runAfterDelay(7,()->{same(base,attr.getBaseValue(),"real tick expired");check(attr.getModifier(foreign)!=null,"foreign modifier retained");cow.discard();RealityMod.LOGGER.info("TIMED_ATTRIBUTE_TICK_PASS actual tick expiry and foreign modifier preservation");h.succeed();});
    }
    @GameTest(template="empty",timeoutTicks=30)
    public static void persistence_overlap_permanence_and_transaction_restore(GameTestHelper h){
        var cow=h.spawn(EntityType.COW,new BlockPos(1,2,1));cow.setNoAi(true);var attr=cow.getAttribute(Attributes.MAX_HEALTH);double base=attr.getBaseValue();
        NativeAttributeEffects.plan(cow,List.of(timed(40,4,"set"))).apply();
        var extra=new Action("attribute_add","max_health",5,2,"add");NativeAttributeEffects.plan(cow,List.of(extra)).apply();NativeAttributeEffects.plan(cow,List.of(extra)).apply();same(45,attr.getBaseValue(),"refresh not stack");
        var saved=new CompoundTag();cow.saveWithoutId(saved);var restored=EntityType.COW.create(h.getLevel());check(restored!=null,"restored cow");restored.load(saved);
        TimedNativeAttributes.tick(restored);TimedNativeAttributes.tick(restored);same(40,restored.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"independent short expiry after load");
        TimedNativeAttributes.tick(restored);TimedNativeAttributes.tick(restored);same(base,restored.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"saved original base restored");
        var prior=cow.getPersistentData().copy();var change=NativeAttributeEffects.plan(cow,List.of(timed(60,10,"new")));change.apply();change.restore();same(45,attr.getBaseValue(),"rollback value");check(prior.equals(cow.getPersistentData()),"rollback exact ledger");
        NativeAttributeEffects.plan(cow,List.of(new Action("attribute_set","max_health",70))).apply();for(int i=0;i<8;i++)TimedNativeAttributes.tick(cow);same(70,attr.getBaseValue(),"permanent supersedes old timers");
        NativeAttributeEffects.plan(cow,List.of(timed(40,2,"last"))).apply();attr.setBaseValue(75);TimedNativeAttributes.tick(cow);TimedNativeAttributes.tick(cow);same(75,attr.getBaseValue(),"external base change is retained");
        cow.discard();restored.discard();RealityMod.LOGGER.info("TIMED_ATTRIBUTE_STATE_PASS save/load, overlap, refresh, rollback, permanent and external base writes");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=20)
    public static void vanilla_catalog_matches_real_registry_and_instant_contract(GameTestHelper h){
        var names=Set.of("speed","slowness","haste","mining_fatigue","strength","instant_health","instant_damage","jump_boost","nausea","regeneration","resistance","fire_resistance","water_breathing","invisibility","blindness","night_vision","hunger","weakness","poison","wither","health_boost","absorption","saturation","glowing","levitation","luck","unluck","slow_falling","conduit_power","dolphins_grace","bad_omen","hero_of_the_village","darkness","trial_omen","raid_omen","wind_charged","weaving","oozing","infested");
        var actual=new HashSet<String>();for(var id:net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.keySet())if(id.getNamespace().equals("minecraft"))actual.add(id.getPath());check(actual.equals(names),"vanilla catalog exact: "+actual);
        for(String name:names){boolean instant=Set.of("instant_health","instant_damage","saturation").contains(name);var effect=NativeStatusEffects.validate(new NativeStatus("minecraft:"+name,instant?1:200,1,true));check(effect.value().isInstantenous()==instant,"instant classification "+name);}
        RealityMod.LOGGER.info("VANILLA_BUFF_CATALOG_PASS 39 exact native registrations, 3 instant classifications");h.succeed();
    }
    @GameTest(template="empty",timeoutTicks=60)
    public static void real_commands_isolate_players_reset_values_and_keep_equipment(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var a=new com.reality.neoforge.creator.editor.ExternalEditorGameTests.Actor(level);a.admin=true;
        var b=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TimedOther"));
        var leave=com.reality.neoforge.creator.editor.ExternalEditorGameTests.onlineForTest(server,a,b);
        try{
            var service=mod.getPlayerStateManager().getPlayerStateService();service.getOrCreate(a.getUUID());service.getOrCreate(b.getUUID());
            var attr=a.getAttribute(Attributes.MAX_HEALTH);double normal=attr.getBaseValue();
            var foreign=ResourceLocation.parse("test:gear");attr.addTransientModifier(new AttributeModifier(foreign,3,AttributeModifier.Operation.ADD_VALUE));
            NativeAttributeEffects.plan(a,List.of(new Action("attribute_set","max_health",30),new Action("attribute_add","max_health",10,100,"temp"))).apply();
            NativeAttributeEffects.plan(b,List.of(timed(50,100,"temp"))).apply();
            a.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.BLINDNESS,100));
            b.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.BLINDNESS,100));
            a.setHealth(4);a.getFoodData().setFoodLevel(3);a.getFoodData().setSaturation(0);a.getFoodData().setExhaustion(4);
            var variable=new com.reality.core.variable.VariableDefinition(com.reality.core.id.VariableId.parse("timedqa:score"),"timed test",com.reality.core.variable.VariableType.FLOAT,-100,100,7,"",com.reality.core.variable.VariableDomain.PLAYER,true,true);
            mod.getPlayerStateManager().getVariableRegistry().register(variable);var holder=mod.getHolderBridge().ofPlayer(a);holder.set(variable.id(),12);
            holder.modifiers(List.of(new com.reality.core.holder.TemporaryModifier("timedqa:buff",variable.id().toString(),5,server.overworld().getGameTime()+100)));
            var source=a.createCommandSourceStack().withPermission(2);var dispatcher=server.getCommands().getDispatcher();
            try{dispatcher.execute("reality effects reset @a",source.withPermission(0));throw new GameTestAssertException("non OP reset accepted");}catch(com.mojang.brigadier.exceptions.CommandSyntaxException expected){}
            check(dispatcher.execute("reality effects clear @s",source)==1,"clear selected player");
            same(30,attr.getBaseValue(),"clear preserves permanent base");same(4,a.getHealth(),"clear does not heal");check(a.getFoodData().getFoodLevel()==3,"clear does not refill food");
            check(a.getActiveEffects().isEmpty()&&holder.modifiers().isEmpty(),"native and custom buffs cleared");same(12,holder.get(variable.id()),"custom base preserved");
            same(50,b.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"other player not touched");check(!b.getActiveEffects().isEmpty(),"other player's buffs intact");
            check(dispatcher.execute("reality effects reset @s",source)==1,"full reset self");same(normal,attr.getBaseValue(),"base restored to player default");
            check(attr.getModifier(foreign)!=null,"foreign equipment modifier retained");same(a.getMaxHealth(),a.getHealth(),"full health including equipment");
            check(a.getFoodData().getFoodLevel()==20&&a.getFoodData().getSaturationLevel()==5,"food reset");
            same(12,service.getStorage().load(a.getUUID(),mod.getPlayerStateManager().getVariableRegistry()).getAllVariables().get(variable.id()),"saved custom base preserved");
            check(dispatcher.execute("reality effects reset @a",source)==2,"all online players");same(normal,b.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"other player now reset");
            check(b.getActiveEffects().isEmpty(),"all online buffs cleared");
            for(int n=0;n<110;n++)TimedNativeAttributes.tick(a);same(normal,attr.getBaseValue(),"old timer cannot revive previous value");
            RealityMod.LOGGER.info("EFFECT_RESET_COMMAND_PASS real dispatcher, OP gate, self/all selectors, player isolation, temporary/permanent reset, HP/food, foreign modifiers and saved values");h.succeed();
        }finally{leave.run();a.discard();b.discard();}
    }
    @GameTest(template="empty",timeoutTicks=30)
    public static void respawn_restores_base_and_non_death_clone_keeps_timer(GameTestHelper h){
        var old=new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TimedOld"));
        var copy=new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TimedClone"));
        var dead=new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(),new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TimedRespawn"));
        try{
            double base=old.getAttribute(Attributes.MAX_HEALTH).getBaseValue();NativeAttributeEffects.plan(old,List.of(timed(50,3,"clone"))).apply();
            copy.getAttributes().assignBaseValues(old.getAttributes());dead.getAttributes().assignBaseValues(old.getAttributes());
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone(copy,old,false));
            same(50,copy.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"non-death clone keeps timed value");
            for(int i=0;i<3;i++)TimedNativeAttributes.tick(copy);same(base,copy.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"copied timer expires");
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone(dead,old,true));
            same(base,dead.getAttribute(Attributes.MAX_HEALTH).getBaseValue(),"death clone drops timed base");
            RealityMod.LOGGER.info("TIMED_ATTRIBUTE_CLONE_PASS registered player clone event: non-death preserves countdown, death restores base");h.succeed();
        }finally{old.discard();copy.discard();dead.discard();}
    }

}
