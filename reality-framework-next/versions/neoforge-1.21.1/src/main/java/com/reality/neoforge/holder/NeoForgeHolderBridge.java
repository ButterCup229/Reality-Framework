package com.reality.neoforge.holder;

import com.reality.common.holder.VariableHolderService;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.world.item.component.CustomData;

/**
 * Bridges Minecraft game objects (players, entities, item stacks, world levels)
 * to Reality Framework {@link VariableHolder} instances.
 */
public class NeoForgeHolderBridge {

    private final VariableHolderService holderService;
    private final NeoForgePlayerStateManager playerStateManager;
    private final Map<ItemStack, String> itemIds = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<String, WeakReference<ItemStack>> itemOwners = new java.util.concurrent.ConcurrentHashMap<>();
    private net.minecraft.server.MinecraftServer worldServer;
    private VariableHolder nativeWorld;

    public NeoForgeHolderBridge(VariableHolderService holderService) {
        this(holderService, null);
    }

    public NeoForgeHolderBridge(VariableHolderService holderService, NeoForgePlayerStateManager playerStateManager) {
        this.holderService = Objects.requireNonNull(holderService, "holderService must not be null");
        this.playerStateManager = playerStateManager;
        if(holderService.getWorldHolder() instanceof com.reality.core.holder.SimpleVariableHolder world)world.clock(()->{var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();return server==null?0:server.overworld().getGameTime();});
    }

    public VariableHolder ofPlayer(ServerPlayer player) {
        if (player == null) return null;
        List<String> tags = new ArrayList<>(player.getTags());
        if (playerStateManager != null && playerStateManager.getPlayerStateService() != null) {
            return holderService.registerHolder(new NeoForgePlayerVariableHolder(player, playerStateManager), tags);
        }
        return holderService.getOrCreateHolder(HolderType.PLAYER, player.getStringUUID(), tags);
    }

    public VariableHolder ofEntity(Entity entity) {
        if (entity == null) return null;
        if(entity instanceof ServerPlayer player)return ofPlayer(player);
        List<String> tags = new ArrayList<>(entity.getTags());
        var existing=holderService.getHolder(HolderType.ENTITY,entity.getStringUUID());
        if(existing instanceof NeoForgeEntityVariableHolder holder&&holder.nativeEntity()==entity){
            holderService.applyAutoBindings(holder,tags);return holder;
        }
        return holderService.registerHolder(new NeoForgeEntityVariableHolder(
                entity,
                variableId -> playerStateManager == null
                        ? java.util.Optional.empty()
                        : playerStateManager.getVariableRegistry().find(variableId),
                playerStateManager != null
        ), tags);
    }

    /** Constant-time idle check; no scan of all entities or modifier lists every tick. */
    public void tickEntityStatuses(Entity entity){
        if(entity.level().isClientSide()||entity instanceof ServerPlayer||!entity.getPersistentData().contains("reality:temporary_modifiers"))return;
        var existing=holderService.getHolder(HolderType.ENTITY,entity.getStringUUID());
        var holder=existing instanceof NeoForgeEntityVariableHolder h&&h.nativeEntity()==entity?h:ofEntity(entity);
        if(holder instanceof NeoForgeEntityVariableHolder actual)actual.tickStatuses();
    }

    public VariableHolder ofItemStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount()!=1) return null;
        // Merely equipping/picking up/using a plain crafted stack must not create a UUID or state.
        if(stack.getItem() instanceof com.reality.neoforge.item.blueprint.BlueprintItem
                &&!com.reality.neoforge.item.blueprint.BlueprintStacks.individual(stack))return null;
        // Per-instance variables cannot be made truthful for a stack that can
        // merge or split. Such stacks are intentionally not eligible holders.
        if (stack.getMaxStackSize() > 1) return null;
        String instanceId = ensureItemId(stack);
        List<String> tags = new ArrayList<>();
        stack.getTags().forEach(tagKey -> tags.add(tagKey.location().toString()));
        NeoForgeItemStackVariableHolder holder = new NeoForgeItemStackVariableHolder(
                stack,
                instanceId,
                variableId -> playerStateManager == null
                        ? java.util.Optional.empty()
                        : playerStateManager.getVariableRegistry().find(variableId),
                playerStateManager != null
        );
        holderService.applyAutoBindings(holder, tags);
        return holder;
    }

    /** Retire a proven old in-memory incarnation, e.g. a server-owned potion payload
     * before NBT reload. Do not use for arbitrary inventory copies or transfers: a
     * still-live copy must continue to receive an independent identity. */
    public void retireItemStack(ItemStack stack) {
        String id=itemIds.remove(stack);if(id==null)return;
        var owner=itemOwners.get(id);if(owner!=null&&owner.get()==stack)itemOwners.remove(id);
    }

    public VariableHolder ofLevel(Level level) {
        if(level==null||level.isClientSide()||level.getServer()==null)return holderService.getWorldHolder();
        if(worldServer!=level.getServer()){worldServer=level.getServer();nativeWorld=new NeoForgeWorldVariableHolder(worldServer,holderService.getWorldHolder());}
        return nativeWorld;
    }

    public VariableHolderService getHolderService() {
        return holderService;
    }

    private String ensureItemId(ItemStack stack) {
        String known = itemIds.get(stack);
        if (known != null) {
            return known;
        }

        CustomData existing = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag data = existing.copyTag();
        String itemId = data.hasUUID(NeoForgeItemStackVariableHolder.HOLDER_ID_KEY)
                ? data.getUUID(NeoForgeItemStackVariableHolder.HOLDER_ID_KEY).toString()
                : UUID.randomUUID().toString();

        WeakReference<ItemStack> currentOwner = itemOwners.get(itemId);
        var previousOwner=currentOwner==null?null:currentOwner.get();
        if (previousOwner != null && previousOwner != stack && !previousOwner.isEmpty()) {
            // Copy policy: retain the copied value snapshot but assign an
            // independent identity only when both stacks still contain items.
            // Vanilla split-all / toss / pickup empties the old stack: that is a move.
            itemId = UUID.randomUUID().toString();
        }

        UUID uuid = UUID.fromString(itemId);
        CustomData.update(DataComponents.CUSTOM_DATA, stack,
                tag -> tag.putUUID(NeoForgeItemStackVariableHolder.HOLDER_ID_KEY, uuid));
        itemIds.put(stack, itemId);
        itemOwners.put(itemId, new WeakReference<>(stack));
        return itemId;
    }
}
