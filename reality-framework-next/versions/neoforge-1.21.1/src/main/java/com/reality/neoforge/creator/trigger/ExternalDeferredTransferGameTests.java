package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;

import com.reality.common.creator.trigger.CanvasItemLocationStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.DeferredItemSources;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import java.nio.file.*;
import java.util.*;

/** Only the new native transport paths; does not rerun normal container gameplay tests. */
@GameTestHolder("reality_deferred_transfer_qa") @PrefixGameTestTemplate(false)
public final class ExternalDeferredTransferGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static UUID identity(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id");}
    private static Set<Long> known(ExternalDeferredIdentityGameTests.Fixture f)throws Exception{
        var locations=new CanvasItemLocationStore(f.queue).locations(Set.of(identity(f.source)));
        var result=new HashSet<Long>();locations.keySet().forEach(l->result.add(l.position()));return result;
    }
    private static void remove(ExternalDeferredIdentityGameTests.Fixture f,BlockPos... positions){
        for(var pos:positions){if(f.level.getBlockEntity(pos) instanceof net.minecraft.world.Container c)c.clearContent();f.level.removeBlock(pos,false);}
    }
    @GameTest(template="empty",batch="deferred_transfer_wake",timeoutTicks=70)
    public static void native_intake_and_capability_output_wake_unopened_destination(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);var hopperPos=h.absolutePos(new BlockPos(1,3,1));var barrelPos=hopperPos.east();
        try{
            f.level.setBlockAndUpdate(hopperPos,Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.EAST).setValue(HopperBlock.ENABLED,false));
            f.level.setBlockAndUpdate(barrelPos,Blocks.BARREL.defaultBlockState());
            var hopper=(HopperBlockEntity)f.level.getBlockEntity(hopperPos);var barrel=(BarrelBlockEntity)f.level.getBlockEntity(barrelPos);
            f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            f.later(7,()->{
                try{
                    check(f.world()==0&&BlueprintDeferredRuntime.rows().size()==2,"unknown source is waiting before native transport");
                    var drop=f.drop(f.source,0);
                    check(HopperBlockEntity.addItem(hopper,drop),"real loose-item intake completed");
                    check(known(f).equals(Set.of(hopperPos.asLong())),"vanilla intake records hopper without opening a menu");
                    check(VanillaInventoryCodeHooks.insertHook(hopper),"real capability output completed");
                    check(known(f).equals(Set.of(barrelPos.asLong())),"output records actual unopened barrel and removes old hopper hint");
                    long observations=BlueprintDeferredRuntime.transferObservationCount();
                    byte[] index=Files.readAllBytes(f.queue.resolve("creator-deferred-item-locations.json"));
                    var plain=new SimpleContainer(54);for(int i=0;i<32;i++)HopperBlockEntity.addItem(null,plain,new ItemStack(Items.APPLE),null);
                    var full=new SimpleContainer(1);full.setItem(0,new ItemStack(Items.STONE,64));
                    var failed=HopperBlockEntity.addItem(null,full,f.source.copy(),null);
                    check(!failed.isEmpty()&&BlueprintDeferredRuntime.transferObservationCount()==observations,"ordinary and failed moves never build an observation");
                    check(Arrays.equals(index,Files.readAllBytes(f.queue.resolve("creator-deferred-item-locations.json"))),"ordinary and failed moves leave index bytes unchanged");
                }catch(Exception error){throw new RuntimeException(error);}
            });
            f.later(11,()->{try{
                check(f.world()==1&&ExternalDeferredIdentityGameTests.value(barrel.getItem(0))==11,"successful move wakes backed-off original before old retry deadline");
                check(BlueprintDeferredRuntime.rows().isEmpty()&&identity(f.source).equals(identity(barrel.getItem(0))),"native destination receives exactly one original-item write");
                check(f.actor.containerMenu==f.actor.inventoryMenu&&f.other.containerMenu==f.other.inventoryMenu,"neither test player opened a container");
                RealityMod.LOGGER.info("DEFERRED_TRANSFER_WAKE_PASS vanilla ground intake, NeoForge output, unopened barrel, prompt wake, exact source and zero ordinary/failed transfer observations");h.succeed();
            }finally{remove(f,hopperPos,barrelPos);f.close();}});
        }catch(Throwable error){remove(f,hopperPos,barrelPos);f.close();throw error;}
    }
    @GameTest(template="empty",batch="deferred_transfer_nested",timeoutTicks=60)
    public static void dropper_double_chest_and_extract_preserve_nested_identity_across_reload(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);var leftPos=h.absolutePos(new BlockPos(2,4,2));var rightPos=leftPos.east();var dropperPos=leftPos.west();var hopperPos=rightPos.below();
        try{
            f.level.setBlock(leftPos,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.NORTH).setValue(ChestBlock.TYPE,ChestType.LEFT),2);
            f.level.setBlock(rightPos,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.NORTH).setValue(ChestBlock.TYPE,ChestType.RIGHT),2);
            f.level.setBlockAndUpdate(dropperPos,Blocks.DROPPER.defaultBlockState().setValue(DropperBlock.FACING,Direction.EAST));
            f.level.setBlockAndUpdate(hopperPos,Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.ENABLED,false));
            var left=(ChestBlockEntity)f.level.getBlockEntity(leftPos);var right=(ChestBlockEntity)f.level.getBlockEntity(rightPos);
            var dropper=(DropperBlockEntity)f.level.getBlockEntity(dropperPos);var hopper=(HopperBlockEntity)f.level.getBlockEntity(hopperPos);
            check(DeferredItemSources.loadedContainer(f.level,leftPos) instanceof net.minecraft.world.CompoundContainer,"actual joined double chest");
            f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            for(int i=0;i<left.getContainerSize();i++)left.setItem(i,new ItemStack(Items.STONE,64));
            var box=new ItemStack(Items.SHULKER_BOX);box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(f.source,new ItemStack(Items.DIAMOND,3))));dropper.setItem(0,box);
            check(!VanillaInventoryCodeHooks.dropperInsertHook(f.level,dropperPos,dropper,0,box)&&dropper.isEmpty(),"real capability dropper insertion");
            check(known(f).equals(Set.of(rightPos.asLong())),"index follows nested original into other physical half, not adjacent full half");
            left.clearContent();
            check(Boolean.TRUE.equals(VanillaInventoryCodeHooks.extractHook(f.level,hopper)),"real capability extraction from double chest");
            check(known(f).equals(Set.of(hopperPos.asLong())),"extraction updates source halves and actual destination");
            CreatorWorkbenchService.start(f.level.getServer(),f.queue);
            check(known(f).equals(Set.of(hopperPos.asLong())),"location hints survive service reload without an open menu");
            f.later(8,()->{try{
                var contents=hopper.getItem(0).get(DataComponents.CONTAINER);var leaf=Objects.requireNonNull(contents).getStackInSlot(0);
                check(f.world()==1&&ExternalDeferredIdentityGameTests.value(leaf)==11&&identity(f.source).equals(identity(leaf)),"reloaded delayed output finds original immutable nested path");
                check(contents.getStackInSlot(1).getCount()==3&&BlueprintDeferredRuntime.rows().isEmpty(),"unrelated nested content and exact-once completion preserved");
                RealityMod.LOGGER.info("DEFERRED_TRANSFER_NESTED_PASS NeoForge dropper, double-chest other half, native extraction, nested original and persistent reload without menus");h.succeed();
            }finally{remove(f,leftPos,rightPos,dropperPos,hopperPos);f.close();}});
        }catch(Throwable error){remove(f,leftPos,rightPos,dropperPos,hopperPos);f.close();throw error;}
    }
    private ExternalDeferredTransferGameTests(){}
}
