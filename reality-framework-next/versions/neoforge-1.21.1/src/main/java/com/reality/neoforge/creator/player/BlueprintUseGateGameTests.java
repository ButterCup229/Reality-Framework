package com.reality.neoforge.creator.player;

import com.google.gson.JsonParser;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Exercise the native ItemStack.use mixin before any cancellable use session starts. */
@GameTestHolder("reality_food_gate_qa") @PrefixGameTestTemplate(false)
public final class BlueprintUseGateGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static ItemBlueprint item(String name,ItemBlueprint.Capabilities caps){
        return new ItemBlueprint(UUID.randomUUID(),name,"minecraft:apple","",caps);
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void denied_food_never_starts_a_use_session(GameTestHelper h)throws Exception {
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.SURVIVAL);a.getFoodData().setFoodLevel(10);
        var b=new ExternalEditorGameTests.Actor(level);b.setGameMode(GameType.SURVIVAL);b.getFoodData().setFoodLevel(10);
        var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        var starts=new AtomicInteger();
        Consumer<LivingEntityUseItemEvent.Start> observe=e->{if(e.getEntity()==a)starts.incrementAndGet();};
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,true,LivingEntityUseItemEvent.Start.class,observe);
        CreatorWorkbenchService.start(server,data.resolve("food-start-gate-"+UUID.randomUUID()));
        try{
            var food=new ItemBlueprint.Food(2,0.2f,32,true,true);
            var edible=item("可食苹果",new ItemBlueprint.Capabilities(food));
            var shield=item("可食盾牌",new ItemBlueprint.Capabilities(food,null,null,Set.of(),new ItemBlueprint.Equipment("offhand",0,0,0,true,1,0)));
            var sneak=item("蹲下交互食物",new ItemBlueprint.Capabilities(food,null,null,Set.of("sneak_use")));
            var click=item("普通右键",new ItemBlueprint.Capabilities(null,null,null,Set.of("use_air")));
            var book=item("书本",new ItemBlueprint.Capabilities(null,null,null,Set.of(),null,null,null,new com.reality.core.creator.content.BookContent(List.of("正文"),false)));
            var drinkDoc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"drink","name":"自定义饮品","nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:potion"}},
                {"id":"brew","type":"function","ability":"potion","parentId":"root","params":{"delivery":"drink","radius":4,"duration":30,"pulseTicks":5}}],
                "edges":[{"from":"root","to":"brew","port":"next","mount":true}]}]}}}}
                """).getAsJsonObject();
            var drink=com.reality.common.creator.authoring.ExternalContentCompiler.compile(drinkDoc,"drink").item();
            for(var definition:List.of(edible,shield,sneak,click,book,drink))CreatorWorkbenchService.publishExternalItem(a,definition,List.of());
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"food-gate","name":"禁止食用","enabled":true,"nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"eat_item","behaviorDecision":"deny"}],
                "edges":[{"from":"root","to":"deny","port":"next"}]}]}}}}
                """).getAsJsonObject();
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("playerId",a.getUUID().toString());
            String rule="external:"+ExternalRuleService.publish(a,doc,"food-gate").get("id").getAsString();
            ExternalRuleService.setEnabled(rule,true);
            check(!PlayerActions.canContinueUse(a,new ItemStack(Items.APPLE)),"fixture denies native food for actor");
            for(var stack:List.of(new ItemStack(Items.APPLE),BlueprintItem.create(edible))){
                a.setItemInHand(InteractionHand.MAIN_HAND,stack);var original=stack.copy();starts.set(0);
                for(int attempt=0;attempt<16;attempt++){
                    check(!stack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"held use stays rejected");
                    check(!a.isUsingItem(),"denied use never leaves an active session");
                }
                check(starts.get()==0,"denied food must be rejected BEFORE Start, not repeatedly started and canceled: "+stack.getItem()+" starts="+starts.get());
                check(ItemStack.matches(original,stack)&&a.getFoodData().getFoodLevel()==10,"denial leaves stack, metadata and hunger unchanged");
            }
            var allowed=BlueprintItem.create(edible);b.setItemInHand(InteractionHand.MAIN_HAND,allowed);
            check(allowed.use(level,b,InteractionHand.MAIN_HAND).getResult().consumesAction()&&b.isUsingItem(),"other player may eat same custom definition");b.stopUsingItem();BlueprintItem.clear(b);
            var shieldStack=BlueprintItem.create(shield);a.setItemInHand(InteractionHand.OFF_HAND,shieldStack);
            check(shieldStack.use(level,a,InteractionHand.OFF_HAND).getResult().consumesAction()&&a.isUsingItem()&&shieldStack.getUseAnimation()==UseAnim.BLOCK,"offhand shield is not misclassified as food");a.stopUsingItem();BlueprintItem.clear(a);
            a.setItemInHand(InteractionHand.MAIN_HAND,shieldStack);starts.set(0);
            check(!shieldStack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction()&&starts.get()==0,"same definition in main hand follows denied food branch");
            a.setShiftKeyDown(true);var sneakStack=BlueprintItem.create(sneak);a.setItemInHand(InteractionHand.MAIN_HAND,sneakStack);
            check(sneakStack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction()&&!a.isUsingItem(),"sneak action remains available without eating");a.setShiftKeyDown(false);
            var clickStack=BlueprintItem.create(click);a.setItemInHand(InteractionHand.MAIN_HAND,clickStack);
            check(clickStack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"non-food right click is not blocked by provisional EAT animation");
            var bookStack=BlueprintItem.create(book);a.setItemInHand(InteractionHand.MAIN_HAND,bookStack);
            check(bookStack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction()&&!a.isUsingItem(),"book use is not blocked by eating restriction");
            var drinkStack=BlueprintItem.create(drink);a.setItemInHand(InteractionHand.MAIN_HAND,drinkStack);
            check(drinkStack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction()&&a.isUsingItem()&&drinkStack.getUseAnimation()==UseAnim.DRINK,"eating restriction permits drinking with the real drink animation");a.stopUsingItem();BlueprintItem.clear(a);
            ExternalRuleService.setEnabled(rule,false);var resumed=BlueprintItem.create(edible);a.setItemInHand(InteractionHand.MAIN_HAND,resumed);starts.set(0);
            check(resumed.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction()&&a.isUsingItem()&&starts.get()==1,"hot stop restores one normal food session");
            ExternalRuleService.setEnabled(rule,true);
            var tick=new LivingEntityUseItemEvent.Tick(a,resumed,20);PlayerBehaviorEvents.continueUsing(tick);
            check(!a.isUsingItem()&&tick.isCanceled(),"a restriction enabled during eating still cancels ongoing use");
            board.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("behaviorAction","drink_item");ExternalRuleService.publish(a,doc,"food-gate");ExternalRuleService.setEnabled(rule,true);
            for(var stack:List.of(new ItemStack(Items.POTION),BlueprintItem.create(drink))){
                a.setItemInHand(InteractionHand.MAIN_HAND,stack);var original=stack.copy();starts.set(0);
                check(!stack.use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction()&&!a.isUsingItem()&&starts.get()==0,"drinking restriction rejects native and custom drinks before Start");
                check(ItemStack.matches(original,stack),"denied custom drink does not write a transient drink flag");
            }
            RealityMod.LOGGER.info("BLUEPRINT_USE_GATE_PASS native/custom repeat denial before Start, unchanged stack, two-player isolation, shield/sneak/book/drink/click distinctions and hot switching");h.succeed();
        }finally{
            NeoForge.EVENT_BUS.unregister(observe);a.stopUsingItem();b.stopUsingItem();BlueprintItem.clear(a);BlueprintItem.clear(b);
            unregister.run();CreatorWorkbenchService.start(server,data);a.discard();b.discard();
        }
    }
    private BlueprintUseGateGameTests(){}
}
