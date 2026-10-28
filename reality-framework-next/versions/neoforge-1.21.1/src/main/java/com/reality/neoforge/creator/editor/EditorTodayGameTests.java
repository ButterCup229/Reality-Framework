package com.reality.neoforge.creator.editor;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Disposable server, serial batches. No actual play-client files are touched. */
@GameTestHolder("reality_editor_today") @PrefixGameTestTemplate(false)
public final class EditorTodayGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="today_5",timeoutTicks=100)
    public static void published_variable_bounds(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a);manager.getPlayerStateService().getOrCreate(a.getUUID());
        try{
            var domains=List.of(com.reality.core.variable.VariableDomain.PLAYER,com.reality.core.variable.VariableDomain.WORLD,com.reality.core.variable.VariableDomain.ITEM);
            var stack=new ItemStack(Items.DIAMOND_SWORD);
            var holders=List.of(mod.getHolderBridge().ofPlayer(a),mod.getHolderBridge().ofLevel(level),mod.getHolderBridge().ofItemStack(stack));
            for(int i=0;i<domains.size();i++){
                var domain=domains.get(i);var id=VariableId.parse("today:bounds_"+domain.name().toLowerCase(Locale.ROOT));
                manager.publishDefinitions(List.of(new com.reality.core.variable.VariableDefinition(id,"Bounds",com.reality.core.variable.VariableType.FLOAT,-5,5,0,"",domain,true,true)));
                var holder=holders.get(i);check(!holder.has(id),"publishing never grants a binding: "+domain);
                check(holder.set(id,100)==5,"set upper clamp: "+domain);check(holder.add(id,-100)==-5,"add lower clamp: "+domain);
                manager.publishDefinitions(List.of(new com.reality.core.variable.VariableDefinition(id,"Bounds",com.reality.core.variable.VariableType.FLOAT,-2,2,0,"",domain,true,true)));
                check(holder.set(id,100)==2&&holder.add(id,-100)==-2,"writes use updated definition: "+domain);
                manager.publishDefinitions(List.of(new com.reality.core.variable.VariableDefinition(id,"Bounds",com.reality.core.variable.VariableType.FLOAT,0,0,0,"",domain,false,false)));
                check(holder.set(id,1234567.25)==1234567.25&&holder.add(id,.25)==1234567.5,"disabled bounds do not impose a hardcoded limit: "+domain);
                holder.removeExplicit(id);
            }
            RealityMod.LOGGER.info("TODAY_BOUNDS_PASS published player/world/item set/add, updated bounds, unbounded values, no automatic grant");h.succeed();
        }finally{offline.run();a.discard();}
    }
    @GameTest(template="empty",batch="today_1",timeoutTicks=100)
    public static void crafted_food(GameTestHelper h)throws Exception{ExternalEditorGameTests.external_eating_applies_outputs_once(h);}
    @GameTest(template="empty",batch="today_2",timeoutTicks=100)
    public static void item_direct_eating(GameTestHelper h)throws Exception{ExternalEditorGameTests.direct_triggers_follow_selected_object_and_real_food_completion(h);}
    @GameTest(template="empty",batch="today_3",timeoutTicks=120)
    public static void real_vanilla_eat_with_behavior_branch(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("editor-today-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);a.getFoodData().setFoodLevel(10);var offline=ExternalEditorGameTests.onlineForTest(server,a);
        CreatorWorkbenchService.start(server,isolated);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        Runnable cleanup=()->{offline.run();CreatorWorkbenchService.start(server,data);a.discard();};
        try{
            var d=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[{"id":"today:meal","domain":"player","initial":0,"maxEnabled":true,"max":1}],"canvas":{"boards":[{"id":"eating","name":"实际吃完","kind":"player","enabled":true,"nodes":[
              {"id":"root","type":"object","kind":"player","props":{}},{"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"break_block","behaviorDecision":"deny"},
              {"id":"eat","type":"trigger","event":"eat"},{"id":"out","type":"effect","effect":"add","target":"actor","ref":"today:meal","value":1}],
              "edges":[{"from":"root","to":"deny","port":"next"},{"from":"root","to":"eat","port":"next"},{"from":"eat","to":"out","port":"next"}]}]}}}}
              """).getAsJsonObject();
            var published=ExternalRuleService.publish(a,d,"eating");var id=published.get("id").getAsString();var v=VariableId.parse("today:meal");mod.getHolderBridge().ofPlayer(a).set(v,0);
            check(ExternalRuleService.rows().size()==1,"one authored rule, not duplicate controls");CreatorWorkbenchService.start(server,isolated);
            check(ExternalRuleService.rows().size()==1,"all branches survived reload");a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.APPLE));
            check(Items.APPLE.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"vanilla food begins");h.onEachTick(()->{if(a.isUsingItem())a.stepUse();});
            h.runAfterDelay(40,()->{try{check(a.getMainHandItem().isEmpty(),"last vanilla apple actually consumed");check(mod.getHolderBridge().ofPlayer(a).get(v)==1,"player root receives real food completion once");ExternalRuleService.setEnabled("external:"+id,false);check(!ExternalRuleService.rows().get(0).getAsJsonObject().get("enabled").getAsBoolean(),"disable whole graph");h.succeed();RealityMod.LOGGER.info("TODAY_VANILLA_EAT_PASS real completion, mixed publish/reload, unified switch");}catch(Exception e){throw new RuntimeException(e);}finally{cleanup.run();}});
        }catch(Throwable e){cleanup.run();throw e;}
    }
    @GameTest(template="empty",batch="today_4",timeoutTicks=100)
    public static void books_and_clicks(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a);CreatorWorkbenchService.start(server,data.resolve("today-clicks-"+UUID.randomUUID()));mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
        try{
            a.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(2,12,2)));a.setXRot(-90);
            var d=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[{"id":"today:click","domain":"item","initial":0}],"canvas":{"boards":[{"id":"clicks","name":"输入测试","values":{"today:click":0},"nodes":[
              {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:paper"}},
              {"id":"name","type":"function","ability":"name","parentId":"root","enabled":true,"params":{"displayName":"手册","description":"第一行\\n第二行"}},
              {"id":"book","type":"function","ability":"book","parentId":"root","enabled":true,"params":{"editable":true},"pages":["创作者正文"]},
              {"id":"shift","type":"function","ability":"sneak_use","parentId":"root","enabled":true,"params":{}},
              {"id":"left","type":"function","ability":"attack_air","parentId":"root","enabled":true,"params":{}},
              {"id":"shiftleft","type":"function","ability":"sneak_attack_air","parentId":"root","enabled":true,"params":{}},
              {"id":"one","type":"effect","effect":"add","target":"self","ref":"today:click","value":1},
              {"id":"ten","type":"effect","effect":"add","target":"self","ref":"today:click","value":10},
              {"id":"hundred","type":"effect","effect":"add","target":"self","ref":"today:click","value":100}],
              "edges":[{"from":"root","to":"name","port":"next","mount":true},{"from":"root","to":"book","port":"next","mount":true},{"from":"root","to":"shift","port":"next","mount":true},{"from":"root","to":"left","port":"next","mount":true},{"from":"root","to":"shiftleft","port":"next","mount":true},{"from":"shift","to":"one","port":"next"},{"from":"left","to":"ten","port":"next"},{"from":"shiftleft","to":"hundred","port":"next"}]}]}}}}
              """).getAsJsonObject();
            var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ordinary\",\"type\":\"trigger\",\"event\":\"interact\"}"));b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"ordinary-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"today:click\",\"value\":1000}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"ordinary\",\"port\":\"next\"}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"ordinary\",\"to\":\"ordinary-out\",\"port\":\"next\"}"));ExternalContentDelivery.give(a,d,"clicks");var stack=a.getMainHandItem();var v=VariableId.parse("today:click");
            check(stack.getCount()==1&&stack.getMaxStackSize()==1,"editable book is individual");
            var resolved=BlueprintItem.definition(stack,level).orElseThrow().resolve(new BlueprintContext(stack,level,a));check(resolved.name().equals("手册"),"game title from name card");
            check(stack.getItem().use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"ordinary right click opens book");
            var f=BlueprintBooks.class.getDeclaredField("SESSIONS");f.setAccessible(true);Object session=((Map<?,?>)f.get(null)).get(a);check(session!=null,"server issued edit session");var method=session.getClass().getDeclaredMethod("token");method.setAccessible(true);UUID token=(UUID)method.invoke(session);
            check(BlueprintBooks.save(a,token,List.of("玩家修改")),"original book save acknowledged");check(!BlueprintBooks.save(a,token,List.of("重放")),"stale token cannot replay");
            check(BlueprintItem.definition(stack,level).orElseThrow().resolve(new BlueprintContext(stack,level,a)).capabilities().book().pages().equals(List.of("创作者正文")),"player edit never overwrites template");
            a.setShiftKeyDown(true);stack.getItem().use(level,a,InteractionHand.MAIN_HAND);check(mod.getHolderBridge().ofItemStack(stack).get(v)==1,"shift right click only its own output");
            a.setShiftKeyDown(false);check(BlueprintClickActions.airAttack(a,false),"normal air attack accepted");check(mod.getHolderBridge().ofItemStack(stack).get(v)==11,"normal air attack output");check(!BlueprintClickActions.airAttack(a,true),"forged shift rejected");
            h.runAfterDelay(3,()->{try{a.setShiftKeyDown(true);var pos=h.absolutePos(new net.minecraft.core.BlockPos(1,11,1));level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false);check(a.gameMode.useItemOn(a,level,stack,InteractionHand.MAIN_HAND,hit).consumesAction(),"real Shift use on block accepted");check(mod.getHolderBridge().ofItemStack(stack).get(v)==12,"Shift block use does not also execute ordinary interaction");level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());check(BlueprintClickActions.airAttack(a,true),"shift air attack accepted");check(mod.getHolderBridge().ofItemStack(stack).get(v)==112,"shift branch does not duplicate normal branch");h.succeed();RealityMod.LOGGER.info("TODAY_BOOK_CLICK_PASS private edit, template intact, separate shift/normal events");}finally{offline.run();CreatorWorkbenchService.start(server,data);a.discard();}});
        }catch(Throwable e){offline.run();CreatorWorkbenchService.start(server,data);a.discard();throw e;}
    }
}
