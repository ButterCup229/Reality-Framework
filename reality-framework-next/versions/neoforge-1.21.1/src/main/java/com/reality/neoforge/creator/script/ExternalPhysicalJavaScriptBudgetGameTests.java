package com.reality.neoforge.creator.script;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("reality_js_budget_qa") @PrefixGameTestTemplate(false)
public final class ExternalPhysicalJavaScriptBudgetGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_budget") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    @AfterBatch(batch="js_sequence_budget") public static void cleanupSequence(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String source){
        var d=ExternalPhysicalJavaScriptGameTests.document(source);var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        b.getAsJsonArray("nodes").add(JsonParser.parseString("""
          {"id":"funded","type":"trigger","event":"use_air","mounts":{"budget":{"enabled":true,"id":"physical:budget","name":"代码储量","value":{"mode":"pause_ready","scope":"player","unit":"tick","interval":1000,"increment":1,"threshold":1,"capacity":1,"cost":1,"initial":1}}}}
          """));
        for(int i:new int[]{1,2})b.getAsJsonArray("edges").get(i).getAsJsonObject().addProperty("from","funded");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"funded\",\"port\":\"next\"}"));return d;
    }
    private static double balance(ExternalPhysicalJavaScriptGameTests.Fixture f){
        return new BlueprintContext(f.a.getMainHandItem(),f.h.getLevel(),f.a).timer(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.ACTOR),VariableId.parse("physical:budget")).orElseThrow();
    }
    private static double balance(ExternalPhysicalJavaScriptGameTests.Fixture f,String id){
        return new BlueprintContext(f.a.getMainHandItem(),f.h.getLevel(),f.a).timer(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.ACTOR),VariableId.parse(id)).orElseThrow();
    }
    private static JsonObject sequenceDocument(String source){
        var d=document(source);var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var first=b.getAsJsonArray("nodes").get(4).getAsJsonObject();var second=first.deepCopy();second.addProperty("id","second");
        second.addProperty("event","attack");second.getAsJsonObject("mounts").getAsJsonObject("budget").addProperty("id","physical:second_budget");
        b.getAsJsonArray("nodes").add(second);
        for(int i:new int[]{1,2})b.getAsJsonArray("edges").get(i).getAsJsonObject().addProperty("from","second");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"funded\",\"to\":\"second\",\"port\":\"next\"}"));return d;
    }
    private static void attack(ExternalPhysicalJavaScriptGameTests.Fixture f,String token){
        com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.events(f.h.getLevel(),f.a,f.a.getMainHandItem(),java.util.List.of(com.reality.core.event.EventType.ON_DAMAGE),token);
    }
    @GameTest(template="empty",batch="js_sequence_budget",timeoutTicks=200000)
    public static void historical_step_stays_paid_and_failed_final_step_is_retryable(GameTestHelper h)throws Exception{
        // Throw once without changing the published configuration/signature. Replacing
        // source between attempts would start a new sequence, hiding retry regressions.
        String source="if (world.get('physical:world') === 20) throw new Error('sequence QA'); actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);";
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,sequenceDocument(source),"physical-code",true,()->true),()->{
            f.reset();f.use();check(f.pending()==0&&balance(f)==0&&balance(f,"physical:second_budget")==1&&f.score(f.a)==10,"first completed step spends alone, without running terminal code");
            f.later(1,()->{attack(f,"sequence-fail");check(f.pending()>0,"final step runs code only when funded");
                f.until(()->f.pending()==0,()->{
                    check(balance(f)==0&&balance(f,"physical:second_budget")==1&&f.score(f.a)==10&&f.self()==5,"failed final code restores only current debit, keeping historical paid step");
                    CreatorWorkbenchService.start(f.a.getServer(),f.data);
                    f.mod.getHolderBridge().ofLevel(h.getLevel()).set(VariableId.parse("physical:world"),21);
                    f.later(1,()->{attack(f,"sequence-retry");check(f.pending()>0,"reload preserves paid first step, retry needs only final actual action");
                        f.until(()->f.pending()==0,()->{
                            check(balance(f)==0&&balance(f,"physical:second_budget")==0&&f.score(f.a)==13&&f.world()==24&&f.self()==4,"successful retry commits static+code and final debit once");
                            RealityMod.LOGGER.info("JS_PHYSICAL_SEQUENCE_BUDGET_PASS historical debit retained, final failure rollback, persisted retry, one atomic code settlement");f.close();active=null;h.succeed();
                        });
                    });
                });
            });
        }));
    }
    @GameTest(template="empty",batch="js_budget",timeoutTicks=200000)
    public static void code_and_budget_share_the_same_atomic_acceptance(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document("actor.add('physical:score', 100); throw new Error('budget QA');"),"physical-code",true,()->true),()->{
            f.reset();f.use();check(f.pending()>0&&f.score(f.a)==10&&balance(f)==1,"code proposal cannot precommit static output or debit");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==10&&f.world()==20&&f.self()==5&&balance(f)==1,"failed current code preserves all values and funded balance");
                f.await(ExternalContentDelivery.publishAsync(f.a,document("actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);"),"physical-code",false,()->true),()->{
                    f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{
                        check(f.score(f.a)==13&&f.world()==23&&f.self()==4&&balance(f)==0,"successful static+code consumes exactly once");
                        long submitted=ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong();
                        f.later(1,()->{f.use();check(f.pending()==0&&f.score(f.a)==13&&balance(f)==0&&ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong()==submitted,"insufficient actual action never runs code or queues an old click");
                            RealityMod.LOGGER.info("JS_PHYSICAL_BUDGET_PASS code failure no debit, one successful atomic debit, insufficient action no worker/no queued click");f.close();active=null;h.succeed();
                        });
                    });});
                });
            });
        }));
    }
    private ExternalPhysicalJavaScriptBudgetGameTests(){}
}
