package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.trigger.ExternalDeferredIdentityGameTests;

import com.reality.core.event.EventType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime;
import com.reality.neoforge.mixin.ItemEntityDataAccessor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@net.neoforged.fml.common.EventBusSubscriber(modid="reality")
@GameTestHolder("reality_dropped_container_qa") @PrefixGameTestTemplate(false)
public final class ExternalDroppedContainerGameTests {
    private static ItemEntity watching;
    private static boolean dirtyNestedValue;
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void afterDeferredTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        var item=watching;if(item==null)return;if(item.isRemoved()){watching=null;return;}
        // The vanilla tracker consumes dirty data on the following world tick. Inspect the
        // just-committed native snapshot, not a flag several ticks after it was already sent.
        var dirty=item.getEntityData().packDirty();
        if(dirty!=null&&dirty.stream().anyMatch(v->v.id()==ItemEntityDataAccessor.reality$itemData().id()&&v.value() instanceof ItemStack s&&s.has(DataComponents.BUNDLE_CONTENTS)&&!s.get(DataComponents.BUNDLE_CONTENTS).isEmpty()&&ExternalDeferredIdentityGameTests.value(child(s))==11))dirtyNestedValue=true;
    }
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    private static UUID identity(ItemStack stack){var n=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();return n.hasUUID("reality:holder_id")?n.getUUID("reality:holder_id"):null;}
    private static ItemStack child(ItemStack stack){return stack.get(DataComponents.BUNDLE_CONTENTS).getItemUnsafe(0);}
    private static void use(ExternalDeferredIdentityGameTests.Fixture f,ItemStack stack){f.actor.setItemInHand(InteractionHand.MAIN_HAND,stack);BlueprintFunctionRuntime.event(f.level,f.actor,stack,EventType.ON_USE_AIR,"dropped-container:"+UUID.randomUUID());}
    @GameTest(template="empty",batch="dropped_container",timeoutTicks=70)
    public static void dropped_bundle_original_is_writable_synced_and_survives_native_container_destruction(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{for(var raw:ExternalEntityEventGameTests.board(doc).getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.has("mounts"))n.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",6);}});
        var surviving=new ItemEntity[1];
        try{
            var id=identity(f.source);f.start();var bag=new ItemStack(Items.BUNDLE);var insert=new BundleContents.Mutable(BundleContents.EMPTY);
            check(insert.tryInsert(f.source)==1,"accepted original enters native bundle");bag.set(DataComponents.BUNDLE_CONTENTS,insert.toImmutable());var before=bag.copy();
            f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var ground=f.drop(bag,3);ground.getEntityData().packDirty();watching=ground;dirtyNestedValue=false;CreatorWorkbenchService.start(f.level.getServer(),f.queue);
            f.later(14,()->{
                check(ground.getItem()==bag&&f.world()==1&&ExternalDeferredIdentityGameTests.value(child(bag))==11&&id.equals(identity(child(bag)))&&BlueprintDeferredRuntime.rows().isEmpty(),"loaded dropped bundle original settles after queue restart without replacing root");
                check(dirtyNestedValue,"native item data marked dirty with updated nested value");watching=null;
                check(ExternalDeferredIdentityGameTests.value(child(before))==10,"previous immutable bundle snapshot unchanged");
                var take=new BundleContents.Mutable(bag.get(DataComponents.BUNDLE_CONTENTS));var original=take.removeOne();bag.set(DataComponents.BUNDLE_CONTENTS,take.toImmutable());use(f,original);
                var put=new BundleContents.Mutable(BundleContents.EMPTY);check(put.tryInsert(original)==1,"second accepted original re-enters same ground carrier");bag.set(DataComponents.BUNDLE_CONTENTS,put.toImmutable());f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                check(ground.hurt(f.level.damageSources().lava(),100)&&ground.isRemoved(),"native damage destroys outer bundle");
                check(BlueprintDeferredRuntime.rows().stream().noneMatch(t->t.destroyed()),"outer container destruction does not assume its spilled original died");
                surviving[0]=f.level.getEntitiesOfClass(ItemEntity.class,ground.getBoundingBox().inflate(5)).stream().filter(e->id.equals(identity(e.getItem()))).findFirst().orElseThrow();surviving[0].setNoGravity(true);surviving[0].setNeverPickUp();f.drops.add(surviving[0]);
            });
            f.later(30,()->{
                check(f.world()==2&&ExternalDeferredIdentityGameTests.value(surviving[0].getItem())==12&&id.equals(identity(surviving[0].getItem()))&&BlueprintDeferredRuntime.rows().isEmpty(),"native spilled original keeps identity and completes existing wait once");
                var original=surviving[0].getItem();surviving[0].setItem(ItemStack.EMPTY);surviving[0].discard();use(f,original);f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);surviving[0]=f.drop(original,4);f.other.setItemInHand(InteractionHand.MAIN_HAND,original.copy());
            });
            f.later(42,()->{try{
                check(f.world()==2&&ExternalDeferredIdentityGameTests.value(surviving[0].getItem())==12&&BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().allMatch(t->t.error().contains("身份歧义")&&!t.destroyed()),"unified ground lease does not double-count itself or choose between true inventory/ground duplicates");
                RealityMod.LOGGER.info("DEFERRED_DROPPED_CONTAINER_PASS nested ground lease; native dirty item packet; immutable snapshot; original spill after bundle destruction; exact UUID and duplicate source freeze");h.succeed();
            }finally{watching=null;f.close();}});
        }catch(Throwable error){watching=null;f.close();throw error;}
    }
}
