package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.JsonParser;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Exact-source regression tests use real item entities and online server inventories. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalDeferredIdentityGameTests {
    private static final VariableId WORLD=VariableId.parse("delayidentity:world");
    private static final String SELF="delayidentity:self";
    private static void check(boolean result,String message){if(!result)throw new AssertionError(message);}
    public static double value(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound("reality:variables").getDouble(SELF);}

    public static final class Fixture implements AutoCloseable {
        public final GameTestHelper helper;public final net.minecraft.server.level.ServerLevel level;public final Path originalData,queue;
        public final ExternalEditorGameTests.Actor actor,other;public final Runnable offline;public final ItemStack source;public final List<ItemEntity> drops=new ArrayList<>();
        public Fixture(GameTestHelper helper)throws Exception{this(helper,ignored->{});}
        public Fixture(GameTestHelper helper,java.util.function.Consumer<com.google.gson.JsonObject> edit)throws Exception{
            this.helper=helper;level=helper.getLevel();var server=level.getServer();
            originalData=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();queue=originalData.resolve("deferred-identity-"+UUID.randomUUID());
            actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;other=new ExternalEditorGameTests.Actor(level);
            offline=ExternalEditorGameTests.onlineForTest(server,actor,other);CreatorWorkbenchService.start(server,queue);
            var state=RealityMod.getInstance().getPlayerStateManager().getPlayerStateService();state.getOrCreate(actor.getUUID());state.getOrCreate(other.getUUID());
            var position=helper.absolutePos(new BlockPos(1,2,1));actor.setPos(position.getCenter());other.setPos(position.offset(3,0,0).getCenter());
            var document=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"delayidentity:world","domain":"world","initial":0},{"id":"delayidentity:self","domain":"item","initial":10}],"canvas":{"boards":[{"id":"identity-wait","name":"原件延迟","values":{"delayidentity:self":10},"nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
                {"id":"wait","type":"trigger","event":"use_air","mounts":{"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":2,"exit":"continue"}}},
                {"id":"world","type":"effect","effect":"add","target":"world","ref":"delayidentity:world","value":1},
                {"id":"self","type":"effect","effect":"add","target":"self","ref":"delayidentity:self","value":1}],
                "edges":[{"from":"root","to":"wait","port":"next"},{"from":"wait","to":"world","port":"next"},{"from":"wait","to":"self","port":"next"}]}]}}}}
                """).getAsJsonObject();
            var board=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            var parallel=board.getAsJsonArray("nodes").get(1).deepCopy().getAsJsonObject();parallel.addProperty("id","parallel");board.getAsJsonArray("nodes").add(parallel);
            for(String edge:List.of("{\"from\":\"root\",\"to\":\"parallel\",\"port\":\"next\"}","{\"from\":\"parallel\",\"to\":\"world\",\"port\":\"next\"}","{\"from\":\"parallel\",\"to\":\"self\",\"port\":\"next\"}"))board.getAsJsonArray("edges").add(JsonParser.parseString(edge));
            edit.accept(document);ExternalContentDelivery.give(actor,document,"identity-wait");source=actor.getMainHandItem();
            RealityMod.getInstance().getHolderBridge().ofLevel(level).set(WORLD,0);
        }
        public void start(){BlueprintFunctionRuntime.event(level,actor,source,EventType.ON_USE_AIR,"identity:"+UUID.randomUUID());check(BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().map(com.reality.common.creator.trigger.CanvasDeferredStore.Task::group).distinct().count()==1,"accepted two branches in exactly one causal group");}
        public ItemEntity drop(ItemStack stack,int offset){
            var pos=helper.absolutePos(new BlockPos(1+offset,2,1));var entity=new ItemEntity(level,pos.getX()+0.5,pos.getY(),pos.getZ()+0.5,stack);
            entity.setNoGravity(true);entity.setNeverPickUp();check(level.addFreshEntity(entity),"real item entity spawned");drops.add(entity);return entity;
        }
        public double world(){return RealityMod.getInstance().getHolderBridge().ofLevel(level).get(WORLD);}
        public void later(int delay,Runnable action){helper.runAfterDelay(delay,()->{try{action.run();}catch(Throwable error){close();throw error;}});}
        public void uncertain(){check(world()==0,"ambiguous source cannot partially execute world output");check(BlueprintDeferredRuntime.rows().size()==2,"both branches retained");check(BlueprintDeferredRuntime.rows().stream().allMatch(row->!row.destroyed()&&row.status().equals("PENDING")&&row.error().contains("身份歧义")),"durable ambiguity is not destruction or failed output");}
        @Override public void close(){BlueprintDeferredRuntime.stop();drops.forEach(ItemEntity::discard);offline.run();CreatorWorkbenchService.start(level.getServer(),originalData);actor.discard();other.discard();}
    }

    @GameTest(template="empty",batch="external_deferred_identity_copy_destroyed",timeoutTicks=100)
    public static void two_ground_sources_do_not_overwrite_and_destroying_copy_preserves_original(GameTestHelper helper)throws Exception{
        var f=new Fixture(helper);try{
            // A duplicate already loaded before acceptance exercises queue bootstrap as well as joins.
            var copy=f.drop(f.source.copy(),2);f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var original=f.drop(f.source,0);
            BlueprintDeferredRuntime.observe(f.source,original);BlueprintDeferredRuntime.observe(copy.getItem(),copy);
            f.later(7,()->{f.uncertain();check(copy.hurt(f.level.damageSources().lava(),100)&&copy.isRemoved(),"copy actually destroyed");f.uncertain();});
            f.later(35,()->{try{check(f.world()==1&&value(f.source)==11,"proven original receives exactly one delayed write");check(BlueprintDeferredRuntime.rows().isEmpty(),"surviving accepted source resolves wait");RealityMod.LOGGER.info("EXTERNAL_DEFERRED_IDENTITY_COPY_PASS two ground candidates, pre-acceptance bootstrap, duplicate destruction and exact-source resume");helper.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_identity_original_destroyed",timeoutTicks=100)
    public static void destroyed_original_never_retargets_surviving_copy_after_restart(GameTestHelper helper)throws Exception{
        var f=new Fixture(helper);try{
            f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var original=f.drop(f.source,0);var copy=f.drop(f.source.copy(),2);
            f.later(7,()->{f.uncertain();check(original.hurt(f.level.damageSources().lava(),100)&&original.isRemoved(),"accepted original destroyed");f.uncertain();CreatorWorkbenchService.start(f.level.getServer(),f.queue);});
            f.later(35,()->{try{f.uncertain();check(!copy.isRemoved()&&value(copy.getItem())==10,"surviving same-UUID copy was never borrowed");RealityMod.LOGGER.info("EXTERNAL_DEFERRED_IDENTITY_RESTART_PASS original destruction retains ambiguity across restart without retarget or partial outputs");helper.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_identity_player_copy",timeoutTicks=100)
    public static void online_player_observation_cannot_hide_ground_original(GameTestHelper helper)throws Exception{
        var f=new Fixture(helper);try{
            f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var original=f.drop(f.source,0);f.other.setItemInHand(InteractionHand.MAIN_HAND,f.source.copy());
            BlueprintDeferredRuntime.observe(f.source,original);BlueprintDeferredRuntime.observe(f.other.getMainHandItem(),f.other);
            f.later(7,()->{f.uncertain();f.other.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);});
            f.later(35,()->{try{check(f.world()==1&&value(f.source)==11&&BlueprintDeferredRuntime.rows().isEmpty(),"removing inventory duplicate resumes only proven ground original");RealityMod.LOGGER.info("EXTERNAL_DEFERRED_IDENTITY_PLAYER_PASS player observation never overwrites ground candidate; exact original resumes");helper.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
    private ExternalDeferredIdentityGameTests(){}
}
