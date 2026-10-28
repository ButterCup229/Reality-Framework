package com.reality.neoforge.creator.trigger;
import com.reality.neoforge.creator.rule.ExternalRuleBudgetGameTests;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityEventGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.player.PlayerBudgetDisplays;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality_budget_display_qa") @PrefixGameTestTemplate(false)
public final class BudgetDisplayGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject binding(JsonObject doc){return board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.has("mounts")&&n.getAsJsonObject("mounts").has("budget")).findFirst().orElseThrow().getAsJsonObject("mounts").getAsJsonObject("budget");}
    private static List<CanvasBudgetDisplay> rows(ExternalEditorGameTests.Actor p,String kind){return PlayerBudgetDisplays.snapshot(p).entries().stream().filter(r->r.key().kind().equals(kind)).toList();}
    private static Map<String,String> files(Path root)throws Exception{
        var result=new TreeMap<String,String>();try(var paths=Files.walk(root)){for(var p:paths.filter(Files::isRegularFile).toList())result.put(root.relativize(p).toString(),Files.getLastModifiedTime(p)+":"+Base64.getEncoder().encodeToString(Files.readAllBytes(p)));}return result;
    }
    @GameTest(template="empty",batch="budget_displays_hands_rules",timeoutTicks=45)
    public static void personal_displays_require_author_opt_in_and_follow_real_holders(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var test=data.resolve("budget-display-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a,b);long day=level.getDayTime();var done=new boolean[1];
        Runnable close=()->{if(done[0])return;done[0]=true;PlayerBudgetDisplays.subscribe(a,false);PlayerBudgetDisplays.subscribe(b,false);offline.run();a.discard();b.discard();level.setDayTime(day);CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,test);level.setDayTime(0);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var ruleDoc=ExternalRuleBudgetGameTests.document("player");binding(ruleDoc).addProperty("display",true);String rule=ExternalRuleService.publish(a,ruleDoc,"player-budget").get("id").getAsString();
            ExternalRuleService.publish(a,ExternalRuleBudgetGameTests.document("shared"),"shared-budget");
            check(rows(a,"rule").size()==1,"private-by-default rule does not disclose its shared clock");
            var itemDoc=ExternalItemBudgetGameTests.document("player");binding(itemDoc).addProperty("display",true);
            ExternalContentDelivery.give(a,itemDoc,"item-budget-player");var original=a.getMainHandItem();BlueprintFunctionRuntime.tick(level,a,original);
            var def=BlueprintItem.definition(original,level).orElseThrow();var before=files(test);
            check(BlueprintItemTimeBudgets.displays(BlueprintItem.create(def),a,"主手").isEmpty(),"reading a fresh stack does not activate a clock");
            check(before.equals(files(test)),"pure HUD path performs no initialization write");
            check(rows(a,"item").size()==1&&rows(b,"item").isEmpty(),"other player's held object is not a public HUD source");
            var bridge=mod.getHolderBridge();for(var p:List.of(a,b))bridge.ofPlayer(p).set(VariableId.parse("itembudgetqa:score"),0);bridge.ofLevel(level).set(VariableId.parse("itembudgetqa:world"),0);bridge.ofLevel(level).set(VariableId.parse("budgetqa:player_result"),0);
            h.runAfterDelay(12,()->{try{
                original.use(level,a,InteractionHand.MAIN_HAND);ExternalRuleService.dispatch("interact",a,"minecraft:overworld");ExternalRuleService.dispatch("attack",a,"minecraft:overworld");
                check(rows(a,"item").getFirst().balance()==0,"real action debits displayed item credit");
                check(rows(a,"rule").getFirst().balance()<rows(b,"rule").getFirst().balance(),"same rule publishes only recipient's own personal balance");
                var pin=rows(a,"item").getFirst().key();a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,original);
                check(rows(a,"item").isEmpty()&&rows(b,"item").getFirst().balance()==1,"transfer hides A source and selects B credit");check(rows(b,"item").getFirst().key().equals(pin),"same physical key survives transfer");
                var stable=files(test);var copy=original.copy();PlayerBudgetDisplays.refresh(a);PlayerBudgetDisplays.refresh(b);long sent=PlayerBudgetDisplays.updates();
                for(int i=0;i<20;i++){PlayerBudgetDisplays.refresh(a);PlayerBudgetDisplays.refresh(b);}
                check(sent==PlayerBudgetDisplays.updates(),"unchanged HUD snapshots send no repeated packet");check(stable.equals(files(test))&&ItemStack.isSameItemSameComponents(copy,original),"display does not save clocks, action steps or item components");
                b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.getInventory().setItem(10,original);check(rows(b,"item").isEmpty(),"unheld inventory is not a hand display");
                ExternalRuleService.setEnabled("external:"+rule,false);check(rows(a,"rule").isEmpty(),"stopping a rule removes its displayed value");
                RealityMod.LOGGER.info("BUDGET_DISPLAY_HAND_RULE_NATIVE_PASS opt-in, private per-player values, real debit, transfer, removal, no IO/component mutation and delta suppression");h.succeed();
            }catch(Throwable error){throw new GameTestAssertException(error.toString());}finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
    @GameTest(template="empty",batch="budget_displays_targets",timeoutTicks=45)
    public static void pointed_loaded_sources_respect_reach_occlusion_and_source_lifecycle(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pos=h.absolutePos(new BlockPos(2,2,2));var wall=pos.offset(0,0,-1);var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable close=()->{if(done[0])return;done[0]=true;pig.discard();level.removeBlock(wall,false);level.removeBlock(pos,false);offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,data.resolve("budget-target-display-"+UUID.randomUUID()));for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalTimingIntegrationGameTests.blockDocument();binding(doc).addProperty("display",true);ExternalContentDelivery.give(a,doc,"timing-block");
            level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+12,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"actual HUD source placed");
            var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"placed source exists");BlueprintBlockRuntime.observe(block);
            var entityDoc=ExternalEntityEventGameTests.document();ExternalEntityEventGameTests.event(entityDoc,"use","interact","{\"mode\":\"user\"}","world","entityevent:world",1);
            var charge=binding(doc).deepCopy();charge.getAsJsonObject("value").addProperty("scope","player");charge.getAsJsonObject("value").addProperty("cost",1);
            var mounts=new JsonObject();mounts.add("budget",charge);ExternalEntityEventGameTests.node(entityDoc,"use").add("mounts",mounts);
            ExternalContentDelivery.give(a,entityDoc,"entity-events");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entityDoc,"entity-events").entity().id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);level.addFreshEntity(pig);
            mod.getHolderBridge().ofLevel(level).set(VariableId.parse("entityevent:world"),0);
            h.runAfterDelay(2,()->{try{
                // Fake-player fixtures do not guarantee entity-ticking tickets. Dispatch the
                // native post-tick handler explicitly before asserting a read-only HUD path.
                BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(pig));
                a.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-2);a.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(pos));
                var saved=block.saveWithFullMetadata(level.registryAccess());check(rows(a,"block").size()==1,"reachable pointed block publishes its authorized display");
                for(int i=0;i<15;i++)PlayerBudgetDisplays.snapshot(a);check(saved.equals(block.saveWithFullMetadata(level.registryAccess())),"block display is pure read");
                level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());check(rows(a,"block").isEmpty(),"solid obstruction prevents behind-wall source display");level.removeBlock(wall,false);
                a.setPos(pos.getX()+.5,pos.getY(),pos.getZ()-20);a.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(pos));check(rows(a,"block").isEmpty(),"out-of-reach source is not queried");
                a.setPos(pig.getX(),pig.getY(),pig.getZ()+2);a.lookAt(EntityAnchorArgument.Anchor.EYES,pig.getBoundingBox().getCenter());
                check(BlueprintEntityEvents.budgetDisplays(pig,a).size()==1,"physical entity tick initialized its authorized runtime");
                if(rows(a,"entity").isEmpty()){
                    var start=a.getEyePosition();var end=start.add(a.getViewVector(1).scale(a.blockInteractionRange()));
                    var hit=level.clip(new net.minecraft.world.level.ClipContext(start,end,net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,a));
                    RealityMod.LOGGER.info("BUDGET_TARGET_DIAGNOSTIC eye={} dir={} pigBox={} pickable={} entities={} hit={}:{} startLoaded={} endLoaded={} range={}",start,a.getViewVector(1),pig.getBoundingBox(),pig.isPickable(),level.getEntities(a,a.getBoundingBox().inflate(6)).stream().map(e->e.getType().toString()).toList(),hit.getType(),hit.getLocation(),level.hasChunkAt(BlockPos.containing(start)),level.hasChunkAt(BlockPos.containing(end)),a.entityInteractionRange());
                }
                check(rows(a,"entity").size()==1,"pointed live entity uses its own authorized source");var persistent=pig.getPersistentData().copy();for(int i=0;i<15;i++)PlayerBudgetDisplays.snapshot(a);check(persistent.equals(pig.getPersistentData()),"entity display does not initialize or save clocks");
                a.interactOn(pig,InteractionHand.MAIN_HAND);check(rows(a,"entity").getFirst().balance()==0,"display follows real entity debit");
                check(BlueprintEntityEvents.budgetDisplays(pig,b).getFirst().balance()==1,"entity display never borrows A's personal balance for B");
                pig.discard();level.removeBlock(pos,false);check(rows(a,"entity").isEmpty()&&rows(a,"block").isEmpty(),"destroyed sources do not leave a stale display");
                RealityMod.LOGGER.info("BUDGET_DISPLAY_TARGET_NATIVE_PASS pointed block/entity, own balances, pure NBT reads, occlusion, reach and destruction");h.succeed();
            }catch(Throwable error){throw new GameTestAssertException(error.toString());}finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
}
