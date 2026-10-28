package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.effect.ExternalNativeStatusGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.core.id.VariableId;
import com.reality.core.holder.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalChangeGameTests {
    static JsonObject itemDocument(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"changeqa:san","domain":"player","initial":50},{"id":"changeqa:x","domain":"player","initial":0},{"id":"changeqa:charge","domain":"item","initial":0}],"canvas":{"boards":[{"id":"item-loop","name":"物品变化连锁","values":{"changeqa:charge":0},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
        {"id":"player-change","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"actor","ref":"changeqa:san"}]},
        {"id":"item-change","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"self","ref":"changeqa:charge"}]},
        {"id":"charge","type":"effect","effect":"add","target":"self","ref":"changeqa:charge","value":1},
        {"id":"san","type":"effect","effect":"add","target":"actor","ref":"changeqa:san","value":-1}],"edges":[
        {"from":"root","to":"player-change","port":"next"},{"from":"player-change","to":"charge","port":"next"},
        {"from":"root","to":"item-change","port":"next"},{"from":"item-change","to":"san","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="external_changes_items",timeoutTicks=100)
    public static void physical_item_and_global_rules_share_one_chain_and_transfer_context(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);CreatorWorkbenchService.start(server,data.resolve("item-changes-"+UUID.randomUUID()));
        Runnable cleanup=()->{online.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=itemDocument();ExternalContentDelivery.give(a,doc,"item-loop");ExternalContentDelivery.give(b,doc,"item-loop");
            var one=a.getMainHandItem();var two=b.getMainHandItem();var bridge=mod.getHolderBridge();var ah=bridge.ofPlayer(a);var bh=bridge.ofPlayer(b);
            var san=VariableId.parse("changeqa:san");var x=VariableId.parse("changeqa:x");var charge=VariableId.parse("changeqa:charge");
            for(var holder:List.of(ah,bh)){holder.set(san,50);holder.set(x,0);}
            String global=ExternalRuleService.publish(a,document("item-global","actor",san.toString(),x.toString(),1),"item-global").get("id").getAsString();ExternalRuleService.setEnabled("external:"+global,true);
            h.onEachTick(()->{for(var p:List.of(a,b))for(var stack:p.getInventory().items)if(!stack.isEmpty())com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,p,stack);});
            h.runAfterDelay(2,()->ah.add(san,-1));
            h.runAfterDelay(6,()->{
                check(ah.get(san)==48&&ah.get(x)==1&&bridge.ofItemStack(one).get(charge)==1,"item→player→global chain executes each actual rule once");
                check(bh.get(san)==50&&bh.get(x)==0&&bridge.ofItemStack(two).get(charge)==0,"same definition on B does not use A's player changes");
                long captures=com.reality.neoforge.item.blueprint.BlueprintChangeRuntime.captures();var components=one.getComponents();
                for(int i=0;i<10_000;i++)com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,a,one);
                check(captures==com.reality.neoforge.item.blueprint.BlueprintChangeRuntime.captures()&&components.equals(one.getComponents()),"idle observations do not capture graph inputs or mutate components");
                ah.set(san,30);ah.set(san,30);
            });
            h.runAfterDelay(10,()->{
                check(ah.get(san)==29&&ah.get(x)==2&&bridge.ofItemStack(one).get(charge)==2,"next independent change starts a fresh chain; same value stays inert");
                a.getInventory().setItem(a.getInventory().selected,net.minecraft.world.item.ItemStack.EMPTY);
                b.getInventory().setItem(8,one);
            });
            h.runAfterDelay(13,()->ah.add(san,-1));
            h.runAfterDelay(17,()->{check(ah.get(san)==28&&bridge.ofItemStack(one).get(charge)==2,"transferred item no longer reacts to old owner");bh.add(san,-1);});
            h.runAfterDelay(22,()->{try{
                check(bh.get(san)==47&&bh.get(x)==1,"two physical items each contribute once, global still once in the same chain");
                check(bridge.ofItemStack(one).get(charge)==3&&bridge.ofItemStack(two).get(charge)==1,"transferred item keeps its own data and reads current holder");
                RealityMod.LOGGER.info("EXTERNAL_ITEM_CHANGE_CHAIN_PASS shared causal queue, physical identity, player isolation, 10000 idle samples, transfer and independent next input");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="external_changes_ground",timeoutTicks=90)
    public static void dropped_changes_use_independent_form_and_no_old_player(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var online=ExternalEditorGameTests.onlineForTest(server,a);CreatorWorkbenchService.start(server,data.resolve("ground-changes-"+UUID.randomUUID()));
        var entities=new ArrayList<net.minecraft.world.entity.item.ItemEntity>();Runnable cleanup=()->{entities.forEach(net.minecraft.world.entity.Entity::discard);online.run();a.discard();CreatorWorkbenchService.start(server,data);};
        try{
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());var doc=itemDocument();var b=ExternalNativeStatusGameTests.board(doc);b.addProperty("ownerId","ground-change-test");
            var ground=JsonParser.parseString("""
                {"id":"ground-loop","ownerId":"ground-change-test","form":"ground","name":"地面变化","nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},
                {"id":"trigger","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"self","ref":"changeqa:charge"}]},
                {"id":"out","type":"effect","effect":"add","target":"self","ref":"changeqa:charge","value":1}],"edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"out","port":"next"}]}
                """);doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").add(ground);
            ExternalContentDelivery.give(a,doc,"item-loop");var stack=a.getMainHandItem();var ah=mod.getHolderBridge().ofPlayer(a);var san=VariableId.parse("changeqa:san");var x=VariableId.parse("changeqa:charge");ah.set(san,50);
            a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);var pos=h.absolutePos(new net.minecraft.core.BlockPos(1,2,1));
            var entity=new net.minecraft.world.entity.item.ItemEntity(level,pos.getX()+.5,pos.getY(),pos.getZ()+.5,stack);entity.setNoGravity(true);entity.setPickUpDelay(32767);entities.add(entity);check(level.addFreshEntity(entity),"actual dropped entity added");
            h.onEachTick(()->{if(!a.getMainHandItem().isEmpty())com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,a,a.getMainHandItem());});
            h.runAfterDelay(3,()->{check(mod.getHolderBridge().ofItemStack(stack).get(x)==0,"loading ground form is not a variable change");mod.getHolderBridge().ofItemStack(stack).add(x,1);});
            h.runAfterDelay(7,()->{check(mod.getHolderBridge().ofItemStack(stack).get(x)==2&&ah.get(san)==50,"ground self loop runs once and never executes held player effect");entity.discard();a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);});
            h.runAfterDelay(11,()->ah.add(san,-1));
            h.runAfterDelay(16,()->{try{check(ah.get(san)==48&&mod.getHolderBridge().ofItemStack(stack).get(x)==3,"returning to holder uses held flow and retains individual values");RealityMod.LOGGER.info("EXTERNAL_ITEM_CHANGE_GROUND_PASS real dropped-entity ticking, separate flow, no borrowed actor, causal self loop and held restoration");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_changes_item_expiry",timeoutTicks=100)
    public static void item_expiry_transaction_and_parallel_fan_in(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var online=ExternalEditorGameTests.onlineForTest(server,a);CreatorWorkbenchService.start(server,data.resolve("item-expiry-"+UUID.randomUUID()));
        var world=mod.getHolderBridge().ofLevel(level);var tally=VariableId.parse("itemchangeqa:tally");var old=world.getRaw(tally);
        Runnable cleanup=()->{ExternalRuleService.stop();if(old.isPresent())world.set(tally,old.getAsDouble());else world.removeExplicit(tally);online.run();a.discard();CreatorWorkbenchService.start(server,data);};
        try{
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"itemchangeqa:x","domain":"item","initial":0},{"id":"itemchangeqa:tally","domain":"world","initial":0}],"canvas":{"boards":[{"id":"expiry-item","name":"到期及汇合","values":{"itemchangeqa:x":0},"nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
                {"id":"t1","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"self","ref":"itemchangeqa:x"}]},
                {"id":"t2","type":"trigger","event":"change","watchMode":"selected","watches":[{"source":"self","ref":"itemchangeqa:x"}]},
                {"id":"out","type":"effect","effect":"add","target":"world","ref":"itemchangeqa:tally","value":1}],"edges":[
                {"from":"root","to":"t1","port":"next"},{"from":"root","to":"t2","port":"next"},{"from":"t1","to":"out","port":"next"},{"from":"t2","to":"out","port":"next"}]}]}}}}
                """).getAsJsonObject();
            ExternalContentDelivery.give(a,doc,"expiry-item");var stack=a.getMainHandItem();var holder=mod.getHolderBridge().ofItemStack(stack);var x=VariableId.parse("itemchangeqa:x");world.set(tally,0);
            h.onEachTick(()->com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.tick(level,a,stack));
            h.runAfterDelay(2,()->holder.set(x,1));
            h.runAfterDelay(5,()->{check(world.get(tally)==1,"two matching triggers share one output exactly once");holder.set(x,1);try(var ignored=VariableChangeJournal.batch()){holder.set(x,9);holder.set(x,1);}});
            h.runAfterDelay(8,()->{check(world.get(tally)==1,"same value and aborted transaction do not fire");holder.modifiers(List.of(new TemporaryModifier("itemchangeqa:bonus",x.toString(),10,holder.gameTime()+10)));});
            h.runAfterDelay(11,()->{check(world.get(tally)==2&&holder.get(x)==11,"modifier effective addition fires once");holder.modifiers(List.of(new TemporaryModifier("itemchangeqa:bonus",x.toString(),10,holder.gameTime()+10)));});
            h.runAfterDelay(14,()->check(world.get(tally)==2,"same modifier duration refresh does not fire"));
            h.runAfterDelay(25,()->{check(world.get(tally)==3&&holder.get(x)==1,"natural expiry fires once, without relying on a read");holder.removeExplicit(x);});
            h.runAfterDelay(29,()->{check(world.get(tally)==4&&!holder.has(x),"unbinding is exactly one change");a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);holder.set(x,20);});
            h.runAfterDelay(33,()->{check(world.get(tally)==4,"detached instance does not borrow previous player context");a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,stack);});
            h.runAfterDelay(36,()->holder.add(x,1));
            h.runAfterDelay(40,()->{try{check(world.get(tally)==5,"returning exact item receives new changes, not missed historical changes");RealityMod.LOGGER.info("EXTERNAL_ITEM_CHANGE_EXPIRY_PASS parallel fan-in, same value, rollback, refresh, natural expiry, removal and detached suppression");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    public static JsonObject document(String name,String source,String watch,String output,int amount){
        var d=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"changeqa:san","domain":"player","initial":50},{"id":"changeqa:x","domain":"player","initial":0},{"id":"changeqa:world","domain":"world","initial":50}],"canvas":{"boards":[{"id":"loop-a","name":"数值变化测试","enabled":false,"scope":"all","nodes":[
        {"id":"root","type":"object","kind":"player","props":{}},{"id":"trigger","type":"trigger","event":"change","watchMode":"selected","watches":[]},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"changeqa:x","value":1}],"edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"out","port":"next"}]}]}}}}
        """).getAsJsonObject();var board=ExternalNativeStatusGameTests.board(d);board.addProperty("id",name);board.addProperty("name",name);var w=new JsonObject();w.addProperty("source",source);w.addProperty("ref",watch);board.getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonArray("watches").add(w);var out=board.getAsJsonArray("nodes").get(2).getAsJsonObject();out.addProperty("ref",output);out.addProperty("value",amount);return d;
    }
    @GameTest(template="empty",batch="external_changes_loop",timeoutTicks=100)
    public static void changed_values_single_chain_next_input_and_player_isolation(GameTestHelper h)throws Exception {
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;var b=new ExternalEditorGameTests.Actor(h.getLevel());b.admin=true;
        var onlineA=ExternalEditorGameTests.onlineForTest(server,a);var onlineB=ExternalEditorGameTests.onlineForTest(server,b);ExternalRuleService.start(server,data.resolve("changes-"+UUID.randomUUID()));
        Runnable cleanup=()->{a.discard();b.discard();onlineB.run();onlineA.run();ExternalRuleService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            String ar=ExternalRuleService.publish(a,document("loop-a","actor","changeqa:san","changeqa:x",1),"loop-a").get("id").getAsString();
            String br=ExternalRuleService.publish(a,document("loop-b","actor","changeqa:x","changeqa:san",-1),"loop-b").get("id").getAsString();
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var san=VariableId.parse("changeqa:san");var x=VariableId.parse("changeqa:x");
            for(var holder:List.of(ah,bh)){holder.set(san,50);holder.set(x,0);}ExternalRuleService.setEnabled("external:"+ar,true);ExternalRuleService.setEnabled("external:"+br,true);ah.add(san,-1);
            h.runAfterDelay(3,()->{check(ah.get(san)==48&&ah.get(x)==1,"A→B→A stops after each rule once");check(bh.get(san)==50&&bh.get(x)==0,"other player is not affected");ah.set(san,30);ah.set(san,30);});
            h.runAfterDelay(6,()->{check(ah.get(san)==29&&ah.get(x)==2,"new input is a new chain; setting same value does not fire");bh.add(san,-1);});
            h.runAfterDelay(9,()->{check(bh.get(san)==48&&bh.get(x)==1,"B owns an independent chain");ah.add(san,-1);ah.add(san,-1);});
            h.runAfterDelay(13,()->check(ah.get(san)==25&&ah.get(x)==4,"two separate same-tick inputs remain two chains"));
            h.runAfterDelay(24,()->{try{check(ah.get(san)==25&&ah.get(x)==4,"idle ticks do not restart a suppressed loop");RealityMod.LOGGER.info("EXTERNAL_CHANGE_CHAIN_PASS real holder callbacks, circular outputs, same-value suppression, next operation and player isolation");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="external_changes_world",timeoutTicks=100)
    public static void world_modifiers_refresh_and_expiry_are_real_changes(GameTestHelper h)throws Exception {
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var a=new ExternalEditorGameTests.Actor(h.getLevel());a.admin=true;var b=new ExternalEditorGameTests.Actor(h.getLevel());b.admin=true;
        var onlineA=ExternalEditorGameTests.onlineForTest(server,a);var onlineB=ExternalEditorGameTests.onlineForTest(server,b);ExternalRuleService.start(server,data.resolve("changes-world-"+UUID.randomUUID()));var world=mod.getHolderBridge().ofLevel(server.overworld());var id=VariableId.parse("changeqa:world");var old=world.getRaw(id);var oldModifiers=world.modifiers();
        Runnable cleanup=()->{ExternalRuleService.stop();world.modifiers(List.of());if(old.isPresent())world.set(id,old.getAsDouble());else world.removeExplicit(id);world.modifiers(oldModifiers);a.discard();b.discard();onlineB.run();onlineA.run();ExternalRuleService.start(server,data);};
        try{
            for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());String rule=ExternalRuleService.publish(a,document("world-change","world",id.toString(),"changeqa:x",1),"world-change").get("id").getAsString();var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var x=VariableId.parse("changeqa:x");for(var p:List.of(ah,bh))p.set(x,0);world.set(id,50);ExternalRuleService.setEnabled("external:"+rule,true);world.modifiers(List.of(new TemporaryModifier("changeqa:bonus",id.toString(),10,world.gameTime()+12)));
            h.runAfterDelay(3,()->{check(ah.get(x)==1&&bh.get(x)==1,"world change fans out once per actual player");world.modifiers(List.of(new TemporaryModifier("changeqa:bonus",id.toString(),10,world.gameTime()+12)));});
            h.runAfterDelay(6,()->{check(ah.get(x)==1&&bh.get(x)==1,"unchanged effective value on refresh is not a new change");world.set(id,20);});
            h.runAfterDelay(9,()->check(ah.get(x)==2&&bh.get(x)==2&&world.get(id)==30,"base edit triggers via resulting effective value"));
            h.runAfterDelay(24,()->{try{check(ah.get(x)==3&&bh.get(x)==3&&world.get(id)==20,"actual expiry triggers exactly once per player");ExternalRuleService.setEnabled("external:"+rule,false);world.modifiers(List.of(new TemporaryModifier("changeqa:offline",id.toString(),10,world.gameTime()+3)));}catch(Exception e){throw new GameTestAssertException(e.toString());}});
            h.runAfterDelay(30,()->{try{ExternalRuleService.setEnabled("external:"+rule,true);}catch(Exception e){throw new GameTestAssertException(e.toString());}});
            h.runAfterDelay(34,()->{check(ah.get(x)==3&&bh.get(x)==3,"enabling never replays expiry that happened while disabled");world.add(id,1);});
            h.runAfterDelay(40,()->{try{check(ah.get(x)==4&&bh.get(x)==4,"new real changes work after reenable");RealityMod.LOGGER.info("EXTERNAL_CHANGE_EXPIRY_PASS actual world modifier addition, no-op refresh, base edit, natural expiry and no replay on reenable");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
