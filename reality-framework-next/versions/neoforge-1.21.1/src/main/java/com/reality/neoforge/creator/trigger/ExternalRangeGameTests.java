package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.event.EventType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Disposable QA worlds only. No fixture code is included in the distribution JAR. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalRangeGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static JsonObject document(boolean global){
        var doc=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[
        {"id":"crossing:gate","name":"开关","domain":"player","initial":1},
        {"id":"crossing:enter","name":"进入计数","domain":"world","initial":0},
        {"id":"crossing:leave","name":"离开计数","domain":"world","initial":0},
        {"id":"crossing:food","name":"食用计数","domain":"world","initial":0},
        {"id":"crossing:other","name":"另一区域计数","domain":"world","initial":0}],
        "canvas":{"boards":[]}}}}
        """).getAsJsonObject();
        var boards=boards(doc);var item=JsonParser.parseString("{\"id\":\"crossing\",\"name\":\"范围事件\",\"scope\":\"event\",\"nodes\":[],\"edges\":[]}").getAsJsonObject();
        item.getAsJsonArray("nodes").add(JsonParser.parseString(global?"{\"id\":\"root\",\"type\":\"object\",\"kind\":\"world\",\"props\":{}}":"{\"id\":\"root\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:stick\"}}"));
        item.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"gate\",\"type\":\"check\",\"mode\":\"all\",\"priority\":1,\"conditions\":[{\"source\":\"actor\",\"ref\":\"crossing:gate\",\"op\":\">\",\"right\":\"number\",\"value\":0}]}"));edge(item,"root","gate","next");
        for(String id:List.of("enter","leave","food","other")){
            var b=global?item.deepCopy():item;String event=id.equals("food")?"eat":id.equals("leave")?"leave_range":"enter_range";
            String mode=id.equals("food")?"inside":id.equals("leave")?"leave":"enter";
            var t=JsonParser.parseString("{\"id\":\""+id+"\",\"type\":\"trigger\",\"event\":\""+event+"\",\"mounts\":{\"range\":{\"enabled\":true,\"mode\":\""+mode+"\",\"region\":{\"subject\":\"actor\",\"shape\":\"sphere\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\",\"centerX\":"+(id.equals("other")?400:300)+",\"centerY\":80,\"centerZ\":300,\"radius\":2}}}}");
            b.getAsJsonArray("nodes").add(t);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out-"+id+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"crossing:"+id+"\",\"value\":1}"));edge(b,"gate",id,"yes");edge(b,id,"out-"+id,"next");
            if(global){b.addProperty("id",id);b.addProperty("name","范围 "+id);boards.add(b);}
        }
        if(!global)boards.add(item);return doc;
    }
    private static JsonArray boards(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");}
    private static void edge(JsonObject b,String from,String to,String port){var e=new JsonObject();e.addProperty("from",from);e.addProperty("to",to);e.addProperty("port",port);b.getAsJsonArray("edges").add(e);}
    @GameTest(template="empty",batch="external_global_combinations",timeoutTicks=100)
    public static void global_combinations_persist_per_player_and_preserve_rejected_outputs(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("global-combo-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());CreatorWorkbenchService.start(server,isolated);
        var doc=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"globalcombo:gate","name":"开关","domain":"player","initial":1},{"id":"globalcombo:score","name":"个人结果","domain":"player","initial":0},{"id":"globalcombo:world","name":"世界结果","domain":"world","initial":0}],"canvas":{"boards":[{"id":"globalcombo","name":"个人事件组合","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"pre","type":"check","priority":1,"mode":"all","conditions":[{"source":"actor","ref":"globalcombo:gate","op":">","right":"number","value":0}]},
        {"id":"trigger","type":"trigger","event":"eat","events":["eat","attack"],"eventMode":"all","eventWindow":0},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"globalcombo:score","value":1},
        {"id":"world","type":"effect","effect":"add","target":"world","ref":"globalcombo:world","value":1}],
        "edges":[{"from":"root","to":"pre","port":"next"},{"from":"pre","to":"trigger","port":"yes"},{"from":"trigger","to":"out","port":"next"},{"from":"trigger","to":"world","port":"next"}]}]}}}}
        """).getAsJsonObject();
        try{
            ExternalRuleService.publish(a,doc,"globalcombo");var gate=VariableId.parse("globalcombo:gate");var score=VariableId.parse("globalcombo:score");var w=VariableId.parse("globalcombo:world");
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var world=mod.getHolderBridge().ofLevel(level);world.set(w,0);for(var holder:List.of(ah,bh)){holder.set(gate,1);holder.set(score,0);}
            ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",b,"minecraft:overworld");check(ah.get(score)==0&&bh.get(score)==0,"A eating and B attacking do not pool");
            CreatorWorkbenchService.start(server,isolated);ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(ah.get(score)==1&&bh.get(score)==0&&world.get(w)==1,"A resumes own saved progress");
            ExternalRuleService.dispatch("eat",b,"minecraft:overworld");check(bh.get(score)==1&&world.get(w)==2,"B completes independently and world output runs per completion");
            ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ah.set(gate,0);ExternalRuleService.dispatch("eat",a,"minecraft:overworld");check(ah.get(score)==1,"false prefix does not collect event");ah.set(gate,1);ExternalRuleService.dispatch("eat",a,"minecraft:overworld");check(ah.get(score)==2,"valid later event completes");
            ah.removeExplicit(score);ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ExternalRuleService.dispatch("eat",a,"minecraft:overworld");check(world.get(w)==3&&!ah.has(score),"unbound output rejects all effects without auto-grant");
            ah.set(score,2);CreatorWorkbenchService.start(server,isolated);ExternalRuleService.dispatch("eat",a,"minecraft:overworld");check(ah.get(score)==3&&world.get(w)==4,"rejected completion did not consume persisted progress");
            ExternalRuleService.dispatch("eat",a,"minecraft:overworld");var unrelated=doc.deepCopy();var ub=boards(unrelated).get(0).getAsJsonObject();ub.addProperty("id","unrelated");ub.addProperty("name","另一条规则");ub.addProperty("enabled",false);ExternalRuleService.publish(a,unrelated,"unrelated");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(ah.get(score)==4,"publishing another rule does not reset this player progress");
            ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ExternalRuleService.setEnabled("个人事件组合",false);ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(ah.get(score)==4,"disabled events cannot collect or output");ExternalRuleService.setEnabled("个人事件组合",true);ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(ah.get(score)==4,"toggle resets only this rule generation");long revision=ExternalRuleService.revision();ExternalRuleService.setEnabled("个人事件组合",true);check(revision==ExternalRuleService.revision(),"already enabled is a no-op");ExternalRuleService.dispatch("eat",a,"minecraft:overworld");check(ah.get(score)==5,"no-op enable preserved new progress");
            var trigger=boards(doc).get(0).getAsJsonObject().getAsJsonArray("nodes").get(2).getAsJsonObject();trigger.addProperty("eventMode","ordered");trigger.add("events",JsonParser.parseString("[\"eat\",\"eat\",\"attack\"]"));ExternalRuleService.publish(a,doc,"globalcombo");
            var context=com.reality.core.event.EventContext.builder(EventType.ON_EAT_COMPLETE,"qa:globalcombo").withExecutor(ah).withGameTime(level.getGameTime()).withDeduplicationKey("same-eat").build();
            ExternalRuleService.gameEvent(context);ExternalRuleService.gameEvent(context);ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(ah.get(score)==5,"duplicate event token cannot satisfy repeated ordered step");
            ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");check(ah.get(score)==6,"two genuine eats then attack complete ordered rule");
            h.succeed();RealityMod.LOGGER.info("EXTERNAL_GLOBAL_COMBINATION_PASS per-player isolation, reload, guard, output failure, generation, unrelated publish, repeated ordered events and dedup");
        }finally{offline.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();}
    }
    private static JsonObject delayedGlobalDocument(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[
        {"id":"globaldelay:pre","name":"前置开关","domain":"player","initial":1},{"id":"globaldelay:post","name":"后置开关","domain":"player","initial":1},
        {"id":"globaldelay:score","name":"玩家结果","domain":"player","initial":0},{"id":"globaldelay:world","name":"世界结果","domain":"world","initial":0}],
        "canvas":{"boards":[{"id":"globaldelay","name":"个人组合延迟","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"world","props":{}},
        {"id":"pre","type":"check","mode":"all","priority":7,"conditions":[{"source":"actor","ref":"globaldelay:pre","op":">","right":"number","value":0}]},
        {"id":"trigger","type":"trigger","event":"eat","events":["eat","attack"],"eventMode":"all","eventWindow":0,"mounts":{"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":4,"exit":"continue"}}},
        {"id":"post","type":"check","mode":"all","priority":9,"conditions":[{"source":"actor","ref":"globaldelay:post","op":">","right":"number","value":0}]},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"globaldelay:score","value":1},{"id":"world","type":"effect","effect":"add","target":"world","ref":"globaldelay:world","value":1}],
        "edges":[{"from":"root","to":"pre","port":"next"},{"from":"pre","to":"trigger","port":"yes"},{"from":"trigger","to":"post","port":"next"},{"from":"post","to":"out","port":"yes"},{"from":"post","to":"world","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    private static void completeGlobal(ExternalEditorGameTests.Actor player){ExternalRuleService.dispatch("eat",player,"minecraft:overworld");ExternalRuleService.dispatch("attack",player,"minecraft:overworld");}
    @GameTest(template="empty",batch="external_global_combo_delay",timeoutTicks=110)
    public static void global_combination_delay_survives_restart_offline_and_resets_only_on_real_toggle(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("global-delay-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var unregisterA=ExternalEditorGameTests.onlineForTest(server,a);var unregisterB=new Runnable[]{ExternalEditorGameTests.onlineForTest(server,b)};
        for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());CreatorWorkbenchService.start(server,isolated);
        Runnable cleanup=()->{unregisterA.run();unregisterB[0].run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        try{
            var doc=delayedGlobalDocument();ExternalRuleService.publish(a,doc,"globaldelay");var pre=VariableId.parse("globaldelay:pre");var post=VariableId.parse("globaldelay:post");var score=VariableId.parse("globaldelay:score");var w=VariableId.parse("globaldelay:world");
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var world=mod.getHolderBridge().ofLevel(level);world.set(w,0);for(var holder:List.of(ah,bh)){holder.set(pre,1);holder.set(post,1);holder.set(score,0);}
            ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",b,"minecraft:overworld");check(ah.get(score)==0&&bh.get(score)==0,"personal progress does not pool before delay");
            ExternalRuleService.dispatch("attack",a,"minecraft:overworld");ExternalRuleService.dispatch("eat",b,"minecraft:overworld");check(world.get(w)==0,"combination completion schedules, not executes");
            completeGlobal(a);ah.set(pre,0);CreatorWorkbenchService.start(server,isolated);unregisterB[0].run();
            h.runAfterDelay(8,()->{try{check(ah.get(score)==1&&bh.get(score)==0&&world.get(w)==1,"frozen prefix survives reload; offline actor does not retarget A");unregisterB[0]=ExternalEditorGameTests.onlineForTest(server,b);}catch(Exception error){cleanup.run();throw new RuntimeException(error);}catch(Error error){cleanup.run();throw error;}});
            h.runAfterDelay(12,()->{try{check(bh.get(score)==1&&world.get(w)==2,"overdue wait resumes once for original B");ah.set(pre,1);completeGlobal(a);ah.set(post,0);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(20,()->{try{check(ah.get(score)==1&&world.get(w)==2,"post-trigger checks use maturity values");ah.set(post,1);completeGlobal(a);ExternalRuleService.setEnabled("个人组合延迟",false);completeGlobal(a);ExternalRuleService.setEnabled("个人组合延迟",true);}catch(Exception t){cleanup.run();throw new RuntimeException(t);}catch(Error t){cleanup.run();throw t;}});
            h.runAfterDelay(28,()->{try{check(ah.get(score)==1&&world.get(w)==2,"toggle cancels wait and disabled events do not accumulate");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");long revision=ExternalRuleService.revision();ExternalRuleService.setEnabled("个人组合延迟",true);check(revision==ExternalRuleService.revision(),"no-op enable keeps progress");ExternalRuleService.dispatch("eat",a,"minecraft:overworld");ah.removeExplicit(score);}catch(Exception t){cleanup.run();throw new RuntimeException(t);}catch(Error t){cleanup.run();throw t;}});
            h.runAfterDelay(38,()->{try{check(!ah.has(score)&&world.get(w)==2,"failed binding does not partially change world");ah.set(score,1);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(62,()->{try{check(ah.get(score)==2&&bh.get(score)==1&&world.get(w)==3,"recovered binding executes once for A");CreatorWorkbenchService.start(server,isolated);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(70,()->{try{check(ah.get(score)==2&&world.get(w)==3,"completed wait is not replayed after reload");h.succeed();RealityMod.LOGGER.info("EXTERNAL_GLOBAL_DELAY_PASS personal isolation, atomic progress/wait save, prefix freeze, post-check maturity, reload, offline, reset, no-op enable, rejected output recovery");}finally{cleanup.run();}});
        }catch(Throwable t){cleanup.run();throw t;}
    }
    @GameTest(template="empty",batch="external_global_combo_delay_range",timeoutTicks=80)
    public static void global_combination_delay_range_cancel_continue_and_unrelated_publication(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("global-delay-range-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var unregister=ExternalEditorGameTests.onlineForTest(server,a);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());CreatorWorkbenchService.start(server,isolated);
        Runnable cleanup=()->{unregister.run();CreatorWorkbenchService.start(server,data);a.discard();};
        try{
            var doc=delayedGlobalDocument();var board=boards(doc).get(0).getAsJsonObject();var mounts=board.getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("mounts");
            mounts.add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"sphere\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\",\"centerX\":300,\"centerY\":80,\"centerZ\":300,\"radius\":2}}"));mounts.getAsJsonObject("timer").addProperty("exit","cancel");
            ExternalRuleService.publish(a,doc,"globaldelay");var ah=mod.getHolderBridge().ofPlayer(a);for(String id:List.of("pre","post"))ah.set(VariableId.parse("globaldelay:"+id),1);var score=VariableId.parse("globaldelay:score");var w=VariableId.parse("globaldelay:world");var world=mod.getHolderBridge().ofLevel(level);ah.set(score,0);world.set(w,0);
            a.setPos(310,80,300);completeGlobal(a);a.setPos(300,80,300);ExternalRuleService.dispatch("attack",a,"minecraft:overworld");
            h.runAfterDelay(7,()->{try{check(ah.get(score)==0,"events outside do not contribute");ExternalRuleService.dispatch("eat",a,"minecraft:overworld");a.setPos(310,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(14,()->{try{check(ah.get(score)==0&&world.get(w)==0,"leaving cancels entire wait");mounts.getAsJsonObject("timer").addProperty("exit","continue");ExternalRuleService.publish(a,doc,"globaldelay");a.setPos(300,80,300);completeGlobal(a);a.setPos(310,80,300);var other=doc.deepCopy();var ob=boards(other).get(0).getAsJsonObject();ob.addProperty("id","unrelated-delay");ob.addProperty("enabled",false);ExternalRuleService.publish(a,other,"unrelated-delay");CreatorWorkbenchService.start(server,isolated);}catch(Exception t){cleanup.run();throw new RuntimeException(t);}catch(Error t){cleanup.run();throw t;}});
            h.runAfterDelay(23,()->{try{check(ah.get(score)==1&&world.get(w)==1,"continue ignores old range and survives unrelated publish/reload");h.succeed();RealityMod.LOGGER.info("EXTERNAL_GLOBAL_DELAY_RANGE_PASS start gate, cancel on exit, continue outside, unrelated publish, reload");}finally{cleanup.run();}});
        }catch(Throwable t){cleanup.run();throw t;}
    }
    @GameTest(template="empty",batch="external_spatial_item",timeoutTicks=100)
    public static void item_crossings_do_not_invent_actions_or_transfer_movement(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        CreatorWorkbenchService.start(server,data.resolve("crossing-item-"+UUID.randomUUID()));for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
        Runnable cleanup=()->{CreatorWorkbenchService.start(server,data);a.discard();b.discard();};
        try{
            ExternalContentDelivery.give(a,document(false),"crossing");var stack=new ItemStack[]{a.getMainHandItem()};var carrier=new ExternalEditorGameTests.Actor[]{a};var polling=new boolean[]{true};
            var world=mod.getHolderBridge().ofLevel(level);for(String id:List.of("enter","leave","food","other"))world.set(VariableId.parse("crossing:"+id),0);
            var gate=VariableId.parse("crossing:gate");for(var p:List.of(a,b))mod.getHolderBridge().ofPlayer(p).set(gate,1);
            var enter=VariableId.parse("crossing:enter");var leave=VariableId.parse("crossing:leave");var food=VariableId.parse("crossing:food");
            a.setPos(310,80,300);b.setPos(310,80,300);BlueprintFunctionRuntime.tick(level,a,stack[0]);
            h.onEachTick(()->{if(polling[0]){BlueprintFunctionRuntime.tick(level,carrier[0],stack[0]);BlueprintFunctionRuntime.tick(level,carrier[0],stack[0]);}});
            h.runAfterDelay(3,()->a.setPos(300,80,300));
            h.runAfterDelay(6,()->{try{
                check(world.get(enter)==1&&world.get(food)==0&&world.get(VariableId.parse("crossing:other"))==0,"enter is once, never eating or another region");
                BlueprintFunctionRuntime.event(level,a,stack[0],EventType.ON_EAT_COMPLETE,"qa-range-food");check(world.get(food)==1,"actual eat remains separately gated");
                var before=stack[0].get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);for(int i=0;i<10000;i++)BlueprintFunctionRuntime.tick(level,a,stack[0]);check(before==stack[0].get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)&&world.get(enter)==1,"repeated polls do not rewrite NBT or emit events");
                a.setPos(310,80,300);
            }catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(9,()->{try{check(world.get(leave)==1,"leave runs while outside");mod.getHolderBridge().ofPlayer(a).set(gate,0);a.setPos(300,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(12,()->{try{check(world.get(enter)==1,"false prefix blocks crossing");mod.getHolderBridge().ofPlayer(a).set(gate,1);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(15,()->{try{check(world.get(enter)==1,"value change is not movement");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,stack[0]);carrier[0]=b;}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(18,()->{try{check(world.get(leave)==1,"transfer creates baseline, not leave");b.setPos(300,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(21,()->{try{check(world.get(enter)==2,"new holder can independently cross");stack[0]=ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)stack[0].save(level.registryAccess()));b.setItemInHand(InteractionHand.MAIN_HAND,stack[0]);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(24,()->{try{check(world.get(enter)==2,"NBT reload inside does not enter");b.setPos(310,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(27,()->{try{check(world.get(leave)==2,"reloaded instance leaves normally");polling[0]=false;b.setPos(300,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(31,()->polling[0]=true);
            h.runAfterDelay(34,()->{try{check(world.get(enter)==2,"unobserved movement is not replayed");h.succeed();RealityMod.LOGGER.info("EXTERNAL_SPATIAL_ITEM_PASS enter/leave, actual eat, masks, guards, transfer, NBT, gap, 10000 no-write polls");}finally{cleanup.run();}});
        }catch(Throwable t){cleanup.run();throw t;}
    }
    @GameTest(template="empty",batch="external_spatial_delayed_leave",timeoutTicks=100)
    public static void delayed_leave_cancels_on_return_or_continues_when_configured(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());CreatorWorkbenchService.start(server,data.resolve("crossing-delay-"+UUID.randomUUID()));
        Runnable cleanup=()->{offline.run();CreatorWorkbenchService.start(server,data);a.discard();};
        try{
            var doc=document(false);var board=boards(doc).get(0).getAsJsonObject();JsonObject trigger=null;
            for(var n:board.getAsJsonArray("nodes"))if(n.getAsJsonObject().get("id").getAsString().equals("leave"))trigger=n.getAsJsonObject();
            var timer=JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":8,\"exit\":\"cancel\"}").getAsJsonObject();trigger.getAsJsonObject("mounts").add("timer",timer);
            ExternalContentDelivery.give(a,doc,"crossing");var stack=a.getMainHandItem();var world=mod.getHolderBridge().ofLevel(level);for(String id:List.of("enter","leave","food","other"))world.set(VariableId.parse("crossing:"+id),0);
            mod.getHolderBridge().ofPlayer(a).set(VariableId.parse("crossing:gate"),1);var leave=VariableId.parse("crossing:leave");a.setPos(300,80,300);
            h.onEachTick(()->BlueprintFunctionRuntime.tick(level,a,stack));
            h.runAfterDelay(3,()->a.setPos(310,80,300));
            h.runAfterDelay(6,()->{try{check(BlueprintDeferredRuntime.rows().size()==1&&world.get(leave)==0,"leave queues one wait, not immediate effect");a.setPos(300,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(15,()->{try{check(BlueprintDeferredRuntime.rows().isEmpty()&&world.get(leave)==0,"returning inside cancels delayed leave");a.setPos(310,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(27,()->{try{check(world.get(leave)==1,"staying outside completes delayed leave");timer.addProperty("exit","continue");var compiled=com.reality.common.creator.authoring.ExternalContentCompiler.compile(doc,"crossing");CreatorWorkbenchService.publishExternalItem(a,compiled.item(),compiled.definitions());}catch(Throwable t){cleanup.run();throw new AssertionError(t);}});
            h.runAfterDelay(30,()->a.setPos(300,80,300));
            h.runAfterDelay(33,()->a.setPos(310,80,300));
            h.runAfterDelay(36,()->a.setPos(300,80,300));
            h.runAfterDelay(46,()->{try{check(world.get(leave)==2&&BlueprintDeferredRuntime.rows().isEmpty(),"continue completes leave even after returning inside");h.succeed();RealityMod.LOGGER.info("EXTERNAL_SPATIAL_DELAY_PASS leave queues once, cancel on return, completion outside, continue after return");}finally{cleanup.run();}});
        }catch(Throwable t){cleanup.run();throw t;}
    }
    @GameTest(template="empty",batch="external_spatial_global",timeoutTicks=100)
    public static void global_crossings_sample_through_conditions_and_reset_on_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("crossing-global-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());CreatorWorkbenchService.start(server,isolated);
        Runnable cleanup=()->{offline.run();CreatorWorkbenchService.start(server,data);a.discard();};
        try{
            var doc=document(true);for(var b:boards(doc))ExternalRuleService.publish(a,doc,b.getAsJsonObject().get("id").getAsString());
            var world=mod.getHolderBridge().ofLevel(level);for(String id:List.of("enter","leave","food","other"))world.set(VariableId.parse("crossing:"+id),0);
            var gate=VariableId.parse("crossing:gate");var enter=VariableId.parse("crossing:enter");var leave=VariableId.parse("crossing:leave");var food=VariableId.parse("crossing:food");var actor=mod.getHolderBridge().ofPlayer(a);actor.set(gate,1);a.setPos(310,80,300);
            h.runAfterDelay(3,()->a.setPos(300,80,300));
            h.runAfterDelay(6,()->{try{check(world.get(enter)==1&&world.get(food)==0,"global entry is not eat");ExternalRuleService.dispatch("eat",a,"minecraft:overworld");check(world.get(food)==1,"global actual eat works");a.setPos(310,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(9,()->{try{check(world.get(leave)==1,"global leave outside");actor.set(gate,0);a.setPos(300,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(12,()->{try{check(world.get(enter)==1,"global false prefix blocks");actor.set(gate,1);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(15,()->{try{check(world.get(enter)==1,"global true prefix inside does not enter");CreatorWorkbenchService.start(server,isolated);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(18,()->{try{check(world.get(enter)==1,"server catalog reload is baseline only");a.setPos(310,80,300);}catch(Throwable t){cleanup.run();throw t;}});
            h.runAfterDelay(21,()->{try{check(world.get(leave)==2,"reloaded global rule still leaves");check(world.get(VariableId.parse("crossing:other"))==0,"other range stays isolated");h.succeed();RealityMod.LOGGER.info("EXTERNAL_SPATIAL_GLOBAL_PASS independent enter/leave/eat, prefix baselines and catalog reload");}finally{cleanup.run();}});
        }catch(Throwable t){cleanup.run();throw t;}
    }
}
