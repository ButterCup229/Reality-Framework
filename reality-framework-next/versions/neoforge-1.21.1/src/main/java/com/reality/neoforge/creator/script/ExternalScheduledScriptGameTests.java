package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;
import java.util.concurrent.*;

/** Isolated real JS worker and game-thread transactions, not the historical container suite. */
@GameTestHolder("reality_script_clock_qa") @PrefixGameTestTemplate(false)
public final class ExternalScheduledScriptGameTests {
    private static Fixture active;
    private static final VariableId SCORE=VariableId.parse("clockqa:score"),WORLD=VariableId.parse("clockqa:world");
    private static final String VALID="actor.add('clockqa:score', 2); world.add('clockqa:world', 3);";
    @AfterBatch(batch="script_clock") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String scope,String source){
        var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"clockqa:score","domain":"player","initial":10},{"id":"clockqa:world","domain":"world","initial":20}],"canvas":{"boards":[{"id":"clock","name":"代码周期","scope":"all","nodes":[
            {"id":"root","type":"object","kind":"world","props":{}},
            {"id":"trigger","type":"trigger","event":"tick","ticks":1000},
            {"id":"static","type":"effect","effect":"add","target":"actor","ref":"clockqa:score","value":1},
            {"id":"code","type":"script","language":"javascript","enabled":true,"permissions":{"actor":{"read":["clockqa:score"],"write":["clockqa:score"]},"world":{"read":["clockqa:world"],"write":["clockqa:world"]}}}],
            "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"static","port":"next"},{"from":"trigger","to":"code","port":"next"}]}]}}}}
            """).getAsJsonObject();
        var board=board(doc);board.addProperty("scope",scope);var nodes=board.getAsJsonArray("nodes");var code=nodes.get(3).getAsJsonObject();code.addProperty("source",source);code.addProperty("published",source);
        if(scope.equals("world")){
            code.getAsJsonObject("permissions").remove("actor");nodes.remove(2);
            board.getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("static"));
        }
        return doc;
    }
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    @FunctionalInterface private interface Step{void run()throws Exception;}
    private static final class Fixture implements AutoCloseable {
        final GameTestHelper h;final RealityMod mod=RealityMod.getInstance();final net.minecraft.server.MinecraftServer server;
        final java.nio.file.Path original;final ExternalEditorGameTests.Actor a,b;final Runnable offline;
        final long initialTime,initialDay,deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(100);
        boolean closed;
        Fixture(GameTestHelper h)throws Exception{
            this.h=h;server=h.getLevel().getServer();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();initialTime=server.overworld().getGameTime();initialDay=server.overworld().getDayTime();
            a=new ExternalEditorGameTests.Actor(h.getLevel());b=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;b.admin=true;offline=ExternalEditorGameTests.onlineForTest(server,a,b);active=this;
            for(var actor:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
            CreatorWorkbenchService.start(server,original.resolve("script-clock-qa-"+UUID.randomUUID()));
        }
        void step(Step task){if(closed)return;try{check(System.nanoTime()<deadline,"clock JS QA wall-clock timeout");task.run();}catch(Throwable error){close();if(error instanceof Error e)throw e;if(error instanceof RuntimeException e)throw e;throw new RuntimeException(error);}}
        void later(Step task){java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));h.runAfterDelay(1,()->step(task));}
        void await(CompletableFuture<?> future,Step then){if(!future.isDone()){later(()->await(future,then));return;}future.join();step(then);}
        void drained(Step then){if(status("pending")!=0){later(()->drained(then));return;}step(then);}
        CompletableFuture<JsonObject> publish(String scope,String code){return ExternalRuleService.publishAsync(a,document(scope,code),"clock",()->true);}
        long status(String key){return ExternalJavaScriptRuntime.status(server).get(key).getAsLong();}
        void pulse(){long now=server.overworld().getGameTime();server.getWorldData().overworldData().setGameTime((Math.floorDiv(now,1000)+1)*1000);ExternalRuleService.tick(new ServerTickEvent.Post(()->true,server));}
        void reset(double aa,double bb,double ww){mod.getHolderBridge().ofPlayer(a).set(SCORE,aa);mod.getHolderBridge().ofPlayer(b).set(SCORE,bb);mod.getHolderBridge().ofLevel(server.overworld()).set(WORLD,ww);}
        void values(double aa,double bb,double ww,String why){check(mod.getHolderBridge().ofPlayer(a).get(SCORE)==aa&&mod.getHolderBridge().ofPlayer(b).get(SCORE)==bb&&mod.getHolderBridge().ofLevel(server.overworld()).get(WORLD)==ww,why);}
        public void close(){if(closed)return;closed=true;if(active==this)active=null;offline.run();a.discard();b.discard();server.getWorldData().overworldData().setGameTime(initialTime);server.overworld().setDayTime(initialDay);CreatorWorkbenchService.start(server,original);}
        void cancellation(){
            reset(10,10,20);pulse();
            var rule=com.reality.common.creator.authoring.ExternalRuleCompiler.compile(document("world","world.add('clockqa:world', 7);"),"clock").rule();
            var pending=ExternalJavaScriptRuntime.executeScheduled(rule,Collections.singletonList(null),()->true);
            check(pending.cancel(true),"caller can cancel a pending clock batch");check(status("clockPending")==1,"cancelled future keeps its lease until worker and callback retire");
            long submitted=status("submitted");pulse();ExternalJavaScriptRuntime.executeScheduled(rule,Collections.singletonList(null),()->true);
            check(status("submitted")==submitted,"cancellation cannot queue another clock batch behind the running worker");
            drained(()->{
                values(10,10,20,"cancelled batch never commits");check(status("clockPending")==0,"cancelled callback releases clock lease");
                pulse();var current=new java.util.concurrent.atomic.AtomicBoolean(true);
                ExternalJavaScriptRuntime.executeScheduled(rule,Collections.singletonList(null),current::get);current.set(false);
                drained(()->{values(10,10,20,"disabled or replaced rule cannot commit old callback");done();});
            });
        }
        void done(){RealityMod.LOGGER.info("SCHEDULED_JAVASCRIPT_NATIVE_PASS real worker, two-player atomic output, world dedup, busy pulse no backlog, world conflict, stale snapshot rollback, world-only clock, immediate-event regression, caller cancellation lease, stale generation");close();h.succeed();}
    }
    @GameTest(template="empty",batch="script_clock",timeoutTicks=200000)
    public static void actual_clock_dispatch_is_atomic_and_bounded(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->f.await(f.publish("all",VALID),()->{
            f.reset(10,10,20);long submitted=f.status("submitted"),skipped=f.status("skippedBusyClockPulses");
            f.pulse();f.pulse();check(f.status("submitted")==submitted+1,"second pulse does not queue another batch");check(f.status("skippedBusyClockPulses")==skipped+1,"busy pulse is diagnosed");
            f.drained(()->{
                f.values(13,13,23,"two players receive both static/code outputs, world once");
                f.await(f.publish("all","actor.add('clockqa:score', 2); world.set('clockqa:world', actor.get('clockqa:score'));"),()->{
                    f.reset(10,30,20);long rejected=f.status("rejected");f.pulse();
                    f.drained(()->{
                        f.values(10,30,20,"conflicting world outputs preserve every player's static and script output");check(f.status("rejected")>rejected,"conflict reports whole-batch rejection");
                        f.await(f.publish("all",VALID),()->{
                            f.reset(10,10,20);f.pulse();f.mod.getHolderBridge().ofLevel(f.server.overworld()).set(WORLD,99);
                            f.drained(()->{
                                f.values(10,10,99,"changed world snapshot rejects all static and dynamic outputs");
                                f.await(f.publish("world","world.add('clockqa:world', 7);"),()->{
                                    f.reset(10,10,20);f.pulse();f.drained(()->{
                                        f.values(10,10,27,"world-only execution does not repeat per online player or borrow an actor");
                                        var doc=document("event",VALID);board(doc).getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("event","use_air");
                                        f.await(ExternalRuleService.publishAsync(f.a,doc,"clock",()->true),()->{
                                            f.reset(10,10,20);ExternalRuleService.dispatch("use_air",f.a,"minecraft:overworld");
                                            f.drained(()->{f.values(13,10,23,"old immediate event remains isolated to original actor");f.cancellation();});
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
}
