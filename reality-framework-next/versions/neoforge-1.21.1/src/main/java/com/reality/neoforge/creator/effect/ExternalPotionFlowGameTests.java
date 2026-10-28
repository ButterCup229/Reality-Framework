package com.reality.neoforge.creator.effect;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_potion_flow_qa") @PrefixGameTestTemplate(false)
public final class ExternalPotionFlowGameTests {
    private static final VariableId P=VariableId.parse("potionqa:p"),W=VariableId.parse("potionqa:w"),I=VariableId.parse("potionqa:i");
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    static JsonObject delayed(String delivery){
        var doc=ExternalPotionGameTests.document(delivery);var board=board(doc);
        String event=delivery.equals("drink")?"potion_drink":delivery.equals("splash")?"potion_hit":"potion_pulse";
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"wait\",\"type\":\"trigger\",\"event\":\""+event+"\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":8,\"exit\":\"continue\"}}}"));
        for(var raw:board.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("brew"))raw.getAsJsonObject().addProperty("to","wait");
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"wait\",\"to\":\"check\",\"port\":\"next\"}"));return doc;
    }
    public static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject combination(){
        var doc=delayed("lingering");var b=board(doc);b.addProperty("id","potion-combination");
        for(var raw:b.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.get("id").getAsString().equals("wait")){n.add("events",JsonParser.parseString("[\"potion_pulse\",\"potion_pulse\"]"));n.addProperty("eventMode","ordered");}if(n.get("id").getAsString().equals("brew")){n.getAsJsonObject("params").addProperty("pulseTicks",100);n.getAsJsonObject("params").addProperty("duration",200);}}
        for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("brew"))raw.getAsJsonObject().addProperty("from","root");return doc;
    }
    @GameTest(template="empty",batch="potion_clock",timeoutTicks=75)
    public static void cloud_clock_continues_only_hit_targets_and_cancel_does_not_refund(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("potion-clock-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var stranger=new ExternalEditorGameTests.Actor(level);var players=List.of(actor,a,b,stranger);var leave=ExternalEditorGameTests.onlineForTest(server,actor,a,b,stranger);var clouds=new ArrayList<net.minecraft.world.entity.AreaEffectCloud>();var finished=new boolean[1];
        Runnable cleanup=()->{if(finished[0])return;finished[0]=true;clouds.forEach(Entity::discard);players.forEach(Entity::discard);leave.run();CreatorWorkbenchService.start(server,data);};java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:players)mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());var doc=combination();var board=board(doc);board.addProperty("id","potion-clock");
            for(var raw:board.getAsJsonArray("nodes"))if(raw.getAsJsonObject().get("id").getAsString().equals("wait")){var n=raw.getAsJsonObject();n.add("events",JsonParser.parseString("[\"potion_pulse\",\"tick\"]"));n.addProperty("eventMode","all");n.addProperty("ticks",5);}
            var paid=JsonParser.parseString("""
                {"id":"paid","type":"trigger","event":"potion_pulse","mounts":{"budget":{"enabled":true,"id":"potionqa:paid","name":"药剂储量","value":{"mode":"pause_ready","scope":"player","unit":"tick","interval":1000,"increment":1,"threshold":1,"capacity":2,"cost":1,"initial":2}},"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":4,"exit":"cancel"},"range":{"enabled":true,"mode":"inside","region":{"subject":"target","origin":"self","shape":"sphere","dimension":"minecraft:overworld","minX":0,"minY":0,"minZ":0,"maxX":1,"maxY":1,"maxZ":1,"centerX":0,"centerY":0,"centerZ":0,"radius":4}}}}
                """).getAsJsonObject();board.getAsJsonArray("nodes").add(paid);board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"paid-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"potionqa:paidout\",\"value\":1}"));board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"paid\",\"port\":\"next\"}"));board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"paid\",\"to\":\"paid-out\",\"port\":\"next\"}"));doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"potionqa:paidout\",\"domain\":\"world\",\"initial\":0}"));
            ExternalContentDelivery.give(actor,doc,"potion-clock");var bridge=mod.getHolderBridge();for(var player:players)bridge.ofPlayer(player).set(P,20);bridge.ofLevel(level).set(W,100);var paidout=VariableId.parse("potionqa:paidout");bridge.ofLevel(level).set(paidout,0);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));a.setPos(center);b.setPos(center.add(1,0,0));stranger.setPos(center.add(12,0,0));for(var player:List.of(a,b,stranger))level.addNewPlayer(player);
            ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(level,actor),center);for(var entity:level.getAllEntities())if(entity instanceof net.minecraft.world.entity.AreaEffectCloud cloud&&!BlueprintPotionRuntime.payloadStack(cloud).isEmpty())clouds.add(cloud);check(clouds.size()==1,"one actual cloud");var cloud=clouds.getFirst();var source=BlueprintPotionRuntime.payloadStack(cloud);var definition=BlueprintItem.definition(source,level).orElseThrow();
            check(BlueprintItemTimeBudgets.read(source,level,definition,actor.getUUID(),"potionqa:paid").orElseThrow()==0,"two actual targets each accepted one paid step");b.setPos(center.add(10,0,0));stranger.setPos(center.add(1,0,0));
            h.runAfterDelay(2,()->guarded.accept(()->{BlueprintDeferredRuntime.tick(server);CreatorWorkbenchService.start(server,workspace);}));
            h.runAfterDelay(19,()->guarded.accept(()->{try{BlueprintDeferredRuntime.tick(server);check(bridge.ofLevel(level).get(paidout)==1,"A finishes paid wait, B range cancellation gives no output");check(BlueprintItemTimeBudgets.read(source,level,definition,actor.getUUID(),"potionqa:paid").orElseThrow()==0,"successful debits remain consumed after cancellation and service reload");check(bridge.ofLevel(level).get(W)==98&&bridge.ofPlayer(a).get(P)==19&&bridge.ofPlayer(b).get(P)==19,"clock finishes already hit target lanes without another pulse");check(bridge.ofPlayer(stranger).get(P)==20,"clock cannot manufacture a hit for a newly arrived player");check(new CanvasDeferredStore(workspace).catalog().tasks().isEmpty(),"all due target waits settled once");RealityMod.LOGGER.info("POTION_CLOCK_NATIVE_PASS original target clocks, no stranger hits, per-hit debits, range cancellation without refunds and service reload");h.succeed();}catch(java.io.IOException e){throw new RuntimeException(e);}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    @GameTest(template="empty",batch="potion_combo",timeoutTicks=70)
    public static void cloud_combination_does_not_pool_targets_and_retains_waits(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("potion-combo-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,actor,a,b);var clouds=new ArrayList<net.minecraft.world.entity.AreaEffectCloud>();var finished=new boolean[1];
        Runnable cleanup=()->{if(finished[0])return;finished[0]=true;clouds.forEach(Entity::discard);List.of(actor,a,b).forEach(Entity::discard);leave.run();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:List.of(actor,a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());ExternalContentDelivery.give(actor,combination(),"potion-combination");var bridge=mod.getHolderBridge();for(var player:List.of(actor,a,b))bridge.ofPlayer(player).set(P,20);bridge.ofLevel(level).set(W,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));a.setPos(center);b.setPos(center.add(1,0,0));level.addNewPlayer(a);level.addNewPlayer(b);
            ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(level,actor),center);for(var entity:level.getAllEntities())if(entity instanceof net.minecraft.world.entity.AreaEffectCloud cloud&&!BlueprintPotionRuntime.payloadStack(cloud).isEmpty())clouds.add(cloud);check(clouds.size()==1,"native lingering cloud");var cloud=clouds.getFirst();
            check(new CanvasDeferredStore(workspace).catalog().tasks().isEmpty()&&bridge.ofLevel(level).get(W)==100,"A and B first pulses cannot complete each other's ordered pair");
            // Save native NBT while both target lanes have exactly one accepted pulse.
            var saved=cloud.saveWithoutId(new net.minecraft.nbt.CompoundTag());cloud.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);var restored=new net.minecraft.world.entity.AreaEffectCloud(net.minecraft.world.entity.EntityType.AREA_EFFECT_CLOUD,level);restored.load(saved);check(level.addFreshEntity(restored),"restored native cloud");clouds.add(restored);CreatorWorkbenchService.start(server,workspace);b.setPos(center.add(10,0,0));
            h.runAfterDelay(2,()->guarded.accept(()->{restored.tickCount=100;BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(restored));BlueprintPotionRuntime.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(restored));try{var rows=new CanvasDeferredStore(workspace).catalog().tasks();check(rows.size()==1&&rows.getFirst().target().equals(a.getUUID()),"only A completed its own pair; duplicate callback does not enqueue twice");}catch(java.io.IOException e){throw new RuntimeException(e);}}));
            h.runAfterDelay(13,()->guarded.accept(()->{try{BlueprintDeferredRuntime.tick(server);check(bridge.ofPlayer(a).get(P)==19&&bridge.ofPlayer(b).get(P)==20&&bridge.ofLevel(level).get(W)==99,"only original target A settles after delay");check(bridge.ofItemStack(BlueprintPotionRuntime.payloadStack(restored)).get(I)==7,"live cloud retains original potion self output");check(new CanvasDeferredStore(workspace).catalog().tasks().isEmpty(),"target wait consumed once");RealityMod.LOGGER.info("POTION_COMBINATION_NATIVE_PASS per-target ordered pulses, native cloud NBT and service reload, independent waiting and live original self output");h.succeed();}catch(java.io.IOException e){throw new RuntimeException(e);}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    @GameTest(template="empty",batch="potion_flow",timeoutTicks=70)
    public static void native_splash_delays_keep_each_target_and_destroyed_source_across_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("potion-flow-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var c=new ExternalEditorGameTests.Actor(level);
        var players=List.of(actor,a,b,c);var leave=ExternalEditorGameTests.onlineForTest(server,actor,a,b,c);var finished=new boolean[1];
        Runnable cleanup=()->{if(finished[0])return;finished[0]=true;players.forEach(Entity::discard);leave.run();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:players)mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            var doc=delayed("splash");ExternalContentDelivery.give(actor,doc,"potion");var bridge=mod.getHolderBridge();for(var player:players)bridge.ofPlayer(player).set(P,20);bridge.ofPlayer(actor).set(P,10);bridge.ofLevel(level).set(W,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));int offset=0;for(var player:List.of(a,b,c)){player.setPos(center.add(++offset*.5,0,0));level.addNewPlayer(player);}
            var projectile=ExternalPotionGameTests.throwPotion(level,actor);ExternalPotionGameTests.hit(projectile,center);
            check(bridge.ofLevel(level).get(W)==100,"accepted hits wait before outputs");var rows=new CanvasDeferredStore(workspace).catalog().tasks();check(rows.size()==3,"three targets have three independent waits, not one exclusive item wait");
            check(rows.stream().allMatch(t->t.destroyed()&&t.potionSource()!=null&&t.actor().equals(actor.getUUID())),"queue retains proven destroyed original item and original actor");check(rows.stream().map(CanvasDeferredStore.Task::target).collect(java.util.stream.Collectors.toSet()).equals(Set.of(a.getUUID(),b.getUUID(),c.getUUID())),"exact accepted native target IDs");
            bridge.ofPlayer(b).set(P,0);actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(actor,doc,"potion");var replacement=actor.getMainHandItem();CreatorWorkbenchService.start(server,workspace);
            h.runAfterDelay(12,()->guarded.accept(()->{try{
                BlueprintDeferredRuntime.tick(server);check(bridge.ofLevel(level).get(W)==98,"world settles per eligible target after reload");check(bridge.ofPlayer(a).get(P)==19&&bridge.ofPlayer(b).get(P)==0&&bridge.ofPlayer(c).get(P)==19,"current target guard does not borrow another player's state");check(bridge.ofPlayer(actor).get(P)==12,"original actor receives accepted target outputs");check(bridge.ofItemStack(replacement).get(I)==8,"same-template replacement never receives destroyed original's self writes");check(new CanvasDeferredStore(workspace).catalog().tasks().isEmpty(),"all accepted waits settled exactly once");
                RealityMod.LOGGER.info("POTION_FLOW_NATIVE_PASS native throw and impact, three independent targets, current guards, consumed original, service reload and no replacement-item writes");h.succeed();
            }catch(java.io.IOException e){throw new RuntimeException(e);}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}
