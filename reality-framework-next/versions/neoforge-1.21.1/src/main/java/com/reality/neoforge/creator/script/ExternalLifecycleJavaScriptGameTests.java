package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

/** A native use may emit several lifecycle inputs, but none may disappear behind its own worker. */
@GameTestHolder("reality_js_lifecycle_qa") @PrefixGameTestTemplate(false)
public final class ExternalLifecycleJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_lifecycle") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(boolean fail,boolean combination){
        var d=ExternalPhysicalJavaScriptGameTests.document(fail?"actor.add('physical:score', 2); throw Error('lifecycle failure');":"actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var nodes=b.getAsJsonArray("nodes");var edges=b.getAsJsonArray("edges");
        nodes.add(JsonParser.parseString("{\"id\":\"finished\",\"type\":\"trigger\",\"event\":\"use\"}"));
        edges.add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"finished\",\"port\":\"next\"}"));
        edges.add(JsonParser.parseString("{\"from\":\"finished\",\"to\":\"code\",\"port\":\"next\"}"));
        if(combination){
            var trigger=nodes.get(4).getAsJsonObject();trigger.addProperty("event","use_air");trigger.addProperty("eventMode","all");trigger.add("events",JsonParser.parseString("[\"use_air\",\"use\"]"));
            edges.get(1).getAsJsonObject().addProperty("from","finished");edges.remove(2);
        }else{
            nodes.add(JsonParser.parseString("{\"id\":\"finished-output\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"actor\",\"ref\":\"physical:score\",\"value\":4}"));
            nodes.add(JsonParser.parseString("{\"id\":\"late-gate\",\"type\":\"check\",\"mode\":\"all\",\"priority\":0,\"conditions\":[{\"source\":\"actor\",\"ref\":\"physical:score\",\"op\":\">=\",\"right\":\"number\",\"value\":12}]}"));
            nodes.add(JsonParser.parseString("{\"id\":\"late-output\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"actor\",\"ref\":\"physical:score\",\"value\":100}"));
            edges.add(JsonParser.parseString("{\"from\":\"finished\",\"to\":\"finished-output\",\"port\":\"next\"}"));
            edges.add(JsonParser.parseString("{\"from\":\"finished\",\"to\":\"late-gate\",\"port\":\"next\"}"));
            edges.add(JsonParser.parseString("{\"from\":\"late-gate\",\"to\":\"late-output\",\"port\":\"yes\"}"));
        }return d;
    }
    @GameTest(template="empty",batch="js_lifecycle",timeoutTicks=200000)
    public static void one_use_combines_lifecycle_outputs_without_replaying_late_conditions(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document(false,false),"physical-code",true,()->true),()->{
            f.reset();f.use();check(f.pending()>0&&f.score(f.a)==10,"all same-operation ordinary outputs wait for code");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==17&&f.world()==23&&f.self()==4,"air-use and completion siblings both execute; shared code once; initial false gate stays false: "+f.score(f.a));
                f.await(ExternalContentDelivery.publishAsync(f.a,document(true,false),"physical-code",false,()->true),()->{
                    f.reset();f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{
                        check(f.score(f.a)==10&&f.world()==20&&f.self()==4,"failure cancels the entire actual operation, including its other lifecycle outputs");
                        f.await(ExternalContentDelivery.publishAsync(f.a,document(false,true),"physical-code",false,()->true),()->{
                            f.reset();f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{
                                check(f.score(f.a)==13&&f.world()==23&&f.self()==3,"explicit ALL collects distinct lifecycle events within the same operation");
                                RealityMod.LOGGER.info("JS_LIFECYCLE_PASS same-action atomic siblings, shared output once, initial condition snapshot, failure boundary and explicit ALL");cleanup(h.getLevel());h.succeed();
                            });});
                        });
                    });});
                });
            });
        }));
    }
    private ExternalLifecycleJavaScriptGameTests(){}
}
