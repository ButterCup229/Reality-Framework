package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityEventGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalTimeWindowGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject window(){return JsonParser.parseString("""
        {"timer":{"enabled":true,"mode":"window","unit":"tick","ticks":20,"exit":"cancel","windowStart":22000,"windowEnd":2000}}
        """).getAsJsonObject();}
    private static JsonObject board(JsonObject doc){return ExternalEntityEventGameTests.board(doc);}
    private static JsonObject node(JsonObject doc,String id){return ExternalEntityEventGameTests.node(doc,id);}
    private static JsonObject document(String kind,String variable,String domain,String target,String event){
        var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"time-window","name":"时间要求测试","scope":"event","nodes":[
            {"id":"root","type":"object","props":{}},
            {"id":"trigger","type":"trigger"},
            {"id":"output","type":"effect","effect":"add","value":1}],
            "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"output","port":"next"}]}]}}}}
            """).getAsJsonObject();
        var definition=new JsonObject();definition.addProperty("id",variable);definition.addProperty("name",variable);definition.addProperty("domain",domain);definition.addProperty("initial",0);
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(definition);
        var root=node(doc,"root");root.addProperty("kind",kind);
        if(!kind.equals("world")){root.getAsJsonObject("props").addProperty("appearance",kind.equals("entity")?"minecraft:pig":"minecraft:stone");var values=new JsonObject();values.addProperty(variable,0);(kind.equals("block")?root:board(doc)).add("values",values);}
        var trigger=node(doc,"trigger");trigger.addProperty("event",event);trigger.add("mounts",window());
        if(Set.of("block","entity").contains(kind))trigger.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));
        var output=node(doc,"output");output.addProperty("target",target);output.addProperty("ref",variable);return doc;
    }
    private static final class Fixture implements AutoCloseable {
        final ServerLevel level;final RealityMod mod=RealityMod.getInstance();final Path original,isolated;
        final ExternalEditorGameTests.Actor a,b;final Runnable offline;final long originalTime;final List<BlockPos> blocks=new ArrayList<>();final List<Pig> pigs=new ArrayList<>();boolean closed;
        Fixture(GameTestHelper helper,String name)throws Exception {
            level=helper.getLevel();originalTime=level.getDayTime();original=mod.getPathProvider().resolveWorldPaths(level.getServer()).dataDir();isolated=original.resolve("time-window-"+name+"-"+UUID.randomUUID());
            a=new ExternalEditorGameTests.Actor(level);a.admin=true;b=new ExternalEditorGameTests.Actor(level);offline=ExternalEditorGameTests.onlineForTest(level.getServer(),a,b);
            CreatorWorkbenchService.start(level.getServer(),isolated);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
        }
        ItemStack give(JsonObject doc)throws Exception{ExternalContentDelivery.give(a,doc,"time-window");return a.getMainHandItem();}
        BlueprintBlockEntity block(GameTestHelper h,JsonObject doc)throws Exception{
            var stack=give(doc);var item=BlueprintItem.definition(stack,level).orElseThrow();var pos=h.absolutePos(new BlockPos(1,2,1));blocks.add(pos);
            level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"block created");
            block.initialize(item,item.placements().values().iterator().next(),stack);return block;
        }
        Pig entity(GameTestHelper h,JsonObject doc)throws Exception{
            give(doc);var definition=ExternalContentCompiler.compile(doc,"time-window").entity();var pig=new Pig(EntityType.PIG,level);pigs.add(pig);
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,definition.id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);level.addFreshEntity(pig);BlueprintEntityRuntime.initialize(pig);return pig;
        }
        void later(GameTestHelper h,int delay,Runnable action){h.runAfterDelay(delay,()->{try{action.run();}catch(Throwable error){close();throw error;}});}
        public void close(){if(closed)return;closed=true;for(var pig:pigs)pig.discard();for(var pos:blocks)level.removeBlock(pos,false);level.setDayTime(originalTime);offline.run();a.discard();b.discard();CreatorWorkbenchService.start(level.getServer(),original);}
    }
    @GameTest(template="empty",batch="external_time_window_item",timeoutTicks=50)
    public static void item_actual_inputs_repeat_same_tick_and_cross_midnight(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h,"item")){
            var id=VariableId.parse("timewindow:item");var stack=f.give(document("item",id.toString(),"item","self","use_air"));var holder=f.mod.getHolderBridge().ofItemStack(stack);holder.set(id,0);
            f.level.setDayTime(12000);BlueprintFunctionRuntime.event(f.level,f.a,stack,EventType.ON_USE_AIR,"time-window:outside");check(holder.get(id)==0,"outside input gives nothing");
            f.level.setDayTime(23000);BlueprintFunctionRuntime.event(f.level,f.a,stack,EventType.ON_USE_AIR,"time-window:first");BlueprintFunctionRuntime.event(f.level,f.a,stack,EventType.ON_USE_AIR,"time-window:second");check(holder.get(id)==2,"two actual tokens in the same tick both pass the window");
            BlueprintFunctionRuntime.event(f.level,f.a,stack,EventType.ON_USE_AIR,"time-window:second");check(holder.get(id)==2,"duplicate actual token still executes only once");
            f.level.setDayTime(25000);BlueprintFunctionRuntime.event(f.level,f.a,stack,EventType.ON_USE_AIR,"time-window:after-midnight");check(holder.get(id)==3,"window crosses midnight");
            f.level.setDayTime(26001);BlueprintFunctionRuntime.event(f.level,f.a,stack,EventType.ON_USE_AIR,"time-window:after-close");BlueprintFunctionRuntime.tick(f.level,f.a,stack);check(holder.get(id)==3,"window closes and idle tick cannot invent an action");
            RealityMod.LOGGER.info("EXTERNAL_TIME_WINDOW_ITEM_PASS actual source, same-tick tokens, duplicate protection, midnight and no synthetic action");h.succeed();
        }
    }
    @GameTest(template="empty",batch="external_time_window_global",timeoutTicks=50)
    public static void global_combinations_gate_each_input_and_keep_players_separate(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h,"global")){
            var id=VariableId.parse("timewindow:player");var doc=document("world",id.toString(),"player","actor","eat");var trigger=node(doc,"trigger");trigger.add("events",JsonParser.parseString("[\"eat\",\"attack\"]"));trigger.addProperty("eventMode","all");ExternalRuleService.publish(f.a,doc,"time-window");
            var a=f.mod.getHolderBridge().ofPlayer(f.a);var b=f.mod.getHolderBridge().ofPlayer(f.b);a.set(id,0);b.set(id,0);
            f.level.setDayTime(12000);ExternalRuleService.dispatch("eat",f.a,"minecraft:overworld");
            f.level.setDayTime(23000);ExternalRuleService.dispatch("attack",f.a,"minecraft:overworld");check(a.get(id)==0,"outside eat was not collected");
            ExternalRuleService.dispatch("eat",f.b,"minecraft:overworld");check(a.get(id)==0&&b.get(id)==0,"A attack and B eat do not pool");
            ExternalRuleService.dispatch("eat",f.a,"minecraft:overworld");ExternalRuleService.dispatch("attack",f.b,"minecraft:overworld");check(a.get(id)==1&&b.get(id)==1,"each player independently completes");
            ExternalRuleService.dispatch("eat",f.a,"minecraft:overworld");f.level.setDayTime(12000);ExternalRuleService.dispatch("attack",f.a,"minecraft:overworld");check(a.get(id)==1,"outside input does not complete or consume prior accepted input");
            f.level.setDayTime(25000);ExternalRuleService.dispatch("attack",f.a,"minecraft:overworld");check(a.get(id)==2,"earlier accepted eat completes when the next actual attack is inside");
            ExternalRuleService.dispatch("attack",f.a,"minecraft:overworld");ExternalRuleService.dispatch("eat",f.a,"minecraft:overworld");check(a.get(id)==3&&b.get(id)==1,"multiple rounds do not consume a daily allowance");
            RealityMod.LOGGER.info("EXTERNAL_TIME_WINDOW_GLOBAL_PASS input gate, outside pause, A/B isolation, unordered steps and repeated rounds");h.succeed();
        }
    }
    @GameTest(template="empty",batch="external_time_window_block",timeoutTicks=50)
    public static void block_interaction_uses_current_clock_without_a_scheduler(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h,"block")){
            var id=VariableId.parse("timewindow:block");var block=f.block(h,document("block",id.toString(),"block","self","interact"));
            f.level.setDayTime(12000);BlueprintBlockRuntime.interact(block,f.a);check(block.get(id)==0,"block interaction outside window skipped");
            f.level.setDayTime(23000);BlueprintBlockRuntime.interact(block,f.a);check(block.get(id)==1,"block actual interaction inside accepted");
            f.level.setDayTime(25000);BlueprintBlockRuntime.interact(block,f.b);check(block.get(id)==2,"another actual user remains eligible after midnight");
            BlueprintBlockRuntime.tick(block);check(block.get(id)==2,"window alone never schedules output");h.succeed();
        }
    }
    @GameTest(template="empty",batch="external_time_window_entity",timeoutTicks=50)
    public static void entity_action_entry_uses_current_clock(GameTestHelper h)throws Exception{
        try(var f=new Fixture(h,"entity")){
            var id=VariableId.parse("timewindow:entity");var pig=f.entity(h,document("entity",id.toString(),"entity","self","interact"));var holder=f.mod.getHolderBridge().ofEntity(pig);
            f.level.setDayTime(12000);BlueprintEntityEvents.fire(pig,EventType.ON_INTERACT,f.a,null);check(holder.get(id)==0,"entity interaction outside skipped");
            f.level.setDayTime(23000);BlueprintEntityEvents.fire(pig,EventType.ON_INTERACT,f.a,null);BlueprintEntityEvents.fire(pig,EventType.ON_INTERACT,f.b,null);check(holder.get(id)==2,"two genuine entity action entries pass without a window counter");
            f.level.setDayTime(26001);BlueprintEntityEvents.fire(pig,EventType.ON_INTERACT,f.a,null);check(holder.get(id)==2,"entity gate closes");h.succeed();
        }
    }
    @GameTest(template="empty",batch="external_time_window_spatial",timeoutTicks=65)
    public static void outside_window_crossing_is_observed_but_not_replayed(GameTestHelper h)throws Exception{
        var f=new Fixture(h,"spatial");
        try{
            var id=VariableId.parse("timewindow:spatial");var doc=document("block",id.toString(),"block","self","enter_range");var trigger=node(doc,"trigger");
            trigger.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":20}}"));
            trigger.getAsJsonObject("mounts").add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"enter\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":4}}"));
            var block=f.block(h,doc);var pos=block.getBlockPos();f.a.setPos(pos.getX()+12,pos.getY(),pos.getZ());f.b.setPos(pos.getX()+13,pos.getY(),pos.getZ());f.level.setDayTime(12000);BlueprintBlockRuntime.tick(block);
            f.later(h,3,()->f.a.setPos(pos.getX()+1,pos.getY(),pos.getZ()));
            f.later(h,6,()->{check(block.get(id)==0,"crossing outside window emits nothing");f.level.setDayTime(23000);});
            f.later(h,9,()->{check(block.get(id)==0,"opening window while already inside cannot replay old crossing");f.a.setPos(pos.getX()+12,pos.getY(),pos.getZ());});
            f.later(h,12,()->f.a.setPos(pos.getX()+1,pos.getY(),pos.getZ()));
            f.later(h,16,()->{try{check(block.get(id)==1,"a new actual crossing inside the window executes once");BlueprintBlockRuntime.tick(block);BlueprintBlockRuntime.tick(block);check(block.get(id)==1,"same-tick observations remain pure");RealityMod.LOGGER.info("EXTERNAL_TIME_WINDOW_SPATIAL_PASS outside baseline, no catch-up, next real crossing and dedup");h.succeed();}finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
    private ExternalTimeWindowGameTests(){}
}
