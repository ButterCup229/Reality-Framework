package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** One isolated scenario for publication and real held-item code; not a full historical suite. */
@GameTestHolder("reality_js_physical_qa") @PrefixGameTestTemplate(false)
public final class ExternalPhysicalJavaScriptGameTests {
    private static Fixture active;
    private static final VariableId SCORE=VariableId.parse("physical:score"),WORLD=VariableId.parse("physical:world"),SELF=VariableId.parse("physical:charge");
    private static final String VALID="actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);";
    @AfterBatch(batch="js_physical") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @AfterBatch(batch="js_physical_combination") public static void cleanupCombination(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @FunctionalInterface interface Step{void run()throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    static JsonObject document(String source){
        var d=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"physical:score","domain":"player","initial":10},{"id":"physical:world","domain":"world","initial":20},{"id":"physical:charge","domain":"item","initial":5}],"canvas":{"boards":[{"id":"physical-code","name":"真实代码物品","form":"held","values":{"physical:charge":5},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"use","type":"function","ability":"use_air","parentId":"root","enabled":true,"params":{}},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"physical:score","value":1},
        {"id":"code","type":"script","language":"javascript","enabled":true,"permissions":{"actor":{"read":["physical:score"],"write":["physical:score"]},"world":{"read":["physical:world"],"write":["physical:world"]},"self":{"read":["physical:charge"],"write":["physical:charge"]}}}],
        "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"use","to":"out","port":"next"},{"from":"use","to":"code","port":"next"}]}]}}}}
        """).getAsJsonObject();
        d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(3).getAsJsonObject().addProperty("published",source);
        return d;
    }
    static final class Fixture implements AutoCloseable{
        final GameTestHelper h;final RealityMod mod=RealityMod.getInstance();final Path original,data;final ExternalEditorGameTests.Actor a,b;final Runnable offline;
        final long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);boolean closed;UUID template;
        Fixture(GameTestHelper h)throws Exception{this.h=h;var server=h.getLevel().getServer();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();data=original.resolve("js-physical-qa-"+UUID.randomUUID());
            a=new ExternalEditorGameTests.Actor(h.getLevel());b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=b.admin=true;offline=ExternalEditorGameTests.onlineForTest(server,a,b);active=this;
            try{CreatorWorkbenchService.start(server,data);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());mod.getPlayerStateManager().getPlayerStateService().getOrCreate(b.getUUID());}catch(Throwable error){close();throw error;}}
        CompletableFuture<JsonObject> publish(String source,boolean give,BooleanSupplier draft){return ExternalContentDelivery.publishAsync(a,document(source),"physical-code",give,draft);}
        void reset(){mod.getHolderBridge().ofPlayer(a).set(SCORE,10);mod.getHolderBridge().ofPlayer(b).set(SCORE,10);mod.getHolderBridge().ofLevel(h.getLevel()).set(WORLD,20);}
        double score(ExternalEditorGameTests.Actor actor){return mod.getHolderBridge().ofPlayer(actor).get(SCORE);}double world(){return mod.getHolderBridge().ofLevel(h.getLevel()).get(WORLD);}double self(){return mod.getHolderBridge().ofItemStack(a.getMainHandItem()).get(SELF);}
        int pending(){return ExternalJavaScriptRuntime.status(a.getServer()).get("pending").getAsInt();}
        void use(){check(a.getMainHandItem().getItem().use(h.getLevel(),a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"real item use must be accepted");}
        void step(Step s){if(closed)return;try{check(System.nanoTime()<deadline,"physical JS QA exceeded 90 seconds");s.run();}catch(Throwable e){close();if(e instanceof RuntimeException r)throw r;if(e instanceof Error r)throw r;throw new RuntimeException(e);}}
        void later(int ticks,Step s){h.runAfterDelay(ticks,()->step(s));}
        void until(BooleanSupplier ready,Step s){if(ready.getAsBoolean())step(s);else{java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));later(1,()->until(ready,s));}}
        void await(CompletableFuture<?> future,Step s){until(future::isDone,()->{future.join();s.run();});}
        void rejection(CompletableFuture<?> future,Step s){until(future::isDone,()->{check(future.isCompletedExceptionally(),"publication must reject");s.run();});}
        void done(){RealityMod.LOGGER.info("JS_PHYSICAL_INSTANT_PASS real use, actor/world/self atomicity, throw, drift, source transfer, syntax/draft/authority checks, reload");close();h.succeed();}
        public void close(){if(closed)return;closed=true;if(active==this)active=null;try{offline.run();}finally{try{a.discard();b.discard();}finally{CreatorWorkbenchService.start(h.getLevel().getServer(),original);}}}
    }
    private static JsonObject combinationDocument(boolean scripted){
        var d=document(VALID);var board=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"trigger\",\"type\":\"trigger\",\"event\":\"use_air\",\"events\":[\"use_air\",\"attack\"],\"eventMode\":\"all\"}"));
        for(int i:List.of(1,2))board.getAsJsonArray("edges").get(i).getAsJsonObject().addProperty("from","trigger");
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"trigger\",\"port\":\"next\"}"));
        if(!scripted){board.getAsJsonArray("nodes").remove(3);board.getAsJsonArray("edges").remove(2);}
        return d;
    }
    @GameTest(template="empty",batch="js_physical_combination",timeoutTicks=200000)
    public static void transferable_original_keeps_each_players_actual_combination(GameTestHelper h)throws Exception{
        var f=new Fixture(h);
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,combinationDocument(true),"physical-code",true,()->true),()->{
            f.reset();f.use();check(f.pending()==0&&f.score(f.a)==10,"first real action only stores A's step");
            var original=f.a.getMainHandItem();f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.b.setItemInHand(InteractionHand.MAIN_HAND,original);
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.events(h.getLevel(),f.b,original,List.of(com.reality.core.event.EventType.ON_DAMAGE),"p2-combo-b-attack");
            check(f.pending()==0&&f.score(f.b)==10&&f.world()==20,"B cannot complete A's step on same original");
            CreatorWorkbenchService.start(f.a.getServer(),f.data);
            f.later(1,()->{
                check(f.b.getMainHandItem().getItem().use(h.getLevel(),f.b,InteractionHand.MAIN_HAND).getResult().consumesAction(),"B actual use accepted");
                check(f.pending()>0,"B completes code combination; stored="+original.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).getUnsafe().getCompound("reality:canvas_combinations"));
                f.until(()->f.pending()==0,()->{
                    check(f.score(f.a)==10&&f.score(f.b)==13&&f.world()==23,"B finishes only B's saved steps after reload; A="+f.score(f.a)+", B="+f.score(f.b)+", world="+f.world());
                    f.a.setItemInHand(InteractionHand.MAIN_HAND,original);f.b.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
                    f.later(1,()->{com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.events(h.getLevel(),f.a,original,List.of(com.reality.core.event.EventType.ON_DAMAGE),"p2-combo-a-attack");
                        f.until(()->f.pending()==0,()->{
                            check(f.score(f.a)==13&&f.score(f.b)==13&&f.world()==26&&f.self()==3,"A also keeps its original partial progress");
                            // The same participant isolation also protects ordinary, non-code combinations.
                            f.await(ExternalContentDelivery.publishAsync(f.a,combinationDocument(false),"physical-code",false,()->true),()->{
                                f.reset();f.later(1,()->{f.use();f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.b.setItemInHand(InteractionHand.MAIN_HAND,original);
                                    com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.events(h.getLevel(),f.b,original,List.of(com.reality.core.event.EventType.ON_DAMAGE),"p2-plain-b-attack");
                                    check(f.score(f.a)==10&&f.score(f.b)==10,"ordinary steps cannot combine across transfer either");
                                    f.later(1,()->{f.b.getMainHandItem().getItem().use(h.getLevel(),f.b,InteractionHand.MAIN_HAND);check(f.score(f.b)==11&&f.score(f.a)==10,"ordinary own steps still complete");
                                        RealityMod.LOGGER.info("JS_PHYSICAL_COMBINATION_PASS transferred original, A/B isolation, persisted steps, atomic self/world, ordinary non-code regression");f.close();h.succeed();
                                    });
                                });
                            });
                        });
                    });
                });
            });
        }));
    }
    @GameTest(template="empty",batch="js_physical",timeoutTicks=200000)
    public static void real_item_code_publishes_and_commits_atomically(GameTestHelper h)throws Exception{
        var f=new Fixture(h);
        f.step(()->f.await(f.publish(VALID,true,()->true),()->{
            f.template=BlueprintItem.id(f.a.getMainHandItem()).orElseThrow();f.reset();f.use();check(f.pending()>0,"actual use starts code worker");check(f.score(f.a)==10&&f.world()==20&&f.self()==5,"ordinary output cannot commit before code");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==13&&f.score(f.b)==10&&f.world()==23&&f.self()==4,"one static+code settlement with exact original item");
                var before=CreatorWorkbenchService.findItem(f.a.getServer(),f.template).orElseThrow();
                f.rejection(f.publish("actor.add(",false,()->true),()->{
                    check(CreatorWorkbenchService.findItem(f.a.getServer(),f.template).orElseThrow().equals(before),"bad syntax preserves template");
                    var draft=new AtomicBoolean(true);var stale=f.publish(VALID,false,draft::get);draft.set(false);
                    f.rejection(stale,()->{
                        check(CreatorWorkbenchService.findItem(f.a.getServer(),f.template).orElseThrow().equals(before),"stale draft preserves template");
                        var revoked=f.publish(VALID,false,()->true);f.a.admin=false;
                        f.rejection(revoked,()->{
                            f.a.admin=true;check(CreatorWorkbenchService.findItem(f.a.getServer(),f.template).orElseThrow().equals(before),"revoked permission preserves template");
                            f.await(f.publish("actor.add('physical:score', 100); throw new Error('physical QA');",false,()->true),()->{
                                f.reset();f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{
                                    check(f.score(f.a)==10&&f.world()==20&&f.self()==4,"throw cannot commit static half or change own value");
                                    f.await(f.publish(VALID,false,()->true),()->{
                                        f.later(1,()->{f.use();f.mod.getHolderBridge().ofPlayer(f.a).set(SCORE,40);
                                            f.until(()->f.pending()==0,()->{
                                                check(f.score(f.a)==40&&f.world()==20&&f.self()==4,"changed inputs cancel every output");f.reset();
                                                f.later(1,()->{f.use();var original=f.a.getMainHandItem();f.a.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);f.b.setItemInHand(InteractionHand.MAIN_HAND,original);
                                                    f.until(()->f.pending()==0,()->{
                                                        check(f.score(f.a)==10&&f.score(f.b)==10&&f.world()==20,"transferred original cannot finish old immediate action");
                                                        f.a.setItemInHand(InteractionHand.MAIN_HAND,original);f.b.setItemInHand(InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);
                                                        CreatorWorkbenchService.start(f.a.getServer(),f.data);
                                                        f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{check(f.score(f.a)==13&&f.world()==23&&f.self()==3,"published private code works after service/store reload");f.done();});});
                                                    });
                                                });
                                            });
                                        });
                                    });
                                });});
                            });
                        });
                    });
                });
            });
        }));
    }
    private ExternalPhysicalJavaScriptGameTests(){}
}
