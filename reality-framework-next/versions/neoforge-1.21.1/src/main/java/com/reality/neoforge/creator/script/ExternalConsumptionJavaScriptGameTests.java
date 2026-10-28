package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.*;

/** Covers the already-advertised use-complete code entry on real edible items. */
@GameTestHolder("reality_js_consumption_qa") @PrefixGameTestTemplate(false)
public final class ExternalConsumptionJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_consumption") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(boolean consume,boolean fail){
        var d=ExternalPhysicalJavaScriptGameTests.document(fail?"actor.add('physical:score', 2); throw Error('consumption failure');":"actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event","use");b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        var food=JsonParser.parseString("{\"id\":\"food\",\"type\":\"function\",\"ability\":\"eat\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"food\":1,\"useTicks\":4,\"alwaysEdible\":true}}").getAsJsonObject();food.getAsJsonObject("params").addProperty("consumeItem",consume);b.getAsJsonArray("nodes").add(food);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ordinary-self\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"physical:charge\",\"value\":2}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"food\",\"port\":\"next\",\"mount\":true}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"ordinary-self\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"food\",\"to\":\"code\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"food\",\"to\":\"out\",\"port\":\"next\"}"));return d;
    }
    private static void finish(ExternalPhysicalJavaScriptGameTests.Fixture f,ExternalPhysicalJavaScriptGameTests.Step done){
        f.later(1,()->{f.a.stepUse();if(f.a.isUsingItem())finish(f,done);else f.until(()->f.pending()==0,done);});
    }
    @GameTest(template="empty",batch="js_consumption",timeoutTicks=200000)
    public static void use_complete_code_accepts_consumption_receipt_but_never_writes_a_ghost_item(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;f.a.setGameMode(GameType.SURVIVAL);
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document(false,false),"physical-code",true,()->true),()->{
            f.reset();f.use();finish(f,()->{
                check(f.score(f.a)==13&&f.world()==23&&f.self()==6,"retained edible applies ordinary/code actor/world/self after genuine use completion");
                f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                f.await(ExternalContentDelivery.publishAsync(f.a,document(true,false),"physical-code",true,()->true),()->{
                    f.reset();var original=f.a.getMainHandItem();f.use();finish(f,()->{
                        check(f.a.getMainHandItem().isEmpty()&&f.score(f.a)==13&&f.world()==23,"last-item consumption keeps the completed actor/world event instead of rejecting missing source");
                        check(f.mod.getHolderBridge().ofItemStack(original).get(VariableId.parse("physical:charge"))==5,"neither ordinary nor scripted output writes the detached consumed original");
                        f.await(ExternalContentDelivery.publishAsync(f.a,document(true,true),"physical-code",true,()->true),()->{
                            f.reset();f.use();finish(f,()->{
                                check(f.a.getMainHandItem().isEmpty()&&f.score(f.a)==10&&f.world()==20,"script failure leaves no ordinary half-output, without fabricating a replacement for consumed food");
                                RealityMod.LOGGER.info("JS_CONSUMPTION_PASS genuine native completion, retained self, confirmed consumption actor/world, skipped ghost self, failed code leaves no half-output");cleanup(h.getLevel());h.succeed();
                            });
                        });
                    });
                });
            });
        }));
    }
    private ExternalConsumptionJavaScriptGameTests(){}
}
