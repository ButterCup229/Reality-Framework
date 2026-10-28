package com.reality.neoforge.creator.script;

import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Real isolated engine -> game-thread transaction. Never runs user JS on the test/game thread. */
@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalJavaScriptGameTests {
    private static Fixture active;
    // GameTestServer advances ticks without real-time pacing. Worker startup/timeouts use wall time.
    private static final int ASYNC_TIMEOUT_TICKS=200_000;
    @AfterBatch(batch="external_javascript_publish") public static void cleanPublish(net.minecraft.server.level.ServerLevel level){clean();}
    @AfterBatch(batch="external_javascript_atomic") public static void cleanAtomic(net.minecraft.server.level.ServerLevel level){clean();}
    @AfterBatch(batch="external_javascript_timeout") public static void cleanTimeout(net.minecraft.server.level.ServerLevel level){clean();}
    @AfterBatch(batch="external_javascript_native_origin") public static void cleanNativeOrigin(net.minecraft.server.level.ServerLevel level){clean();}
    @AfterBatch(batch="external_javascript_range") public static void cleanRange(net.minecraft.server.level.ServerLevel level){clean();}
    private static void clean(){if(active!=null)active.close();}
    private static final VariableId SCORE=VariableId.parse("jsqa:score"), WORLD=VariableId.parse("jsqa:world");
    private static final String VALID="actor.add('jsqa:score', 2); world.add('jsqa:world', 3);";
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @FunctionalInterface private interface Step {void run()throws Exception;}
    private static JsonObject document(String source){
        var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"jsqa:score","domain":"player","initial":10},{"id":"jsqa:world","domain":"world","initial":20}],"canvas":{"boards":[{"id":"jsqa","name":"代码事务测试","scope":"event","nodes":[
            {"id":"root","type":"object","kind":"world","props":{}},
            {"id":"trigger","type":"trigger","event":"use_air"},
            {"id":"check","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"jsqa:score","op":"has","right":"number","value":0}]},
            {"id":"static","type":"effect","effect":"add","target":"actor","ref":"jsqa:score","value":1},
            {"id":"code","type":"script","language":"javascript","enabled":true,"permissions":{"actor":{"read":["jsqa:score"],"write":["jsqa:score"],"nativeStatuses":["minecraft:strength"],"buffs":["jsqa:boost"]},"world":{"read":["jsqa:world"],"write":["jsqa:world"],"buffs":["jsqa:weather"]}}}],
            "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"check","port":"next"},{"from":"check","to":"static","port":"yes"},{"from":"check","to":"code","port":"yes"}]}]}}}}
            """).getAsJsonObject();
        code(doc).addProperty("source",source);code(doc).addProperty("published",source);return doc;
    }
    private static JsonObject code(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(4).getAsJsonObject();}
    private static final class Fixture implements AutoCloseable {
        final GameTestHelper h;final RealityMod mod=RealityMod.getInstance();final Path original,isolated;
        final ExternalEditorGameTests.Actor actor;final Runnable offline;boolean closed;
        final long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(90);
        Fixture(GameTestHelper helper)throws Exception{
            h=helper;var server=h.getLevel().getServer();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();isolated=original.resolve("javascript-qa-"+UUID.randomUUID());
            actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;offline=ExternalEditorGameTests.onlineForTest(server,actor);
            active=this;
            try{CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());}
            catch(Throwable error){close();throw error;}
        }
        CompletableFuture<JsonObject> publish(String source){return ExternalRuleService.publishAsync(actor,document(source),"jsqa",()->true);}
        void reset(){mod.getHolderBridge().ofPlayer(actor).set(SCORE,10);mod.getHolderBridge().ofLevel(h.getLevel()).set(WORLD,20);}
        double score(){return mod.getHolderBridge().ofPlayer(actor).get(SCORE);}
        double world(){return mod.getHolderBridge().ofLevel(h.getLevel()).get(WORLD);}
        void unchanged(String reason){check(score()==10&&world()==20,reason+" must preserve static and dynamic outputs");}
        CompletableFuture<Void> run(String source,BooleanSupplier current){
            return run(source,current,true);
        }
        CompletableFuture<Void> run(String source,BooleanSupplier current,boolean reachableScript){
            var rule=ExternalRuleCompiler.compile(document(source),"jsqa").rule();var program=rule.program().events().getFirst();
            var input=new BlueprintContext(ItemStack.EMPTY,h.getLevel(),actor,program.references());
            var plan=program.evaluatePlan(input);
            return ExternalJavaScriptRuntime.execute(rule,actor,reachableScript?plan:new CanvasEventProgram.Evaluation(plan.effects(),List.of()),input,current);
        }
        void step(Step next){if(closed)return;try{check(System.nanoTime()<deadline,"JavaScript QA exceeded its 90-second wall-clock deadline");next.run();}catch(Throwable error){close();if(error instanceof RuntimeException runtime)throw runtime;if(error instanceof Error fatal)throw fatal;throw new RuntimeException(error);}}
        private void later(Step next){
            // QA-only short yield lets the real helper/IO threads progress; never block waiting for a future.
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(2));
            h.runAfterDelay(1,()->step(next));
        }
        void await(CompletableFuture<?> future,boolean success,Step next){
            if(!future.isDone()){later(()->await(future,success,next));return;}
            if(success)future.join();else check(future.isCompletedExceptionally(),"expected entire async batch to be rejected");nextUnchecked(next);
        }
        private void nextUnchecked(Step next){step(next);}
        void until(BooleanSupplier ready,Step next){if(ready.getAsBoolean())step(next);else later(()->until(ready,next));}
        public void close(){if(closed)return;closed=true;if(active==this)active=null;try{offline.run();}finally{try{actor.discard();}finally{CreatorWorkbenchService.start(h.getLevel().getServer(),original);}}}
        void done(String marker){RealityMod.LOGGER.info(marker);close();h.succeed();}
    }

    @GameTest(template="empty",batch="external_javascript_publish",timeoutTicks=ASYNC_TIMEOUT_TICKS)
    public static void syntax_only_publish_preserves_previous_rule_and_real_dispatch_commits(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->{
            var rule=ExternalRuleCompiler.compile(document("while (true) {}"),"jsqa").rule();
            var scripts=rule.program().events().stream().flatMap(p->p.nodes().stream()).map(CanvasEventProgram.Node::script).filter(Objects::nonNull).toList();
            f.await(ExternalJavaScriptRuntime.validate(scripts),true,()->f.await(f.publish(VALID),true,()->{
                f.reset();long revision=ExternalRuleService.revision();
                f.await(f.publish("actor.add('jsqa:score', ;"),false,()->{
                    check(ExternalRuleService.revision()==revision,"syntax failure preserves old published rule");f.unchanged("syntax validation");
                    var badStatus=document(VALID);code(badStatus).getAsJsonObject("permissions").getAsJsonObject("actor").add("nativeStatuses",JsonParser.parseString("[\"jsqa:missing\"]"));
                    f.await(ExternalRuleService.publishAsync(f.actor,badStatus,"jsqa",()->true),false,()->{
                        check(ExternalRuleService.revision()==revision,"unregistered native status never publishes");
                        var pending=f.publish("actor.add('jsqa:score', 99);");f.actor.admin=false;
                        f.await(pending,false,()->{
                            f.actor.admin=true;check(ExternalRuleService.revision()==revision,"permission revocation cancels pending publish");
                            var draftCurrent=new java.util.concurrent.atomic.AtomicBoolean(true);
                            var stale=ExternalRuleService.publishAsync(f.actor,document(VALID),"jsqa",draftCurrent::get);draftCurrent.set(false);
                            f.await(stale,false,()->{
                                check(ExternalRuleService.revision()==revision,"draft changed during parsing keeps old rule");
                                ExternalRuleService.dispatch("use_air",f.actor,f.actor.level().dimension().location().toString());
                                f.until(()->ExternalJavaScriptRuntime.status(f.actor.getServer()).get("pending").getAsInt()==0,()->{
                                    check(f.score()==13&&f.world()==23,"actual event merges one static and both script writes");
                                    f.done("EXTERNAL_JAVASCRIPT_PUBLISH_PASS syntax-only infinite-body, old-rule retention, registry permission, authority/draft drift, actual event transaction");
                                });
                            });
                        });
                    });
                });
            }));
        });
    }

    @GameTest(template="empty",batch="external_javascript_atomic",timeoutTicks=ASYNC_TIMEOUT_TICKS)
    public static void script_failures_and_snapshot_drift_never_commit_static_half(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->f.await(f.publish(VALID),true,()->{
            f.reset();var rejected=f.run("actor.add('jsqa:score', 99); throw new Error('expected QA failure');",()->true);f.unchanged("pending script");
            f.await(rejected,false,()->{
                f.unchanged("runtime throw");
                f.await(f.run("world.add('jsqa:missing', 1);",()->true),false,()->{
                    f.unchanged("missing authority");
                    var changed=f.run(VALID,()->true);f.mod.getHolderBridge().ofPlayer(f.actor).set(SCORE,40);
                    f.await(changed,false,()->{
                        check(f.score()==40&&f.world()==20,"relevant value drift cancels instead of recalculating or committing static output");f.reset();
                        var current=new java.util.concurrent.atomic.AtomicBoolean(true);var cancelled=f.run(VALID,current::get);current.set(false);
                        f.await(cancelled,false,()->{
                            f.unchanged("disabled/replaced rule");
                            var abandoned=f.run(VALID,()->true);check(abandoned.cancel(true),"caller cancels a genuinely pending code event");
                            // A cancelled future is immediately done; wait for the game-thread callback
                            // to release its pending slot rather than treating isDone as cleanup evidence.
                            f.until(()->ExternalJavaScriptRuntime.status(f.actor.getServer()).get("pending").getAsInt()==0,()->{
                            f.unchanged("caller cancellation after callback cleanup");
                            f.await(f.run(VALID,()->true),true,()->{
                                check(f.score()==13&&f.world()==23,"later independent valid event can commit exactly once");
                                f.reset();f.await(f.run(VALID,()->true,false),true,()->{
                                    check(f.score()==11&&f.world()==20,"unreachable code does not suppress reachable static sibling");
                                    var publication=f.publish(VALID);ExternalRuleService.stop();
                                    check(publication.isCompletedExceptionally(),"stop completes pending publication without waiting for a dead server queue");
                                    f.done("EXTERNAL_JAVASCRIPT_ATOMIC_PASS static-plus-code, runtime error, authority failure, value drift, disabled generation, caller cancellation releases pending, static-only branch, publication lifecycle");
                                });
                            });
                            });
                        });
                    });
                });
            });
        }));
    }

    @GameTest(template="empty",batch="external_javascript_timeout",timeoutTicks=ASYNC_TIMEOUT_TICKS)
    public static void timeout_queue_and_explicit_restart_do_not_replay_old_effects(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->f.await(f.publish(VALID),true,()->{
            f.reset();var requests=new ArrayList<CompletableFuture<Void>>();requests.add(f.run("while (true) {}",()->true));
            for(int i=0;i<10;i++)requests.add(f.run(VALID,()->true));
            f.unchanged("pending timeout and queue");
            f.await(CompletableFuture.allOf(requests.toArray(CompletableFuture[]::new)),false,()->{
                check(requests.stream().allMatch(CompletableFuture::isCompletedExceptionally),"timeout kills generation and queue overflow rejects instead of silently deferring");f.unchanged("timeout and queue rejection");
                ExternalJavaScriptRuntime.restart(f.actor.getServer());
                f.await(f.run(VALID,()->true),true,()->{
                    check(f.score()==13&&f.world()==23,"explicit restart runs only new event, not prior queue");f.reset();
                    var pending=f.run(VALID,()->true);ExternalJavaScriptRuntime.stop();
                    f.await(pending,false,()->{
                        f.unchanged("server lifecycle cancellation");
                        f.done("EXTERNAL_JAVASCRIPT_TIMEOUT_PASS bounded queue, timeout generation failure, explicit restart, no replay, stop rejects late commit");
                    });
                });
            });
        }));
    }

    @GameTest(template="empty",batch="external_javascript_native_origin",timeoutTicks=ASYNC_TIMEOUT_TICKS)
    public static void real_script_status_survives_next_tick_without_reentering_same_rule(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->{
            var doc=document("actor.status('minecraft:instant_damage', 1, 1); actor.add('jsqa:score', 2);");
            code(doc).getAsJsonObject("permissions").getAsJsonObject("actor").add("nativeStatuses",JsonParser.parseString("[\"minecraft:instant_damage\",\"minecraft:poison\",\"minecraft:wither\"]"));
            f.await(ExternalRuleService.publishAsync(f.actor,doc,"jsqa",()->true),true,()->{
                f.reset();f.actor.damageable=true;f.actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);f.actor.setHealth(20);
                // FakePlayer does not naturally count down ServerPlayer's login protection.
                var protection=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");protection.setAccessible(true);protection.setInt(f.actor,0);
                var rule=ExternalRuleCompiler.compile(doc,"jsqa").rule();var program=rule.program().events().getFirst();
                var input=new BlueprintContext(ItemStack.EMPTY,f.actor.level(),f.actor,program.references());
                f.await(ExternalJavaScriptRuntime.execute(rule,f.actor,program.evaluatePlan(input),input,()->true),true,()->{
                    check(f.score()==13,"real worker commits static and script values together");
                    var effect=f.actor.getEffect(net.minecraft.world.effect.MobEffects.HARM);
                    check(effect!=null&&((com.reality.neoforge.holder.NativeEffectOriginCarrier)effect).reality$origin()!=null,"real JS status has durable native origin");
                    h.runAfterDelay(1,()->f.step(()->{
                        var repeated=new java.util.concurrent.atomic.AtomicReference<CompletableFuture<Void>>();
                        java.util.function.Consumer<net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post> callback=event->{
                            if(event.getEntity()!=f.actor)return;
                            var next=new BlueprintContext(ItemStack.EMPTY,f.actor.level(),f.actor,program.references());
                            repeated.set(ExternalJavaScriptRuntime.execute(rule,f.actor,program.evaluatePlan(next),next,()->true));
                        };
                        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(callback);
                        try{f.actor.stepNativeEffects();}finally{net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(callback);}
                        check(f.actor.getHealth()<20,"native harm executes on the later tick");
                        check(repeated.get()!=null&&repeated.get().isCompletedExceptionally(),"damage cannot restart the same actor's script rule as a fresh event");
                        check(f.score()==13,"rejected native recursion does not commit static output");
                        f.done("EXTERNAL_JAVASCRIPT_NATIVE_ORIGIN_PASS real worker, allowed poison/wither/harm, persistent status and next-tick cycle rejection");
                    }));
                });
            });
        });
    }
    @GameTest(template="empty",batch="external_javascript_range",timeoutTicks=ASYNC_TIMEOUT_TICKS)
    public static void spatial_guards_cancel_changed_branch_without_rejecting_motion_inside(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->{
            var doc=document(VALID);var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            double x=f.actor.getX(),y=f.actor.getY(),z=f.actor.getZ();
            var region=new JsonObject();region.addProperty("subject","actor");region.addProperty("shape","box");region.addProperty("origin","fixed");region.addProperty("dimension",f.actor.level().dimension().location().toString());
            region.addProperty("minX",x-2);region.addProperty("maxX",x+2);region.addProperty("minY",y-2);region.addProperty("maxY",y+2);region.addProperty("minZ",z-2);region.addProperty("maxZ",z+2);
            var gate=new JsonObject();gate.addProperty("id","range");gate.addProperty("type","range");gate.addProperty("priority",10);gate.add("region",region);
            board.getAsJsonArray("nodes").add(gate);board.getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("code"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"check\",\"to\":\"range\",\"port\":\"yes\"}"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"range\",\"to\":\"code\",\"port\":\"yes\"}"));
            f.await(ExternalRuleService.publishAsync(f.actor,doc,"jsqa",()->true),true,()->{
                f.reset();var rule=ExternalRuleCompiler.compile(doc,"jsqa").rule();var program=rule.program().events().getFirst();
                var input=new BlueprintContext(ItemStack.EMPTY,f.actor.level(),f.actor,program.references());
                var pending=ExternalJavaScriptRuntime.execute(rule,f.actor,program.evaluatePlan(input),input,()->true);f.actor.setPos(x+3,y,z);
                f.await(pending,false,()->{
                    f.unchanged("range changed during pending code");f.actor.setPos(x,y,z);
                    var inside=new BlueprintContext(ItemStack.EMPTY,f.actor.level(),f.actor,program.references());
                    var moving=ExternalJavaScriptRuntime.execute(rule,f.actor,program.evaluatePlan(inside),inside,()->true);f.actor.setPos(x+1,y,z);
                    f.await(moving,true,()->{
                        check(f.score()==13&&f.world()==23,"motion within the same branch must not cancel valid code");
                        f.reset();var mount=new JsonObject();var range=new JsonObject();range.addProperty("enabled",true);range.addProperty("mode","inside");range.add("region",region);mount.add("range",range);board.getAsJsonArray("nodes").get(1).getAsJsonObject().add("mounts",mount);
                        var mounted=ExternalRuleCompiler.compile(doc,"jsqa").rule();f.actor.setPos(x+3,y,z);var outside=new BlueprintContext(ItemStack.EMPTY,f.actor.level(),f.actor,program.references());
                        f.await(ExternalJavaScriptRuntime.execute(mounted,f.actor,program.evaluatePlan(outside),outside,()->true),false,()->{
                            f.unchanged("outside mounted region cannot commit even a static sibling");
                            f.done("EXTERNAL_JAVASCRIPT_RANGE_PASS actual worker, changed branch whole-batch cancellation, movement within guard, mount enforced before submission");
                        });
                    });
                });
            });
        });
    }
}
