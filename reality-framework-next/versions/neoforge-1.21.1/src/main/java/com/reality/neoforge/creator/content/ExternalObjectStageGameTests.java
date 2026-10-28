package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.JsonParser;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;

@GameTestHolder("reality_object_stage_qa") @PrefixGameTestTemplate(false)
public final class ExternalObjectStageGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="object_stage",timeoutTicks=80)
    public static void right_click_changes_original_item_and_next_form_waits(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("object-stage-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var leave=ExternalEditorGameTests.onlineForTest(server,actor);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());CreatorWorkbenchService.start(server,isolated);
        Runnable cleanup=()->{leave.run();CreatorWorkbenchService.start(server,data);BlueprintItem.clear(actor);actor.discard();};
        try{
            var doc=JsonParser.parseString("""
                {"privateContent":{"studio":{"variables":[{"id":"stageqa:energy","domain":"item","initial":8}],"canvas":{"boards":[{"id":"stage-game","name":"阶段测试","values":{"stageqa:energy":8},"nodes":[
                {"id":"a","type":"object","kind":"item","props":{"appearance":"minecraft:stone"}},
                {"id":"use-a","type":"function","parentId":"a","ability":"use","enabled":true,"params":{}},
                {"id":"trigger","type":"trigger","event":"use_air"},
                {"id":"check","type":"check","mode":"all","priority":10,"conditions":[{"source":"self","ref":"stageqa:energy","op":">","right":"number","value":0}]},
                {"id":"b","type":"object","kind":"item","props":{"appearance":"minecraft:bread"}},
                {"id":"use-b","type":"function","parentId":"b","ability":"use","enabled":true,"params":{}},
                {"id":"next","type":"trigger","event":"use"},
                {"id":"out","type":"effect","effect":"add","target":"self","ref":"stageqa:energy","value":-1}],
                "edges":[{"from":"a","to":"use-a","port":"next","mount":true},{"from":"a","to":"trigger","port":"next"},{"from":"trigger","to":"check","port":"next"},{"from":"check","to":"b","port":"yes"},{"from":"b","to":"use-b","port":"next","mount":true},{"from":"b","to":"next","port":"next"},{"from":"next","to":"out","port":"next"}]}]}}}}
                """).getAsJsonObject();
            // A click trigger alone must work; no duplicate use capability is authored.
            var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            board.getAsJsonArray("nodes").asList().removeIf(n->n.getAsJsonObject().get("type").getAsString().equals("function"));
            board.getAsJsonArray("edges").asList().removeIf(e->e.getAsJsonObject().has("mount"));
            ExternalContentDelivery.give(actor,doc,"stage-game");var stack=actor.getMainHandItem();var id=BlueprintItem.id(stack).orElseThrow();var energy=VariableId.parse("stageqa:energy");var holder=mod.getHolderBridge().ofItemStack(stack);var identity=holder.holderId();
            check(BlueprintItem.definition(stack,level).orElseThrow().resolve(new BlueprintContext(stack,level,actor)).appearance().equals("minecraft:stone"),"no change before actual input");
            check(stack.use(level,actor,InteractionHand.MAIN_HAND).getResult().consumesAction(),"real right click accepted");
            var definition=CreatorWorkbenchService.findItem(server,id).orElseThrow();check(definition.resolve(new BlueprintContext(stack,level,actor)).appearance().equals("minecraft:bread"),"right click selected and stored new form");
            check(holder.get(energy)==8&&holder.holderId().equals(identity),"same click did not run new form and original values/identity remain");
            var saved=stack.save(level.registryAccess());var restored=ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)saved);
            // Simulate unloading the old incarnation, not making a second live item with its UUID.
            mod.getHolderBridge().retireItemStack(stack);
            actor.setItemInHand(InteractionHand.MAIN_HAND,restored);CreatorWorkbenchService.start(server,isolated);
            check(CreatorWorkbenchService.findItem(server,id).orElseThrow().resolve(new BlueprintContext(restored,level,actor)).appearance().equals("minecraft:bread"),"native stack and definition reload preserve phase");
            h.runAfterDelay(2,()->{try{
                var current=actor.getMainHandItem();var used=current.use(level,actor,InteractionHand.MAIN_HAND);var nextHolder=mod.getHolderBridge().ofItemStack(actor.getMainHandItem());
                check(nextHolder.get(energy)==7&&nextHolder.holderId().equals(identity),"next actual click runs only the new form: value="+nextHolder.get(energy)+", sameIdentity="+nextHolder.holderId().equals(identity)+", use="+used.getResult());
                RealityMod.LOGGER.info("OBJECT_STAGE_GAME_PASS actual right click, fixed event owner, native NBT roundtrip, definition reload, original instance and values");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}
