package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.JsonParser;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;

/** Focused, disposable server checks; never opens the actual play client. */
@GameTestHolder("reality_pick_qa") @PrefixGameTestTemplate(false)
public final class BlueprintPickBlockGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static CompoundTag data(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();}

    @GameTest(template="empty",timeoutTicks=100)
    public static void authored_pick_respects_identity_permissions_and_inventory(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var originalData=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var isolated=originalData.resolve("pick-qa-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var offline=ExternalEditorGameTests.onlineForTest(server,actor);
        mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        var pos=h.absolutePos(new BlockPos(2,3,3));var obstruction=pos.north();
        var closed=new boolean[1];Runnable cleanup=()->{if(closed[0])return;closed[0]=true;level.removeBlock(pos,false);level.removeBlock(obstruction,false);offline.run();CreatorWorkbenchService.start(server,originalData);actor.discard();};
        try{
            CreatorWorkbenchService.start(server,isolated);
            var document=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[{"id":"pickqa:energy","domain":"item","initial":5}],"canvas":{"boards":[
              {"id":"pick-item","name":"自定义建筑物品","values":{"pickqa:energy":5},"nodes":[
                {"id":"item","type":"object","kind":"item","props":{"appearance":"minecraft:dirt"}},
                {"id":"place","type":"function","ability":"place","parentId":"item","enabled":true,"params":{}},
                {"id":"block","type":"object","kind":"block","props":{"appearance":"minecraft:white_concrete"}}
              ],"edges":[{"from":"item","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"}]}]}}}}
              """).getAsJsonObject();
            ExternalContentDelivery.give(actor,document,"pick-item");
            var source=actor.getMainHandItem();var item=BlueprintItem.definition(source,level).orElseThrow();
            CustomData.update(DataComponents.CUSTOM_DATA,source,tag->{tag.getCompound("reality:variables").putDouble("pickqa:energy",99);tag.put("reality:canvas_timers",new CompoundTag());});
            level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());
            var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),source);
            // A loaded block's normal runtime owns this identity before a later pick.
            block.holderId();
            var before=block.saveWithFullMetadata(level.registryAccess());var sourceId=BlueprintStacks.eventIdentity(source);
            actor.getInventory().clearContent();actor.admin=false;
            actor.setPos(pos.getX()+.5,pos.getY()-1,pos.getZ()-2);
            actor.lookAt(EntityAnchorArgument.Anchor.EYES,Vec3.atCenterOf(pos));
            check(BlueprintPickBlock.pick(actor,pos),"non-OP creative player may pick an authored block");
            var picked=actor.getMainHandItem();var pickedData=data(picked);
            check(BlueprintItem.id(picked).orElseThrow().equals(item.id()),"returns authored blueprint, not vanilla white concrete");
            check(pickedData.getCompound("reality:variables").getDouble("pickqa:energy")==5,"server definition initializes fresh values");
            check(!BlueprintStacks.eventIdentity(picked).equals(sourceId),"new item has an independent holder identity");
            check(!pickedData.contains("reality:canvas_timers"),"source timer progress is not copied");
            check(before.equals(block.saveWithFullMetadata(level.registryAccess())),"pick never mutates the placed block");
            check(!BlueprintPickBlock.pick(actor,pos),"same-tick repeated packets are ignored");
            h.runAfterDelay(2,()->{try{
                check(BlueprintPickBlock.pick(actor,pos)&&actor.getMainHandItem()==picked,"repeat pick selects existing item without duplication");
                check(actor.getInventory().items.stream().filter(s->!s.isEmpty()).count()==1,"only one item exists");
                actor.setGameMode(GameType.SURVIVAL);actor.getInventory().setItem(actor.getInventory().selected,ItemStack.EMPTY);actor.getInventory().setItem(15,picked);
                CustomData.update(DataComponents.CUSTOM_DATA,picked,tag->tag.getCompound("reality:variables").putDouble("pickqa:energy",77));
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(4,()->{try{
                check(BlueprintPickBlock.pick(actor,pos)&&actor.getMainHandItem()==picked,"survival selects existing backpack item");
                check(data(picked).getCompound("reality:variables").getDouble("pickqa:energy")==77,"selection preserves existing instance values");
                actor.getInventory().clearContent();
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(6,()->{try{
                check(!BlueprintPickBlock.pick(actor,pos)&&actor.getInventory().isEmpty(),"survival never creates missing items");
                actor.setGameMode(GameType.CREATIVE);for(int i=0;i<actor.getInventory().items.size();i++)actor.getInventory().setItem(i,new ItemStack(Items.DIAMOND,64));
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(8,()->{try{
                check(!BlueprintPickBlock.pick(actor,pos),"full inventory does not overwrite a stack");
                check(actor.getInventory().items.stream().allMatch(s->s.is(Items.DIAMOND)&&s.getCount()==64),"all full-inventory items retained");
                actor.getInventory().clearContent();level.setBlockAndUpdate(obstruction,Blocks.STONE.defaultBlockState());
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(10,()->{try{
                check(!BlueprintPickBlock.pick(actor,pos)&&actor.getInventory().isEmpty(),"cannot pick an authored block behind an obstruction");
                level.removeBlock(obstruction,false);
                String reference=BlueprintItemOverrides.save(server,item);
                BlueprintItemOverrides.applyReference(block.source(),reference,item);
            }catch(Exception error){cleanup.run();throw new AssertionError(error);}});
            h.runAfterDelay(12,()->{try{
                check(BlueprintPickBlock.pick(actor,pos),"a block placed from an individual configuration can still be picked");
                check(BlueprintItemOverrides.reference(actor.getMainHandItem()).equals(BlueprintItemOverrides.reference(block.source())),"pick retains immutable item configuration reference");
                check(!BlueprintStacks.eventIdentity(actor.getMainHandItem()).equals(sourceId),"private configuration does not copy source holder identity");
                actor.setGameMode(GameType.SPECTATOR);
                check(!BlueprintPickBlock.pick(actor,pos),"spectator cannot acquire items");
                actor.setGameMode(GameType.CREATIVE);actor.setPos(pos.getX()+30,pos.getY(),pos.getZ());
                check(!BlueprintPickBlock.pick(actor,pos),"forged distant targets are rejected");
                h.succeed();RealityMod.LOGGER.info("BLUEPRINT_PICK_PASS authored identity, fresh values, no live-state copying, repeat selection, survival, full inventory, immutable configuration, obstruction and reach");
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}
