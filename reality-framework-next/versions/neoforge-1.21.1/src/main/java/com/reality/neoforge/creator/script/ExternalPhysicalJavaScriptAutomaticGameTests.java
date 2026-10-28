package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("reality_js_automatic_qa") @PrefixGameTestTemplate(false)
public final class ExternalPhysicalJavaScriptAutomaticGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_automatic") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    @AfterBatch(batch="js_sustained_item") public static void cleanupSustained(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    @AfterBatch(batch="js_sustained_sibling") public static void cleanupSibling(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    @AfterBatch(batch="js_thread_boundary") public static void cleanupThread(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String event){
        var d=ExternalPhysicalJavaScriptGameTests.document("actor.add('physical:score', 2); self.add('physical:charge', -1);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event",event);
        if(event.equals("tick")){trigger.addProperty("type","function");trigger.addProperty("ability","tick");trigger.addProperty("parentId","root");trigger.add("params",JsonParser.parseString("{\"timerMode\":\"once\",\"delay\":1}"));}
        else{trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"physical:world\"}]"));}
        if(!event.equals("tick"))b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");return d;
    }
    private static void sample(ExternalPhysicalJavaScriptGameTests.Fixture f){BlueprintFunctionRuntime.tick(f.h.getLevel(),f.a,f.a.getMainHandItem());}
    @GameTest(template="empty",batch="js_thread_boundary",timeoutTicks=200000)
    public static void native_status_proposals_never_resolve_live_holders_on_worker_thread(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        var d=ExternalPhysicalJavaScriptGameTests.document("actor.status('minecraft:strength', 2, 40);");
        var board=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var permissions=board.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions");permissions.getAsJsonObject("actor").add("nativeStatuses",JsonParser.parseString("[\"minecraft:strength\"]"));
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,d,"physical-code",true,()->true),()->{
            f.reset();var item=com.reality.neoforge.item.blueprint.BlueprintItem.definition(f.a.getMainHandItem(),h.getLevel()).orElseThrow();var p=item.events().getFirst();
            var input=new com.reality.neoforge.item.blueprint.BlueprintContext(f.a.getMainHandItem(),h.getLevel(),f.a,p.references());
            com.reality.common.creator.effect.CanvasEffectEngine.Holders holders=subject->{
                check(f.a.getServer().isSameThread(),"live holder resolver was called from a worker thread");
                return switch(subject.domain()){
                    case PLAYER->f.mod.getHolderBridge().ofPlayer(f.a);case WORLD->f.mod.getHolderBridge().ofLevel(h.getLevel());case ITEM->f.mod.getHolderBridge().ofItemStack(f.a.getMainHandItem());default->null;
                };
            };
            var output=new ExternalJavaScriptRuntime.GraphOutput(item.id(),f.a.getUUID(),com.reality.core.variable.VariableDomain.ITEM,p,p.evaluatePlan(input),input,()->input,holders,()->true);
            var future=ExternalJavaScriptRuntime.executeGraph(java.util.List.of(output),()->true,effects->{
                check(f.a.getServer().isSameThread(),"settlement must run on the server thread");
                var engine=new com.reality.common.creator.effect.CanvasEffectEngine();engine.apply(engine.planEffectsForSubjects(effects.getFirst(),holders,f.mod.getPlayerStateManager().getVariableRegistry()::find));
            });
            f.await(future,()->{check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"native status actually applied");RealityMod.LOGGER.info("JS_THREAD_BOUNDARY_PASS worker proposals use captured domains; live holders and settlement remain server-thread-only");f.close();active=null;h.succeed();});
        }));
    }
    @GameTest(template="empty",batch="js_sustained_item",timeoutTicks=200000)
    public static void sustained_code_caches_status_output_and_stops_on_current_condition(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        var d=ExternalPhysicalJavaScriptGameTests.document("if(self.get('physical:charge') > 0) actor.status('minecraft:strength', 2, 40);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event","sustain");b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        var out=b.getAsJsonArray("nodes").get(2).getAsJsonObject();out.addProperty("effect","status");out.remove("ref");out.addProperty("text","minecraft:speed");out.addProperty("value",1);out.addProperty("duration",40);out.addProperty("enabled",true);
        b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions").getAsJsonObject("actor").add("nativeStatuses",JsonParser.parseString("[\"minecraft:strength\"]"));
        // Gate both static and code output so neither path renews after charge is lost.
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"check\",\"type\":\"check\",\"priority\":1,\"mode\":\"all\",\"conditions\":[{\"source\":\"self\",\"ref\":\"physical:charge\",\"op\":\">\",\"value\":0}]}"));
        for(int i:new int[]{1,2}){b.getAsJsonArray("edges").get(i).getAsJsonObject().addProperty("from","check");b.getAsJsonArray("edges").get(i).getAsJsonObject().addProperty("port","yes");}
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"check\",\"port\":\"next\"}"));
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,d,"physical-code",true,()->true),()->{
            f.reset();sample(f);check(f.pending()>0&&!f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED),"static status waits for code proposal");
            f.until(()->f.pending()==0,()->{
                check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED),"ordinary and scripted status settle together");
                long submitted=ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong();
                f.later(21,()->{sample(f);check(f.pending()==0&&ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong()==submitted,"unchanged sustained inputs renew without worker submission");
                    f.mod.getHolderBridge().ofItemStack(f.a.getMainHandItem()).set(VariableId.parse("physical:charge"),0);
                    f.later(1,()->{sample(f);check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"losing condition does not clear existing status");
                        // FakePlayer.tick() is deliberately empty; advance native effects,
                        // not its no-op player tick, to test the actual expiry mechanism.
                        for(int i=0;i<41;i++)f.a.stepNativeEffects();
                        check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&!f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED),"old statuses naturally expire, no renewal after gate lost");
                        RealityMod.LOGGER.info("JS_PHYSICAL_SUSTAINED_PASS static+code statuses atomic, unchanged input local renewal, condition loss natural expiry");f.close();active=null;h.succeed();
                    });
                });
            });
        }));
    }
    @GameTest(template="empty",batch="js_sustained_sibling",timeoutTicks=200000)
    public static void sustained_static_sibling_is_revalidated_before_async_commit(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        var d=ExternalPhysicalJavaScriptGameTests.document("actor.status('minecraft:strength', 2, 40);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event","sustain");
        b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        var out=b.getAsJsonArray("nodes").get(2).getAsJsonObject();out.addProperty("effect","status");out.remove("ref");out.addProperty("text","minecraft:speed");out.addProperty("value",1);out.addProperty("duration",40);out.addProperty("enabled",true);
        var permissions=b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions");permissions.remove("world");permissions.remove("self");
        permissions.getAsJsonObject("actor").add("nativeStatuses",JsonParser.parseString("[\"minecraft:strength\"]"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ordinary\",\"type\":\"trigger\",\"event\":\"sustain\"}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"world-check\",\"type\":\"check\",\"priority\":1,\"mode\":\"all\",\"conditions\":[{\"source\":\"world\",\"ref\":\"physical:world\",\"op\":\">\",\"value\":0}]}"));
        var edge=b.getAsJsonArray("edges").get(1).getAsJsonObject();edge.addProperty("from","world-check");edge.addProperty("port","yes");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"ordinary\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"ordinary\",\"to\":\"world-check\",\"port\":\"next\"}"));
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,d,"physical-code",true,()->true),()->{
            f.reset();sample(f);check(f.pending()>0,"sustained batch is awaiting code");
            f.mod.getHolderBridge().ofLevel(h.getLevel()).set(VariableId.parse("physical:world"),0);
            // No second sample: a real change may precede the async completion in this tick.
            f.until(()->f.pending()==0,()->{
                check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED)&&!f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"changed ordinary sibling cancels the complete async settlement");
                f.later(21,()->{sample(f);f.until(()->f.pending()==0,()->{
                    check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED)&&f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"bounded retry uses the current ordinary gate");
                    RealityMod.LOGGER.info("JS_PHYSICAL_SUSTAINED_SIBLING_PASS ordinary and code inputs revalidated together, no stale half, bounded retry");f.close();active=null;h.succeed();
                });});
            });
        }));
    }
    @GameTest(template="empty",batch="js_automatic",timeoutTicks=200000)
    public static void clocks_and_indexed_changes_execute_original_item_code(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document("tick"),"physical-code",true,()->true),()->{
            f.reset();sample(f);
            f.later(2,()->{sample(f);check(f.pending()>0&&f.score(f.a)==10,"due original item starts code without precommitting static output");
                sample(f);f.until(()->f.pending()==0,()->{
                    check(f.score(f.a)==13&&f.self()==4,"one-shot timer settles exactly once");sample(f);
                    check(f.pending()==0&&f.score(f.a)==13,"same clock source cannot replay after code completes");
                    f.await(ExternalContentDelivery.publishAsync(f.a,document("change"),"physical-code",false,()->true),()->{
                        f.reset();f.later(1,()->{
                            sample(f);f.mod.getHolderBridge().ofLevel(h.getLevel()).set(VariableId.parse("physical:world"),21);
                            ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,f.a.getServer()));check(f.pending()>0,"indexed actual world change reaches original carried item code");
                            f.until(()->f.pending()==0,()->{
                                check(f.score(f.a)==13&&f.score(f.b)==10&&f.self()==3,"change output uses actual holder, no borrowed other player");
                                ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,f.a.getServer()));check(f.pending()==0&&f.score(f.a)==13,"non-watched self change cannot retrigger world-only watch");
                                RealityMod.LOGGER.info("JS_PHYSICAL_AUTOMATIC_PASS one-shot real clock, no replay, indexed actual changes, actual holder/self settlement");f.close();active=null;h.succeed();
                            });
                        });
                    });
                });
            });
        }));
    }
    private ExternalPhysicalJavaScriptAutomaticGameTests(){}
}
