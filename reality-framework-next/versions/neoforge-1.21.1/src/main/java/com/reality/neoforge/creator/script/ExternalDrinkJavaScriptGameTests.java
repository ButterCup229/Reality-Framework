package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintPotionRuntime;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.*;

/** Real drinking completion; shared use/drink outputs must form one atomic batch. */
@GameTestHolder("reality_js_drink_qa") @PrefixGameTestTemplate(false)
public final class ExternalDrinkJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_drink") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(boolean delayed,boolean fail){
        var d=ExternalPhysicalJavaScriptGameTests.document(fail?"actor.add('physical:score', 2); throw Error('drink failure');":"actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var use=b.getAsJsonArray("nodes").get(1).getAsJsonObject();use.addProperty("ability","potion");use.add("params",JsonParser.parseString("{\"delivery\":\"drink\",\"radius\":4,\"duration\":40,\"pulseTicks\":5}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"self-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"physical:charge\",\"value\":2}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"target-code\",\"type\":\"script\",\"language\":\"javascript\",\"enabled\":true,\"published\":\"target.add('physical:score', 4);\",\"permissions\":{\"target\":{\"read\":[\"physical:score\"],\"write\":[\"physical:score\"]}}}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"target-code\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"self-out\",\"port\":\"next\"}"));
        if(delayed){
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"wait\",\"type\":\"trigger\",\"event\":\"potion_drink\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}}"));
            for(var raw:b.getAsJsonArray("edges"))if(raw.getAsJsonObject().get("from").getAsString().equals("use"))raw.getAsJsonObject().addProperty("from","wait");
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"wait\",\"port\":\"next\"}"));
        }
        else{
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"generic-use\",\"type\":\"trigger\",\"event\":\"use\"}"));
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"generic-use\",\"port\":\"next\"}"));
            for(String out:java.util.List.of("out","code","self-out")){var e=new JsonObject();e.addProperty("from","generic-use");e.addProperty("to",out);e.addProperty("port","next");b.getAsJsonArray("edges").add(e);}
        }
        return d;
    }
    private static void drink(ExternalPhysicalJavaScriptGameTests.Fixture f,int elapsed,ExternalPhysicalJavaScriptGameTests.Step done){
        f.later(1,()->{f.a.stepUse();if(elapsed<31){check(f.a.isUsingItem()&&f.score(f.a)==10&&f.world()==20,"no effect before native 32-tick completion");drink(f,elapsed+1,done);}else{check(!f.a.isUsingItem(),"native drinking finishes after 32 ticks");done.run();}});
    }
    @GameTest(template="empty",batch="js_drink",timeoutTicks=200000)
    public static void drink_code_uses_actual_drinker_and_single_native_completion(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;f.a.setGameMode(GameType.CREATIVE);
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document(false,false),"physical-code",true,()->true),()->{
            f.reset();var original=f.a.getMainHandItem();f.use();f.a.releaseUsingItem();
            check(!BlueprintPotionRuntime.drinking(original)&&f.pending()==0&&f.score(f.a)==10&&f.world()==20,"cancelled drink neither consumes nor executes");
            f.use();drink(f,0,()->f.until(()->f.pending()==0,()->{
                check(f.a.getMainHandItem()==original&&f.score(f.a)==17&&f.score(f.b)==10&&f.world()==23&&f.self()==6,"retained source: actor/target alias, shared terminal once, real self; score="+f.score(f.a)+" world="+f.world()+" self="+f.self());
                f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.a.setGameMode(GameType.SURVIVAL);
                f.await(ExternalContentDelivery.publishAsync(f.a,document(false,false),"physical-code",true,()->true),()->{
                    f.reset();var consumed=f.a.getMainHandItem();f.use();drink(f,0,()->f.until(()->f.pending()==0,()->{
                        check(f.a.getMainHandItem().isEmpty()&&f.score(f.a)==17&&f.world()==23,"consumed drink preserves actor/target/world completion");
                        check(f.mod.getHolderBridge().ofItemStack(consumed).get(VariableId.parse("physical:charge"))==5,"no writes to consumed ghost self");
                        f.await(ExternalContentDelivery.publishAsync(f.a,document(true,false),"physical-code",true,()->true),()->{
                            f.reset();f.use();drink(f,0,()->{
                                check(f.a.getMainHandItem().isEmpty()&&f.pending()==0&&f.score(f.a)==10&&f.world()==20,"explicit delay does not start code or execute at completion");
                                f.until(()->f.score(f.a)==17&&f.world()==23&&f.pending()==0,()->{
                                    f.await(ExternalContentDelivery.publishAsync(f.a,document(false,true),"physical-code",true,()->true),()->{
                                        f.reset();f.use();drink(f,0,()->f.until(()->f.pending()==0,()->{
                                            check(f.a.getMainHandItem().isEmpty()&&f.score(f.a)==10&&f.world()==20,"throw leaves no ordinary or target half-output and does not refund consumed drink");
                                            RealityMod.LOGGER.info("JS_DRINK_PASS native duration/release, retained and consumed source, actual target alias, shared terminals, consumed delayed target, failure atomicity");cleanup(h.getLevel());h.succeed();
                                        }));
                                    });
                                });
                            });
                        });
                    }));
                });
            }));
        }));
    }
    private ExternalDrinkJavaScriptGameTests(){}
}
