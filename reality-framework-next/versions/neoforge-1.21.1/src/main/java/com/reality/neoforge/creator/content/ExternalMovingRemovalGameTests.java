package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.trigger.ExternalDeferredIdentityGameTests;

import com.reality.common.creator.trigger.CanvasItemLocationStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_moving_removal_qa") @PrefixGameTestTemplate(false)
public final class ExternalMovingRemovalGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="moving_removal",timeoutTicks=60)
    public static void native_cart_destruction_retires_only_the_location_not_the_dropped_original(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{for(var raw:ExternalEntityEventGameTests.board(doc).getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.has("mounts"))n.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",10);}});
        var carts=new MinecartChest[]{Objects.requireNonNull(EntityType.CHEST_MINECART.create(f.level))};var pos=h.absolutePos(new BlockPos(1,2,1));var drops=new ArrayList<ItemEntity>();
        Runnable close=()->{carts[0].clearContent();carts[0].discard();drops.forEach(ItemEntity::discard);f.close();};
        try{
            carts[0].moveTo(pos.getCenter());carts[0].setNoGravity(true);check(f.level.addFreshEntity(carts[0]),"real cart added");f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.actor.setPos(pos.east(10).getCenter());f.other.setPos(pos.east(12).getCenter());
            var id=f.source.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id");check(HopperBlockEntity.addItem(null,carts[0],f.source,null).isEmpty(),"original in observed cart");
            var saved=new CompoundTag();carts[0].save(saved);carts[0].remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            check(new CanvasItemLocationStore(f.queue).locations(Set.of(id)).size()==1,"unload event does not retire the hint");
            f.later(3,()->{var restored=Objects.requireNonNull(EntityType.CHEST_MINECART.create(f.level));restored.load(saved);restored.setNoGravity(true);check(f.level.addFreshEntity(restored),"same cart loaded");carts[0]=restored;});
            f.later(5,()->{try{
                carts[0].destroy(f.level.damageSources().generic());if(!carts[0].isRemoved())carts[0].remove(Entity.RemovalReason.KILLED);
                check(new CanvasItemLocationStore(f.queue).locations(Set.of(id)).isEmpty(),"native permanent removal retires old UUID hint");
                for(var entity:f.level.getEntitiesOfClass(ItemEntity.class,new net.minecraft.world.phys.AABB(pos).inflate(5))){entity.setNoGravity(true);entity.setNeverPickUp();drops.add(entity);}
                check(drops.stream().anyMatch(e->id.equals(e.getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().hasUUID("reality:holder_id")?e.getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id"):null)),"native inventory drop retains original identity");
                check(BlueprintDeferredRuntime.rows().stream().noneMatch(t->t.destroyed()),"container destruction does not claim dropped item was destroyed");CreatorWorkbenchService.start(f.level.getServer(),f.queue);
            }catch(Exception error){throw new RuntimeException(error);}});
            f.later(16,()->{try{var original=drops.stream().filter(e->!e.getItem().isEmpty()&&e.getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().hasUUID("reality:holder_id")).findFirst().orElseThrow();check(id.equals(original.getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id")),"uniquely located NBT-reloaded original keeps its accepted identity across sibling branches");check(f.world()==1&&ExternalDeferredIdentityGameTests.value(original.getItem())==11&&BlueprintDeferredRuntime.rows().isEmpty(),"ground original completes after native container destruction and reload: world="+f.world()+", value="+ExternalDeferredIdentityGameTests.value(original.getItem())+", removed="+original.isRemoved()+", registered="+(f.level.getEntity(original.getUUID())==original)+", count="+original.getItem().getCount()+", tasks="+BlueprintDeferredRuntime.rows().size());RealityMod.LOGGER.info("MOVING_CONTAINER_REMOVAL_PASS unload keeps hints; native cart destruction/drop retires container only; reloaded ground original keeps identity; sibling outputs settle once");h.succeed();}finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
}
