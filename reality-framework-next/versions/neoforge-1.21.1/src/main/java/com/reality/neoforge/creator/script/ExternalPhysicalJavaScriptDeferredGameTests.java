package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("reality_js_deferred_qa") @PrefixGameTestTemplate(false)
public final class ExternalPhysicalJavaScriptDeferredGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_deferred") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    @AfterBatch(batch="js_deferred_sibling") public static void cleanupSibling(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String source){
        var d=ExternalPhysicalJavaScriptGameTests.document(source);var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var trigger=b.getAsJsonArray("nodes").get(1).getAsJsonObject().deepCopy();trigger.addProperty("id","wait");trigger.addProperty("type","trigger");trigger.remove("ability");trigger.remove("parentId");trigger.remove("params");trigger.addProperty("event","use_air");
        trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":8,\"exit\":\"continue\"}}"));b.getAsJsonArray("nodes").add(trigger);
        for(int i:new int[]{1,2})b.getAsJsonArray("edges").get(i).getAsJsonObject().addProperty("from","wait");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"wait\",\"port\":\"next\"}"));return d;
    }
    private static boolean finished(ExternalPhysicalJavaScriptGameTests.Fixture f){return f.pending()==0&&(BlueprintDeferredRuntime.rows().isEmpty()||BlueprintDeferredRuntime.rows().stream().anyMatch(t->!t.status().equals("PENDING")));}
    @GameTest(template="empty",batch="js_deferred_sibling",timeoutTicks=200000)
    public static void delayed_ordinary_sibling_is_revalidated_with_code(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        var d=document("actor.add('physical:score', 2);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var permissions=b.getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("permissions");permissions.remove("world");permissions.remove("self");
        var ordinary=b.getAsJsonArray("nodes").get(4).getAsJsonObject().deepCopy();ordinary.addProperty("id","ordinary");b.getAsJsonArray("nodes").add(ordinary);
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"world-check\",\"type\":\"check\",\"priority\":1,\"mode\":\"all\",\"conditions\":[{\"source\":\"world\",\"ref\":\"physical:world\",\"op\":\">\",\"value\":0}]}"));
        var out=b.getAsJsonArray("edges").get(1).getAsJsonObject();out.addProperty("from","world-check");out.addProperty("port","yes");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"ordinary\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"ordinary\",\"to\":\"world-check\",\"port\":\"next\"}"));
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,d,"physical-code",true,()->true),()->{
            f.reset();f.use();check(BlueprintDeferredRuntime.rows().size()==2,"same input stores two sibling waits");
            // Drive the due dispatch inside this server-thread step so a queued worker
            // completion cannot race ahead of the condition change under test.
            f.a.getServer().getWorldData().overworldData().setGameTime(h.getLevel().getGameTime()+8);
            BlueprintDeferredRuntime.tick(f.a.getServer());check(f.pending()>0,"delayed group awaits worker");
            f.mod.getHolderBridge().ofLevel(h.getLevel()).set(VariableId.parse("physical:world"),0);
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==10&&BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().allMatch(t->t.status().equals("FAILED")),"ordinary condition drift rejects every sibling, preserving diagnostics without partial output");
                RealityMod.LOGGER.info("JS_PHYSICAL_DEFERRED_SIBLING_PASS delayed ordinary and code inputs jointly revalidated; no stale output or silent replay");f.close();active=null;h.succeed();
            });
        }));
    }
    @GameTest(template="empty",batch="js_deferred",timeoutTicks=200000)
    public static void delayed_original_code_survives_transfer_reload_and_confirmed_destruction(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        String valid="actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);";
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document(valid),"physical-code",true,()->true),()->{
            f.reset();f.use();check(BlueprintDeferredRuntime.rows().size()==1&&f.pending()==0&&f.score(f.a)==10,"delay accepts no immediate static or code output");
            var original=f.a.getMainHandItem();f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.b.setItemInHand(InteractionHand.MAIN_HAND,original);
            CreatorWorkbenchService.start(f.a.getServer(),f.data);
            f.later(9,()->f.until(()->finished(f),()->{
                check(BlueprintDeferredRuntime.rows().isEmpty()&&f.score(f.a)==13&&f.score(f.b)==10&&f.world()==23&&f.mod.getHolderBridge().ofItemStack(original).get(VariableId.parse("physical:charge"))==4,"delayed code preserves A and exact transferred item after reload; rows="+BlueprintDeferredRuntime.rows());
                f.await(ExternalContentDelivery.publishAsync(f.a,document(valid),"physical-code",true,()->true),()->{
                    f.reset();f.use();var doomed=f.a.getMainHandItem();f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                    var dropped=new ItemEntity(h.getLevel(),f.a.getX(),f.a.getY()+2,f.a.getZ(),doomed);dropped.setNeverPickUp();check(h.getLevel().addFreshEntity(dropped),"actual doomed source exists as dropped item");
                    dropped.hurt(h.getLevel().damageSources().lava(),100);check(dropped.isRemoved()&&BlueprintDeferredRuntime.rows().getFirst().destroyed(),"real source removal explicitly marks accepted wait");
                    CreatorWorkbenchService.start(f.a.getServer(),f.data);
                    f.later(9,()->f.until(()->finished(f),()->{
                        check(BlueprintDeferredRuntime.rows().isEmpty()&&f.score(f.a)==13&&f.world()==23&&f.mod.getHolderBridge().ofItemStack(original).get(VariableId.parse("physical:charge"))==4,"confirmed destruction skips self write, keeps actor/world, never borrows surviving same-template source; rows="+BlueprintDeferredRuntime.rows());
                        f.await(ExternalContentDelivery.publishAsync(f.a,document("actor.add('physical:score', 50); throw new Error('delayed QA');"),"physical-code",true,()->true),()->{
                            f.reset();f.use();f.later(9,()->f.until(()->finished(f),()->{
                                check(f.score(f.a)==10&&f.world()==20&&f.self()==5&&BlueprintDeferredRuntime.rows().size()==1&&BlueprintDeferredRuntime.rows().getFirst().status().equals("FAILED"),"failure never commits static half and preserves diagnostic without replay");
                                long submitted=ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong();
                                f.later(22,()->{check(f.score(f.a)==10&&ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong()==submitted,"failed durable wait does not replay on later ticks");
                                    RealityMod.LOGGER.info("JS_PHYSICAL_DEFERRED_PASS original actor, transferred exact source, queue+worker reload, confirmed destroyed self skip, static/code failure no replay");f.close();active=null;h.succeed();
                                });
                            }));
                        });
                    }));
                });
            }));
        }));
    }
    private ExternalPhysicalJavaScriptDeferredGameTests(){}
}
