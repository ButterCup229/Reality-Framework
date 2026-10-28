package com.reality.neoforge.item.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import java.util.Map;
import java.util.WeakHashMap;

/** Middle-click returns an authored item, never the apparent block or a copied live holder. */
public final class BlueprintPickBlock {
    private static final Map<ServerPlayer,Long> LAST_PICK=new WeakHashMap<>();
    private BlueprintPickBlock(){}

    public static boolean pick(ServerPlayer player,BlockPos pos){
        var level=player.serverLevel();
        if(!player.isAlive()||player.isSpectator()||!player.canInteractWithBlock(pos,0)||!level.hasChunkAt(pos))return false;
        long now=level.getGameTime();if(LAST_PICK.getOrDefault(player,Long.MIN_VALUE)==now)return false;LAST_PICK.put(player,now);
        // The server repeats the outline ray, including the player's target restrictions.
        var ray=player.pick(player.blockInteractionRange(),1,false);
        if(!(ray instanceof BlockHitResult hit)||hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(pos))return false;
        if(!(level.getBlockEntity(pos) instanceof BlueprintBlockEntity block))return false;
        var flow=block.definition().orElse(null);var view=block.resolve(player);
        if(flow==null||view==null||!flow.properties(view).visible()||!flow.properties(view).interactable())return false;
        var source=block.source();var item=BlueprintItem.definition(source,level).orElse(null);
        if(item==null||!item.id().equals(block.itemId()))return false;
        String reference=BlueprintItemOverrides.reference(source);
        var inventory=player.getInventory();int slot=-1;
        // Prefer the held instance, then existing inventory items. Instance values/damage are
        // irrelevant to selecting the same authored type, and are never replaced or reset.
        for(int offset=0;offset<inventory.items.size();offset++){
            int candidate=(inventory.selected+offset)%inventory.items.size();var stack=inventory.getItem(candidate);
            if(BlueprintItem.id(stack).filter(item.id()::equals).isPresent()&&BlueprintItemOverrides.reference(stack).equals(reference)){slot=candidate;break;}
        }
        if(slot<0){
            if(!player.isCreative())return false;
            slot=inventory.getFreeSlot();
            if(slot<0){player.displayClientMessage(Component.literal("背包已满，请留一个空位再中键取物；现有物品未覆盖"),true);return false;}
            // Initial values and individual identity come from the authoritative definition.
            // No source holder UUID, pending event, block value or container content is copied.
            ItemStack fresh=BlueprintItem.create(item);
            if(!reference.isEmpty()){BlueprintItemOverrides.applyReference(fresh,reference,item);BlueprintItemOverrides.sync(player);}
            inventory.setItem(slot,fresh);
        }
        if(Inventory.isHotbarSlot(slot))inventory.selected=slot;
        else inventory.pickSlot(slot);
        inventory.setChanged();player.containerMenu.broadcastChanges();
        player.connection.send(new ClientboundSetCarriedItemPacket(inventory.selected));
        return true;
    }
}
