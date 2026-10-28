package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import java.util.function.Consumer;

@GameTestHolder("reality_behavior_qa") @PrefixGameTestTemplate(false)
public final class ExternalPlayerBehaviorGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    private static final class ContactArrow extends Arrow {
        ContactArrow(Level level){super(EntityType.ARROW,level);}
        boolean accepts(Entity target){return canHitEntity(target);}
    }
    private static JsonObject document(){
        var d=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[
            {"id":"behaviorqa:skill","name":"行为能力","domain":"player","initial":50},
            {"id":"behaviorqa:world","name":"世界开关","domain":"world","initial":1}],
            "canvas":{"boards":[{"id":"behavior","name":"行为验证","enabled":true,"nodes":[
              {"id":"root","type":"object","kind":"player","props":{}},
              {"id":"check","type":"check","priority":10,"mode":"all","conditions":[
                {"source":"actor","ref":"behaviorqa:skill","op":"<","right":"number","value":20},
                {"source":"world","ref":"behaviorqa:world","op":">","right":"number","value":0}]}],
              "edges":[{"from":"root","to":"check","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var board=board(d);
        for(var action:CanvasPlayerBehavior.Action.values()){
            var node=new JsonObject();node.addProperty("id",action.wire());node.addProperty("type","effect");node.addProperty("effect","behavior");node.addProperty("target","actor");node.addProperty("behaviorAction",action.wire());node.addProperty("behaviorDecision","deny");board.getAsJsonArray("nodes").add(node);
            var edge=new JsonObject();edge.addProperty("from","check");edge.addProperty("to",action.wire());edge.addProperty("port","yes");board.getAsJsonArray("edges").add(edge);
        }return d;
    }
    private static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    @GameTest(template="empty",batch="player_behavior",timeoutTicks=50)
    public static void current_values_gate_break_pickup_attack_contact_and_pairwise_collision(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("behavior-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.playerCombat=true;a.setGameMode(GameType.CREATIVE);
        var b=new ExternalEditorGameTests.Actor(level);b.setGameMode(GameType.SURVIVAL);b.damageable=true;b.playerCombat=true;
        var missing=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b,missing);
        var pos=h.absolutePos(new BlockPos(1,2,1));var spawned=new ArrayList<net.minecraft.world.entity.Entity>();boolean pvp=server.isPvpAllowed();
        try{
            server.setPvpAllowed(true);var invulnerability=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");invulnerability.setAccessible(true);invulnerability.setInt(b,0);
            check(a.canHarmPlayer(b)&&b.canHarmPlayer(a),"fixture uses native PvP/team policy rather than FakePlayer's unconditional denial");
            ExternalRuleService.start(server,isolated);var published=ExternalRuleService.publishAsync(a,document(),"behavior",()->true).join();String rule="external:"+published.get("id").getAsString();
            var id=VariableId.parse("behaviorqa:skill");var worldId=VariableId.parse("behaviorqa:world");var states=mod.getPlayerStateManager().getPlayerStateService();var definition=mod.getPlayerStateManager().getVariableRegistry().find(id).orElseThrow();var own=states.getOrCreate(a.getUUID());var other=states.getOrCreate(b.getUUID());own.set(definition,10);other.set(definition,50);mod.getHolderBridge().ofLevel(level).set(worldId,1);
            check(PlayerBehaviorEvents.allows(missing,CanvasPlayerBehavior.Action.PICKUP_ITEM)&&states.get(missing.getUUID()).isEmpty(),"missing binding is not manufactured by authorization");
            own.markClean();for(int i=0;i<20;i++)check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.BREAK_BLOCK),"stable read gate");check(!own.isDirty(),"checks do not mutate player data");
            level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());check(!a.gameMode.destroyBlock(pos)&&level.getBlockState(pos).is(Blocks.DIRT),"low value blocks real creative break");check(b.gameMode.destroyBlock(pos),"other player independently remains able to break");
            var item=new ItemEntity(level,pos.getX(),pos.getY(),pos.getZ(),new ItemStack(Items.DIAMOND));item.setNoPickUpDelay();level.addFreshEntity(item);spawned.add(item);item.playerTouch(a);check(!item.isRemoved()&&a.getInventory().countItem(Items.DIAMOND)==0,"denied pickup does not delete or give item");item.playerTouch(b);check(item.isRemoved()&&b.getInventory().countItem(Items.DIAMOND)==1,"other player can pick up the same item");
            float health=b.getHealth();a.attack(b);check(b.getHealth()==health,"low value blocks direct attack");
            var arrow=new ContactArrow(level);spawned.add(arrow);arrow.setOwner(a);
            check(!arrow.accepts(b),"low value excludes player before projectile impact");
            check(b.hurt(level.damageSources().arrow(arrow,a),2)&&b.getHealth()<health,"directly forced damage is not globally canceled: this is contact, not immunity");
            PlayerBehaviorEvents.syncContactState(a);check(((PlayerContactState)(Object)a).reality$contactFlags()==3,"server resolves both contact bits into native player metadata");
            a.getEntityData().packDirty();PlayerBehaviorEvents.syncContactState(a);check(!a.getEntityData().isDirty(),"unchanged contact bits do not enqueue new metadata");
            own.set(definition,30);level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());check(a.gameMode.destroyBlock(pos),"changing current value immediately restores behavior");
            check(arrow.accepts(b),"restored current value permits native projectile collision");
            own.set(definition,10);check(!arrow.accepts(b),"an in-flight arrow does not keep the old qualification");

            var center=h.absoluteVec(new Vec3(1,2,1));a.setPos(center.add(-2,0,0));b.setPos(center.add(2,0,0));level.addNewPlayer(b);
            var mob=EntityType.ZOMBIE.create(level);mob.setNoAi(true);mob.setPos(center.add(4,0,0));check(level.addFreshEntity(mob),"behind-player target spawned");spawned.add(mob);
            var rayStart=center.add(0,.8,0);var rayEnd=rayStart.add(6,0,0);var bounds=new AABB(rayStart,rayEnd).inflate(1);
            var hit=ProjectileUtil.getEntityHitResult(a,rayStart,rayEnd,bounds,e->e.isPickable()&&!e.isSpectator(),36);
            check(hit!=null&&hit.getEntity()==mob,"picking passes through player and still finds the mob behind");
            health=b.getHealth();float mobHealth=mob.getHealth();arrow.setPos(rayStart);arrow.setNoGravity(true);arrow.setDeltaMovement(6,0,0);arrow.tick();
            check(b.getHealth()==health&&mob.getHealth()<mobHealth,"real moving arrow passes through player, hits mob behind, and is not merely zero damage");
            own.set(definition,30);hit=ProjectileUtil.getEntityHitResult(a,rayStart,rayEnd,bounds,e->e.isPickable()&&!e.isSpectator(),36);check(hit!=null&&hit.getEntity()==b,"current value restores nearest-player picking");
            PlayerBehaviorEvents.syncContactState(a);check(((PlayerContactState)(Object)a).reality$contactFlags()==0,"restored values clear both metadata bits");
            own.set(definition,10);a.setPos(center);b.setPos(center.add(.2,0,0));mob.setPos(center.add(.3,0,0));
            a.setDeltaMovement(Vec3.ZERO);b.setDeltaMovement(Vec3.ZERO);mob.setDeltaMovement(Vec3.ZERO);
            a.push(b);b.push(a);mob.push(a);a.push(mob);
            check(a.getDeltaMovement().equals(Vec3.ZERO)&&b.getDeltaMovement().equals(Vec3.ZERO)&&mob.getDeltaMovement().equals(Vec3.ZERO),"disabled pairwise push works in both directions for players and mobs");
            check(!EntitySelector.pushableBy(b).test(a)&&!EntitySelector.pushableBy(a).test(b),"disabled pair excluded from native push/cramming candidates");
            check(PlayerContacts.canAttack(b,a)&&!PlayerContacts.canAttack(a,b),"attack contact is directional, not invulnerability of the restricted player");
            var boat=EntityType.BOAT.create(level);boat.setPos(center.add(.2,0,0));spawned.add(boat);var cart=EntityType.MINECART.create(level);cart.setPos(center.add(.2,0,0));spawned.add(cart);
            check(!a.canCollideWith(boat)&&!boat.canCollideWith(a)&&!cart.canCollideWith(a),"solid vehicle collision is disabled in both directions");
            cart.push(a);check(a.getDeltaMovement().equals(Vec3.ZERO)&&cart.getDeltaMovement().equals(Vec3.ZERO),"minecart custom push is gated too");
            var wall=h.absolutePos(new BlockPos(1,2,1));level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
            check(!level.noCollision(a,new AABB(wall).deflate(.05))&&!a.noPhysics,"entity collision gate does not enable wall phasing");level.setBlockAndUpdate(wall,Blocks.AIR.defaultBlockState());
            own.set(definition,30);b.push(a);check(a.getDeltaMovement().lengthSqr()>0&&b.getDeltaMovement().lengthSqr()>0,"native pair push restores with current values");
            check(a.canCollideWith(boat)&&boat.canCollideWith(a),"vehicle collision restores");own.set(definition,10);
            ExternalRuleService.setEnabled(rule,false);check(PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.BREAK_BLOCK),"command switch disables restriction");ExternalRuleService.start(server,isolated);check(PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.BREAK_BLOCK),"disabled state survives reload");ExternalRuleService.setEnabled(rule,true);check(!PlayerBehaviorEvents.allows(a,CanvasPlayerBehavior.Action.BREAK_BLOCK),"re-enable restores current rule");
            var allow=document();for(var raw:board(allow).getAsJsonArray("nodes"))if(raw.getAsJsonObject().has("behaviorDecision"))raw.getAsJsonObject().addProperty("behaviorDecision","allow");ExternalRuleService.publish(a,allow,"behavior");
            Consumer<BlockEvent.BreakEvent> protect=e->{if(e.getPlayer()==a)e.setCanceled(true);};NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL,protect);level.setBlockAndUpdate(pos,Blocks.DIRT.defaultBlockState());
            try{check(!a.gameMode.destroyBlock(pos)&&level.getBlockState(pos).is(Blocks.DIRT),"allow does not clear another Mod's cancellation");}finally{NeoForge.EVENT_BUS.unregister(protect);}
            var protectedItem=new ItemEntity(level,pos.getX(),pos.getY(),pos.getZ(),new ItemStack(Items.EMERALD));protectedItem.setNoPickUpDelay();level.addFreshEntity(protectedItem);spawned.add(protectedItem);
            Consumer<ItemEntityPickupEvent.Pre> protectPickup=e->{if(e.getPlayer()==a)e.setCanPickup(TriState.FALSE);};NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL,protectPickup);
            try{protectedItem.playerTouch(a);check(!protectedItem.isRemoved(),"allow preserves other pickup denial");}finally{NeoForge.EVENT_BUS.unregister(protectPickup);}
            protectedItem.setPickUpDelay(40);protectedItem.playerTouch(a);check(!protectedItem.isRemoved(),"allow preserves vanilla pickup delay");protectedItem.setNoPickUpDelay();protectedItem.playerTouch(a);check(protectedItem.isRemoved(),"native pickup resumes after delay and protection removed");
            RealityMod.LOGGER.info("PLAYER_CONTACT_PASS current actor/world, native picking and moving arrow pass-through, direct attack, not damage immunity, pairwise player/mob/vehicle push, native metadata, no wall phasing, switches/reload and foreign protection");h.succeed();
        }finally{spawned.forEach(net.minecraft.world.entity.Entity::discard);a.discard();b.discard();missing.discard();offline.run();server.setPvpAllowed(pvp);ExternalRuleService.start(server,data);}
    }
    private ExternalPlayerBehaviorGameTests() {}
}
