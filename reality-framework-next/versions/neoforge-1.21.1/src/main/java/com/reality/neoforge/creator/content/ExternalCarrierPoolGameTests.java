package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.trigger.ExternalDeferredIdentityGameTests;

import com.reality.core.event.EventType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_carrier_pool_qa") @PrefixGameTestTemplate(false)
public final class ExternalCarrierPoolGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    private static void use(ExternalDeferredIdentityGameTests.Fixture f,ItemStack stack){
        f.actor.setItemInHand(InteractionHand.MAIN_HAND,stack);
        BlueprintFunctionRuntime.event(f.level,f.actor,stack,EventType.ON_USE_AIR,"pool:"+UUID.randomUUID());
    }
    @GameTest(template="empty",batch="carrier_pool",timeoutTicks=80)
    public static void repeated_acceptance_reuses_native_carriers_and_rechecks_their_live_identity(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{for(var raw:ExternalEntityEventGameTests.board(doc).getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.has("mounts"))n.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",5);}});
        var mobs=new ArrayList<Entity>();var originals=new ArrayList<ItemStack>();var dropped=new net.minecraft.world.entity.item.ItemEntity[1];
        Runnable close=()->{mobs.forEach(Entity::discard);f.close();};
        try{
            var pos=h.absolutePos(new BlockPos(1,2,1));
            for(int i=0;i<96;i++){var pig=Objects.requireNonNull(EntityType.PIG.create(f.level));pig.setNoAi(true);pig.setNoGravity(true);pig.setInvulnerable(true);pig.moveTo(pos.getCenter().add(0,i*0.02,0));check(f.level.addFreshEntity(pig),"unrelated real mob added");mobs.add(pig);}
            // This carrier initially has no mod identity, and is never re-joined after mutation.
            var carrier=f.drop(new ItemStack(Items.STICK),2);
            check(BlueprintDeferredRuntime.carrierWorldScanCount()==0,"no physical wait means no lazy bootstrap");
            f.start();long worldVisits=BlueprintDeferredRuntime.carrierWorldVisitCount();
            check(BlueprintDeferredRuntime.carrierWorldScanCount()==1&&worldVisits>=96,"first physical wait seeds native carriers once");
            f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.actor.getInventory().setItem(20,f.source);originals.add(f.source);
            for(int i=1;i<=16;i++){
                var stack=f.source.copy();CustomData.update(DataComponents.CUSTOM_DATA,stack,n->n.putUUID("reality:holder_id",UUID.randomUUID()));
                use(f,stack);f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.actor.getInventory().setItem(i,stack);originals.add(stack);
            }
            var duplicate=f.source.copy();CustomData.update(DataComponents.CUSTOM_DATA,duplicate,n->n.putUUID("reality:holder_id",UUID.randomUUID()));
            carrier.setItem(duplicate.copy());use(f,duplicate);
            check(BlueprintDeferredRuntime.rows().size()==36,"18 actual inputs accepted as independent two-branch waits");
            long carrierVisits=BlueprintDeferredRuntime.carrierDiscoveryVisitCount();
            check(BlueprintDeferredRuntime.carrierWorldScanCount()==1&&BlueprintDeferredRuntime.carrierWorldVisitCount()==worldVisits,"new item identities do not rescan unrelated world entities");
            f.later(8,()->{
                check(f.world()==17&&originals.stream().allMatch(s->ExternalDeferredIdentityGameTests.value(s)==11),"17 unique originals settle without scanning all mobs again");
                check(BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().allMatch(t->t.error().contains("身份歧义")&&!t.destroyed()),"mutated pre-existing carrier is discovered and duplicate identity pauses both branches");
                check(BlueprintDeferredRuntime.carrierDiscoveryVisitCount()==carrierVisits,"ordinary ticks and shrinking queue do not rescan even the carrier pool");
                carrier.discard();
            });
            f.later(32,()->{try{
                check(f.world()==18&&ExternalDeferredIdentityGameTests.value(duplicate)==11&&BlueprintDeferredRuntime.rows().isEmpty(),"original evidence resumes after actual duplicate carrier leaves");
                use(f,duplicate);f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);dropped[0]=f.drop(duplicate,4);
                CreatorWorkbenchService.start(f.level.getServer(),f.queue);
                check(BlueprintDeferredRuntime.carrierWorldScanCount()==1,"queue restart bootstraps already loaded item carriers once");
            }catch(Exception error){throw new RuntimeException(error);}});
            f.later(44,()->{try{
                check(f.world()==19&&ExternalDeferredIdentityGameTests.value(dropped[0].getItem())==12&&BlueprintDeferredRuntime.rows().isEmpty(),"loaded ground original settles once after queue reload");
                check(BlueprintDeferredRuntime.carrierWorldScanCount()==1,"reload completion did not repeat bootstrap");
                RealityMod.LOGGER.info("DEFERRED_CARRIER_POOL_PASS 96 unrelated mobs; 18 accepted identities; one world bootstrap; live payload mutation, duplicate pause/resume, no sleeping scans and loaded-ground restart");h.succeed();
            }finally{close.run();}});
        }catch(Throwable error){close.run();throw error;}
    }
}
