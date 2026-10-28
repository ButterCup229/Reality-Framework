package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.JsonParser;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;
import java.util.function.Consumer;

/** Real native interactions; no forged Finish event or direct rule dispatch. */
@GameTestHolder("reality_cake_qa")
@PrefixGameTestTemplate(false)
public final class NativeCakeGameTests {
    private static final VariableId EAT=VariableId.parse("cakeqa:meal");
    private static final VariableId USE=VariableId.parse("cakeqa:use");
    private static final VariableId WORLD=VariableId.parse("cakeqa:shared");
    private static final VariableId DENY=VariableId.parse("cakeqa:deny");

    @GameTest(template="empty",timeoutTicks=120)
    public static void native_bites_candles_permissions_and_hand_food(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.SURVIVAL);
        var b=new ExternalEditorGameTests.Actor(level);b.setGameMode(GameType.SURVIVAL);
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        CreatorWorkbenchService.start(server,data.resolve("cake-"+UUID.randomUUID()));
        Runnable cleanup=()->{a.stopUsingItem();b.stopUsingItem();offline.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(b.getUUID());
            var draft=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[
                {"id":"cakeqa:meal","domain":"player","initial":0},
                {"id":"cakeqa:use","domain":"player","initial":0},
                {"id":"cakeqa:deny","domain":"player","initial":0},
                {"id":"cakeqa:shared","domain":"world","initial":0}],
                "canvas":{"boards":[{"id":"cake","name":"蛋糕食用回归","kind":"player","nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"eat","type":"trigger","event":"eat"},
                {"id":"meal","type":"effect","effect":"add","target":"target","ref":"cakeqa:meal","value":1},
                {"id":"world","type":"effect","effect":"add","target":"world","ref":"cakeqa:shared","value":1},
                {"id":"use","type":"trigger","event":"use"},
                {"id":"used","type":"effect","effect":"add","target":"actor","ref":"cakeqa:use","value":1},
                {"id":"gate","type":"check","priority":5,"mode":"all","conditions":[{"source":"actor","ref":"cakeqa:deny","op":">=","right":"number","value":1}]},
                {"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"eat_item","behaviorDecision":"deny"}],
                "edges":[{"from":"root","to":"eat","port":"next"},{"from":"eat","to":"meal","port":"next"},
                {"from":"eat","to":"world","port":"next"},{"from":"root","to":"use","port":"next"},
                {"from":"use","to":"used","port":"next"},{"from":"root","to":"gate","port":"next"},
                {"from":"gate","to":"deny","port":"yes"}]}]}}}}
                """).getAsJsonObject();
            ExternalRuleService.publish(a,draft,"cake");ExternalRuleService.setEnabled("蛋糕食用回归",true);
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var world=mod.getHolderBridge().ofLevel(level);
            for(var holder:java.util.List.of(ah,bh)){holder.set(EAT,0);holder.set(USE,0);holder.set(DENY,0);}world.set(WORLD,0);
            var pos=h.absolutePos(new BlockPos(1,1,1));level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            a.setPos(Vec3.atCenterOf(pos).add(0,0,2));b.setPos(a.position());
            level.setBlockAndUpdate(pos,Blocks.CAKE.defaultBlockState());a.getFoodData().setFoodLevel(20);
            click(level,a,pos,InteractionHand.MAIN_HAND,false);
            check(ah.get(EAT)==0&&ah.get(USE)==0&&world.get(WORLD)==0&&level.getBlockState(pos).getValue(CakeBlock.BITES)==0,"full hunger: no bite or completion");

            a.getFoodData().setFoodLevel(0);
            for(int bite=1;bite<=7;bite++){
                check(click(level,a,pos,InteractionHand.MAIN_HAND,false).consumesAction(),"native cake bite accepted");
                check(ah.get(EAT)==bite&&ah.get(USE)==bite&&world.get(WORLD)==bite&&bh.get(EAT)==0,"each same-tick bite dispatches once to its actual eater and world");
                check(a.getFoodData().getFoodLevel()==bite*2,"native hunger preserved");
                check(bite==7?level.getBlockState(pos).isAir():level.getBlockState(pos).getValue(CakeBlock.BITES)==bite,"including the last disappearing slice");
                click(level,a,pos,InteractionHand.OFF_HAND,false);
                check(ah.get(EAT)==bite,"offhand fallback does not invent a second bite");
            }
            level.setBlockAndUpdate(pos,Blocks.CAKE.defaultBlockState());b.getFoodData().setFoodLevel(0);
            click(level,b,pos,InteractionHand.MAIN_HAND,false);
            check(bh.get(EAT)==1&&ah.get(EAT)==7&&world.get(WORLD)==8,"second eater has independent player effects");

            level.setBlockAndUpdate(pos,Blocks.CAKE.defaultBlockState());a.getFoodData().setFoodLevel(0);
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.CANDLE));click(level,a,pos,InteractionHand.MAIN_HAND,false);
            check(level.getBlockState(pos).is(Blocks.CANDLE_CAKE)&&ah.get(EAT)==7&&ah.get(USE)==7,"adding a candle is not eating");
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.FLINT_AND_STEEL));click(level,a,pos,InteractionHand.MAIN_HAND,true);
            check(level.getBlockState(pos).getValue(CandleCakeBlock.LIT)&&ah.get(EAT)==7,"lighting a candle is not eating");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);click(level,a,pos,InteractionHand.MAIN_HAND,true);
            check(!level.getBlockState(pos).getValue(CandleCakeBlock.LIT)&&ah.get(EAT)==7,"extinguishing a candle is not eating");
            click(level,a,pos,InteractionHand.MAIN_HAND,false);
            check(level.getBlockState(pos).is(Blocks.CAKE)&&level.getBlockState(pos).getValue(CakeBlock.BITES)==1&&ah.get(EAT)==8&&ah.get(USE)==8&&world.get(WORLD)==9,"candle cake uses the same bite event exactly once");

            Consumer<PlayerInteractEvent.RightClickBlock> cancel=event->{if(event.getEntity()==a&&event.getPos().equals(pos))event.setCanceled(true);};
            NeoForge.EVENT_BUS.addListener(cancel);
            try{click(level,a,pos,InteractionHand.MAIN_HAND,false);}finally{NeoForge.EVENT_BUS.unregister(cancel);}
            check(ah.get(EAT)==8&&level.getBlockState(pos).getValue(CakeBlock.BITES)==1,"cancelled interaction cannot eat or fire");
            a.setGameMode(GameType.SPECTATOR);click(level,a,pos,InteractionHand.MAIN_HAND,false);a.setGameMode(GameType.SURVIVAL);
            check(ah.get(EAT)==8&&level.getBlockState(pos).getValue(CakeBlock.BITES)==1,"spectator interaction cannot eat or fire");
            ah.set(DENY,1);int hunger=a.getFoodData().getFoodLevel();click(level,a,pos,InteractionHand.MAIN_HAND,false);
            check(ah.get(EAT)==8&&ah.get(USE)==8&&a.getFoodData().getFoodLevel()==hunger&&level.getBlockState(pos).getValue(CakeBlock.BITES)==1,"eating restriction prevents cake consumption and completions");
            ah.set(DENY,0);click(level,a,pos,InteractionHand.MAIN_HAND,false);
            check(ah.get(EAT)==9&&ah.get(USE)==9&&world.get(WORLD)==10,"current permission restores cake eating");

            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.APPLE));
            check(a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"ordinary apple use starts");
            // Unlike an instant cake bite, hand-held food/drink must finish its native duration.
            h.onEachTick(()->{if(a.isUsingItem())a.stepUse();});
            h.runAfterDelay(35,()->{try{
                check(a.getMainHandItem().isEmpty()&&ah.get(EAT)==10&&ah.get(USE)==10&&world.get(WORLD)==11,"ordinary last-item food remains exactly once");
                a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.MILK_BUCKET));
                check(a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND).getResult().consumesAction(),"milk use starts");
            }catch(Throwable failure){cleanup.run();throw new RuntimeException(failure);}});
            h.runAfterDelay(70,()->{try{
                check(a.getMainHandItem().is(Items.BUCKET)&&ah.get(EAT)==10&&ah.get(USE)==11&&world.get(WORLD)==11,"drinking is not eating");
                RealityMod.LOGGER.info("NATIVE_CAKE_EAT_PASS seven actual bites, final slice, player/world outputs, A/B isolation, candle non-food actions, cancellation, spectator, eating gate, apple and milk");
                h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable failure){cleanup.run();throw failure;}
    }

    private static InteractionResult click(ServerLevel level,ExternalEditorGameTests.Actor actor,BlockPos pos,InteractionHand hand,boolean candle){
        var hit=new BlockHitResult(Vec3.atCenterOf(pos).add(0,candle?0.25:-0.25,0),Direction.UP,pos,false);
        return actor.gameMode.useItemOn(actor,level,actor.getItemInHand(hand),hand,hit);
    }
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private NativeCakeGameTests(){}
}
