package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.FoodSettlement;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.Level;
import java.util.*;

/** Independent physical item: choosing an appearance never invokes the carrier's behavior. */
public final class BlueprintItem extends Item {
    public static final String BLUEPRINT_KEY="reality:blueprint_id";
    private static final String SHIELD_USE="reality:shield_use";
    static boolean shielding(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getBoolean(SHIELD_USE);}
    static void shieldUse(ItemStack stack,boolean active){if(shielding(stack)==active)return;CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{if(active)data.putBoolean(SHIELD_USE,true);else data.remove(SHIELD_USE);});}
    private record Use(ItemStack stack, ItemBlueprint definition, ItemBlueprint.Food food, long started, String state) {}
    public record Completion(String state,boolean potion){}
    private record Completed(ItemStack original,long tick,Completion completion){}
    // Authoritative server thread only. No client ever consults these sessions or the server catalog.
    private static final Map<LivingEntity,Use> USES=new WeakHashMap<>();
    // Distinct maps: integrated servers and render threads must not touch the same WeakHashMap.
    private static final Map<LivingEntity,Use> CLIENT_USES=new WeakHashMap<>();
    private static final Map<LivingEntity,Completed> COMPLETED=new WeakHashMap<>();
    public BlueprintItem(Properties properties){super(properties);}
    @Override public int getMaxStackSize(ItemStack stack){return BlueprintStacks.configuredLimit(stack);}
    @Override public boolean overrideOtherStackedOnMe(ItemStack stack,ItemStack carried,net.minecraft.world.inventory.Slot slot,ClickAction action,Player player,SlotAccess access){
        // Vanilla's (count + 1) / 2 overflows only at the signed integer boundary.
        if(action==ClickAction.SECONDARY&&carried.isEmpty()&&stack.getCount()==Integer.MAX_VALUE&&slot.mayPickup(player)){
            slot.tryRemove(stack.getCount()/2+stack.getCount()%2,Integer.MAX_VALUE,player).ifPresent(taken->{access.set(taken);slot.onTake(player,taken);});return true;
        }
        return false;
    }
    public static Optional<UUID> id(ItemStack stack) {
        if(!(stack.getItem() instanceof BlueprintItem)){
            return !stack.isEmpty() && stack.has(DataComponents.CUSTOM_DATA) && !BlueprintItemOverrides.reference(stack).isEmpty()
                    ? Optional.of(NativeItemBoard.template(stack)) : Optional.empty();
        }
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        try{return Optional.of(UUID.fromString(data.getString(BLUEPRINT_KEY)));}catch(IllegalArgumentException e){return Optional.empty();}
    }
    public static Optional<ItemBlueprint> definition(ItemStack stack, Level level) {
        return BlueprintItemOverrides.resolve(stack,level);
    }
    public static ItemStack create(ItemBlueprint definition) {
        var stack=new ItemStack(RealityMod.CRAFTED_ITEM.get());
        CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{
            data.putString(BLUEPRINT_KEY,definition.id().toString());
            if(!definition.initialValues().isEmpty()){
                var values=new net.minecraft.nbt.CompoundTag();
                definition.initialValues().forEach(values::putDouble);data.put("reality:variables",values);
            }
        });
        if(definition.requiresIndividual())BlueprintStacks.makeIndividual(stack);
        metadata(stack,definition);return stack;
    }
    public static void metadata(ItemStack stack,ItemBlueprint definition) {
        BlueprintStacks.configureLimit(stack,definition);
        var text=definition.baseText();
        var name=Component.literal(text.name());
        if(!name.equals(stack.get(DataComponents.ITEM_NAME)))stack.set(DataComponents.ITEM_NAME,name);
        var lore=new ItemLore(text.description().lines().<Component>map(Component::literal).toList());
        if(!lore.equals(stack.get(DataComponents.LORE)))stack.set(DataComponents.LORE,lore);
    }
    @Override public void inventoryTick(ItemStack stack,Level level,Entity entity,int slot,boolean selected) {
        if(!level.isClientSide())BlueprintPotionRuntime.inventory(stack,entity);
        if(!level.isClientSide()&&shielding(stack)&&(!(entity instanceof LivingEntity living)||!living.isUsingItem()||living.getUseItem()!=stack))shieldUse(stack,false);
        if(!level.isClientSide()&&entity.tickCount%20==0){com.reality.neoforge.holder.TemporaryModifierData.retain(stack);BlueprintStacks.normalize(stack);definition(stack,level).ifPresent(d->{metadata(stack,d);if(stack.getCount()==1)BlueprintStacks.prepareRuntime(stack,d,level,null);});}
    }
    @Override public boolean canEquip(ItemStack stack,EquipmentSlot slot,LivingEntity wearer){var equipment=BlueprintEquipmentRuntime.equipment(stack,wearer);return stack.getCount()==1&&equipment!=null&&equipment.activeIn(slot.getName());}
    @Override public void onDestroyed(net.minecraft.world.entity.item.ItemEntity entity,net.minecraft.world.damagesource.DamageSource source){
        if(!entity.level().isClientSide())BlueprintDeferredRuntime.destroyed(entity.getItem());
    }
    @Override public InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context){
        var player=context.getPlayer();if(player==null||player.isSpectator())return InteractionResult.FAIL;var level=context.getLevel();var stack=context.getItemInHand();var definition=definition(stack,level).orElse(null);if(definition==null)return InteractionResult.FAIL;
        if(!BlueprintStacks.prepareRuntime(stack,definition,level,player))return InteractionResult.FAIL;
        var selected=definition.resolve(new BlueprintContext(stack,level,player));if(BlueprintClickActions.sneakUse(player,stack,context.getHand(),selected))return InteractionResult.sidedSuccess(level.isClientSide());var placement=selected.stateId()==null?null:definition.placements().get(selected.stateId());if(placement==null)return InteractionResult.PASS;
        if(!com.reality.neoforge.creator.player.PlayerActions.canPlace(player,BlueprintBlocks.BLOCK.get()))return InteractionResult.FAIL;
        var placementContext=player instanceof net.minecraft.server.level.ServerPlayer actor?com.reality.neoforge.creator.building.BuildingSceneService.reading(actor,()->new net.minecraft.world.item.context.BlockPlaceContext(context)):new net.minecraft.world.item.context.BlockPlaceContext(context);var pos=placementContext.getClickedPos();
        boolean canPlace=player instanceof net.minecraft.server.level.ServerPlayer actor?com.reality.neoforge.creator.building.BuildingSceneService.reading(actor,placementContext::canPlace):placementContext.canPlace();
        if(!canPlace||!level.mayInteract(player,pos)||!player.mayUseItemAt(pos,context.getClickedFace(),stack)||level.isOutsideBuildHeight(pos))return InteractionResult.FAIL;
        var state=BlueprintBlocks.BLOCK.get().defaultBlockState();if(!level.isUnobstructed(state,pos,net.minecraft.world.phys.shapes.CollisionContext.of(player)))return InteractionResult.FAIL;
        if(level.isClientSide())return InteractionResult.SUCCESS;
        var previous=level.getBlockState(pos);
        // Projected air is placeable, but must not destroy a hidden coordinate-owned inventory.
        if(previous.hasBlockEntity()||level.getBlockEntity(pos)!=null)return InteractionResult.FAIL;
        if(!level.setBlock(pos,state,3))return InteractionResult.FAIL;
        if(!(level.getBlockEntity(pos) instanceof BlueprintBlockEntity entity)){level.setBlock(pos,previous,3);return InteractionResult.FAIL;}
        entity.initialize(definition,placement,stack);
        com.reality.neoforge.event.PlacementTransactions.blueprint(context,entity,definition,selected.stateId());
        // ItemStack.useOn invokes NeoForge snapshot protection and restores both block and stack on cancellation.
        if(!player.getAbilities().instabuild)stack.shrink(1);return InteractionResult.CONSUME;
    }
    /** Read-only classification for the shared client/server pre-use gate. Keep precedence
     * aligned with use(): sneak/book, offhand shield, potion, then food. No use flags,
     * sessions, identity allocation or effects may be created by this permission probe. */
    public static UseAnim startUseAnimation(ItemStack stack,Player player,InteractionHand hand){
        var definition=definition(stack,player.level()).orElse(null);
        if(definition==null||player.isSpectator())return UseAnim.NONE;
        var caps=definition.resolve(new BlueprintContext(stack,player.level(),player)).capabilities();
        if(player.isShiftKeyDown()&&caps.actions().contains("sneak_use")||caps.book()!=null)return UseAnim.NONE;
        if(caps.equipment()!=null&&caps.equipment().shield()&&hand==InteractionHand.OFF_HAND&&stack.getCount()==1)return UseAnim.BLOCK;
        if(caps.potion()!=null)return caps.potion().delivery().equals("drink")?UseAnim.DRINK:UseAnim.NONE;
        return caps.food()!=null?UseAnim.EAT:UseAnim.NONE;
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        ItemStack stack=player.getItemInHand(hand);
        if(!com.reality.neoforge.creator.player.PlayerActions.canUse(player,stack))return InteractionResultHolder.fail(stack);
        var definition=definition(stack,level).orElse(null);
        if(definition!=null&&!BlueprintStacks.prepareRuntime(stack,definition,level,player))return InteractionResultHolder.fail(stack);
        var resolved=definition==null?null:definition.resolve(new BlueprintContext(stack,level,player));
        if(resolved!=null&&BlueprintClickActions.sneakUse(player,stack,hand,resolved))return InteractionResultHolder.sidedSuccess(stack,level.isClientSide());
        if(resolved!=null&&resolved.capabilities().book()!=null&&!player.isSpectator()){
            if(player instanceof net.minecraft.server.level.ServerPlayer actor)BlueprintBooks.open(actor,stack,hand,resolved);
            return InteractionResultHolder.sidedSuccess(stack,level.isClientSide());
        }
        var food=resolved==null?null:resolved.capabilities().food();
        var equipment=resolved==null?null:resolved.capabilities().equipment();
        if(equipment!=null&&equipment.shield()&&hand==InteractionHand.OFF_HAND&&!player.isSpectator()&&stack.getCount()==1){
            clear(player);shieldUse(stack,true);player.startUsingItem(hand);if(!player.isUsingItem()){shieldUse(stack,false);return InteractionResultHolder.fail(stack);}return InteractionResultHolder.consume(stack);
        }
        if(resolved!=null&&resolved.capabilities().potion()!=null)return BlueprintPotionRuntime.use(level,player,hand,definition,resolved);
        if(food==null&&equipment!=null&&!player.isSpectator()){
            var slot=EquipmentSlot.byName(equipment.slot());
            if(slot.getType()==EquipmentSlot.Type.HUMANOID_ARMOR&&player.getItemBySlot(slot).isEmpty()&&stack.getCount()==1){
                if(!level.isClientSide()){player.setItemSlot(slot,stack);player.setItemInHand(hand,ItemStack.EMPTY);BlueprintEquipmentRuntime.refresh(player,false);}
                return InteractionResultHolder.sidedSuccess(level.isClientSide()?stack:ItemStack.EMPTY,level.isClientSide());
            }
        }
        if(food==null&&resolved!=null&&!player.isSpectator()&&(resolved.capabilities().actions().contains("use_air")||resolved.capabilities().actions().contains("use"))){
            if(player instanceof net.minecraft.server.level.ServerPlayer actor){String key="crafted-use:"+actor.getStringUUID()+":"+hand+":"+BlueprintStacks.eventIdentity(stack)+":"+level.getGameTime();BlueprintFunctionRuntime.events(level,actor,stack,List.of(com.reality.core.event.EventType.ON_USE_AIR,com.reality.core.event.EventType.ON_USE_COMPLETE),key);}
            return InteractionResultHolder.sidedSuccess(stack,level.isClientSide());
        }
        if(food==null||player.isSpectator()||!player.canEat(food.alwaysEdible()))return InteractionResultHolder.fail(stack);
        clear(player);uses(player).put(player,new Use(stack,definition,food,level.getGameTime(),resolved.stateId()==null?"default":resolved.stateId().toString()));
        player.startUsingItem(hand);
        if(!player.isUsingItem()) {clear(player);return InteractionResultHolder.fail(stack);}
        return InteractionResultHolder.consume(stack);
    }
    @Override public int getUseDuration(ItemStack stack,LivingEntity entity) {
        if(BlueprintPotionRuntime.drinking(stack))return 32;
        if(shielding(stack))return 72000;
        var session=uses(entity).get(entity);
        if(session!=null&&session.stack()==stack)return session.food().useTicks();
        return definition(stack,entity.level()).map(d->d.resolve(new BlueprintContext(stack,entity.level(),entity instanceof Player p?p:null)).capabilities().food()).map(ItemBlueprint.Food::useTicks).orElse(0);
    }
    @Override public UseAnim getUseAnimation(ItemStack stack){return shielding(stack)?UseAnim.BLOCK:BlueprintPotionRuntime.drinking(stack)?UseAnim.DRINK:UseAnim.EAT;}
    @Override public boolean canPerformAction(ItemStack stack,net.neoforged.neoforge.common.ItemAbility ability){return ability==net.neoforged.neoforge.common.ItemAbilities.SHIELD_BLOCK&&shielding(stack);}
    @Override public boolean hurtEnemy(ItemStack stack,LivingEntity victim,LivingEntity attacker){
        if(attacker instanceof Player player)BlueprintFunctionRuntime.attackDurability(stack,attacker.level(),player,victim);return true;
    }
    @Override public boolean mineBlock(ItemStack stack,Level level,net.minecraft.world.level.block.state.BlockState state,net.minecraft.core.BlockPos pos,LivingEntity miner){
        if(miner instanceof Player player)BlueprintFunctionRuntime.durability(stack,level,player,false);return true;
    }
    @Override public boolean isBarVisible(ItemStack stack){return com.reality.neoforge.client.render.item.ClientBlueprintView.resolve(stack).map(v->v.capabilities().durability()!=null).orElse(false);}
    @Override public int getBarWidth(ItemStack stack){return com.reality.neoforge.client.render.item.ClientBlueprintView.resolve(stack).map(v->{var d=v.capabilities().durability();return d==null?0:d.durability()<=0?0:(int)Math.round(13*Math.clamp((d.durability()-BlueprintFunctionRuntime.spent(stack))/d.durability(),0,1));}).orElse(0);}
    @Override public int getBarColor(ItemStack stack){return 0x55cc66;}
    @Override public void onUseTick(Level level,LivingEntity entity,ItemStack stack,int remaining) {
        if(level.isClientSide())return;
        if(shielding(stack)){if(!BlueprintEquipmentRuntime.activeShield(entity,stack))entity.stopUsingItem();return;}
        if(BlueprintPotionRuntime.drinking(stack)){BlueprintPotionRuntime.useTick(entity,stack);return;}
        Use use=USES.get(entity);
        if(use==null||use.stack()!=stack||!Objects.equals(use.definition(),definition(stack,level).orElse(null)))entity.stopUsingItem();
    }
    // 结算使用开始时记录的实际物品、定义和阶段，检查真实使用时长；外观载体的原版食物行为不参与结算。
    // 只在服务端改饥饿度，随后留下本 tick 的一次性完成凭据，供事件桥接触发这次食用。
    @Override public ItemStack finishUsingItem(ItemStack stack,Level level,LivingEntity entity) {
        if(BlueprintPotionRuntime.drinking(stack))return BlueprintPotionRuntime.finish(stack,level,entity);
        if(level.isClientSide()||!(entity instanceof Player player))return stack;
        int usedTicks=entity.getTicksUsingItem();Use use=USES.remove(entity);COMPLETED.remove(entity);
        if(use==null||use.stack()!=stack||stack.isEmpty()||entity.getUseItem()!=stack||
                !Objects.equals(use.definition(),definition(stack,level).orElse(null)))return stack;
        // Conditions are sampled on start. A live definition edit cancels, but ordinary value changes
        // do not change an in-progress use's duration or settlement halfway through.
        var food=use.food();
        if(usedTicks<food.useTicks()||level.getGameTime()-use.started()<food.useTicks()-1L)return stack;
        var result=FoodSettlement.apply(player.getFoodData().getFoodLevel(),player.getFoodData().getSaturationLevel(),food);
        player.getFoodData().setFoodLevel(result.hunger());player.getFoodData().setSaturation(result.saturation());
        completed(entity,stack,use.state(),false);
        player.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(this));
        // Return the actual stack when retained so graph effects write into the surviving instance.
        return food.consumeItem()&&!player.getAbilities().instabuild?stack.copyWithCount(stack.getCount()-1):stack;
    }
    public static boolean takeCompletion(LivingEntity entity,ItemStack original) {
        return takeCompletionState(entity,original).isPresent();
    }
    public static Optional<String> takeCompletionState(LivingEntity entity,ItemStack original) {
        return takeCompletionInfo(entity,original).map(Completion::state);
    }
    static void completed(LivingEntity entity,ItemStack original,String state,boolean potion){
        COMPLETED.put(entity,new Completed(original.copy(),entity.level().getGameTime(),new Completion(state,potion)));
    }
    // 先移除凭据再匹配 tick 与组件，防止同次食用被多个原生回调重复结算。
    public static Optional<Completion> takeCompletionInfo(LivingEntity entity,ItemStack original) {
        Completed done=COMPLETED.remove(entity);
        return done!=null&&done.tick()==entity.level().getGameTime()&&ItemStack.isSameItemSameComponents(done.original(),original)?Optional.of(done.completion()):Optional.empty();
    }
    private static Map<LivingEntity,Use> uses(LivingEntity entity){return entity.level().isClientSide()?CLIENT_USES:USES;}
    @Override public void releaseUsing(ItemStack stack,Level level,LivingEntity entity,int remaining){shieldUse(stack,false);clear(entity);}
    @Override public void onStopUsing(ItemStack stack,LivingEntity entity,int remaining){shieldUse(stack,false);clear(entity);}
    public static void clear(LivingEntity entity){BlueprintPotionRuntime.clear(entity);var stack=entity.getUseItem();if(stack.getItem() instanceof BlueprintItem)shieldUse(stack,false);uses(entity).remove(entity);if(!entity.level().isClientSide())COMPLETED.remove(entity);}
    public static void clearClient(){CLIENT_USES.clear();}
    public static void clearAll(){USES.clear();COMPLETED.clear();BlueprintPotionRuntime.clearAll();BlueprintFunctionRuntime.clear();}
}
