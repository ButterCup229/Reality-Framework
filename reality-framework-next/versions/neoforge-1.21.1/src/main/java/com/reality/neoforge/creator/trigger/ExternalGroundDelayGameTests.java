package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** New ground-origin waits only; does not rerun the historical container or appearance suite. */
@GameTestHolder("reality_ground_delay_qa") @PrefixGameTestTemplate(false)
public final class ExternalGroundDelayGameTests {
    private static Fixture active;
    private static final VariableId OWN=VariableId.parse("groundwait:own"),GATE=VariableId.parse("groundwait:gate"),WORLD=VariableId.parse("groundwait:world"),PLAYER=VariableId.parse("groundwait:player");
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @AfterBatch(batch="ground_delay") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    private static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"groundwait:own","domain":"item","initial":8},{"id":"groundwait:gate","domain":"item","initial":1},{"id":"groundwait:world","domain":"world","initial":0},{"id":"groundwait:player","domain":"player","initial":0}],"canvas":{"boards":[
        {"id":"held","ownerId":"one","form":"held","name":"地面延迟","values":{"groundwait:own":8,"groundwait:gate":1},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}}],"edges":[]},
        {"id":"ground","ownerId":"one","form":"ground","name":"地面等待","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},
        {"id":"prefix","type":"check","mode":"all","priority":2,"conditions":[{"source":"self","ref":"groundwait:gate","op":">","right":"number","value":0}]},
        {"id":"clock","type":"trigger","event":"tick","ticks":3,"mounts":{"timer":{"enabled":true,"mode":"delay","ticks":9,"unit":"tick","exit":"continue"}}},
        {"id":"own","type":"effect","effect":"add","target":"self","ref":"groundwait:own","value":-1},
        {"id":"world","type":"effect","effect":"add","target":"world","ref":"groundwait:world","value":1},
        {"id":"no-player","type":"trigger","event":"tick","ticks":3,"mounts":{"timer":{"enabled":true,"mode":"delay","ticks":9,"unit":"tick","exit":"continue"}}},
        {"id":"player","type":"effect","effect":"add","target":"actor","ref":"groundwait:player","value":100}],
        "edges":[{"from":"root","to":"prefix","port":"next"},{"from":"prefix","to":"clock","port":"yes"},{"from":"clock","to":"own","port":"next"},{"from":"clock","to":"world","port":"next"},{"from":"root","to":"no-player","port":"next"},{"from":"no-player","to":"player","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    private static final class Fixture implements AutoCloseable {
        final GameTestHelper h;final RealityMod mod=RealityMod.getInstance();final net.minecraft.server.level.ServerLevel level;final net.minecraft.server.MinecraftServer server;
        final java.nio.file.Path original,qa;final ExternalEditorGameTests.Actor a,b;final Runnable offline;final UUID blueprint;
        final List<ItemEntity> drops=new ArrayList<>();ItemEntity ground;String identity;int phase;long due;UUID task;boolean closed;
        Fixture(GameTestHelper h)throws Exception{
            this.h=h;level=h.getLevel();server=level.getServer();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();qa=original.resolve("ground-delay-qa-"+UUID.randomUUID());
            a=new ExternalEditorGameTests.Actor(level);b=new ExternalEditorGameTests.Actor(level);a.admin=true;b.admin=true;offline=ExternalEditorGameTests.onlineForTest(server,a,b);active=this;
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());CreatorWorkbenchService.start(server,qa);
            ExternalContentDelivery.give(a,document(),"held");blueprint=BlueprintItem.id(a.getMainHandItem()).orElseThrow();identity=mod.getHolderBridge().ofItemStack(a.getMainHandItem()).holderId();
            mod.getHolderBridge().ofLevel(level).set(WORLD,0);mod.getHolderBridge().ofPlayer(a).set(PLAYER,0);mod.getHolderBridge().ofPlayer(b).set(PLAYER,0);drop(a);
        }
        void drop(ExternalEditorGameTests.Actor actor){
            var pos=h.absolutePos(new net.minecraft.core.BlockPos(1,2,1));actor.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
            check(actor.drop(true),"native drop succeeds");ground=level.getEntitiesOfClass(ItemEntity.class,actor.getBoundingBox().inflate(5)).stream().filter(e->!drops.contains(e)&&BlueprintItem.id(e.getItem()).filter(blueprint::equals).isPresent()).findFirst().orElseThrow();drops.add(ground);
            ground.setNoGravity(true);ground.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);ground.setPickUpDelay(200);ground.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);
        }
        void noPlayers(){check(mod.getHolderBridge().ofPlayer(a).get(PLAYER)==0&&mod.getHolderBridge().ofPlayer(b).get(PLAYER)==0,"ground automatic wait never borrows thrower, viewer or new holder");}
        void accept(){
            var rows=BlueprintDeferredRuntime.rows();check(rows.size()==1,"one ground source queues one wait; dependent player branch remains paused");var row=rows.getFirst();
            check(row.actor()==null&&row.item().toString().equals(identity),"ground wait has original physical identity and no player");due=row.due();task=row.id();mod.getHolderBridge().ofItemStack(ground.getItem()).set(GATE,0);
        }
        void sample(){if(closed)return;try{
            noPlayers();var rows=BlueprintDeferredRuntime.rows();
            if((phase==0||phase==2||phase==4)&&rows.isEmpty())return;
            if(phase==0){accept();phase=1;return;}
            if(phase==1){
                if(!rows.isEmpty()){check(rows.getFirst().id().equals(task)&&rows.getFirst().due()==due,"later pulses never reset accepted wait");return;}
                check(mod.getHolderBridge().ofItemStack(ground.getItem()).get(OWN)==7&&mod.getHolderBridge().ofLevel(level).get(WORLD)==1,"frozen prefix and original item/world effects execute once");
                mod.getHolderBridge().ofItemStack(ground.getItem()).set(GATE,1);mod.getHolderBridge().ofItemStack(ground.getItem()).set(OWN,8);phase=2;return;
            }
            if(phase==2){
                accept();var old=ground.getItem();var saved=old.save(level.registryAccess());ground.setItem(ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)saved));old.setCount(0);
                CreatorWorkbenchService.start(server,qa);check(BlueprintDeferredRuntime.rows().getFirst().due()==due,"queue reload keeps original deadline");
                ground.setNoPickUpDelay();ground.playerTouch(b);check(ground.isRemoved(),"native pickup transfers the original item");
                var picked=b.getInventory().items.stream().filter(s->BlueprintItem.id(s).filter(blueprint::equals).isPresent()).findFirst().orElseThrow();b.setItemInHand(InteractionHand.MAIN_HAND,picked);phase=3;return;
            }
            if(phase==3){
                if(!rows.isEmpty())return;var picked=b.getMainHandItem();check(mod.getHolderBridge().ofItemStack(picked).holderId().equals(identity),"pickup and NBT reload retain original identity");
                check(mod.getHolderBridge().ofItemStack(picked).get(OWN)==7&&mod.getHolderBridge().ofLevel(level).get(WORLD)==2,"accepted ground wait follows original item into inventory without a new actor");
                mod.getHolderBridge().ofItemStack(picked).set(GATE,1);drop(b);phase=4;return;
            }
            if(phase==4){accept();ground.hurt(level.damageSources().lava(),100);check(ground.isRemoved()&&BlueprintDeferredRuntime.rows().getFirst().destroyed(),"real destruction is recorded before source disappears");phase=5;return;}
            if(phase==5&&rows.isEmpty()){
                check(mod.getHolderBridge().ofLevel(level).get(WORLD)==3,"destroyed ground source skips self output but keeps world effect");noPlayers();
                RealityMod.LOGGER.info("GROUND_DELAY_NATIVE_PASS real dropped tick, no borrowed player, frozen prefix, stable deadline, queue and NBT reload, native pickup, original source, destruction world-only continuation");close();h.succeed();
            }
        }catch(Throwable error){close();if(error instanceof Error e)throw e;if(error instanceof RuntimeException e)throw e;throw new RuntimeException(error);}}
        public void close(){if(closed)return;closed=true;if(active==this)active=null;drops.forEach(ItemEntity::discard);offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,original);}
    }
    @GameTest(template="empty",batch="ground_delay",timeoutTicks=200)
    public static void ground_origin_delay_survives_pickup_reload_and_destruction(GameTestHelper h)throws Exception{
        var fixture=new Fixture(h);h.onEachTick(fixture::sample);
    }
}
