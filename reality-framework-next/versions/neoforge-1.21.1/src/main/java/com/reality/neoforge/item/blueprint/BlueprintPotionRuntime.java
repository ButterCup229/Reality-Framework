package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasBudgetReferences;

import com.reality.core.event.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Vanilla projectiles/clouds provide movement, tracking, particles and save/load.
 * Their server-only payload retains the accepted object phase and physical source item.
 * No render tick, observer, nearby player or current hand can become the original actor. */
@EventBusSubscriber(modid="reality")
public final class BlueprintPotionRuntime {
    private static final String KEY="reality:canvas_potion",DRINK="reality:potion_drink";
    private record Use(ItemStack stack,ItemBlueprint definition,UUID owner,long started){}
    private record Payload(ItemStack stack,UUID actor,UUID owner,String signature,ItemBlueprint.Potion potion){}
    private static final Map<LivingEntity,Use> USES=new WeakHashMap<>();
    private static final Map<Entity,Payload> PAYLOADS=new WeakHashMap<>();
    private record Delivery(Payload payload,ItemBlueprint definition,boolean impact){}
    private static final Map<Entity,Delivery> DELIVERIES=new IdentityHashMap<>();
    private static final Map<Entity,ArrayDeque<java.util.function.Supplier<CompletableFuture<Void>>>> CONTINUATIONS=new IdentityHashMap<>();
    private static final Set<Entity> CONTINUING=Collections.newSetFromMap(new IdentityHashMap<>());
    private record Signature(ItemBlueprint definition,Map<UUID,String> values){}
    private static final Map<DefinitionIdentity<ItemBlueprint>,Signature> SIGNATURES=new LinkedHashMap<>(16,.75f,true);
    public static boolean drinking(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getBoolean(DRINK);}
    private static void drinkFlag(ItemStack stack,boolean active){if(drinking(stack)!=active)CustomData.update(DataComponents.CUSTOM_DATA,stack,n->{if(active)n.putBoolean(DRINK,true);else n.remove(DRINK);});}
    public static void clear(LivingEntity user){var use=USES.remove(user);if(use!=null)drinkFlag(use.stack(),false);var stack=user.getUseItem();if(drinking(stack))drinkFlag(stack,false);}
    public static void clearAll(){
        // A service reload is not an entity save. Accepted changes/delays may have
        // advanced the live payload since its last pulse; retain that progress
        // before discarding the cache so a spent input cannot become available again.
        for(var entity:List.copyOf(PAYLOADS.keySet())){
            beforeSave(entity);var payload=PAYLOADS.get(entity);
            if(payload!=null)RealityMod.getInstance().getHolderBridge().retireItemStack(payload.stack());
        }
        USES.clear();PAYLOADS.clear();DELIVERIES.clear();CONTINUATIONS.clear();CONTINUING.clear();SIGNATURES.clear();BlueprintPotionFlowRuntime.clear();BlueprintPotionChanges.clear();
    }
    public static void inventory(ItemStack stack,Entity carrier){if(drinking(stack)&&(!(carrier instanceof LivingEntity living)||!living.isUsingItem()||living.getUseItem()!=stack))drinkFlag(stack,false);}
    private static String signature(ItemBlueprint definition,UUID owner){
        var key=new DefinitionIdentity<>(definition);var old=SIGNATURES.get(key);if(old==null){
            var values=new HashMap<UUID,String>();if(definition.canvas()!=null)for(var node:definition.canvas().nodes())if(node.object()){
                String content=com.reality.common.creator.schema.CreatorJson.JSON.toJson(node.capabilities().potion())+com.reality.common.creator.schema.CreatorJson.JSON.toJson(definition.events().stream().filter(p->p.owner().equals(node.id())).toList());
                // Keep old no-budget signatures byte-for-byte. An in-flight potion must not
                // start spending a newly published account or apply new timing semantics.
                var budgets=new TreeMap<String,String>();for(var p:definition.events())if(p.owner().equals(node.id())){
                    var binding=p.id()==null?null:definition.budgets().get(p.id());if(binding!=null)budgets.put(p.id().toString(),binding.privateDefinition().toString());
                    var refs=CanvasBudgetReferences.delayDependencies(p,definition.budgets().values());if(!refs.isEmpty())budgets.put(p.id()+":refs",refs);
                }
                if(!budgets.isEmpty())content+="|budgets:"+budgets;
                values.put(node.id(),UUID.nameUUIDFromBytes(content.getBytes(StandardCharsets.UTF_8)).toString());
            }
            old=new Signature(definition,Map.copyOf(values));SIGNATURES.put(key,old);if(SIGNATURES.size()>128)SIGNATURES.remove(SIGNATURES.keySet().iterator().next());
        }return old.values().get(owner);
    }
    public static InteractionResultHolder<ItemStack> use(Level level,Player user,InteractionHand hand,ItemBlueprint definition,ItemBlueprint.Resolved selected){
        var stack=user.getItemInHand(hand);var potion=selected.capabilities().potion();if(user.isSpectator()||selected.stateId()==null)return InteractionResultHolder.fail(stack);
        BlueprintItem.clear(user);
        if(potion.delivery().equals("drink")){
            USES.put(user,new Use(stack,definition,selected.stateId(),level.getGameTime()));drinkFlag(stack,true);user.startUsingItem(hand);
            if(!user.isUsingItem()){clear(user);return InteractionResultHolder.fail(stack);}return InteractionResultHolder.consume(stack);
        }
        if(level instanceof ServerLevel server&&user instanceof ServerPlayer actor){
            var projectile=new ThrownPotion(level,user);var visual=BuiltInRegistries.ITEM.get(ResourceLocation.parse(selected.handAppearance()));projectile.setItem(new ItemStack(visual));
            var source=stack.copyWithCount(1);drinkFlag(source,false);
            if(user.getAbilities().instabuild)CustomData.update(DataComponents.CUSTOM_DATA,source,n->n.remove("reality:holder_id"));
            var payload=new Payload(source,actor.getUUID(),selected.stateId(),signature(definition,selected.stateId()),potion);attach(projectile,payload);
            projectile.shootFromRotation(user,user.getXRot(),user.getYRot(),-20,0.5F,1);
            if(!server.addFreshEntity(projectile)){PAYLOADS.remove(projectile);return InteractionResultHolder.fail(stack);}
            user.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(stack.getItem()));if(!user.getAbilities().instabuild)stack.shrink(1);
            BlueprintDeferredRuntime.observe(source,projectile);
            level.playSound(null,user.getX(),user.getY(),user.getZ(),potion.delivery().equals("lingering")?SoundEvents.LINGERING_POTION_THROW:SoundEvents.SPLASH_POTION_THROW,SoundSource.PLAYERS,0.5F,0.8F);
        }
        return InteractionResultHolder.sidedSuccess(stack,level.isClientSide());
    }
    public static void useTick(LivingEntity user,ItemStack stack){var use=USES.get(user);if(use==null||use.stack()!=stack||!Objects.equals(use.definition(),BlueprintItem.definition(stack,user.level()).orElse(null)))user.stopUsingItem();}
    public static ItemStack finish(ItemStack stack,Level level,LivingEntity user){
        if(level.isClientSide())return stack;var use=USES.remove(user);
        if(!(user instanceof ServerPlayer actor)||use==null||use.stack()!=stack||user.getUseItem()!=stack||user.getTicksUsingItem()<32||level.getGameTime()-use.started()<31||!Objects.equals(use.definition(),BlueprintItem.definition(stack,level).orElse(null))){drinkFlag(stack,false);return stack;}
        // Capture the original native Finish input before clearing its use flag. Effects
        // are dispatched with the final result, together with this action's other lifecycles.
        BlueprintItem.completed(user,stack,use.owner().toString(),true);drinkFlag(stack,false);
        actor.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(stack.getItem()));
        return actor.getAbilities().instabuild?stack:stack.copyWithCount(stack.getCount()-1);
    }
    private static void attach(Entity entity,Payload payload){
        var tag=new CompoundTag();tag.putInt("version",1);tag.put("item",payload.stack().save(entity.registryAccess()));tag.putUUID("owner",payload.owner());if(payload.actor()!=null)tag.putUUID("actor",payload.actor());tag.putString("signature",payload.signature());
        tag.putString("delivery",payload.potion().delivery());tag.putDouble("radius",payload.potion().radius());tag.putInt("duration",payload.potion().duration());tag.putInt("pulse",payload.potion().pulseTicks());tag.putInt("lastPulse",-1);
        entity.getPersistentData().put(KEY,tag);PAYLOADS.put(entity,payload);
    }
    private static Payload load(Entity entity){
        if(!entity.getPersistentData().contains(KEY)||entity.getPersistentData().getCompound(KEY).getBoolean("invalid"))return null;var cached=PAYLOADS.get(entity);if(cached!=null)return cached;
        try{var tag=entity.getPersistentData().getCompound(KEY);if(tag.getInt("version")!=1)throw new IllegalArgumentException("未知药剂载荷版本");var stack=ItemStack.parseOptional(entity.registryAccess(),tag.getCompound("item"));if(stack.isEmpty()||BlueprintItem.id(stack).isEmpty())throw new IllegalArgumentException("药剂原物品丢失");
            var p=new Payload(stack,tag.hasUUID("actor")?tag.getUUID("actor"):null,tag.getUUID("owner"),tag.getString("signature"),new ItemBlueprint.Potion(tag.getString("delivery"),tag.getDouble("radius"),tag.getInt("duration"),tag.getInt("pulse")));PAYLOADS.put(entity,p);BlueprintDeferredRuntime.observe(stack,entity);return p;
        }catch(RuntimeException failure){RealityMod.LOGGER.warn("Custom potion payload rejected: {}",failure.getMessage());var tag=entity.getPersistentData().getCompound(KEY);tag.putString("error",String.valueOf(failure.getMessage()));tag.putBoolean("invalid",true);return null;}
    }
    public static ItemStack payloadStack(Entity entity){var p=load(entity);return p==null?ItemStack.EMPTY:p.stack();}
    static boolean busy(Entity carrier){return DELIVERIES.containsKey(carrier);}
    static boolean pendingSource(UUID item){return DELIVERIES.values().stream().anyMatch(d->item.toString().equals(BlueprintStacks.eventIdentity(d.payload().stack())));}
    static boolean validPayload(Entity entity,ItemStack stack,ItemBlueprint definition,UUID owner,UUID actor){var p=load(entity);return p!=null&&p.stack()==stack&&p.owner().equals(owner)&&Objects.equals(p.actor(),actor)&&!entity.getPersistentData().getCompound(KEY).contains("error")&&BlueprintItem.definition(stack,entity.level()).orElse(null)==definition&&Objects.equals(signature(definition,owner),p.signature());}
    /** Delayed self writes can happen after entity tick; flush the live source at native save. */
    public static void beforeSave(Entity entity){if(entity.level().isClientSide()||!entity.getPersistentData().contains(KEY))return;var p=PAYLOADS.get(entity);if(p!=null&&!p.stack().isEmpty())entity.getPersistentData().getCompound(KEY).put("item",p.stack().save(entity.registryAccess()));}
    public static boolean impact(ThrownPotion entity,HitResult hit){
        if(!entity.getPersistentData().contains(KEY))return false;if(!(entity.level() instanceof ServerLevel level)||entity.isRemoved()||busy(entity))return true;
        var p=load(entity);if(p!=null){
            if(p.potion().delivery().equals("lingering")){
                var cloud=new AreaEffectCloud(level,hit.getLocation().x,hit.getLocation().y,hit.getLocation().z);cloud.setRadius((float)p.potion().radius());cloud.setDuration(p.potion().duration());cloud.setWaitTime(0);cloud.setRadiusOnUse(0);cloud.setRadiusPerTick(0);cloud.setDurationOnUse(0);attach(cloud,p);
                if(level.addFreshEntity(cloud)){entity.getPersistentData().getCompound(KEY).putBoolean("transferred",true);BlueprintDeferredRuntime.observe(p.stack(),cloud);pulse(cloud,p,0);}else PAYLOADS.remove(cloud);
            }else{
                var direct=hit instanceof EntityHitResult e&&e.getEntity() instanceof LivingEntity living?living:null;
                var targets=targets(level,hit.getLocation(),p.potion().radius(),false);if(direct!=null&&eligible(direct)&&!targets.contains(direct))targets.add(direct);
                deliver(level,p,entity,targets,"splash:"+entity.getStringUUID(),true);
            }
            level.levelEvent(2002,entity.blockPosition(),0x8866cc);
        }
        entity.discard();return true;
    }
    private static boolean eligible(LivingEntity target){return target.isAlive()&&!target.isSpectator()&&target.isAffectedByPotions();}
    private static List<LivingEntity> targets(ServerLevel level,Vec3 center,double radius,boolean cloud){
        var box=new AABB(center.x-radius,center.y-(cloud?0:radius),center.z-radius,center.x+radius,center.y+(cloud?0.5:radius),center.z+radius);
        return new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class,box,e->eligible(e)&&(cloud?Math.pow(e.getX()-center.x,2)+Math.pow(e.getZ()-center.z,2):e.distanceToSqr(center))<=radius*radius));
    }
    private static void pulse(AreaEffectCloud cloud,Payload p,int age){
        var tag=cloud.getPersistentData().getCompound(KEY);if(tag.getInt("lastPulse")==age)return;tag.putInt("lastPulse",age);
        deliver((ServerLevel)cloud.level(),p,cloud,targets((ServerLevel)cloud.level(),cloud.position(),p.potion().radius(),true),"cloud:"+cloud.getStringUUID()+":"+age,false);
    }
    /** Hit recipients are captured once. Shared actor/world/self outputs settle in
     * the same stable order as ordinary potions, without concurrent stale snapshots.
     * One failed recipient stops the remaining batch; prior successful hits are not refunded.
     * Busy clouds skip new pulses rather than accumulating an unbounded hit queue. */
    private static void deliver(ServerLevel level,Payload p,Entity carrier,List<LivingEntity> recipients,String key,boolean impact){
        if(busy(carrier))return;
        if(DELIVERIES.size()>=64||recipients.size()>64){RealityMod.LOGGER.warn("药剂本轮超过安全容量，未执行：来源 {}，目标 {}",DELIVERIES.size(),recipients.size());return;}
        var definition=BlueprintItem.definition(p.stack(),level).orElse(null);if(definition==null||!Objects.equals(signature(definition,p.owner()),p.signature()))return;
        var delivery=new Delivery(p,definition,impact);
        var targets=recipients.stream().distinct().sorted(Comparator.comparing(Entity::getStringUUID)).toList();
        batch(level,carrier,delivery,targets.stream().<java.util.function.Function<java.util.function.BooleanSupplier,CompletableFuture<Void>>>map(target->current->{
            if(target.level()!=level||target.isRemoved()||!eligible(target))return CompletableFuture.completedFuture(null);
            if(target instanceof ServerPlayer player&&level.getServer().getPlayerList().getPlayer(player.getUUID())!=player)return CompletableFuture.completedFuture(null);
            return settle(level,p,carrier,target,key+":"+target.getStringUUID(),delivery);
        }).toList());
    }
    /** Only captured, already-hit lanes may continue. The supplier reads each target
     * after the previous one settles, sharing the same world/self source safely. */
    static CompletableFuture<Void> continueFlow(Entity carrier,ItemStack stack,ItemBlueprint definition,UUID owner,UUID actor,
            List<java.util.function.Function<java.util.function.BooleanSupplier,CompletableFuture<Void>>> calls){
        if(calls.isEmpty()||busy(carrier)||BlueprintEventTransaction.busy(stack))return CompletableFuture.completedFuture(null);
        if(DELIVERIES.size()>=64||calls.size()>128)throw new IllegalStateException("药剂自动来源或目标超过安全容量，未执行");
        if(!validPayload(carrier,stack,definition,owner,actor)||carrier.isRemoved())return CompletableFuture.completedFuture(null);
        return batch((ServerLevel)carrier.level(),carrier,new Delivery(load(carrier),definition,false),calls);
    }
    /** Retain actual causal changes generated during another recipient's settlement;
     * do not turn them into an unrelated next-tick root, or accumulate new clock inputs. */
    static void afterDelivery(Entity carrier,java.util.function.Supplier<CompletableFuture<Void>> continuation){
        if(CONTINUATIONS.size()>=64&&!CONTINUATIONS.containsKey(carrier))throw new IllegalStateException("药剂变化来源等待容量已满");
        var queue=CONTINUATIONS.computeIfAbsent(carrier,k->new ArrayDeque<>());
        if(queue.size()>=128)throw new IllegalStateException("药剂变化等待容量已满");
        queue.add(continuation);drainContinuation(carrier);
    }
    private static void drainContinuation(Entity carrier){
        if(busy(carrier)||CONTINUING.contains(carrier))return;
        var queue=CONTINUATIONS.get(carrier);if(queue==null)return;
        if(carrier.isRemoved()){CONTINUATIONS.remove(carrier);return;}
        var call=queue.poll();if(queue.isEmpty())CONTINUATIONS.remove(carrier);if(call==null)return;
        CONTINUING.add(carrier);CompletableFuture<Void> future;
        try{future=call.get();}catch(RuntimeException error){future=CompletableFuture.failedFuture(error);}
        future.whenComplete((unused,error)->{
            CONTINUING.remove(carrier);
            if(error!=null){CONTINUATIONS.remove(carrier);RealityMod.LOGGER.warn("药剂变化续接停止：{}",error.getMessage());if(com.reality.common.creator.trigger.CanvasChangeQueue.uncertain(error))com.reality.neoforge.creator.rule.ExternalRuleService.failChangeRuntime(new IllegalStateException(error));}
            else drainContinuation(carrier);
        });
    }
    private static CompletableFuture<Void> batch(ServerLevel level,Entity carrier,Delivery delivery,
            List<java.util.function.Function<java.util.function.BooleanSupplier,CompletableFuture<Void>>> calls){
        var p=delivery.payload();var definition=delivery.definition();DELIVERIES.put(carrier,delivery);
        var trace=com.reality.neoforge.creator.rule.ExternalRuleService.captureChanges();
        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        for(var call:calls)chain=chain.thenCompose(unused->{
            if(!currentDelivery(level,carrier,delivery))return CompletableFuture.failedFuture(new IllegalStateException("药剂来源或配置已变化，停止剩余命中"));
            try(var cause=com.reality.neoforge.creator.rule.ExternalRuleService.resumeChanges(trace)){
                return call.apply(()->currentDelivery(level,carrier,delivery));
            }
        });
        return chain.whenComplete((unused,error)->{
            if(!DELIVERIES.remove(carrier,delivery))return;
            if(error!=null){RealityMod.LOGGER.warn("药剂本轮停止；已完成命中保留，未完成命中不重放：{}",error.getMessage());if(!carrier.isRemoved())carrier.getPersistentData().getCompound(KEY).putString("error",String.valueOf(error.getMessage()));}
            if(carrier.isRemoved()){CONTINUATIONS.remove(carrier);retire(carrier,p);}else{beforeSave(carrier);BlueprintPotionChanges.observe(carrier,p.stack(),definition,p.owner(),p.actor());}
            if(error!=null)CONTINUATIONS.remove(carrier);else drainContinuation(carrier);
        });
    }
    private static boolean currentDelivery(ServerLevel level,Entity carrier,Delivery delivery){
        var p=delivery.payload();
        return DELIVERIES.get(carrier)==delivery&&carrier.level()==level
                &&(!carrier.isRemoved()||delivery.impact()&&carrier.getRemovalReason()==Entity.RemovalReason.DISCARDED)
                &&Objects.equals(BlueprintItem.definition(p.stack(),level).orElse(null),delivery.definition())
                &&Objects.equals(signature(delivery.definition(),p.owner()),p.signature())
                &&!carrier.getPersistentData().getCompound(KEY).contains("error");
    }
    private static CompletableFuture<Void> settle(ServerLevel level,Payload p,Entity carrier,LivingEntity target,String key,Delivery delivery){
        if(carrier.getPersistentData().contains(KEY)&&carrier.getPersistentData().getCompound(KEY).contains("error"))return CompletableFuture.failedFuture(new IllegalStateException("药剂已暂停"));
        var definition=BlueprintItem.definition(p.stack(),level).orElse(null);if(definition==null||!Objects.equals(signature(definition,p.owner()),p.signature())){
            if(carrier.getPersistentData().contains(KEY)){var tag=carrier.getPersistentData().getCompound(KEY);if(!tag.contains("error")){tag.putString("error","药剂定义已更改，不执行新的配置");RealityMod.LOGGER.warn("Custom potion {} paused: accepted definition changed",carrier.getUUID());}}return CompletableFuture.failedFuture(new IllegalStateException("药剂定义已更改"));
        }
        var actor=p.actor()==null?null:level.getServer().getPlayerList().getPlayer(p.actor());var bridge=RealityMod.getInstance().getHolderBridge();
        var input=new BlueprintContext(p.stack(),level,actor).withPosition("self",carrier).withPotionTarget(target,p.actor()).withPotionSource(()->currentDelivery(level,carrier,delivery));
        return BlueprintEventTransaction.settledAction(()->{try(var journal=com.reality.core.holder.VariableChangeJournal.batch()){
        CreatorWorkbenchService.event(EventContext.builder(p.potion().event(),definition.eventKey()).withExecutor(actor==null?null:bridge.ofPlayer(actor))
            .withTarget(target instanceof ServerPlayer player?bridge.ofPlayer(player):bridge.ofEntity(target)).withHeldItem(bridge.ofItemStack(p.stack())).withWorld(bridge.ofLevel(level))
            .withGameTime(level.getGameTime()).withDeduplicationKey(key).withAttribute("studio_inputs",input).withAttribute("studio_item_state",p.owner().toString()).build());
        if(carrier.getPersistentData().contains(KEY))BlueprintPotionChanges.observe(carrier,p.stack(),definition,p.owner(),p.actor());
        journal.commit();}});
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event){
        var entity=event.getEntity();if(entity.level().isClientSide()||entity.isRemoved()||!entity.getPersistentData().contains(KEY))return;var p=load(entity);if(p==null)return;BlueprintDeferredRuntime.observe(p.stack(),entity);
        var definition=BlueprintItem.definition(p.stack(),entity.level()).orElse(null);
        if(busy(entity)||BlueprintEventTransaction.busy(p.stack())||entity.getPersistentData().getCompound(KEY).contains("error")||definition==null||!Objects.equals(signature(definition,p.owner()),p.signature()))return;
        try{BlueprintPotionChanges.observe(entity,p.stack(),definition,p.owner(),p.actor());BlueprintPotionFlowRuntime.tick((ServerLevel)entity.level(),entity,p.stack(),definition,p.owner(),p.actor());
            if(entity instanceof AreaEffectCloud cloud&&cloud.tickCount<p.potion().duration()&&cloud.tickCount%p.potion().pulseTicks()==0)pulse(cloud,p,cloud.tickCount);
        }catch(RuntimeException failure){entity.getPersistentData().getCompound(KEY).putString("error",String.valueOf(failure.getMessage()));RealityMod.LOGGER.warn("Custom potion {} flow paused; original payload retained",entity.getUUID(),failure);}
    }
    @SubscribeEvent public static void removed(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event){
        var entity=event.getEntity();if(entity.level().isClientSide()||!entity.getPersistentData().contains(KEY))return;var p=load(entity);
        if(busy(entity)){BlueprintPotionChanges.remove(entity);return;}
        if(p!=null)retire(entity,p);
        PAYLOADS.remove(entity);BlueprintPotionChanges.remove(entity);
    }
    private static void retire(Entity entity,Payload p){
        if(!entity.getPersistentData().getCompound(KEY).getBoolean("transferred")){
            if(entity.getRemovalReason()!=null&&entity.getRemovalReason().shouldDestroy())BlueprintDeferredRuntime.destroyed(p.stack());
            RealityMod.getInstance().getHolderBridge().retireItemStack(p.stack());
        }
        PAYLOADS.remove(entity);BlueprintPotionChanges.remove(entity);
    }
    private BlueprintPotionRuntime(){}
}
