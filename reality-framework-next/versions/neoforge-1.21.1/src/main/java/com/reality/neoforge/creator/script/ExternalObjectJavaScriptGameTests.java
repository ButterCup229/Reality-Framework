package com.reality.neoforge.creator.script;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.neoforge.creator.content.ExternalBlockInstanceEditor;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityInstanceEditor;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.effect.ExternalPotionFlowGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Representative physical-code checks only; not a rendering or ordinary chest suite. */
@GameTestHolder("reality_js_object_qa") @PrefixGameTestTemplate(false)
public final class ExternalObjectJavaScriptGameTests {
    private static Fixture active;
    private static final String RANGE="{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}";
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    static JsonObject board(JsonObject d){return ExternalPotionFlowGameTests.board(d);}
    static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->id.equals(n.get("id").getAsString())).findFirst().orElseThrow();}
    static JsonObject document(String kind,String source){
        var d=JsonParser.parseString(ExternalPhysicalJavaScriptGameTests.document(source).toString().replace("physical:charge","physical:"+kind)).getAsJsonObject();var b=board(d);b.remove("form");
        var root=node(d,"root");root.addProperty("kind",kind);root.getAsJsonObject("props").addProperty("appearance",kind.equals("block")?"minecraft:stone":"minecraft:pig");
        var trigger=node(d,"use");trigger.addProperty("type","trigger");trigger.addProperty("event","interact");trigger.remove("ability");trigger.remove("params");trigger.remove("parentId");trigger.add("players",JsonParser.parseString(RANGE));b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(2).getAsJsonObject().addProperty("domain",kind);
        node(d,"out").addProperty("target","target");var rights=node(d,"code").getAsJsonObject("permissions");rights.add("target",rights.remove("actor"));return d;
    }
    static String code(String kind){return "target.add('physical:score', 2); world.add('physical:world', 1); self.add('physical:"+kind+"', -1);";}
    private static final class Fixture implements AutoCloseable {
        final ExternalPhysicalJavaScriptGameTests.Fixture f;final String kind;final BlockPos pos;BlueprintBlockEntity block;Pig pig;
        Fixture(GameTestHelper h,String kind)throws Exception{f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);this.kind=kind;pos=h.absolutePos(new BlockPos(2,2,2));active=this;}
        Object source(){return kind.equals("block")?block:pig;}
        boolean idle(){return f.pending()==0&&!BlueprintObjectScripts.busy(source());}
        double self(){return kind.equals("block")?block.get(VariableId.parse("physical:block")):f.mod.getHolderBridge().ofEntity(pig).get(VariableId.parse("physical:entity"));}
        CompletableFuture<JsonObject> publish(JsonObject doc,boolean give){return ExternalContentDelivery.publishAsync(f.a,doc,"physical-code",give,()->true);}
        void spawn(){
            var level=f.h.getLevel();f.a.setPos(Vec3.atCenterOf(pos).add(2,0,0));f.b.setPos(Vec3.atCenterOf(pos).add(3,0,0));
            if(kind.equals("block")){level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());check(f.a.getMainHandItem().useOn(new UseOnContext(f.a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"actual block placement");block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"placed real block");}
            else{pig=new Pig(EntityType.PIG,level);pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(document(kind,code(kind)),"physical-code").id());pig.moveTo(Vec3.atCenterOf(pos));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual living body");}
            f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.reset();
        }
        void use(){if(kind.equals("block"))f.h.getLevel().getBlockState(pos).useWithoutItem(f.h.getLevel(),f.a,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));else f.a.interactOn(pig,InteractionHand.MAIN_HAND);}
        void remove(){if(kind.equals("block"))f.h.getLevel().removeBlock(pos,false);else pig.discard();}
        CompletableFuture<JsonObject> instance(JsonObject body,java.util.function.BooleanSupplier current){return kind.equals("block")?ExternalBlockInstanceEditor.executeAsync(f.a,body,null,current):ExternalEntityInstanceEditor.executeAsync(f.a,body,null,current);}
        JsonObject readRequest(){var req=new JsonObject();req.addProperty("operation","read");
            if(kind.equals("block")){var snapshot=BlueprintBlockOverrides.readLoaded(f.a,f.h.getLevel().dimension().location().toString(),pos);req.add("locator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(snapshot.locator()));}
            else{var snapshot=BlueprintEntityOverrides.readLoaded(f.a,f.h.getLevel().dimension().location().toString(),pig.getUUID());req.add("locator",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(snapshot.locator()));req.addProperty("dimension",snapshot.dimension());}return req;
        }
        JsonObject changeRequest(JsonObject read,String source){var body=readRequest();body.addProperty("operation","apply");body.addProperty("expectedRevision",read.get("revision").getAsLong());body.addProperty("expectedHash",read.get("effectiveHash").getAsString());var d=read.getAsJsonObject("document").deepCopy();node(d,"code").addProperty("published",source);body.add("document",d);return body;}
        void done(String marker){RealityMod.LOGGER.info("{} kind={}",marker,kind);close();f.h.succeed();}
        public void close(){if(active==this)active=null;try{if(block!=null||pig!=null)remove();}finally{f.close();}}
    }
    @AfterBatch(batch="js_object") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @AfterBatch(batch="js_object_delay") public static void cleanupDelay(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_object_auto") public static void cleanupAuto(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_entity") public static void cleanupEntity(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_entity_delay") public static void cleanupEntityDelay(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_entity_auto") public static void cleanupEntityAuto(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_block_budget") public static void cleanupBlockBudget(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_entity_budget") public static void cleanupEntityBudget(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_block_terminal") public static void cleanupBlockTerminal(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @AfterBatch(batch="js_entity_terminal") public static void cleanupEntityTerminal(net.minecraft.server.level.ServerLevel level){cleanup(level);}
    @GameTest(template="empty",batch="js_object",timeoutTicks=200000) public static void block_real_action_multiplayer_code_failure_and_instance_checks(GameTestHelper h)throws Exception{actions(h,"block");}
    @GameTest(template="empty",batch="js_entity",timeoutTicks=200000) public static void entity_real_action_multiplayer_code_failure_and_instance_checks(GameTestHelper h)throws Exception{actions(h,"entity");}
    private static void actions(GameTestHelper h,String kind)throws Exception{
        var x=new Fixture(h,kind);var f=x.f;var d=document(kind,code(kind));
        f.step(()->f.await(x.publish(d,true),()->{x.spawn();x.use();check(f.pending()>0,"native object action starts worker");check(f.score(f.a)==10&&f.world()==20&&x.self()==5,"no ordinary half committed before code");
            f.until(x::idle,()->{check(f.score(f.a)==13&&f.score(f.b)==13&&f.world()==22&&x.self()==3,"both selected targets settle with shared values; a="+f.score(f.a)+" b="+f.score(f.b)+" world="+f.world()+" self="+x.self());
                var bad=document(kind,"world.add('physical:world',100); throw new Error('object rejection');");
                f.await(x.publish(bad,false),()->f.later(1,()->{x.use();f.until(x::idle,()->{check(f.score(f.a)==13&&f.score(f.b)==13&&f.world()==22&&x.self()==3,"throw must not commit ordinary effect or later recipients");
                    f.await(x.publish(d,false),()->f.later(1,()->{x.use();f.mod.getHolderBridge().ofLevel(h.getLevel()).set(VariableId.parse("physical:world"),40);f.until(x::idle,()->{check(f.score(f.a)==13&&f.world()==40&&x.self()==3,"snapshot drift rejects complete input");instances(x);});}));
                });}));
            });
        }));
    }
    private static void instances(Fixture x){var f=x.f;var read=x.instance(x.readRequest(),()->true);f.await(read,()->{
        check(read.join().get("editable").getAsBoolean(),"exact private author source available");var before=read.join();
        f.rejection(x.instance(x.changeRequest(before,"target.add("),()->true),()->{
            var draft=new java.util.concurrent.atomic.AtomicBoolean(true);var stale=x.instance(x.changeRequest(before,code(x.kind)),draft::get);draft.set(false);
            f.rejection(stale,()->{
                var applied=x.instance(x.changeRequest(before,"target.add('physical:score', 4);"),()->true);
                f.await(applied,()->{check(applied.join().get("revision").getAsLong()==before.get("revision").getAsLong()+1,"instance only committed once");check(x.self()==3,"instance update retains actual own value");
                    f.later(1,()->{x.use();f.until(x::idle,()->{check(f.score(f.a)==18&&f.score(f.b)==18&&f.world()==40&&x.self()==3,"single-instance code not old template code");
                        var restore=x.readRequest();restore.addProperty("operation","restore");restore.addProperty("expectedRevision",applied.join().get("revision").getAsLong());restore.addProperty("expectedHash",applied.join().get("effectiveHash").getAsString());
                        f.await(x.instance(restore,()->true),()->x.done("JS_OBJECT_ACTION_INSTANCE_PASS"));
                    });});
                });
            });
        });
    });}
    @GameTest(template="empty",batch="js_object_delay",timeoutTicks=200000) public static void block_accepted_delay_reload_then_removed_self(GameTestHelper h)throws Exception{delays(h,"block");}
    @GameTest(template="empty",batch="js_entity_delay",timeoutTicks=200000) public static void entity_accepted_delay_reload_then_removed_self(GameTestHelper h)throws Exception{delays(h,"entity");}
    private static void delays(GameTestHelper h,String kind)throws Exception{
        var x=new Fixture(h,kind);var f=x.f;var d=document(kind,code(kind));node(d,"use").add("players",JsonParser.parseString("{\"mode\":\"user\"}"));node(d,"use").add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":8,\"exit\":\"continue\"}}"));
        f.step(()->f.await(x.publish(d,true),()->{x.spawn();x.use();check(f.pending()==0&&BlueprintDeferredRuntime.rows().size()==1,"accepted explicit wait only");CreatorWorkbenchService.start(f.a.getServer(),f.data);
            f.until(()->x.idle()&&BlueprintDeferredRuntime.rows().isEmpty(),()->{check(f.score(f.a)==13&&f.score(f.b)==10&&f.world()==21&&x.self()==4,"same delayed actor and original self survive reload");
                f.later(1,()->{x.use();check(BlueprintDeferredRuntime.rows().size()==1,"second accepted wait");x.remove();
                    f.until(()->f.pending()==0&&BlueprintDeferredRuntime.rows().isEmpty(),()->{check(f.score(f.a)==16&&f.score(f.b)==10&&f.world()==22,"confirmed destroyed self skips only own output");x.done("JS_OBJECT_DELAY_PASS");});
                });
            });
        }));
    }
    @GameTest(template="empty",batch="js_object_auto",timeoutTicks=200000) public static void block_change_causality_and_dependency_cached_sustain(GameTestHelper h)throws Exception{automatic(h,"block");}
    @GameTest(template="empty",batch="js_entity_auto",timeoutTicks=200000) public static void entity_change_causality_and_dependency_cached_sustain(GameTestHelper h)throws Exception{automatic(h,"entity");}
    private static void automatic(GameTestHelper h,String kind)throws Exception{
        var x=new Fixture(h,kind);var f=x.f;var d=document(kind,"world.add('physical:world',1); self.add('physical:"+kind+"',1);");var t=node(d,"use");t.addProperty("event","change");t.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));t.addProperty("watchMode","selected");t.add("watches",JsonParser.parseString("[{\"source\":\"world\",\"ref\":\"physical:world\"}]"));node(d,"out").addProperty("target","world");node(d,"out").addProperty("ref","physical:world");node(d,"code").getAsJsonObject("permissions").remove("target");
        // FakePlayer has no network tick; drive only the real native status clock.
        h.onEachTick(()->{if(!f.closed){f.a.stepNativeEffects();f.b.stepNativeEffects();}});
        f.step(()->f.await(x.publish(d,true),()->{x.spawn();f.later(2,()->{var world=f.mod.getHolderBridge().ofLevel(h.getLevel());world.set(VariableId.parse("physical:world"),30);
            f.until(()->x.idle()&&f.world()==32,()->f.later(8,()->{check(f.world()==32&&x.self()==6,"same change root must not reenter forever");
                var sustained=document(kind,"target.status('minecraft:glowing',1,40);");var trigger=node(sustained,"use");trigger.addProperty("event","sustain");node(sustained,"code").add("permissions",JsonParser.parseString("{\"target\":{\"nativeStatuses\":[\"minecraft:glowing\"]}}"));var out=node(sustained,"out");out.addProperty("effect","status");out.addProperty("text","minecraft:strength");out.addProperty("value",1);out.addProperty("duration",40);out.addProperty("enabled",true);out.remove("ref");
                f.await(x.publish(sustained,false),()->f.until(()->x.idle()&&f.a.hasEffect(net.minecraft.world.effect.MobEffects.GLOWING)&&f.b.hasEffect(net.minecraft.world.effect.MobEffects.GLOWING),()->{
                    long count=ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong();
                    f.later(45,()->{check(ExternalJavaScriptRuntime.status(f.a.getServer()).get("submitted").getAsLong()==count,"unchanged sustain renews locally, no worker every tick");check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.GLOWING)&&f.b.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"code and ordinary statuses both renew");f.b.setPos(f.a.position().add(20,0,0));
                        f.later(45,()->{check(!f.b.hasEffect(net.minecraft.world.effect.MobEffects.GLOWING)&&f.a.hasEffect(net.minecraft.world.effect.MobEffects.GLOWING),"out-of-range target expires naturally without affecting other audience");x.done("JS_OBJECT_AUTO_PASS");});
                    });
                }));
            }));
        });}));
    }
    @GameTest(template="empty",batch="js_block_budget",timeoutTicks=200000) public static void block_shared_budget_commits_once_only_with_successful_code(GameTestHelper h)throws Exception{budget(h,"block");}
    @GameTest(template="empty",batch="js_entity_budget",timeoutTicks=200000) public static void entity_shared_budget_commits_once_only_with_successful_code(GameTestHelper h)throws Exception{budget(h,"entity");}
    private static void budget(GameTestHelper h,String kind)throws Exception{
        var x=new Fixture(h,kind);var f=x.f;var d=document(kind,code(kind));node(d,"use").add("mounts",JsonParser.parseString("{\"budget\":{\"enabled\":true,\"id\":\"physical:clock\",\"name\":\"对象计时\",\"value\":{\"mode\":\"pause_ready\",\"scope\":\"shared\",\"unit\":\"tick\",\"interval\":10000,\"increment\":1,\"threshold\":1,\"capacity\":1,\"cost\":1,\"initial\":1}}}"));
        java.util.function.DoubleSupplier balance=()->{var subject=new com.reality.core.creator.graph.StudioDataInput.Subject(kind.equals("block")?com.reality.core.variable.VariableDomain.BLOCK:com.reality.core.variable.VariableDomain.ENTITY,null);return (kind.equals("block")?BlueprintBlockRuntime.timerValue(x.block,subject,VariableId.parse("physical:clock"),f.a,f.a):BlueprintEntityEvents.timerValue(x.pig,subject,VariableId.parse("physical:clock"),f.a,f.a)).orElse(-1);};
        f.step(()->f.await(x.publish(d,true),()->{x.spawn();x.use();f.until(x::idle,()->{check(f.world()==22&&x.self()==3&&f.score(f.a)==13&&f.score(f.b)==13&&balance.getAsDouble()==0,"range audience pays source budget only once; balance="+balance.getAsDouble()+" world="+f.world());
            f.later(1,()->{x.use();check(f.pending()==0&&f.world()==22,"insufficient new action is not retained");
                var bad=d.deepCopy();node(bad,"code").addProperty("published","throw new Error('budget object failure');");f.await(x.publish(bad,false),()->f.later(1,()->{x.use();f.until(x::idle,()->{check(f.world()==22&&x.self()==3&&balance.getAsDouble()==1,"failed code preserves this input's balance and normal outputs");x.done("JS_OBJECT_BUDGET_PASS");});}));
            });
        });}));
    }
    @GameTest(template="empty",batch="js_block_terminal",timeoutTicks=200000) public static void actual_break_checks_recorded_self_without_writing_removed_block(GameTestHelper h)throws Exception{terminal(h,"block");}
    @GameTest(template="empty",batch="js_entity_terminal",timeoutTicks=200000) public static void actual_death_checks_recorded_self_without_writing_dead_body(GameTestHelper h)throws Exception{terminal(h,"entity");}
    private static void terminal(GameTestHelper h,String kind)throws Exception{
        var x=new Fixture(h,kind);var f=x.f;var d=document(kind,code(kind));node(d,"use").addProperty("event",kind.equals("block")?"break":"die");
        var b=board(d);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"before\",\"type\":\"check\",\"mode\":\"all\",\"priority\":10,\"conditions\":[{\"source\":\"self\",\"ref\":\"physical:"+kind+"\",\"op\":\">=\",\"right\":\"number\",\"value\":5}]}"));
        b.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("to","before");b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"before\",\"to\":\"use\",\"port\":\"yes\"}"));
        f.step(()->f.await(x.publish(d,true),()->{x.spawn();
            if(kind.equals("block")){f.a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);check(f.a.gameMode.destroyBlock(x.pos),"actual block destruction");}
            else check(x.pig.hurt(h.getLevel().damageSources().playerAttack(f.a),1000)&&!x.pig.isAlive(),"actual native death");
            check(f.pending()>0,"terminal event must retain recorded self condition");
            f.until(x::idle,()->{check(f.score(f.a)==13&&f.score(f.b)==13&&f.world()==22,"terminal input continues player/world for both recipients; a="+f.score(f.a)+" b="+f.score(f.b)+" world="+f.world());check(x.self()==5,"removed source cannot receive self output");x.done("JS_OBJECT_TERMINAL_PASS");});
        }));
    }
    private ExternalObjectJavaScriptGameTests(){}
}
