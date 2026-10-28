package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;

import com.google.gson.*;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Isolated server integration. Packet facts and native actions, not a client visual test. */
@GameTestHolder("reality_player_mixed_qa") @PrefixGameTestTemplate(false)
public final class ExternalPlayerMixedGameTests {
    private static Fixture active;
    private static final VariableId SAN=VariableId.parse("playerviewqa:san"),SIGHT=VariableId.parse("playerviewqa:sight");
    private static final String BOARD="player-view-qa";
    @AfterBatch(batch="player_mixed_native") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @AfterBatch(batch="player_mixed_code") public static void cleanupCode(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    @AfterBatch(batch="player_mixed_permanent") public static void cleanupPermanent(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();}
    private static void check(boolean value,String why){if(!value)throw new GameTestAssertException(why);}
    private static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject node(JsonObject d,String id){return board(d).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    private static void edge(JsonObject d,String from,String to){board(d).getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+from+"\",\"to\":\""+to+"\",\"port\":\"next\"}"));}
    static JsonObject document(){var d=ExternalPlayerViewGameTests.document();var ns=board(d).getAsJsonArray("nodes");
        ns.add(JsonParser.parseString("{\"id\":\"use\",\"type\":\"trigger\",\"event\":\"use_air\"}"));
        ns.add(JsonParser.parseString("{\"id\":\"add\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"target\",\"ref\":\"playerviewqa:san\",\"value\":1}"));
        ns.add(JsonParser.parseString("{\"id\":\"skin\",\"type\":\"effect\",\"effect\":\"appearance\",\"target\":\"target\",\"skinSource\":\"online_random\",\"displayTicks\":20}"));
        edge(d,"root","use");edge(d,"use","add");edge(d,"use","skin");return d;
    }
    @FunctionalInterface interface Step{void run()throws Exception;}
    private static final class Fixture implements AutoCloseable {
        final GameTestHelper h;final RealityMod mod=RealityMod.getInstance();final ExternalEditorGameTests.Actor a,b,c;
        final Path original,data;final Runnable offline;boolean closed;final long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
        Fixture(GameTestHelper h)throws Exception{this.h=h;var server=h.getLevel().getServer();original=mod.getPathProvider().resolveWorldPaths(server).dataDir();data=original.resolve("player-mixed-qa-"+UUID.randomUUID());
            a=new ExternalEditorGameTests.Actor(h.getLevel());b=new ExternalEditorGameTests.Actor(h.getLevel());c=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;offline=ExternalEditorGameTests.onlineForTest(server,a,b,c);active=this;
            try{CreatorWorkbenchService.start(server,data);for(var p:List.of(a,b,c))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());}catch(Throwable error){close();throw error;}}
        void values(){for(var p:List.of(a,b,c)){var holder=mod.getHolderBridge().ofPlayer(p);holder.set(SAN,p==b?20:50);holder.set(SIGHT,p==a?1:0);}}
        double san(ExternalEditorGameTests.Actor p){return mod.getHolderBridge().ofPlayer(p).get(SAN);}
        void use(ExternalEditorGameTests.Actor p){var stack=new ItemStack(Items.SNOWBALL);p.setItemInHand(InteractionHand.MAIN_HAND,stack);check(p.gameMode.useItem(p,h.getLevel(),stack,InteractionHand.MAIN_HAND).consumesAction(),"native use accepted");}
        UUID skin(){return PlayerViewTracker.project(a,b).stream().filter(e->e.kind().equals("skin")&&e.enabled()).map(e->e.skinSource()).findFirst().orElse(null);}
        String pulse(){return PlayerDisplayEvents.outputs(b).stream().filter(o->o.display().kind().equals("skin")).map(o->o.source()).findFirst().orElse(null);}
        void step(Step s){if(closed)return;try{check(System.nanoTime()<deadline,"mixed QA exceeded wall time");s.run();}catch(Throwable e){close();if(e instanceof RuntimeException r)throw r;if(e instanceof Error r)throw r;throw new RuntimeException(e);}}
        void later(int ticks,Step s){h.runAfterDelay(ticks,()->step(s));}
        void until(BooleanSupplier ready,Step s){if(ready.getAsBoolean())step(s);else{java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));later(1,()->until(ready,s));}}
        void await(CompletableFuture<?> future,Step s){until(future::isDone,()->{future.join();s.run();});}
        void done(String evidence){RealityMod.LOGGER.info(evidence);close();h.succeed();}
        public void close(){if(closed)return;closed=true;if(active==this)active=null;for(var p:List.of(a,b,c)){PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(p));p.discard();}offline.run();CreatorWorkbenchService.start(h.getLevel().getServer(),original);}
    }
    @GameTest(template="empty",batch="player_mixed_native",timeoutTicks=200000)
    public static void actual_use_cached_projection_reload_expiry_toggle_and_periodic_skin(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->{
            var d=document();String id=ExternalRuleService.publish(f.a,d,BOARD).get("id").getAsString();f.values();check(ExternalRuleService.rows().size()==1,"one board one rule row");
            check(f.skin()==null&&PlayerViewTracker.project(f.a,f.b).stream().anyMatch(e->e.kind().equals("glow")&&e.color()==0xff0000)&&PlayerViewTracker.project(f.a,f.c).stream().anyMatch(e->e.kind().equals("glow")&&e.color()==0x00aaff),"readonly display by target values before events");
            f.use(f.b);check(f.san(f.b)==21&&f.san(f.a)==50&&f.skin()!=null,"native use updates only actor and accepted skin");
            var skin=f.skin();var pulse=f.pulse();long count=PlayerViewTracker.evaluations();for(int i=0;i<100;i++)check(skin.equals(f.skin())&&pulse.equals(f.pulse()),"repeated views keep pulse and chosen skin");check(f.san(f.b)==21&&PlayerViewTracker.evaluations()==count,"projection never replays effects");
            f.use(f.b);check(f.san(f.b)==22&&!skin.equals(f.skin())&&!pulse.equals(f.pulse()),"next native event rerolls avoiding previous candidate");
            var saved=f.pulse();CreatorWorkbenchService.start(h.getLevel().getServer(),f.data);check(saved.equals(f.pulse())&&f.san(f.b)==22,"event output survives service reload without replay");
            f.mod.getHolderBridge().ofPlayer(f.b).removeExplicit(SAN);f.use(f.b);check(saved.equals(f.pulse())&&!f.mod.getHolderBridge().ofPlayer(f.b).has(SAN),"failed unbound numeric output commits no display or automatic binding");f.mod.getHolderBridge().ofPlayer(f.b).set(SAN,22);
            f.later(22,()->{
                check(f.skin()==null&&!PlayerViewTracker.project(f.a,f.b).isEmpty(),"event expiry restores skin but preserves continuous display");
                ExternalRuleService.setEnabled("external:"+id,false);check(PlayerViewTracker.project(f.a,f.b).isEmpty(),"one switch disables both parts");ExternalRuleService.setEnabled("external:"+id,true);check(f.skin()==null&&PlayerViewTracker.project(f.a,f.b).size()==2,"enable does not replay event output");
                var props=new JsonObject();props.addProperty("skinSource","online_random");node(d,"root").add("props",props);ExternalRuleService.publish(f.a,d,BOARD);var baseline=f.skin();f.use(f.b);check(baseline!=null&&!baseline.equals(f.skin()),"explicit event rerolls even with equivalent continuous root skin");
                var rule=new ExternalRuleStore(f.data).catalog().rules().getFirst();ExternalRuleService.haltFlow(rule,new IllegalStateException("intentional QA halt"));var stopped=new ExternalRuleStore(f.data).catalog();check(stopped.rules().size()==1&&stopped.views().size()==1&&!stopped.rules().getFirst().enabled()&&!stopped.views().getFirst().enabled(),"uncertain rollback halt keeps and disables both parts");
                node(d,"use").addProperty("event","tick");node(d,"use").addProperty("ticks",4);ExternalRuleService.publish(f.a,d,BOARD);var before=f.san(f.b);
                f.later(6,()->{check(f.san(f.b)>before&&f.skin()!=null,"real server interval executes display and numeric outputs");f.done("PLAYER_MIXED_NATIVE_PASS native use, actor isolation, cached readonly reads, reroll, reload, rejected batch, expiry, unified disable/halt and native timer");});
            });
        });
    }
    @GameTest(template="empty",batch="player_mixed_code",timeoutTicks=200000)
    public static void asynchronous_code_and_display_share_commit_and_failure(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->{
            var d=document();board(d).getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"code\",\"type\":\"script\",\"language\":\"javascript\",\"enabled\":true,\"published\":\"actor.add('playerviewqa:san', 2);\",\"permissions\":{\"actor\":{\"read\":[\"playerviewqa:san\"],\"write\":[\"playerviewqa:san\"]}}}"));edge(d,"use","code");node(d,"skin").addProperty("displayTicks",0);
            f.await(ExternalRuleService.publishAsync(f.a,d,BOARD,()->true),()->{f.values();f.use(f.b);f.until(()->ExternalJavaScriptRuntime.status(f.a.getServer()).get("pending").getAsInt()==0,()->{
                check(f.san(f.b)==23&&f.skin()!=null,"ordinary + code + display commit once");
                node(d,"code").addProperty("published","actor.add('playerviewqa:san', 7); throw new Error('intentional QA failure');");
                f.await(ExternalRuleService.publishAsync(f.a,d,BOARD,()->true),()->{check(f.skin()==null,"republish invalidates previous accepted outputs");f.use(f.b);f.until(()->ExternalJavaScriptRuntime.status(f.a.getServer()).get("pending").getAsInt()==0,()->{
                    check(f.san(f.b)==23&&f.pulse()==null&&PlayerViewTracker.project(f.a,f.b).size()==2,"throw cancels actual values and display, keeps independent readonly projection");f.done("PLAYER_MIXED_CODE_PASS async syntax publication, ordinary/code/display atomic success, throw rejects actual batch, readonly view preserved");
                });});
            });});
        });
    }
    @GameTest(template="empty",batch="player_mixed_permanent",timeoutTicks=100)
    public static void permanent_fixed_skin_reloads_but_stop_republish_and_removal_restore_only_its_target(GameTestHelper h)throws Exception{
        var f=new Fixture(h);f.step(()->{
            var d=document();node(d,"skin").addProperty("skinSource","fixed_player");node(d,"skin").addProperty("skinPlayer","TheLGG_");node(d,"skin").addProperty("displayTicks",0);
            String id=ExternalRuleService.publish(f.a,d,BOARD).get("id").getAsString();f.values();f.use(f.b);
            check(PlayerViewTracker.project(f.a,f.b).stream().anyMatch(e->e.skinPlayer().equals("TheLGG_")),"accepted permanent fixed skin targets B");
            check(PlayerDisplayEvents.outputs(f.a).isEmpty()&&PlayerDisplayEvents.outputs(f.c).isEmpty(),"neither observer A nor other player C inherits B's permanent event");
            CreatorWorkbenchService.start(h.getLevel().getServer(),f.data);
            check(PlayerViewTracker.project(f.a,f.b).stream().anyMatch(e->e.skinPlayer().equals("TheLGG_")),"duration zero intentionally survives reload");
            ExternalRuleService.setEnabled("external:"+id,false);
            check(PlayerDisplayEvents.outputs(f.b).isEmpty()&&PlayerViewTracker.project(f.a,f.b).isEmpty(),"stop removes even permanent skin output");
            ExternalRuleService.setEnabled("external:"+id,true);
            check(PlayerViewTracker.project(f.a,f.b).stream().noneMatch(e->e.kind().equals("skin")),"reenable does not revive old permanent skin");
            f.use(f.b);
            node(d,"skin").addProperty("skinPlayer","Alice");ExternalRuleService.publish(f.a,d,BOARD);
            check(PlayerDisplayEvents.outputs(f.b).isEmpty(),"republish invalidates old skin before another event");
            f.use(f.c);
            check(PlayerViewTracker.project(f.a,f.c).stream().anyMatch(e->e.skinPlayer().equals("Alice"))&&PlayerViewTracker.project(f.a,f.b).stream().noneMatch(e->e.kind().equals("skin")),"new permanent skin belongs only to the new actor");
            board(d).getAsJsonArray("nodes").asList().removeIf(n->n.getAsJsonObject().get("id").getAsString().equals("skin"));
            board(d).getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().get("to").getAsString().equals("skin"));
            ExternalRuleService.publish(f.a,d,BOARD);CreatorWorkbenchService.start(h.getLevel().getServer(),f.data);
            check(PlayerDisplayEvents.outputs(f.b).isEmpty()&&PlayerDisplayEvents.outputs(f.c).isEmpty(),"removing skin card and reloading does not resurrect either target's event");
            check(f.san(f.b)==22&&f.san(f.c)==51,"restoring appearance does not replay events or undo unrelated actual values");
            f.done("PERMANENT_PLAYER_SKIN_PASS per-target fixed skin, persistence, stop, reenable, republish, remove and reload; actual values preserved");
        });
    }
}
