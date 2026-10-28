package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.trigger.ExternalDeferredIdentityGameTests;

import com.reality.common.creator.trigger.CanvasItemLocationStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** One opt-in integration scenario. Uses the real vanilla close event, not the old open-menu suite. */
@GameTestHolder("reality_closed_container_qa") @PrefixGameTestTemplate(false)
public final class ExternalClosedContainerGameTests {
    private static ExternalDeferredIdentityGameTests.Fixture active;
    private static BlockPos activePosition;
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static UUID identity(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id");}
    private static ItemStack child(ItemStack stack){return Objects.requireNonNull(stack.get(DataComponents.CONTAINER)).getStackInSlot(0);}
    @AfterBatch(batch="closed_container") public static void cleanup(net.minecraft.server.level.ServerLevel level){
        if(active!=null){var f=active;active=null;f.other.containerMenu=f.other.inventoryMenu;if(activePosition!=null)f.level.removeBlock(activePosition,false);f.close();}activePosition=null;
    }
    @GameTest(template="empty",batch="closed_container",timeoutTicks=80)
    public static void closed_container_index_survives_reload_and_never_borrows_duplicates(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);active=f;
        var pos=h.absolutePos(new BlockPos(2,2,1));activePosition=pos;var server=f.level.getServer();
        f.level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());var chest=(ChestBlockEntity)f.level.getBlockEntity(pos);check(chest!=null,"actual chest exists");
        f.other.setPos(pos.getCenter());UUID id=identity(f.source);f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);chest.setItem(3,f.source);
        var location=new CanvasItemLocationStore.Location(f.level.dimension().location().toString(),pos.asLong(),"minecraft:chest");var known=Map.of(location,Set.of(id));
        var direct=DeferredItemSources.scan(server,Set.of(id),known);check(direct.complete(id)&&direct.find(id).size()==1,"known closed chest yields one actual physical slot");
        f.actor.setItemInHand(InteractionHand.MAIN_HAND,f.source.copy());check(DeferredItemSources.scan(server,Set.of(id),known).find(id).size()==2,"closed-container duplicate does not disappear from identity proof");f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        var lease=DeferredItemSources.scan(server,Set.of(id),known).find(id).getFirst();chest.setItem(3,f.source.copy());boolean rejected=false;try{lease.validate();}catch(IllegalStateException expected){rejected=true;}check(rejected,"equal-looking replacement stack fails physical slot CAS");chest.setItem(3,f.source);
        var far=new BlockPos(25_000_000,64,25_000_000);check(!f.level.hasChunkAt(far),"far QA chunk starts unloaded");var missing=new CanvasItemLocationStore.Location(f.level.dimension().location().toString(),far.asLong(),"minecraft:chest");var unrelated=UUID.randomUUID();
        var split=DeferredItemSources.scan(server,Set.of(id,unrelated),Map.of(location,Set.of(id),missing,Set.of(unrelated)));
        check(split.complete(id)&&!split.complete(unrelated)&&split.find(id).size()==1,"unloaded location pauses only its recorded identity");
        var uncertain=DeferredItemSources.scan(server,Set.of(id),Map.of(location,Set.of(id),missing,Set.of(id)));
        check(!uncertain.complete(id)&&uncertain.find(id).isEmpty()&&!f.level.hasChunkAt(far),"known unloaded duplicate location never forces load or grants unique ownership");
        // Vanilla chest storage can contain immutable nested shulker contents too.
        var nested=new ItemStack(Items.SHULKER_BOX);nested.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(f.source,new ItemStack(Items.DIAMOND,3))));chest.setItem(3,nested);
        f.other.containerMenu=ChestMenu.threeRows(91,f.other.getInventory(),chest);f.other.doCloseContainer();
        check(f.other.containerMenu==f.other.inventoryMenu,"native close resets menu");
        var stored=new CanvasItemLocationStore(f.queue);check(stored.locations(Set.of(id)).equals(known),"native close persisted physical location, including nested source");
        var saved=nested.save(f.level.registryAccess());chest.setItem(3,ItemStack.parseOptional(f.level.registryAccess(),(net.minecraft.nbt.CompoundTag)saved));
        BlueprintDeferredRuntime.start(server,f.queue);check(BlueprintDeferredRuntime.rows().size()==2,"queue/index reload retains the original causal group");
        h.runAfterDelay(8,()->{try{
            check(f.world()==1&&ExternalDeferredIdentityGameTests.value(child(chest.getItem(3)))==11,"closed nested original receives one shared delayed output after reload");
            check(identity(child(chest.getItem(3))).equals(id)&&chest.getItem(3).get(DataComponents.CONTAINER).getStackInSlot(1).getCount()==3,"identity and unrelated nested sibling preserved");
            check(BlueprintDeferredRuntime.rows().isEmpty(),"both delayed branches retire together");
            try{check(new CanvasItemLocationStore(f.queue).catalog().entries().isEmpty(),"completed identity locations pruned");}catch(java.io.IOException error){throw new RuntimeException(error);}
            RealityMod.LOGGER.info("CLOSED_CONTAINER_NATIVE_PASS native close, world-private index and queue reload, nested immutable writeback, duplicate and replaced-slot refusal, unloaded per-identity wait without chunk load, completed hint cleanup");h.succeed();
        }finally{cleanup(f.level);}});
    }
    private ExternalClosedContainerGameTests(){}
}
