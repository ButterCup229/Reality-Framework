package com.reality.neoforge.item.blueprint;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.Set;
import net.minecraft.world.inventory.AbstractContainerMenu;
/** Vanilla move order and callbacks, using remaining capacity instead of overflowing count sums. */
public final class BlueprintStackTransfer {
    private BlueprintStackTransfer(){}
    public static boolean move(List<Slot> slots,ItemStack source,int start,int end,boolean reverse){
        boolean changed=false;int step=reverse?-1:1,first=reverse?end-1:start;
        if(source.isStackable())for(int i=first;!source.isEmpty()&&i>=start&&i<end;i+=step){
            var slot=slots.get(i);var target=slot.getItem();
            if(target.isEmpty()||!ItemStack.isSameItemSameComponents(source,target))continue;
            int moved=(int)Math.min(source.getCount(),Math.max(0L,(long)slot.getMaxStackSize(target)-target.getCount()));
            if(moved>0){target.grow(moved);source.shrink(moved);slot.setChanged();changed=true;}
        }
        if(!source.isEmpty())for(int i=first;i>=start&&i<end;i+=step){var slot=slots.get(i);
            if(slot.getItem().isEmpty()&&slot.mayPlace(source)){slot.setByPlayer(source.split(Math.min(source.getCount(),slot.getMaxStackSize(source))));slot.setChanged();changed=true;break;}
        }
        return changed;
    }

    /** Exact remaining capacity is also used by the client drag preview. */
    public static int dragAddition(Slot slot, ItemStack stack, int share) {
        int capacity = Math.min(stack.getMaxStackSize(), slot.getMaxStackSize(stack));
        return (int) Math.min(share, Math.max(0L, (long) capacity - slot.getItem().getCount()));
    }

    public static void distribute(AbstractContainerMenu menu, Set<Slot> slots, int type) {
        ItemStack carried = menu.getCarried();
        int remaining = carried.getCount();
        int share = AbstractContainerMenu.getQuickCraftPlaceCount(slots, type, carried);
        for (Slot slot : slots) {
            if (slot == null || !AbstractContainerMenu.canItemQuickReplace(slot, carried, true)
                    || !slot.mayPlace(carried) || !menu.canDragTo(slot)
                    || (type != 2 && carried.getCount() < slots.size())) continue;
            int moved = dragAddition(slot, carried, share);
            if (type != 2) moved = Math.min(moved, remaining);
            slot.setByPlayer(carried.copyWithCount(slot.getItem().getCount() + moved));
            if (type != 2) remaining -= moved;
        }
        menu.setCarried(type == 2 ? ItemStack.EMPTY : carried.copyWithCount(remaining));
    }
}
