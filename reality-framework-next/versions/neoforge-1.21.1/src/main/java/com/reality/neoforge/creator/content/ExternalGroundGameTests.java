package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalGroundGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="external_ground_sync",timeoutTicks=100)
    public static void ground_range_sync_and_original_actor_delay_survive_real_toss(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var online=ExternalEditorGameTests.onlineForTest(server,a,b);
        for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
        CreatorWorkbenchService.start(server,data.resolve("ground-sync-"+UUID.randomUUID()));var drops=new ArrayList<ItemEntity>();
        Runnable cleanup=()->{drops.forEach(ItemEntity::discard);online.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        try{
            var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"groundsync:p","domain":"player","initial":0},{"id":"groundsync:w","domain":"world","initial":0},{"id":"groundsync:entered","domain":"world","initial":0},{"id":"groundsync:i","domain":"item","initial":0}],"canvas":{"boards":[
            {"id":"sync-held","ownerId":"one","name":"地面同步测试","form":"held","values":{"groundsync:i":0},"nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
            {"id":"air","type":"trigger","event":"use_air","mounts":{"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":8,"exit":"continue"}}},
            {"id":"player","type":"effect","effect":"add","target":"actor","ref":"groundsync:p","value":1},{"id":"world","type":"effect","effect":"add","target":"world","ref":"groundsync:w","value":1},{"id":"self","type":"effect","effect":"add","target":"self","ref":"groundsync:i","value":1}],
            "edges":[{"from":"root","to":"air","port":"next"},{"from":"air","to":"player","port":"next"},{"from":"air","to":"world","port":"next"},{"from":"air","to":"self","port":"next"}]},
            {"id":"sync-ground","ownerId":"one","name":"地面范围","form":"ground","values":{},"nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},
            {"id":"enter","type":"trigger","event":"enter_range","mounts":{"range":{"enabled":true,"mode":"enter","region":{"subject":"self","shape":"sphere","origin":"fixed","dimension":"minecraft:overworld","centerX":0,"centerY":0,"centerZ":0,"radius":2}}}},
            {"id":"out","type":"effect","effect":"add","target":"world","ref":"groundsync:entered","value":1}],
            "edges":[{"from":"root","to":"enter","port":"next"},{"from":"enter","to":"out","port":"next"}]}]}}}}
            """).getAsJsonObject();
            var center=h.absolutePos(new net.minecraft.core.BlockPos(1,2,1)).getCenter();
            var region=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(1).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region");
            region.addProperty("centerX",center.x);region.addProperty("centerY",center.y);region.addProperty("centerZ",center.z);
            ExternalContentDelivery.give(a,doc,"sync-held");var original=a.getMainHandItem();var definition=BlueprintItem.definition(original,level).orElseThrow();
            var bridge=mod.getHolderBridge();var p=VariableId.parse("groundsync:p");var w=VariableId.parse("groundsync:w");var entered=VariableId.parse("groundsync:entered");var own=VariableId.parse("groundsync:i");
            var ah=bridge.ofPlayer(a);var bh=bridge.ofPlayer(b);var world=bridge.ofLevel(level);ah.set(p,0);bh.set(p,0);world.set(w,0);world.set(entered,0);
            String identity=bridge.ofItemStack(original).holderId();BlueprintFunctionRuntime.event(level,a,original,com.reality.core.event.EventType.ON_USE_AIR,"ground-delay-before-toss");
            check(BlueprintDeferredRuntime.rows().size()==1,"accepted hand delay exists before native split");
            a.setPos(center);b.setPos(center);check(a.drop(true),"real toss succeeds");
            var ground=level.getEntitiesOfClass(ItemEntity.class,a.getBoundingBox().inflate(6)).stream().filter(e->BlueprintItem.id(e.getItem()).filter(definition.id()::equals).isPresent()).findFirst().orElseThrow();drops.add(ground);
            ground.setNoGravity(true);ground.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);ground.setPickUpDelay(1000);ground.setPos(center.add(3,0,0));
            // Establish an outside baseline through the real production event subscriber.
            groundTick(ground);ground.getEntityData().packDirty();var stable=ground.getItem().getComponentsPatch();
            for(int n=0;n<10000;n++)groundTick(ground);
            check(ground.getEntityData().packDirty()==null&&stable.equals(ground.getItem().getComponentsPatch()),"10000 idle samples do not dirty packets/components");
            // Changes arriving after the entity's own tick must still be detected next time.
            bridge.ofItemStack(ground.getItem()).set(own,2);groundTick(ground);var dirty=ground.getEntityData().packDirty();
            int itemData=com.reality.neoforge.mixin.ItemEntityDataAccessor.reality$itemData().id();
            check(dirty!=null&&dirty.stream().filter(v->v.id()==itemData).count()==1,"late component write produces one native item update");
            groundTick(ground);check(ground.getEntityData().packDirty()==null,"unchanged item does not resend");
            h.runAfterDelay(2,()->ground.setPos(center));
            h.runAfterDelay(14,()->{try{
                check(world.get(entered)==1,"actual ground range entry fires once without a holder");
                check(ah.get(p)==1&&bh.get(p)==0&&world.get(w)==1,"accepted hand delay still belongs to A after tossing");
                check(bridge.ofItemStack(ground.getItem()).get(own)==3&&identity.equals(bridge.ofItemStack(ground.getItem()).holderId()),"delay finds original physical ground item after native split");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"completed delay is not stranded or duplicated");
                RealityMod.LOGGER.info("EXTERNAL_GROUND_SYNC_PASS idle dirty-data suppression, late writes, self range entry, native toss and original actor delay");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    private static void groundTick(ItemEntity entity){net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(entity));}
    @GameTest(template="empty",batch="external_ground_forms",timeoutTicks=100)
    public static void drop_timer_has_no_player_and_pickup_returns_to_current_holder(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var online=ExternalEditorGameTests.onlineForTest(server,a,b);
        for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
        CreatorWorkbenchService.start(server,data.resolve("ground-forms-"+UUID.randomUUID()));
        var drops=new ArrayList<ItemEntity>();Runnable cleanup=()->{drops.forEach(ItemEntity::discard);online.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        try{
            var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"groundqa:p","domain":"player","initial":0},{"id":"groundqa:w","domain":"world","initial":0},{"id":"groundqa:i","domain":"item","initial":8}],"canvas":{"boards":[
            {"id":"ground-held","ownerId":"one","name":"地面流程测试","form":"held","values":{"groundqa:i":8},"nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple","handSkin":"minecraft:bread"}},
            {"id":"tick","type":"trigger","event":"tick","ticks":4},{"id":"out","type":"effect","effect":"add","target":"actor","ref":"groundqa:p","value":1}],
            "edges":[{"from":"root","to":"tick","port":"next"},{"from":"tick","to":"out","port":"next"}]},
            {"id":"ground-dropped","ownerId":"one","name":"独立地面","form":"ground","values":{"groundqa:i":999},"nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},
            {"id":"tick","type":"trigger","event":"tick","ticks":4},{"id":"self","type":"effect","effect":"add","target":"self","ref":"groundqa:i","value":1},{"id":"world","type":"effect","effect":"add","target":"world","ref":"groundqa:w","value":1},
            {"id":"no-player","type":"trigger","event":"tick","ticks":4},{"id":"player","type":"effect","effect":"add","target":"actor","ref":"groundqa:p","value":100}],
            "edges":[{"from":"root","to":"tick","port":"next"},{"from":"tick","to":"self","port":"next"},{"from":"tick","to":"world","port":"next"},{"from":"root","to":"no-player","port":"next"},{"from":"no-player","to":"player","port":"next"}]}]}}}}
            """).getAsJsonObject();
            var bridge=mod.getHolderBridge();var p=VariableId.parse("groundqa:p");var w=VariableId.parse("groundqa:w");var i=VariableId.parse("groundqa:i");
            ExternalContentDelivery.give(a,doc,"ground-held");var original=a.getMainHandItem();var definition=BlueprintItem.definition(original,level).orElseThrow();
            var ah=bridge.ofPlayer(a);var bh=bridge.ofPlayer(b);var world=bridge.ofLevel(level);ah.set(p,0);bh.set(p,0);world.set(w,0);
            String identity=bridge.ofItemStack(original).holderId();
            var location=h.absolutePos(new net.minecraft.core.BlockPos(1,2,1));a.setPos(location.getX()+.5,location.getY(),location.getZ()+.5);b.setPos(a.position());check(a.drop(true),"real toss succeeds");var ground=level.getEntitiesOfClass(ItemEntity.class,a.getBoundingBox().inflate(5)).stream().filter(e->BlueprintItem.id(e.getItem()).filter(definition.id()::equals).isPresent()).findFirst().orElseThrow();drops.add(ground);ground.setNoGravity(true);ground.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);ground.setPickUpDelay(200);
            check(a.getMainHandItem().isEmpty(),"not on original player");check(bridge.ofItemStack(ground.getItem()).get(i)==8,"drop never reapplies stale ground seeds");check(bridge.ofItemStack(ground.getItem()).holderId().equals(identity),"actual toss preserves identity after native split-all");
            check(definition.resolve(new BlueprintContext(ground.getItem(),level,a),ItemBlueprint.Form.GROUND).appearance().equals("minecraft:diamond"),"ground visual is independent");
            double[] worldAfterPickup={-1};
            // Register all callbacks before the runner iterates its task map. Adding onEachTick
            // inside another callback can rehash that map and replay the currently running step.
            h.onEachTick(()->{if(!b.getMainHandItem().isEmpty())CreatorWorkbenchService.itemTick(level,b,b.getMainHandItem(),com.reality.core.creator.graph.CardGraph.TickLocation.INVENTORY,identity,b);});
            h.runAfterDelay(14,()->{try{
                check(world.get(w)>0&&bridge.ofItemStack(ground.getItem()).get(i)==8+world.get(w),"real ground tick changes only shared world and physical item");check(ah.get(p)==0&&bh.get(p)==0,"no automatic effects on thrower or nearby player");
                double value=bridge.ofItemStack(ground.getItem()).get(i);var retired=ground.getItem();String beforeReload=bridge.ofItemStack(retired).holderId();var saved=retired.save(level.registryAccess());ground.setItem(ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)saved));retired.setCount(0);
                String restoredIdentity=bridge.ofItemStack(ground.getItem()).holderId();check(restoredIdentity.equals(identity),"save reload retains physical identity: original="+identity+", before="+beforeReload+", after="+restoredIdentity);
                ground.setNoPickUpDelay();ground.playerTouch(b);check(ground.isRemoved(),"actual pickup succeeds");var picked=b.getInventory().items.stream().filter(s->BlueprintItem.id(s).filter(definition.id()::equals).isPresent()).findFirst().orElseThrow();
                check(bridge.ofItemStack(picked).holderId().equals(identity)&&bridge.ofItemStack(picked).get(i)==value,"pickup preserves own values and identity");
                check(definition.resolve(new BlueprintContext(picked,level,b)).appearance().equals("minecraft:apple"),"pickup reselects held appearance instead of retaining diamond");
                b.setItemInHand(InteractionHand.MAIN_HAND,picked);worldAfterPickup[0]=world.get(w);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(24,()->{try{check(bh.get(p)>0&&ah.get(p)==0,"current holder supplies player context after pickup");check(world.get(w)==worldAfterPickup[0],"ground timers no longer execute on holder");h.succeed();RealityMod.LOGGER.info("EXTERNAL_GROUND_FORMS_PASS real toss, ground tick, absent player, NBT reload, pickup, same identity and current holder");}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
