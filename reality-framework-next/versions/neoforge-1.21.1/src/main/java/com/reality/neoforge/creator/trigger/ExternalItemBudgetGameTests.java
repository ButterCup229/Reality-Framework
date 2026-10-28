package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.common.creator.trigger.CanvasTimeBudgetStore;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import java.nio.file.*;

/** One focused real-server path, independent of the old box-content regression. */
@GameTestHolder("reality_item_budget_qa") @PrefixGameTestTemplate(false)
public final class ExternalItemBudgetGameTests {
    private static String view(ItemStack stack,ExternalEditorGameTests.Actor viewer,com.reality.core.creator.content.ItemBlueprint.Form form){
        var item=BlueprintItem.definition(stack,viewer.level()).orElseThrow();
        return BlueprintItemBudgetViews.project(stack,viewer,form).orElseThrow().resolve(ItemDefinitionProjection.create(item)).appearance();
    }
    @GameTest(template="empty",batch="item_budget_views",timeoutTicks=55)
    public static void personal_views_follow_credit_without_revealing_or_writing_clocks(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("item-budget-views-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var done=new boolean[1];var drop=new ItemEntity[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;if(drop[0]!=null)drop[0].discard();BlueprintItemBudgetViews.logout(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(a));BlueprintItemBudgetViews.logout(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(b));leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,isolated);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=document("player");var boards=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");var board=boards.get(0).getAsJsonObject();board.addProperty("ownerId","views");board.addProperty("form","held");
            board.getAsJsonArray("nodes").add(JsonParser.parseString("""
              {"id":"view","type":"check","mode":"all","priority":10,"conditions":[{"source":"observer","ref":"timer:itembudgetqa:charge","op":">=","right":"number","value":1}]}
              """));
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"charged\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:apple\"}}"));
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"chargedUse\",\"type\":\"function\",\"parentId\":\"charged\",\"ability\":\"use_air\",\"enabled\":true,\"params\":{}}"));
            board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"chargedAttack\",\"type\":\"function\",\"parentId\":\"charged\",\"ability\":\"attack\",\"enabled\":true,\"params\":{\"damage\":17}}"));
            var edges=board.getAsJsonArray("edges");for(var edge:edges)if(edge.getAsJsonObject().get("to").getAsString().equals("t"))edge.getAsJsonObject().addProperty("from","charged");
            for(String wire:List.of("{\"from\":\"root\",\"to\":\"view\",\"port\":\"next\"}","{\"from\":\"view\",\"to\":\"charged\",\"port\":\"yes\"}","{\"from\":\"charged\",\"to\":\"chargedUse\",\"port\":\"next\",\"mount\":true}","{\"from\":\"charged\",\"to\":\"chargedAttack\",\"port\":\"next\",\"mount\":true}"))edges.add(JsonParser.parseString(wire));
            boards.add(JsonParser.parseString("""
              {"id":"ground-view","ownerId":"views","form":"ground","name":"地面储量外观","nodes":[
              {"id":"base","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
              {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"observer","ref":"timer:itembudgetqa:charge","op":">=","right":"number","value":1}]},
              {"id":"charged","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}}],
              "edges":[{"from":"base","to":"check","port":"next"},{"from":"check","to":"charged","port":"yes"}]}
              """));
            ExternalContentDelivery.give(a,doc,"item-budget-player");var stack=a.getMainHandItem();var item=BlueprintItem.definition(stack,level).orElseThrow();
            var bridge=mod.getHolderBridge();for(var p:List.of(a,b))bridge.ofPlayer(p).set(VariableId.parse("itembudgetqa:score"),0);bridge.ofLevel(level).set(VariableId.parse("itembudgetqa:world"),0);
            BlueprintFunctionRuntime.tick(level,a,stack);var untouched=budgetFiles(isolated);var sourceCopy=stack.copy();
            var fresh=BlueprintItem.create(item);check(!BlueprintItemBudgetViews.project(fresh,a,com.reality.core.creator.content.ItemBlueprint.Form.HELD).orElseThrow().ready(),"pure projection does not start unobserved clock");
            check(view(stack,a,com.reality.core.creator.content.ItemBlueprint.Form.HELD).equals("minecraft:stick"),"initial uncharged view");check(untouched.equals(budgetFiles(isolated))&&ItemStack.isSameItemSameComponents(sourceCopy,stack),"view reads change neither components nor private storage");
            h.runAfterDelay(12,()->{try{
                check(view(stack,a,com.reality.core.creator.content.ItemBlueprint.Form.HELD).equals("minecraft:apple"),"refill selects charged form without an action");
                check(item.resolve(new BlueprintContext(stack,level,a)).capabilities().attackDamage()==17d,"actual gameplay capabilities share timer selection");
                stack.use(level,a,InteractionHand.MAIN_HAND);
                check(view(stack,a,com.reality.core.creator.content.ItemBlueprint.Form.HELD).equals("minecraft:stick")&&view(stack,b,com.reality.core.creator.content.ItemBlueprint.Form.HELD).equals("minecraft:apple"),"same original has private A and B views");
                check(item.resolve(new BlueprintContext(stack,level,a)).capabilities().attackDamage()==null,"spent form loses its attack mount");
                var publicJson=com.reality.common.creator.schema.CreatorJson.JSON.toJson(ItemDefinitionProjection.create(item));check(!publicJson.contains("itembudgetqa:charge")&&!publicJson.contains("pause_ready"),"public projection contains no private credit inputs");
                var after=budgetFiles(isolated);BlueprintItemBudgetViews.refresh(a);long sent=BlueprintItemBudgetViews.sentUpdates();for(int i=0;i<12;i++)BlueprintItemBudgetViews.refresh(a);check(sent==BlueprintItemBudgetViews.sentUpdates(),"unchanged selected views produce no duplicate packets");check(after.equals(budgetFiles(isolated)),"continuous projection writes no clocks");
                a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);drop[0]=new ItemEntity(level,a.getX(),a.getY()+2,a.getZ(),stack);drop[0].setNoGravity(true);drop[0].setPickUpDelay(32767);check(level.addFreshEntity(drop[0]),"physical item dropped");
                check(view(drop[0].getItem(),a,com.reality.core.creator.content.ItemBlueprint.Form.GROUND).equals("minecraft:dirt")&&view(drop[0].getItem(),b,com.reality.core.creator.content.ItemBlueprint.Form.GROUND).equals("minecraft:diamond"),"ground selects from same original personal clocks");
                BlueprintItemTimeBudgets.start(server,isolated);check(view(stack,a,com.reality.core.creator.content.ItemBlueprint.Form.GROUND).equals("minecraft:dirt"),"reload pure read restores debit rather than initial credit");check(after.equals(budgetFiles(isolated)),"reload view itself does not rewrite private records");
            }catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(25,()->{try{
                check(view(drop[0].getItem(),a,com.reality.core.creator.content.ItemBlueprint.Form.GROUND).equals("minecraft:diamond"),"ground refill changes appearance only");
                drop[0].discard();drop[0]=null;b.setItemInHand(InteractionHand.MAIN_HAND,stack);check(view(stack,b,com.reality.core.creator.content.ItemBlueprint.Form.HELD).equals("minecraft:apple"),"pickup uses held graph and current viewer");
                stack.use(level,b,InteractionHand.MAIN_HAND);check(view(stack,b,com.reality.core.creator.content.ItemBlueprint.Form.HELD).equals("minecraft:stick"),"new holder spends only own credit");
                RealityMod.LOGGER.info("ITEM_BUDGET_VIEWS_NATIVE_PASS pure reads, no disk/component mutation, capabilities, observer isolation, ground/transfer/reload, delta suppression");h.succeed();
            }catch(Throwable error){throw new GameTestAssertException(error.toString());}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    private static void check(boolean value,String why){if(!value)throw new GameTestAssertException(why);}
    private static Map<String,String> budgetFiles(Path data)throws java.io.IOException{
        var files=new ArrayList<Path>();files.add(data.resolve("creator-item-budgets.json"));
        try(var rows=Files.list(data.resolve("creator-item-budget-records"))){files.addAll(rows.toList());}
        var result=new TreeMap<String,String>();
        for(var file:files)result.put(data.relativize(file).toString(),Files.getLastModifiedTime(file)+":"+Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
        return result;
    }
    static JsonObject document(String scope){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"itembudgetqa:score","name":"次数","domain":"player","initial":0},{"id":"itembudgetqa:world","name":"世界","domain":"world","initial":0},{"id":"itembudgetqa:self","name":"原件","domain":"item","initial":0}],"canvas":{"boards":[{"id":"item-budget-SCOPE","name":"物品储量 SCOPE","values":{"itembudgetqa:self":0},"nodes":[
      {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
      {"id":"use","type":"function","parentId":"root","ability":"use_air","enabled":true,"params":{}},
      {"id":"t","type":"trigger","event":"use_air","mounts":{"budget":{"enabled":true,"id":"itembudgetqa:charge","name":"储量","value":{"mode":"pause_ready","scope":"SCOPE","unit":"tick","interval":10,"increment":1,"threshold":1,"capacity":2,"cost":1,"initial":0}}}},
      {"id":"actor","type":"effect","effect":"add","target":"actor","ref":"itembudgetqa:score","value":1},
      {"id":"self","type":"effect","effect":"add","target":"self","ref":"itembudgetqa:self","value":1},
      {"id":"world","type":"effect","effect":"add","target":"world","ref":"itembudgetqa:world","value":1}],
      "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"root","to":"t","port":"next"},{"from":"t","to":"actor","port":"next"},{"from":"t","to":"self","port":"next"},{"from":"t","to":"world","port":"next"}]}]}}}}
      """.replace("SCOPE",scope)).getAsJsonObject();}
    @GameTest(template="empty",batch="item_budget_combination",timeoutTicks=65)
    public static void real_damage_and_use_keep_player_steps_private_across_transfer_and_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("item-budget-combination-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var leave=ExternalEditorGameTests.onlineForTest(server,a,b);
        var victim=net.minecraft.world.entity.EntityType.COW.create(level);check(victim!=null,"damage target exists");victim.setNoAi(true);victim.setPos(a.getX(),a.getY(),a.getZ()+2);level.addFreshEntity(victim);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;victim.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,isolated);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=document("shared");var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.get("id").getAsString().equals("t")){n.add("events",JsonParser.parseString("[\"use_air\",\"attack\"]"));n.addProperty("eventMode","all");}}
            ExternalContentDelivery.give(a,doc,"item-budget-shared");var stack=a.getMainHandItem();var bridge=mod.getHolderBridge();var score=VariableId.parse("itembudgetqa:score");var world=bridge.ofLevel(level);var w=VariableId.parse("itembudgetqa:world");world.set(w,0);bridge.ofPlayer(a).set(score,0);bridge.ofPlayer(b).set(score,0);
            BlueprintFunctionRuntime.tick(level,a,stack);stack.use(level,a,InteractionHand.MAIN_HAND);
            h.runAfterDelay(12,()->{try{
                stack.use(level,a,InteractionHand.MAIN_HAND);check(world.get(w)==0,"A has only own use step");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,stack);
                victim.invulnerableTime=0;check(victim.hurt(level.damageSources().playerAttack(b),1),"real B damage registered");check(world.get(w)==0,"B damage never completes A use");
                BlueprintItemTimeBudgets.start(server,isolated);var ledger=new CanvasTimeBudgetStore(isolated,CanvasTimeBudgetStore.Kind.ITEM);check(ledger.catalog().entries().getFirst().progress().size()==2,"both players retain separate private steps");
                check(!stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).getUnsafe().contains("reality:canvas_combinations"),"private budget steps are not duplicated in item components");
            }catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(14,()->{try{
                b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);a.setItemInHand(InteractionHand.MAIN_HAND,stack);victim.invulnerableTime=0;check(victim.hurt(level.damageSources().playerAttack(a),1),"real A damage registered");
                check(world.get(w)==1&&bridge.ofPlayer(a).get(score)==1&&bridge.ofPlayer(b).get(score)==0,"A completes own restored steps and spends shared credit once");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(28,()->{try{
                check(world.get(w)==1,"refill never completes B without new real action");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,stack);stack.use(level,b,InteractionHand.MAIN_HAND);
                check(world.get(w)==2&&bridge.ofPlayer(a).get(score)==1&&bridge.ofPlayer(b).get(score)==1,"B new use completes only B stored damage");
                check(new CanvasTimeBudgetStore(isolated,CanvasTimeBudgetStore.Kind.ITEM).catalog().entries().getFirst().pending().isEmpty(),"no waiting-click task generated");
                RealityMod.LOGGER.info("ITEM_TIME_BUDGET_COMBINATION_NATIVE_PASS real use/damage, player-separated ALL, shared debit, transfer, private progress, reload and no refill replay");h.succeed();
            }catch(Exception error){throw new GameTestAssertException(error.toString());}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="item_budget",timeoutTicks=90)
    public static void actual_right_click_transfer_ground_reload_and_source_destruction(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=data.resolve("item-budget-"+UUID.randomUUID());var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;
        var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var done=new boolean[1];var ground=new ItemEntity[1];var shared=new ItemStack[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;if(ground[0]!=null)ground[0].discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,isolated);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            ExternalContentDelivery.give(a,document("player"),"item-budget-player");var personal=a.getMainHandItem();
            ExternalContentDelivery.give(b,document("shared"),"item-budget-shared");shared[0]=b.getMainHandItem();b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var score=VariableId.parse("itembudgetqa:score");var worldKey=VariableId.parse("itembudgetqa:world");var own=VariableId.parse("itembudgetqa:self");var bridge=mod.getHolderBridge();
            bridge.ofPlayer(a).set(score,0);bridge.ofPlayer(b).set(score,0);var world=bridge.ofLevel(level);world.set(worldKey,0);
            BlueprintFunctionRuntime.tick(level,a,personal);BlueprintFunctionRuntime.tick(level,b,shared[0]);
            personal.use(level,a,InteractionHand.MAIN_HAND);check(world.get(worldKey)==0,"early real right click is ignored");
            var initialFiles=budgetFiles(isolated);
            h.runAfterDelay(12,()->{try{
                check(world.get(worldKey)==0,"replenishment never replays early click");check(initialFiles.equals(budgetFiles(isolated)),"idle credit changes neither manifest nor per-item file bytes or modification times");
                personal.use(level,a,InteractionHand.MAIN_HAND);check(bridge.ofPlayer(a).get(score)==1&&world.get(worldKey)==1&&bridge.ofItemStack(personal).get(own)==1,"actual funded action applies player/world/original item together");
                a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,personal);personal.use(level,b,InteractionHand.MAIN_HAND);
                check(bridge.ofPlayer(b).get(score)==1&&world.get(worldKey)==2&&bridge.ofItemStack(personal).get(own)==2,"same physical item has independent personal credit for B");
                var wire=personal.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).toString();check(!wire.contains("itembudgetqa:charge")&&!wire.contains("pause_ready"),"balance and personal ledger never enter item component wire data");
                BlueprintItemTimeBudgets.start(server,isolated);BlueprintFunctionRuntime.tick(level,b,personal);
            }catch(Throwable error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(14,()->{try{
                personal.use(level,b,InteractionHand.MAIN_HAND);check(world.get(worldKey)==2,"reload does not reset spent credit");
                b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ground[0]=new ItemEntity(level,a.getX(),a.getY()+2,a.getZ(),personal);ground[0].setNoGravity(true);ground[0].setPickUpDelay(32767);check(level.addFreshEntity(ground[0]),"real ground source exists");
                a.setItemInHand(InteractionHand.MAIN_HAND,shared[0]);shared[0].use(level,a,InteractionHand.MAIN_HAND);check(world.get(worldKey)==3,"funded shared item used once");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,shared[0]);shared[0].use(level,b,InteractionHand.MAIN_HAND);check(world.get(worldKey)==3,"B cannot reset the same shared item by receiving it");
                b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(30,()->{try{
                check(world.get(worldKey)==3,"ground refill and unowned item do not cause effects");var returned=ground[0].getItem();ground[0].discard();ground[0]=null;a.setItemInHand(InteractionHand.MAIN_HAND,returned);returned.use(level,a,InteractionHand.MAIN_HAND);check(world.get(worldKey)==4&&bridge.ofPlayer(a).get(score)==3,"new real action after return uses current holder and retained original credit");
                a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ground[0]=new ItemEntity(level,a.getX(),a.getY()+2,a.getZ(),returned);check(level.addFreshEntity(ground[0]),"source prepared for destruction");ground[0].hurt(level.damageSources().lava(),100);check(ground[0].isRemoved(),"physical item really destroyed");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(46,()->{try{
                check(world.get(worldKey)==4,"destroyed source and elapsed time never manufacture another trigger");var store=new CanvasTimeBudgetStore(isolated,CanvasTimeBudgetStore.Kind.ITEM);check(store.catalog().entries().size()==2,"separate private records for two original items");check(store.catalog().entries().stream().allMatch(s->s.pending().isEmpty()&&s.progress().isEmpty()),"no hidden click queue or progress remains");
                RealityMod.LOGGER.info("ITEM_TIME_BUDGET_NATIVE_PASS real use, personal/shared, transfer, idle no writes, private storage, reload, ground and destruction without background triggers");h.succeed();
            }catch(Exception error){throw new GameTestAssertException(error.toString());}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
