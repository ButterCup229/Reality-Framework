package com.reality.neoforge.creator.script;

import com.reality.common.creator.rule.ExternalRuleProgressStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Small isolated native acceptance set for ready-flow code, not the historical suite. */
@GameTestHolder("reality_js_flow_qa") @PrefixGameTestTemplate(false)
public final class ExternalJavaScriptFlowGameTests {
    private static Fixture active;
    private static final VariableId SCORE=VariableId.parse("jsflow:score"),WORLD=VariableId.parse("jsflow:world");
    @AfterBatch(batch="js_flow_atomic") public static void cleanupAtomic(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @AfterBatch(batch="js_flow_sustained") public static void cleanupSustained(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @AfterBatch(batch="js_flow_sibling") public static void cleanupSibling(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @FunctionalInterface private interface Step{void run()throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String source,boolean delayed){
        var d=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"jsflow:score","domain":"player","initial":10},{"id":"jsflow:world","domain":"world","initial":20}],"canvas":{"boards":[{"id":"jsflow","name":"代码流程","scope":"event","nodes":[
          {"id":"root","type":"object","kind":"world","props":{}},
          {"id":"trigger","type":"trigger","event":"use_air","events":["use_air","attack"],"eventMode":"all"},
          {"id":"check","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"jsflow:score","op":"<","right":"number","value":20}]},
          {"id":"static","type":"effect","effect":"add","target":"actor","ref":"jsflow:score","value":1},
          {"id":"code","type":"script","language":"javascript","enabled":true,"permissions":{"actor":{"read":["jsflow:score"],"write":["jsflow:score"],"nativeStatuses":["minecraft:strength"]},"world":{"read":["jsflow:world"],"write":["jsflow:world"]}}}],
          "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"check","port":"next"},{"from":"check","to":"static","port":"yes"},{"from":"check","to":"code","port":"yes"}]}]}}}}
          """).getAsJsonObject();
        node(d,"code").addProperty("published",source);
        if(delayed){var t=node(d,"trigger");t.remove("events");t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":4,\"unit\":\"tick\",\"exit\":\"continue\"}}"));}
        return d;
    }
    private static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->id.equals(n.get("id").getAsString())).findFirst().orElseThrow();}
    private static final class Fixture implements AutoCloseable{
        final GameTestHelper h;final RealityMod mod=RealityMod.getInstance();final Path original,data;final ExternalEditorGameTests.Actor a,b;final Runnable offline;
        final long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);boolean closed;
        Fixture(GameTestHelper h)throws Exception{this.h=h;var server=h.getLevel().getServer();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();data=original.resolve("js-flow-qa-"+UUID.randomUUID());
            a=new ExternalEditorGameTests.Actor(h.getLevel());b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=b.admin=true;offline=ExternalEditorGameTests.onlineForTest(server,a,b);active=this;
            try{reload();mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());mod.getPlayerStateManager().getPlayerStateService().getOrCreate(b.getUUID());}catch(Throwable error){close();throw error;}}
        void reload(){CreatorWorkbenchService.start(h.getLevel().getServer(),data);}
        CompletableFuture<JsonObject> publish(JsonObject d){return ExternalRuleService.publishAsync(a,d,"jsflow",()->true);}
        void reset(){mod.getHolderBridge().ofPlayer(a).set(SCORE,10);mod.getHolderBridge().ofPlayer(b).set(SCORE,10);mod.getHolderBridge().ofLevel(h.getLevel()).set(WORLD,20);}
        double score(ExternalEditorGameTests.Actor actor){return mod.getHolderBridge().ofPlayer(actor).get(SCORE);}double world(){return mod.getHolderBridge().ofLevel(h.getLevel()).get(WORLD);}
        void dispatch(String event,ExternalEditorGameTests.Actor actor){ExternalRuleService.dispatch(event,actor,actor.level().dimension().location().toString());}
        int pending(){return ExternalJavaScriptRuntime.status(a.getServer()).get("pending").getAsInt();}
        long submitted(){return ExternalJavaScriptRuntime.status(a.getServer()).get("submitted").getAsLong();}
        void step(Step s){if(closed)return;try{check(System.nanoTime()<deadline,"JS flow exceeded 90 seconds");s.run();}catch(Throwable e){close();if(e instanceof RuntimeException r)throw r;if(e instanceof Error r)throw r;throw new RuntimeException(e);}}
        void later(int ticks,Step s){h.runAfterDelay(ticks,()->step(s));}
        void until(BooleanSupplier ready,Step s){if(ready.getAsBoolean())step(s);else{java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));later(1,()->until(ready,s));}}
        void await(CompletableFuture<?> future,Step s){until(future::isDone,()->{future.join();s.run();});}
        void done(String marker){RealityMod.LOGGER.info(marker);close();h.succeed();}
        public void close(){if(closed)return;closed=true;if(active==this)active=null;try{offline.run();}finally{try{a.discard();b.discard();}finally{CreatorWorkbenchService.start(h.getLevel().getServer(),original);}}}
    }
    @AfterBatch(batch="js_flow_rotation")
    public static void cleanupRotation(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}

    /** Run with -PcompatNoKubeJs in the same isolated rule fixture used by the script-enabled suite. */
    @GameTestHolder("reality_js_optional_qa") @PrefixGameTestTemplate(false)
    public static final class WithoutEngine {
        @GameTest(template="empty",batch="js_optional",timeoutTicks=2000)
        public static void ordinary_rule_survives_unavailable_script(GameTestHelper helper) throws Exception {
            var mods = net.neoforged.fml.ModList.get();
            check(!mods.isLoaded("kubejs") && !mods.isLoaded("rhino"), "test needs both optional mods absent");
            var f = new Fixture(helper);
            var scripted = document("actor.setRotation(180, 0);", false);
            var ordinary = scripted.deepCopy();
            node(ordinary, "trigger").remove("events");
            board(ordinary).getAsJsonArray("nodes").asList().removeIf(n -> n.getAsJsonObject().get("id").getAsString().equals("code"));
            board(ordinary).getAsJsonArray("edges").asList().removeIf(e -> e.getAsJsonObject().get("to").getAsString().equals("code"));
            f.step(() -> f.await(f.publish(ordinary), () -> {
                f.reset();
                f.dispatch("use_air", f.a);
                check(f.score(f.a) == 11, "ordinary trigger and numeric effect must execute without KubeJS");
                var attempted = f.publish(scripted);
                f.until(attempted::isDone, () -> {
                    try {
                        attempted.join();
                        throw new GameTestAssertException("scripted replacement unexpectedly published");
                    } catch (CompletionException expected) {
                        var reason = expected.getCause().getMessage();
                        check(reason.contains("KubeJS") && reason.contains("Rhino"), "missing optional mods must be named: " + reason);
                    }
                    f.dispatch("use_air", f.a);
                    check(f.score(f.a) == 12 && f.pending() == 0, "previously published rule must remain active");
                    check(!java.nio.file.Files.exists(f.data.resolve("javascript-runtime")), "absent mods must not install the helper");
                    f.done("JS_OPTIONAL_ABSENT_PASS ordinary publication and effects, missing-script feedback, old rule retained, zero extraction");
                });
            }));
        }
    }

    @GameTest(template="empty",batch="js_flow_rotation",timeoutTicks=200000)
    public static void variable_change_rotates_each_actor_once(GameTestHelper h)throws Exception {
        var f = new Fixture(h);
        var d = document("actor.setRotation(180, 0);", false);
        var trigger = node(d, "trigger");
        trigger.remove("events");
        trigger.addProperty("event", "change");
        trigger.addProperty("watchMode", "selected");
        trigger.add("watches", JsonParser.parseString("[{\"source\":\"actor\",\"ref\":\"jsflow:score\"}]"));
        trigger.add("mounts", JsonParser.parseString("{\"once\":{\"enabled\":true,\"scope\":\"player\",\"minimum\":0,\"capacity\":1,\"initial\":1,\"reset\":\"keep\"}}"));
        node(d,"code").remove("permissions");
        var board = board(d);
        board.getAsJsonArray("nodes").asList().removeIf(n -> Set.of("static","check").contains(n.getAsJsonObject().get("id").getAsString()));
        board.add("edges",JsonParser.parseString("[{\"from\":\"root\",\"to\":\"trigger\",\"port\":\"next\"},{\"from\":\"trigger\",\"to\":\"code\",\"port\":\"next\"}]"));
        f.step(()->f.await(f.publish(d),()->{
            var packets = new int[2];
            for (var player : List.of(f.a, f.b)) {
                int slot = player == f.a ? 0 : 1;
                player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(player.getServer(),
                        new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND), player,
                        net.minecraft.server.network.CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                    @Override public boolean hasChannel(net.minecraft.resources.ResourceLocation id) { return false; }
                    @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {
                        if (packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket) packets[slot]++;
                    }
                };
            }
            f.a.setYRot(35); f.a.setXRot(25); f.b.setYRot(65);
            var pos = f.a.position();
            f.mod.getHolderBridge().ofPlayer(f.a).set(SCORE,11);
            f.later(60,()->check(packets[0]>0,
                    "first turn missing: "+ExternalJavaScriptRuntime.status(f.a.getServer())+", actual yaw "+f.a.getYRot()));
            f.until(()->Math.abs(f.a.getYRot())==180 && f.pending()==0,()->{
                check(f.a.getXRot()==0 && f.a.position().equals(pos) && f.b.getYRot()==65,"turn stays in place and only affects A");
                f.a.setYRot(45);
                f.mod.getHolderBridge().ofPlayer(f.a).set(SCORE,12);
                f.mod.getHolderBridge().ofPlayer(f.b).set(SCORE,13);
                f.until(()->Math.abs(f.b.getYRot())==180 && f.pending()==0,()->{
                    check(packets[0]==1 && packets[1]==1 && f.a.getYRot()==45,"A's once quota remains spent while B has an independent turn");
                    f.done("JS_ROTATION_PASS change -> per-player once -> actor.setRotation without access declaration");
                });
            });
        }));
    }

    @GameTest(template="empty",batch="js_flow_atomic",timeoutTicks=200000)
    public static void combinations_delays_failures_and_reload_share_one_transaction(GameTestHelper h)throws Exception{
        var f=new Fixture(h);String valid="actor.add('jsflow:score', 2); world.add('jsflow:world', 3);";
        f.step(()->f.await(f.publish(document(valid,false)),()->{
            f.reset();f.dispatch("use_air",f.a);f.dispatch("attack",f.b);check(f.pending()==0&&f.score(f.a)==10&&f.world()==20,"players cannot combine partial inputs");
            f.reload();f.dispatch("use_air",f.b);check(f.pending()>0,"B's own combination starts async worker");
            f.until(()->f.pending()==0,()->{check(f.score(f.a)==10&&f.score(f.b)==13&&f.world()==23,"B completes alone after reload");
                f.dispatch("attack",f.a);f.until(()->f.pending()==0,()->{check(f.score(f.a)==13&&f.world()==26,"A's saved progress commits static and code once");
                    f.await(f.publish(document(valid,true)),()->{f.reset();f.dispatch("use_air",f.a);check(f.pending()==0&&f.score(f.a)==10,"delay accepts without running code");f.reload();
                        f.until(()->f.score(f.a)==13,()->{check(f.world()==23,"reloaded due code and static commit together");
                            f.await(f.publish(document("actor.add('jsflow:score', 99); throw new Error('QA failure');",true)),()->{
                                f.reset();long start=f.submitted();f.dispatch("use_air",f.a);
                                f.until(()->f.submitted()>start&&f.pending()==0,()->{check(f.score(f.a)==10&&f.world()==20,"failed code has no static half");
                                    var rule=new ExternalRuleStore(f.data).catalog().rules().getFirst();var entries=new ExternalRuleProgressStore(f.data).flowEntries(rule,f.a.getUUID());check(entries.stream().noneMatch(e->e.pending()!=null),"failed due wait durably consumed");
                                    f.reload();f.later(8,()->{check(f.score(f.a)==10&&f.world()==20&&f.pending()==0,"failure never replays after reload");
                                        f.await(f.publish(document(valid,false)),()->{f.reset();f.dispatch("use_air",f.a);f.dispatch("attack",f.a);f.mod.getHolderBridge().ofPlayer(f.a).set(SCORE,40);
                                            f.until(()->f.pending()==0,()->{check(f.score(f.a)==40&&f.world()==20,"snapshot drift cancels both halves");
                                                f.reset();f.dispatch("use_air",f.a);f.dispatch("attack",f.a);String id=ExternalRuleService.rows().get(0).getAsJsonObject().get("id").getAsString();ExternalRuleService.setEnabled(id,false);
                                                f.until(()->f.pending()==0,()->{check(f.score(f.a)==10&&f.world()==20,"disabled generation cannot commit late code");f.done("JS_FLOW_ATOMIC_PASS per-player ALL, reload, delay, static-plus-code, throw, failed-wait cleanup, snapshot drift, disabled generation");});
                                            });
                                        });
                                    });
                                });
                            });
                        });
                    });
                });
            });
        }));
    }
    @GameTest(template="empty",batch="js_flow_sustained",timeoutTicks=200000)
    public static void sustained_code_is_cached_and_condition_loss_does_not_clear_native_status(GameTestHelper h)throws Exception{
        var f=new Fixture(h);var d=document("actor.status('minecraft:strength', 1, 600);",false);var t=node(d,"trigger");t.remove("events");t.addProperty("event","sustain");
        board(d).getAsJsonArray("nodes").asList().removeIf(e->e.getAsJsonObject().get("id").getAsString().equals("static"));board(d).getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("static"));
        f.step(()->f.await(f.publish(d),()->{f.reset();f.until(()->f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&f.pending()==0,()->{
            long submissions=f.submitted();f.later(30,()->{check(f.submitted()==submissions,"unchanged dependencies reuse cached proposal, not each tick");
                f.mod.getHolderBridge().ofPlayer(f.a).set(SCORE,40);f.later(3,()->{check(f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"condition loss stops renewal without clearing remaining native effect");f.done("JS_FLOW_SUSTAIN_PASS actual native status, cached code, condition-loss natural expiry");});
            });
        });}));
    }
    @GameTest(template="empty",batch="js_flow_sibling",timeoutTicks=200000)
    public static void sustained_global_static_sibling_cannot_commit_stale_conditions(GameTestHelper h)throws Exception{
        var f=new Fixture(h);var d=document("actor.status('minecraft:strength', 1, 40);",false);
        var t=node(d,"trigger");t.remove("events");t.addProperty("event","sustain");
        node(d,"code").getAsJsonObject("permissions").remove("world");
        var out=node(d,"static");out.addProperty("effect","status");out.remove("ref");out.addProperty("text","minecraft:speed");out.addProperty("value",1);out.addProperty("duration",40);out.addProperty("enabled",true);
        var b=board(d);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ordinary\",\"type\":\"trigger\",\"event\":\"sustain\"}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"world-check\",\"type\":\"check\",\"priority\":1,\"mode\":\"all\",\"conditions\":[{\"source\":\"world\",\"ref\":\"jsflow:world\",\"op\":\">\",\"value\":0}]}"));
        b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("from","world-check");
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"ordinary\",\"port\":\"next\"}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"ordinary\",\"to\":\"world-check\",\"port\":\"next\"}"));
        f.step(()->f.await(f.publish(d),()->{
            f.reset();ExternalRuleService.tick(new net.neoforged.neoforge.event.tick.ServerTickEvent.Post(()->true,f.a.getServer()));check(f.pending()>0,"global sustained proposal started");
            f.mod.getHolderBridge().ofLevel(h.getLevel()).set(WORLD,0);
            f.until(()->f.pending()==0,()->{
                check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED)&&!f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"world gate drift rejects ordinary and code for whole batch");
                f.until(()->f.a.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),()->{
                    check(!f.a.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED),"retry never resurrects closed ordinary branch");
                    f.done("JS_FLOW_SUSTAINED_SIBLING_PASS ordinary+code snapshots, shared batch rejection, current-gate retry");
                });
            });
        }));
    }
}
