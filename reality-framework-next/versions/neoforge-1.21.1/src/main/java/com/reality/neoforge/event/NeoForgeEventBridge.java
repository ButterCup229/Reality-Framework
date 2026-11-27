package com.reality.neoforge.event;

import com.reality.common.event.EventDispatcher;
import com.reality.common.scheduler.GlobalSchedulerService;
import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import com.reality.neoforge.holder.NeoForgeHolderBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.UseAnim;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.Objects;

/**
 * Subscribes to Minecraft and NeoForge game events and translates them
 * into Reality Framework {@link EventContext} dispatches.
 * Fulfills T18 Sections 13, 14, 15, 16, 50.
 */
public class NeoForgeEventBridge {

    private final EventDispatcher dispatcher;
    private final GlobalSchedulerService scheduler;
    private final NeoForgeHolderBridge holderBridge;

    public NeoForgeEventBridge(EventDispatcher dispatcher, GlobalSchedulerService scheduler, NeoForgeHolderBridge holderBridge) {
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher must not be null");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler must not be null");
        this.holderBridge = Objects.requireNonNull(holderBridge, "holderBridge must not be null");
    }

    private void dispatch(EventContext context) {
        com.reality.neoforge.creator.editor.CreatorWorkbenchService.event(context);
        dispatcher.dispatch(context);
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()||event.isCanceled()) return;

        LivingEntity deceased = event.getEntity();
        if(deceased instanceof ServerPlayer player){
            dispatch(EventContext.builder(EventType.ON_DEATH,"player_death")
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(player.getMainHandItem(),player.level(),player))
                    .withExecutor(holderBridge.ofPlayer(player)).withTarget(holderBridge.ofPlayer(player))
                    .withHeldItem(holderBridge.ofItemStack(player.getMainHandItem())).withWorld(holderBridge.ofLevel(player.level()))
                    .withGameTime(player.level().getGameTime()).withDeduplicationKey(player.getStringUUID()+":"+player.level().getGameTime()).build());
        }
        if (event.getSource().getEntity() instanceof ServerPlayer killer) {
            EventContext context = EventContext.builder(EventType.ON_KILL_ENTITY, entityTypeId(deceased))
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(killer.getMainHandItem(),killer.level(),killer).withPosition("target",deceased))
                    .withObserver(holderBridge.ofPlayer(killer))
                    .withExecutor(holderBridge.ofPlayer(killer))
                    .withTarget(deceased instanceof ServerPlayer targetPlayer?holderBridge.ofPlayer(targetPlayer):holderBridge.ofEntity(deceased))
                    .withHeldItem(holderBridge.ofItemStack(killer.getMainHandItem()))
                    .withWorld(holderBridge.ofLevel(killer.level()))
                    .withGameTime(killer.level().getGameTime())
                    .withDeduplicationKey(deceased.getStringUUID() + ":" + killer.level().getGameTime())
                    .build();

            dispatch(context);
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingDamageEvent.Post event) {
        if (event.getEntity().level().isClientSide()||event.getNewDamage()<=0) return;

        LivingEntity victim = event.getEntity();
        if (event.getSource().getEntity() instanceof ServerPlayer attacker) {
            EventContext context = EventContext.builder(EventType.ON_DAMAGE, entityTypeId(victim))
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(attacker.getMainHandItem(),attacker.level(),attacker).withPosition("target",victim))
                    .withObserver(holderBridge.ofPlayer(attacker))
                    .withExecutor(holderBridge.ofPlayer(attacker))
                    .withTarget(victim instanceof ServerPlayer targetPlayer?holderBridge.ofPlayer(targetPlayer):holderBridge.ofEntity(victim))
                    .withHeldItem(holderBridge.ofItemStack(attacker.getMainHandItem()))
                    .withWorld(holderBridge.ofLevel(attacker.level()))
                    .withGameTime(attacker.level().getGameTime())
                    .withAttribute("damage_amount", (double) event.getNewDamage())
                    .build();

            dispatch(context);
        }

        if (victim instanceof ServerPlayer playerVictim) {
            EventContext context = EventContext.builder(EventType.ON_DAMAGED, entityTypeId(victim))
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(playerVictim.getMainHandItem(),playerVictim.level(),playerVictim).withPosition("target",victim))
                    .withExecutor(holderBridge.ofPlayer(playerVictim))
                    .withHeldItem(holderBridge.ofItemStack(playerVictim.getMainHandItem()))
                    .withObserver(holderBridge.ofPlayer(playerVictim))
                    .withTarget(holderBridge.ofPlayer(playerVictim))
                    .withSource(holderBridge.ofEntity(event.getSource().getEntity()))
                    .withWorld(holderBridge.ofLevel(playerVictim.level()))
                    .withGameTime(playerVictim.level().getGameTime())
                    .withAttribute("damage_amount", (double) event.getNewDamage())
                    .build();

            dispatch(context);
        }
    }

    @SubscribeEvent
    public void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity().level().isClientSide()) return;

        if (event.getEntity() instanceof ServerPlayer player) {
            boolean crafted=event.getItem().getItem() instanceof com.reality.neoforge.item.blueprint.BlueprintItem;
            var completion=crafted?com.reality.neoforge.item.blueprint.BlueprintItem.takeCompletionInfo(player,event.getItem()):java.util.Optional.<com.reality.neoforge.item.blueprint.BlueprintItem.Completion>empty();
            if(crafted&&completion.isEmpty())return;
            boolean potion=completion.map(com.reality.neoforge.item.blueprint.BlueprintItem.Completion::potion).orElse(false);
            var effectStack=crafted&&!event.getResultStack().isEmpty()?event.getResultStack():event.getItem();
            String deduplicationKey=player.getStringUUID()+":"+player.level().getGameTime();
            String itemId=itemId(event.getItem());
            var types=new java.util.ArrayList<EventType>();types.add(EventType.ON_USE_COMPLETE);
            EventType completionType=switch(event.getItem().getUseAnimation()){
                case EAT->EventType.ON_EAT_COMPLETE;case DRINK->EventType.ON_DRINK_COMPLETE;
                default->event.getItem().has(net.minecraft.core.component.DataComponents.FOOD)?EventType.ON_EAT_COMPLETE:null;
            };
            if(completionType!=null)types.add(completionType);
            if(potion)types.add(EventType.ON_POTION_DRINK);
            com.reality.neoforge.item.blueprint.BlueprintEventTransaction.nativeAction(()->{
                for(var type:types){
                    var input=completionInput(player,effectStack,event,crafted);
                    if(potion)input.withPotionTarget(player,player.getUUID());
                    dispatch(EventContext.builder(type,itemId)
                        .withAttribute("studio_item_consumed",crafted&&event.getResultStack().isEmpty())
                        .withAttribute("studio_item_state",completion.map(com.reality.neoforge.item.blueprint.BlueprintItem.Completion::state)
                                .orElseGet(()->!crafted&&!com.reality.neoforge.item.blueprint.BlueprintItemOverrides.reference(effectStack).isEmpty()?java.util.Objects.toString(input.eventState(),"unavailable"):"unavailable"))
                        .withAttribute("studio_inputs",input)
                        .withObserver(holderBridge.ofPlayer(player)).withExecutor(holderBridge.ofPlayer(player))
                        .withTarget(potion?holderBridge.ofPlayer(player):null)
                        .withHeldItem(holderBridge.ofItemStack(effectStack)).withWorld(holderBridge.ofLevel(player.level()))
                        .withGameTime(player.level().getGameTime()).withDeduplicationKey(deduplicationKey).build());
                }
            });
            if(!crafted&&event.getItem().getItem() instanceof net.minecraft.world.item.PotionItem&&event.getItem().getUseAnimation()==UseAnim.DRINK)
                com.reality.neoforge.creator.rule.ExternalRuleService.nativePlayerEvent(EventType.ON_POTION_DRINK,player,deduplicationKey);
            if(crafted&&event.getResultStack().isEmpty())com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.destroyed(effectStack);
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOW)
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            dispatch(EventContext.builder(EventType.PLAYER_JOIN, "player_join")
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(net.minecraft.world.item.ItemStack.EMPTY,player.level(),player))
                    .withObserver(holderBridge.ofPlayer(player))
                    .withExecutor(holderBridge.ofPlayer(player))
                    .withWorld(holderBridge.ofLevel(player.level()))
                    .withGameTime(player.level().getGameTime())
                    .withDeduplicationKey(player.getStringUUID() + ":" + player.level().getGameTime())
                    .build());
            com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().updatePlayerTracker(player);
        }
    }

    private static com.reality.neoforge.item.blueprint.BlueprintContext completionInput(ServerPlayer player,net.minecraft.world.item.ItemStack stack,LivingEntityUseItemEvent.Finish event,boolean crafted){
        var input=new com.reality.neoforge.item.blueprint.BlueprintContext(stack,player.level(),player);
        if(crafted){boolean consumed=event.getResultStack().isEmpty();input.withCompletedUse(consumed,()->consumed?event.getResultStack().isEmpty():event.getResultStack()==stack);}
        return input;
    }

    @SubscribeEvent
    public void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            dispatch(EventContext.builder(EventType.WORLD_LOAD, "world_load")
                    .withWorld(holderBridge.ofLevel(level))
                    .withGameTime(level.getGameTime())
                    .withDeduplicationKey(level.dimension().location() + ":" + level.getGameTime())
                    .build());
        }
    }

    private long lastDayNumber = -1;

    @SubscribeEvent(receiveCanceled = true)
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!event.getLevel().isClientSide()) BlockBreakTransactions.capture(event,this::dispatch);
    }

    @SubscribeEvent(receiveCanceled = true)
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!event.getLevel().isClientSide()) PlacementTransactions.capture(event,this::dispatch);
    }

    @SubscribeEvent
    public void onItemPickup(ItemEntityPickupEvent.Post event) {
        if (event.getPlayer().level().isClientSide()) return;
        if (event.getPlayer() instanceof ServerPlayer player) {
            var original=event.getOriginalStack();var received=original;
            // Post pickup's entity stack can already be empty. Mutate the received inventory instance, not the copy.
            if(com.reality.neoforge.item.blueprint.BlueprintItem.id(original).isPresent()){
                var exact=com.reality.neoforge.item.blueprint.BlueprintStacks.findOwnedInstance(player,original);if(!exact.isEmpty())received=exact;
            }else for(var candidate:player.getInventory().items)if(!candidate.isEmpty()&&net.minecraft.world.item.ItemStack.isSameItemSameComponents(candidate,original)){received=candidate;break;}
            String instanceKey = player.getStringUUID() + ":" + event.getItemEntity().getId() + ":" + player.level().getGameTime();
            EventContext context = EventContext.builder(EventType.ON_PICKUP, itemId(original))
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(received,player.level(),player))
                    .withObserver(holderBridge.ofPlayer(player))
                    .withExecutor(holderBridge.ofPlayer(player))
                    .withHeldItem(received==original?null:holderBridge.ofItemStack(received))
                    .withWorld(holderBridge.ofLevel(player.level()))
                    .withGameTime(player.level().getGameTime())
                    .withDeduplicationKey(instanceKey)
                    .build();
            dispatch(context);
        }
    }

    @SubscribeEvent
    public void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        if(com.reality.neoforge.item.blueprint.BlueprintStacks.sameInstance(event.getFrom(),event.getTo()))return;
        if (event.getEntity() instanceof ServerPlayer player) {
            String instanceKey = player.getStringUUID() + ":" + event.getSlot().getName() + ":" + player.level().getGameTime();
            if (!event.getTo().isEmpty()) {
                var equipped=player.getItemBySlot(event.getSlot());
                EventContext equipContext = EventContext.builder(EventType.ON_EQUIP, itemId(event.getTo()))
                        .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(equipped,player.level(),player).withEquipmentSlot(event.getSlot().getName()).withSourceGuard(()->player.getItemBySlot(event.getSlot())==equipped))
                        .withObserver(holderBridge.ofPlayer(player))
                        .withExecutor(holderBridge.ofPlayer(player))
                        .withHeldItem(holderBridge.ofItemStack(player.getItemBySlot(event.getSlot())))
                        .withWorld(holderBridge.ofLevel(player.level()))
                        .withGameTime(player.level().getGameTime())
                        .withDeduplicationKey(instanceKey + ":equip")
                        .build();
                dispatch(equipContext);
            }
            if (!event.getFrom().isEmpty()) {
                var moved=com.reality.neoforge.item.blueprint.BlueprintStacks.findOwnedInstance(player,event.getFrom());
                EventContext unequipContext = EventContext.builder(EventType.ON_UNEQUIP, itemId(event.getFrom()))
                        .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(moved.isEmpty()?event.getFrom():moved,player.level(),player).withEquipmentSlot(event.getSlot().getName()).withSourceGuard(()->player.getItemBySlot(event.getSlot())!=moved))
                        .withObserver(holderBridge.ofPlayer(player))
                        .withExecutor(holderBridge.ofPlayer(player))
                        .withHeldItem(moved.isEmpty()?null:holderBridge.ofItemStack(moved))
                        .withWorld(holderBridge.ofLevel(player.level()))
                        .withGameTime(player.level().getGameTime())
                        .withDeduplicationKey(instanceKey + ":unequip")
                        .build();
                dispatch(unequipContext);
            }
        }
    }

    /** Called after the final cancellation vote, including precise interactions that do not fall back. */
    public static void settledEntityInteract(ServerPlayer player,net.minecraft.world.entity.Entity target,net.minecraft.world.InteractionHand hand) {
        if (player.level().isClientSide()) return;
        var mod=com.reality.neoforge.RealityMod.getInstance();var holderBridge=mod.getHolderBridge();
            String instanceKey = player.getStringUUID() + ":" + target.getId() + ":" + player.level().getGameTime();
            EventContext context = EventContext.builder(EventType.ON_INTERACT, entityTypeId(target))
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(player.getItemInHand(hand),player.level(),player).withPosition("target",target))
                    .withObserver(holderBridge.ofPlayer(player))
                    .withExecutor(holderBridge.ofPlayer(player))
                    .withTarget(target instanceof ServerPlayer targetPlayer?holderBridge.ofPlayer(targetPlayer):holderBridge.ofEntity(target))
                    .withHeldItem(holderBridge.ofItemStack(player.getItemInHand(hand)))
                    .withWorld(holderBridge.ofLevel(player.level()))
                    .withGameTime(player.level().getGameTime())
                    .withDeduplicationKey(instanceKey)
                    .build();
            com.reality.neoforge.creator.editor.CreatorWorkbenchService.event(context);
            mod.getEventDispatcher().dispatch(context);
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        com.reality.neoforge.creator.editor.CreatorWorkbenchService.tickWorldViews();
        scheduler.tickGameTime(1);
        net.minecraft.server.MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s != null && s.overworld() != null) {
            long day = s.overworld().getDayTime() / 24000L;
            if (lastDayNumber >= 0 && day > lastDayNumber) {
                dispatch(EventContext.builder(EventType.DAY_CHANGED, "day_changed")
                        .withWorld(holderBridge.ofLevel(s.overworld()))
                        .withGameTime(s.overworld().getGameTime())
                        .withDeduplicationKey("day:" + day)
                        .build());
            }
            lastDayNumber = day;
        }
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player instanceof ServerPlayer serverPlayer && !serverPlayer.isSpectator()) {
            if(serverPlayer.isAlive()){
                for(int slot=0;slot<serverPlayer.getInventory().items.size();slot++)com.reality.neoforge.creator.editor.CreatorWorkbenchService.itemTick(player.level(),serverPlayer,serverPlayer.getInventory().getItem(slot),com.reality.core.creator.graph.CardGraph.TickLocation.INVENTORY,player.getStringUUID()+":"+slot);
                com.reality.neoforge.creator.editor.CreatorWorkbenchService.itemTick(player.level(),serverPlayer,player.getMainHandItem(),com.reality.core.creator.graph.CardGraph.TickLocation.MAIN_HAND,player.getStringUUID());
                com.reality.neoforge.creator.editor.CreatorWorkbenchService.itemTick(player.level(),serverPlayer,player.getOffhandItem(),com.reality.core.creator.graph.CardGraph.TickLocation.OFF_HAND,player.getStringUUID());
                for(var slot:net.minecraft.world.entity.EquipmentSlot.values())if(slot.getType()==net.minecraft.world.entity.EquipmentSlot.Type.HUMANOID_ARMOR)com.reality.neoforge.creator.editor.CreatorWorkbenchService.itemTick(player.level(),serverPlayer,player.getItemBySlot(slot),com.reality.core.creator.graph.CardGraph.TickLocation.EQUIPMENT,player.getStringUUID()+":"+slot);
            }
            scheduler.tickPlayerActiveTime(serverPlayer.getStringUUID(), 1);
            com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().onPlayerTick(serverPlayer);
            com.reality.neoforge.collision.ServerCollisionValidator.validatePlayer(serverPlayer);
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        com.reality.neoforge.item.blueprint.BlueprintItem.clear(event.getEntity());
        if (event.getEntity() instanceof ServerPlayer player) {
            String instanceKey = player.getStringUUID() + ":" + player.level().getGameTime();
            dispatch(EventContext.builder(EventType.PLAYER_LEAVE, "player_leave")
                    .withAttribute("studio_inputs",new com.reality.neoforge.item.blueprint.BlueprintContext(net.minecraft.world.item.ItemStack.EMPTY,player.level(),player))
                    .withObserver(holderBridge.ofPlayer(player))
                    .withExecutor(holderBridge.ofPlayer(player))
                    .withWorld(holderBridge.ofLevel(player.level()))
                    .withGameTime(player.level().getGameTime())
                    .withDeduplicationKey(instanceKey)
                    .build());
            com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().onPlayerLogout(player);
        }
        scheduler.removePlayer(event.getEntity().getStringUUID());
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            com.reality.neoforge.realityobject.NeoForgeRealityObjectService.getInstance().onPlayerChangeDimension(player);
        }
    }

    private static String itemId(net.minecraft.world.item.ItemStack stack) {
        if(!(stack.getItem() instanceof com.reality.neoforge.item.blueprint.BlueprintItem))return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).map(id->"reality:crafted/"+id)
                .orElseGet(()->net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }
    @SubscribeEvent
    public void onItemEntityTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event){
        if(event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item&&!item.level().isClientSide()&&item.isAlive()){
            var stack=item.getItem();if(com.reality.neoforge.item.blueprint.BlueprintItem.id(stack).isEmpty())return;
            var previous=groundSnapshots.get(item);var before=previous==null?stack.getComponentsPatch():previous.components();int count=previous==null?stack.getCount():previous.count();
            com.reality.neoforge.creator.editor.CreatorWorkbenchService.itemTick(item.level(),null,item.getItem(),com.reality.core.creator.graph.CardGraph.TickLocation.GROUND,item.getStringUUID(),item);
            // Mutating components in place does not dirty SynchedEntityData. Force a packet only
            // on an actual change; do not manufacture another physical stack/identity every tick.
            var after=stack.getComponentsPatch();boolean changed=count!=stack.getCount()||!before.equals(after);
            if(changed)item.getEntityData().set(com.reality.neoforge.mixin.ItemEntityDataAccessor.reality$itemData(),stack,true);
            if(previous==null||changed)groundSnapshots.put(item,new GroundSnapshot(stack.getCount(),after));
        }
    }
    // Retain the last observed snapshot so delayed outputs occurring after the entity tick also sync.
    private record GroundSnapshot(int count,net.minecraft.core.component.DataComponentPatch components){}
    private final java.util.Map<net.minecraft.world.entity.item.ItemEntity,GroundSnapshot> groundSnapshots=new java.util.WeakHashMap<>();

    private static String entityTypeId(net.minecraft.world.entity.Entity entity) {
        return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
    }
}
