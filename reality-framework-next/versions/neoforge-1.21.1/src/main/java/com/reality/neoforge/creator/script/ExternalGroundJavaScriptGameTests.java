package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.rule.ExternalRuleService;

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

@GameTestHolder("reality_js_ground_qa") @PrefixGameTestTemplate(false)
public final class ExternalGroundJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    private static final List<ItemEntity> dropped=new ArrayList<>();
    @AfterBatch(batch="js_ground") public static void cleanup(net.minecraft.server.level.ServerLevel level){dropped.forEach(ItemEntity::discard);dropped.clear();if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(boolean delayed){
        var d=ExternalPhysicalJavaScriptGameTests.document("world.add('physical:world', 3); self.add('physical:charge', -1);");
        var boards=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");var held=boards.get(0).getAsJsonObject();held.addProperty("ownerId","both");
        var ground=held.deepCopy();ground.addProperty("id","ground");ground.addProperty("form","ground");
        var nodes=ground.getAsJsonArray("nodes");var trigger=nodes.get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event","change");trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"physical:world\"}]"));
        if(delayed)trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":8,\"exit\":\"continue\"}}"));
        ground.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");nodes.get(3).getAsJsonObject().getAsJsonObject("permissions").remove("actor");
        nodes.get(2).getAsJsonObject().addProperty("target","self");nodes.get(2).getAsJsonObject().addProperty("ref","physical:charge");nodes.get(2).getAsJsonObject().addProperty("value",2);boards.add(ground);return d;
    }
    private static ItemEntity drop(ExternalPhysicalJavaScriptGameTests.Fixture f){
        var stack=f.a.getMainHandItem();f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        var entity=new ItemEntity(f.h.getLevel(),f.a.getX()+3,f.a.getY()+2,f.a.getZ(),stack);entity.setNeverPickUp();check(f.h.getLevel().addFreshEntity(entity),"ground original spawned");dropped.add(entity);
        BlueprintFunctionRuntime.tick(f.h.getLevel(),null,entity.getItem(),entity);return entity;
    }
    private static double own(ExternalPhysicalJavaScriptGameTests.Fixture f,ItemStack stack){return f.mod.getHolderBridge().ofItemStack(stack).get(VariableId.parse("physical:charge"));}
    private static void worldInput(ExternalPhysicalJavaScriptGameTests.Fixture f,double value){f.mod.getHolderBridge().ofLevel(f.h.getLevel()).set(VariableId.parse("physical:world"),value);ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,f.a.getServer()));}
    @GameTest(template="empty",batch="js_ground",timeoutTicks=200000)
    public static void ground_code_has_no_player_and_rechecks_pickup_then_delayed_original_survives_reload(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document(false),"physical-code",true,()->true),()->{
            f.reset();var ground=drop(f);worldInput(f,21);check(f.pending()>0,"ground change submits real code to worker");
            f.until(()->f.pending()==0,()->{
                check(f.world()==24&&own(f,ground.getItem())==6&&f.score(f.a)==10&&f.score(f.b)==10,"ordinary and script outputs settle once for world/self, never borrow thrower or observer");
                worldInput(f,30);check(f.pending()>0,"second ground input starts before pickup");ground.setNoPickUpDelay();ground.playerTouch(f.b);check(ground.isRemoved(),"native pickup removes the old ground carrier");
                f.until(()->f.pending()==0,()->{
                    var picked=f.b.getMainHandItem();check(f.world()==30&&own(f,picked)==6,"in-flight ground output cannot act after source changes to inventory");
                    f.await(ExternalContentDelivery.publishAsync(f.a,document(true),"physical-code",true,()->true),()->{
                        f.reset();var original=drop(f);worldInput(f,21);check(BlueprintDeferredRuntime.rows().size()==1&&f.pending()==0,"ground delay preserves accepted world/self event without inventing actor");
                        CreatorWorkbenchService.start(f.a.getServer(),f.data);
                        f.later(9,()->f.until(()->f.pending()==0&&(BlueprintDeferredRuntime.rows().isEmpty()||BlueprintDeferredRuntime.rows().stream().anyMatch(t->!t.status().equals("PENDING"))),()->{
                            check(BlueprintDeferredRuntime.rows().isEmpty()&&f.world()==24&&own(f,original.getItem())==6&&f.score(f.a)==10&&f.score(f.b)==10,"ground delayed code finds the unique original after reload and does not borrow players; rows="+BlueprintDeferredRuntime.rows());
                            RealityMod.LOGGER.info("JS_GROUND_PASS world/self current change, ordinary/code atomicity, pickup invalidates pending carrier, delayed original across service reload, no borrowed actor");cleanup(h.getLevel());h.succeed();
                        }));
                    });
                });
            });
        }));
    }
    private ExternalGroundJavaScriptGameTests(){}
}
