package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.trigger.ExternalDeferredIdentityGameTests;

import com.reality.common.creator.trigger.CanvasItemLocationStore;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.DeferredItemHolder;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.DeferredItemSources;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_bundle_source_qa") @PrefixGameTestTemplate(false)
public final class ExternalBundleSourceGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    private static ItemStack child(ItemStack bundle){return bundle.get(DataComponents.BUNDLE_CONTENTS).getItemUnsafe(0);}
    private static UUID identity(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id");}
    @GameTest(template="empty",batch="bundle_source",timeoutTicks=45)
    public static void native_bundle_insert_mixed_nesting_transfer_and_reload_preserve_original(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{for(var raw:ExternalEntityEventGameTests.board(doc).getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.has("mounts"))n.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",6);}});
        var pos=h.absolutePos(new BlockPos(2,3,2));
        Runnable close=()->{if(f.level.getBlockEntity(pos) instanceof net.minecraft.world.Container c)c.clearContent();f.level.removeBlock(pos,false);f.close();};
        try{
            var id=identity(f.source);var wanted=Set.of(id);f.start();
            var bag=new ItemStack(Items.BUNDLE);var mutable=new BundleContents.Mutable(BundleContents.EMPTY);
            check(mutable.tryInsert(f.source)==1&&f.source.isEmpty(),"native bundle insertion transfers exactly the accepted unstackable item");bag.set(DataComponents.BUNDLE_CONTENTS,mutable.toImmutable());
            f.actor.setItemInHand(InteractionHand.MAIN_HAND,bag);var before=bag.copy();
            check(DeferredItemSources.mayContain(bag,wanted)&&!DeferredItemSources.mayContain(new ItemStack(Items.STICK),wanted),"transport probe includes bundle contents and skips ordinary stacks");
            check(!DeferredItemSources.scan(f.level.getServer(),wanted,32768,0).complete(id),"bundle nesting obeys existing depth limit");
            bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(child(bag).copy())));
            check(DeferredItemSources.scan(f.level.getServer(),wanted).find(id).size()==2,"coexisting container and bundle paths do not hide a duplicate identity");
            bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND,3))));
            var scan=DeferredItemSources.scan(f.level.getServer(),wanted);var lease=scan.find(id).getFirst();
            DeferredItemHolder.verified(lease.working(),id).set(VariableId.parse("delayidentity:self"),12);lease.commit();
            check(ExternalDeferredIdentityGameTests.value(child(bag))==12&&bag.get(DataComponents.CONTAINER).getStackInSlot(0).getCount()==3,"bundle writeback preserves unrelated sibling component");
            lease.rollback();check(ExternalDeferredIdentityGameTests.value(child(bag))==10&&ExternalDeferredIdentityGameTests.value(child(before))==10,"rollback restores live bundle without mutating old immutable snapshot");
            var stale=DeferredItemSources.scan(f.level.getServer(),wanted).find(id).getFirst();bag.set(DataComponents.CUSTOM_NAME,Component.literal("changed after capture"));boolean refused=false;
            try{stale.commit();}catch(IllegalStateException expected){refused=true;}check(refused&&bag.get(DataComponents.CUSTOM_NAME).getString().equals("changed after capture"),"changed root refused without overwriting new name");
            bag.remove(DataComponents.CONTAINER);var box=new ItemStack(Items.SHULKER_BOX);box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND,3),bag)));var oldBox=box.copy();
            f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState());var barrel=(BarrelBlockEntity)f.level.getBlockEntity(pos);
            check(HopperBlockEntity.addItem(null,barrel,box,null).isEmpty(),"native transfer reaches unopened barrel");
            check(new CanvasItemLocationStore(f.queue).locations(wanted).size()==1,"nested bundle identity records actual destination");CreatorWorkbenchService.start(f.level.getServer(),f.queue);
            f.later(14,()->{try{
                var actual=barrel.getItem(0);var contents=actual.get(DataComponents.CONTAINER);var result=child(contents.getStackInSlot(1));
                check(f.world()==1&&ExternalDeferredIdentityGameTests.value(result)==11&&id.equals(identity(result))&&BlueprintDeferredRuntime.rows().isEmpty(),"reloaded delay writes exact nested bundle original once");
                check(contents.getStackInSlot(0).getCount()==3&&ExternalDeferredIdentityGameTests.value(child(oldBox.get(DataComponents.CONTAINER).getStackInSlot(1)))==10,"other slots and historical immutable snapshot unchanged");
                RealityMod.LOGGER.info("DEFERRED_BUNDLE_SOURCE_PASS native insert; dual-component duplicate detection; CAS/rollback; mixed shulker-bundle path; native transfer to unopened barrel; queue reload and exact writeback");h.succeed();
            }finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
}
