package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.trigger.ExternalDeferredIdentityGameTests;

import com.reality.common.creator.trigger.CanvasItemLocationStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality_moving_container_qa") @PrefixGameTestTemplate(false)
public final class ExternalMovingContainerGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static UUID identity(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id");}
    private static void spawn(Entity e,ExternalDeferredIdentityGameTests.Fixture f,BlockPos p){e.moveTo(p.getCenter());e.setNoGravity(true);check(f.level.addFreshEntity(e),"native moving container added");}
    private static Map<CanvasItemLocationStore.Location,Set<UUID>> known(ExternalDeferredIdentityGameTests.Fixture f)throws Exception{return new CanvasItemLocationStore(f.queue).locations(Set.of(identity(f.source)));}
    @GameTest(template="empty",batch="moving_container_transfer",timeoutTicks=55)
    public static void native_cart_transfers_and_motion_preserve_nested_source_across_queue_reload(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);var cart=Objects.requireNonNull(EntityType.CHEST_MINECART.create(f.level));var hopper=Objects.requireNonNull(EntityType.HOPPER_MINECART.create(f.level));
        Runnable close=()->{cart.clearContent();hopper.clearContent();cart.discard();hopper.discard();f.close();};
        try{
            var pos=h.absolutePos(new BlockPos(1,2,1));spawn(cart,f,pos);spawn(hopper,f,pos.east(2));f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var box=new ItemStack(Items.SHULKER_BOX);box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(f.source,new ItemStack(Items.DIAMOND,3))));
            check(HopperBlockEntity.addItem(null,cart,box,null).isEmpty(),"native insertion into unopened chest cart");check(known(f).keySet().stream().allMatch(l->l.entity()!=null&&l.entity().id().equals(cart.getUUID())),"records physical cart UUID");
            var moved=cart.removeItemNoUpdate(0);check(HopperBlockEntity.addItem(cart,hopper,moved,null).isEmpty(),"native exact endpoints move into hopper cart");check(known(f).size()==1&&known(f).keySet().iterator().next().entity().id().equals(hopper.getUUID()),"old cart hint removed, actual destination retained");
            var before=Files.readAllBytes(f.queue.resolve("creator-deferred-item-locations.json"));hopper.setPos(pos.offset(5,0,0).getCenter());
            var scan=DeferredItemSources.scan(f.level.getServer(),Set.of(identity(f.source)),known(f));check(scan.complete(identity(f.source))&&scan.find(identity(f.source)).size()==1,"motion does not lose exact nested source");
            var lease=scan.find(identity(f.source)).getFirst();var original=hopper.getItem(0);hopper.setItem(0,original.copy());boolean rejected=false;try{lease.validate();}catch(IllegalStateException expected){rejected=true;}check(rejected,"slot CAS rejects an equal replacement");hopper.setItem(0,original);
            f.other.setItemInHand(InteractionHand.MAIN_HAND,f.source.copy());check(DeferredItemSources.scan(f.level.getServer(),Set.of(identity(f.source)),known(f)).find(identity(f.source)).size()==2,"moving-container candidate cannot hide online duplicate");f.other.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            CreatorWorkbenchService.start(f.level.getServer(),f.queue);check(Arrays.equals(before,Files.readAllBytes(f.queue.resolve("creator-deferred-item-locations.json"))),"movement and queue reload do not rewrite UUID hints");
            f.later(8,()->{try{var contents=Objects.requireNonNull(hopper.getItem(0).get(DataComponents.CONTAINER));check(f.world()==1&&ExternalDeferredIdentityGameTests.value(contents.getStackInSlot(0))==11,"delayed output reaches only original in moving hopper cart");check(contents.getStackInSlot(1).getCount()==3&&BlueprintDeferredRuntime.rows().isEmpty(),"nested sibling and exactly-once completion");RealityMod.LOGGER.info("MOVING_CONTAINER_TRANSFER_PASS native chest/hopper minecart insertion, movement, original UUID, nested CAS, duplicates, reload and no per-position index writes");h.succeed();}finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
    @GameTest(template="empty",batch="moving_container_reload",timeoutTicks=65)
    public static void closed_boat_unload_and_entity_reload_never_use_another_boat(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);var boat=new net.minecraft.world.entity.vehicle.ChestBoat[]{Objects.requireNonNull(EntityType.CHEST_BOAT.create(f.level))};var neighbor=Objects.requireNonNull(EntityType.CHEST_BOAT.create(f.level));
        Runnable close=()->{boat[0].clearContent();neighbor.clearContent();boat[0].discard();neighbor.discard();f.close();};
        try{
            var pos=h.absolutePos(new BlockPos(1,2,1));spawn(boat[0],f,pos);spawn(neighbor,f,pos.east(2));f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);boat[0].setItem(4,f.source);
            f.other.setPos(pos.getCenter());f.other.containerMenu=ChestMenu.threeRows(101,f.other.getInventory(),boat[0]);f.other.doCloseContainer();
            check(known(f).size()==1&&known(f).keySet().iterator().next().entity().id().equals(boat[0].getUUID()),"native close records original boat without retaining its menu");
            var saved=new CompoundTag();boat[0].save(saved);boat[0].remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);CreatorWorkbenchService.start(f.level.getServer(),f.queue);
            f.later(7,()->{try{
                check(f.world()==0&&BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().noneMatch(t->t.destroyed()),"unloaded source waits, not destruction or another empty boat");
                var restored=Objects.requireNonNull(EntityType.CHEST_BOAT.create(f.level));restored.load(saved);restored.setPos(pos.east(4).getCenter());restored.setNoGravity(true);check(f.level.addFreshEntity(restored),"same UUID boat reloads at new position");boat[0]=restored;
                var oldHint=known(f).keySet().iterator().next();var staleDimension=new CanvasItemLocationStore.Location("minecraft:the_nether",oldHint.entity().id(),oldHint.entity().type());var observed=DeferredItemSources.scan(f.level.getServer(),Set.of(identity(f.source)),Map.of(staleDimension,Set.of(identity(f.source))));
                check(observed.complete(identity(f.source))&&observed.find(identity(f.source)).size()==1&&observed.observations().get(staleDimension).isEmpty(),"UUID lookup finds loaded source across stale dimension hints without chunk loads");
            }catch(Exception error){throw new RuntimeException(error);}});
            f.later(36,()->{try{check(f.world()==1&&ExternalDeferredIdentityGameTests.value(boat[0].getItem(4))==11,"reloaded boat owns delayed write");check(neighbor.isEmpty()&&BlueprintDeferredRuntime.rows().isEmpty(),"other boat not borrowed and no duplicated effect");RealityMod.LOGGER.info("MOVING_CONTAINER_RELOAD_PASS native close, UUID hint, unload preserves pending source, recreated boat, moved position, stale-dimension lookup and original-only writeback");h.succeed();}finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
}
