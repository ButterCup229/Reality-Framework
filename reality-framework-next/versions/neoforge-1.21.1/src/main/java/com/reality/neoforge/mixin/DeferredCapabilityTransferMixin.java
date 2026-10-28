package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.DeferredItemSources;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.*;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge's native hopper/dropper path often bypasses HopperBlockEntity.addItem.
 * Third-party private handlers are not adopted as writable sources by these hints. */
@Mixin(value=VanillaInventoryCodeHooks.class,remap=false)
public abstract class DeferredCapabilityTransferMixin {
    @WrapMethod(method="insertHook")
    private static boolean reality$insert(HopperBlockEntity hopper,Operation<Boolean> original){
        boolean watched=BlueprintDeferredRuntime.watchesTransfer(hopper);
        boolean moved=original.call(hopper);
        if(moved&&watched){
            var to=hopper.getBlockPos().relative(hopper.getBlockState().getValue(HopperBlock.FACING));
            BlueprintDeferredRuntime.transferred(hopper,DeferredItemSources.loadedContainer(hopper.getLevel(),to));
        }
        return moved;
    }
    @WrapMethod(method="extractHook")
    private static Boolean reality$extract(Level level,Hopper hopper,Operation<Boolean> original){
        Boolean moved=original.call(level,hopper);
        if(Boolean.TRUE.equals(moved)&&BlueprintDeferredRuntime.watchesTransfer(hopper)){
            var from=BlockPos.containing(hopper.getLevelX(),hopper.getLevelY()+1,hopper.getLevelZ());
            BlueprintDeferredRuntime.transferred(DeferredItemSources.loadedContainer(level,from),hopper);
        }
        return moved;
    }
    @WrapMethod(method="dropperInsertHook")
    private static boolean reality$dropper(Level level,BlockPos pos,DispenserBlockEntity dropper,int slot,ItemStack stack,Operation<Boolean> original){
        int count=stack.getCount();boolean watched=BlueprintDeferredRuntime.watchesTransfer(stack);
        boolean fallback=original.call(level,pos,dropper,slot,stack);
        if(!fallback&&watched&&dropper.getItem(slot).getCount()<count){
            var to=pos.relative(dropper.getBlockState().getValue(DropperBlock.FACING));
            BlueprintDeferredRuntime.transferred(dropper,DeferredItemSources.loadedContainer(level,to));
        }
        return fallback;
    }
}
