package com.reality.neoforge.creator.effect;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalPotionGameTests {
    private static final VariableId P=VariableId.parse("potionqa:p"),W=VariableId.parse("potionqa:w"),I=VariableId.parse("potionqa:i");
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static JsonObject document(String delivery){var doc=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"potionqa:p","domain":"player","initial":20},{"id":"potionqa:w","domain":"world","initial":100},{"id":"potionqa:i","domain":"item","initial":8}],"canvas":{"boards":[{"id":"potion","name":"药剂目标结算","values":{"potionqa:i":8},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:splash_potion"}},
        {"id":"brew","type":"function","ability":"potion","parentId":"root","params":{"delivery":"splash","radius":4,"duration":30,"pulseTicks":5}},
        {"id":"check","type":"check","mode":"all","priority":1,"conditions":[{"source":"actor","ref":"potionqa:p","op":">=","right":"number","value":10},{"source":"target","ref":"potionqa:p","op":">=","right":"number","value":1}]},
        {"id":"target","type":"effect","effect":"add","target":"target","ref":"potionqa:p","value":-1},
        {"id":"actor","type":"effect","effect":"add","target":"actor","ref":"potionqa:p","value":1},
        {"id":"world","type":"effect","effect":"add","target":"world","ref":"potionqa:w","value":-1},
        {"id":"self","type":"effect","effect":"add","target":"self","ref":"potionqa:i","value":-1}],
        "edges":[{"from":"root","to":"brew","port":"next","mount":true},{"from":"brew","to":"check","port":"next"},{"from":"check","to":"target","port":"yes"},{"from":"check","to":"actor","port":"yes"},{"from":"check","to":"world","port":"yes"},{"from":"check","to":"self","port":"yes"}]}]}}}}
        """).getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonObject("params").addProperty("delivery",delivery);return doc;}
    public static ThrownPotion throwPotion(net.minecraft.server.level.ServerLevel level,ExternalEditorGameTests.Actor actor){
        // The fixture actor can stand just outside a ticking test chunk. getAllEntities()
        // lists tracked entities only, so it can miss a successfully added projectile.
        var spawned=new ArrayList<ThrownPotion>();
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> joined=e->{
            if(e.getLevel()==level&&e.getEntity() instanceof ThrownPotion p&&p.getOwner()==actor)spawned.add(p);
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,joined);
        try{
            var result=actor.getMainHandItem().use(level,actor,InteractionHand.MAIN_HAND);
            check(result.getResult().consumesAction()&&spawned.size()==1&&spawned.getFirst().isAddedToLevel(),
                    "native item use did not add exactly one potion: result="+result.getResult()+", joins="+spawned.size());
            return spawned.getFirst();
        }finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(joined);}
    }
    public static void hit(ThrownPotion projectile,Vec3 position)throws Exception{
        projectile.setPos(position);var method=ThrownPotion.class.getDeclaredMethod("onHit",HitResult.class);method.setAccessible(true);
        method.invoke(projectile,new BlockHitResult(position,net.minecraft.core.Direction.UP,net.minecraft.core.BlockPos.containing(position),false));
    }
    @GameTest(template="empty",batch="external_potion_status",timeoutTicks=80)
    public static void splash_temporary_target_status_does_not_mutate_base(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var target=new ExternalEditorGameTests.Actor(level);
        var cleanup=ExternalEditorGameTests.onlineForTest(server,actor,target);CreatorWorkbenchService.start(server,data.resolve("potion-status-"+UUID.randomUUID()));
        try{
            for(var p:List.of(actor,target))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());var doc=document("splash");
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.get("id").getAsString().equals("target")){n.addProperty("effect","buff");n.addProperty("text","potionqa:status");n.addProperty("duration",40);n.addProperty("enabled",true);n.addProperty("value",-5);}}
            ExternalContentDelivery.give(actor,doc,"potion");var bridge=mod.getHolderBridge();var targetHolder=bridge.ofPlayer(target);targetHolder.set(P,20);bridge.ofPlayer(actor).set(P,10);bridge.ofLevel(level).set(W,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));target.setPos(center);level.addNewPlayer(target);
            hit(throwPotion(level,actor),center);check(targetHolder.get(P)==15&&targetHolder.getRaw(P).orElseThrow()==20,"potion target receives modifier, not base subtraction");check(bridge.ofPlayer(actor).get(P)==11&&bridge.ofLevel(level).get(W)==99,"other outputs retain their actor/world scope");
            targetHolder.set(P,12);check(targetHolder.get(P)==7,"base edits after impact keep temporary potion modifier");
            RealityMod.LOGGER.info("EXTERNAL_POTION_STATUS_PASS native impact delivers temporary target status alongside independent actor/world writes");h.succeed();
        }finally{actor.discard();target.discard();cleanup.run();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="external_potion_drink",timeoutTicks=90)
    public static void drinking_uses_native_duration_same_actor_target_and_release(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);CreatorWorkbenchService.start(server,data.resolve("potion-drink-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        Runnable cleanup=()->{actor.discard();unregister.run();CreatorWorkbenchService.start(server,data);};
        try{
            ExternalContentDelivery.give(actor,document("drink"),"potion");var stack=actor.getMainHandItem();var bridge=mod.getHolderBridge();bridge.ofPlayer(actor).set(P,20);bridge.ofLevel(level).set(W,100);
            stack.use(level,actor,InteractionHand.MAIN_HAND);check(actor.isUsingItem()&&stack.getUseDuration(actor)==32&&stack.getUseAnimation()==net.minecraft.world.item.UseAnim.DRINK,"real use enters 32-tick drinking mode");
            actor.releaseUsingItem();check(!BlueprintPotionRuntime.drinking(stack)&&bridge.ofLevel(level).get(W)==100&&stack.getCount()==1,"release has no output or consumption");
            stack.use(level,actor,InteractionHand.MAIN_HAND);for(int n=1;n<=32;n++){final int step=n;h.runAfterDelay(n,()->{try{
                actor.stepUse();if(step==31)check(bridge.ofLevel(level).get(W)==100&&actor.getMainHandItem()==stack,"before completion has no effects");
                if(step==32){check(actor.getMainHandItem().isEmpty(),"survival drink consumes source");check(bridge.ofPlayer(actor).get(P)==20,"actor +1 and target -1 coalesce on same real player");check(bridge.ofLevel(level).get(W)==99,"drinking settles one world output");RealityMod.LOGGER.info("EXTERNAL_POTION_DRINK_PASS native duration, release, consumption and same-player role alias settlement");h.succeed();cleanup.run();}
            }catch(Throwable error){cleanup.run();throw error;}});}
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_potions",timeoutTicks=100)
    public static void splash_three_players_keeps_actor_target_and_self_distinct(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var c=new ExternalEditorGameTests.Actor(level);
        var players=List.of(actor,a,b,c);var cleanup=ExternalEditorGameTests.onlineForTest(server,actor,a,b,c);CreatorWorkbenchService.start(server,data.resolve("potion-"+UUID.randomUUID()));
        try{
            for(var player:players)mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());ExternalContentDelivery.give(actor,document("splash"),"potion");
            var bridge=mod.getHolderBridge();for(var player:players)bridge.ofPlayer(player).set(P,20);bridge.ofPlayer(actor).set(P,10);bridge.ofLevel(level).set(W,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));int n=0;for(var player:List.of(a,b,c)){player.setPos(center.add(++n*0.5,0,0));level.addNewPlayer(player);}
            var original=actor.getMainHandItem();var identity=bridge.ofItemStack(original).holderId();var projectile=throwPotion(level,actor);check(actor.getMainHandItem().isEmpty(),"survival throwing consumes exact original stack");
            var source=BlueprintPotionRuntime.payloadStack(projectile);check(bridge.ofItemStack(source).holderId().equals(identity),"projectile retains physical identity");hit(projectile,center);
            check(projectile.isRemoved(),"accepted native onHit removes potion");for(var player:List.of(a,b,c))check(bridge.ofPlayer(player).get(P)==19,"each target loses exactly one");
            check(bridge.ofLevel(level).get(W)==97,"world is decremented once per target");check(bridge.ofPlayer(actor).get(P)==13,"actor is distinct and receives three actor outputs");check(bridge.ofItemStack(source).get(I)==5,"self outputs use original projectile item, not current hand");
            RealityMod.LOGGER.info("EXTERNAL_POTION_SPLASH_PASS native throw/onHit, three targets, world -3, actor distinct, original identity and self values");h.succeed();
        }finally{players.forEach(Entity::discard);cleanup.run();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="external_potion_cloud",timeoutTicks=100)
    public static void lingering_pulses_reload_without_replaying_and_rescan_actual_targets(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);
        var cleanup=ExternalEditorGameTests.onlineForTest(server,actor,a,b);CreatorWorkbenchService.start(server,data.resolve("potion-cloud-"+UUID.randomUUID()));AreaEffectCloud cloud=null,reloaded=null;
        try{
            for(var p:List.of(actor,a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalContentDelivery.give(actor,document("lingering"),"potion");var bridge=mod.getHolderBridge();for(var p:List.of(actor,a,b))bridge.ofPlayer(p).set(P,20);bridge.ofLevel(level).set(W,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));a.setPos(center);b.setPos(center.add(1,0,0));level.addNewPlayer(a);level.addNewPlayer(b);
            var projectile=throwPotion(level,actor);hit(projectile,center);for(var entity:level.getAllEntities())if(entity instanceof AreaEffectCloud area&&!BlueprintPotionRuntime.payloadStack(area).isEmpty())cloud=area;check(cloud!=null,"lingering impact spawns actual vanilla cloud");
            check(bridge.ofLevel(level).get(W)==98,"first pulse independently hits two players");cloud.tickCount=5;BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(cloud));BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(cloud));check(bridge.ofLevel(level).get(W)==96,"same pulse callback cannot repeat");
            bridge.ofItemStack(BlueprintPotionRuntime.payloadStack(cloud)).add(I,10); // A late deferred write after its pulse.
            var saved=cloud.saveWithoutId(new CompoundTag());cloud.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);reloaded=new AreaEffectCloud(EntityType.AREA_EFFECT_CLOUD,level);reloaded.load(saved);BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(reloaded));check(bridge.ofLevel(level).get(W)==96,"real entity NBT reload preserves age and last pulse");
            b.setPos(center.add(10,0,0));reloaded.tickCount=10;BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(reloaded));check(bridge.ofLevel(level).get(W)==95&&bridge.ofPlayer(a).get(P)==17&&bridge.ofPlayer(b).get(P)==18,"next pulse rescans actual area, not saved target list");
            check(bridge.ofItemStack(BlueprintPotionRuntime.payloadStack(reloaded)).get(I)==13,"reload preserves original potion own values including writes after last pulse");
            RealityMod.LOGGER.info("EXTERNAL_POTION_CLOUD_PASS native cloud, per-target pulse, no repeat, real NBT reload, current membership and own values");h.succeed();
        }finally{if(cloud!=null)cloud.discard();if(reloaded!=null)reloaded.discard();for(var p:List.of(actor,a,b))p.discard();cleanup.run();CreatorWorkbenchService.start(server,data);}
    }
}
