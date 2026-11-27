package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import java.util.*;

/** Server-authoritative read-only gates, evaluated at the real action, never a stored grant. */
@EventBusSubscriber(modid="reality")
public final class PlayerBehaviorEvents {
    private record Entry(List<CanvasPlayerBehavior> rules,List<StudioDataInput> references,boolean spatial) {}
    private record Memo(Entry plan,List<OptionalDouble> values,CanvasRegion.Position position,List<CanvasPlayerBehavior.Output> outputs) {}
    private record TargetInput(boolean present,Map<VariableId,OptionalDouble> values) implements StudioDataInput.Context {
        public boolean available(VariableDomain domain){return false;}
        public OptionalDouble variable(VariableDomain domain,VariableId id){return OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain domain,String key){return OptionalDouble.empty();}
        public boolean available(StudioDataInput.Subject subject){return present&&subject.domain()==VariableDomain.PLAYER&&subject.role()==StudioDataInput.Role.TARGET;}
        public OptionalDouble variable(StudioDataInput.Subject subject,VariableId id){return available(subject)?values.getOrDefault(id,OptionalDouble.empty()):OptionalDouble.empty();}
    }
    // A lethal effect downstream can re-enter die() before the first dispatch returns.
    private static final Set<UUID> dispatchingRescue = new HashSet<>();

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void interceptDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)
                || !hasRules(CanvasPlayerBehavior.Action.DEATH)) return;
        var outputs = select(player, CanvasPlayerBehavior.Action.DEATH);
        // An evaluation error cannot grant a rescue. Only an actual matching policy can.
        if (outputs == null || outputs.isEmpty() || decide(outputs, "", NO_TARGET)) return;
        event.setCanceled(true);
        // Vanilla still runs tickDeath at zero health even when die() was canceled.
        // Leave any positive health from other handlers alone; authors can attach a heal to the event below.
        if (player.isDeadOrDying()) player.setHealth(1.0F);
        if (!dispatchingRescue.add(player.getUUID())) return;
        try {
            ExternalRuleService.nativePlayerEvent(com.reality.core.event.EventType.PLAYER_DEATH_INTERCEPTED, player, null);
        } finally {
            dispatchingRescue.remove(player.getUUID());
        }
    }

    private static final TargetInput NO_TARGET=new TargetInput(false,Map.of());
    private static Map<CanvasPlayerBehavior.Action,Entry> index=Map.of();
    private static final Map<UUID,Long> warned=new HashMap<>();
    private static final Map<UUID,EnumMap<CanvasPlayerBehavior.Action,Memo>> memos=new HashMap<>();
    private record StaticPolicy(Map<CanvasPlayerBehavior.Action,List<CanvasPlayerBehavior.Output>> selected,int defaults,Map<String,Integer> ids,boolean targetValues){}
    private static final Map<UUID,StaticPolicy> policies=new HashMap<>();

    static void refresh(List<CanvasPlayerBehavior> rules){
        var next=new EnumMap<CanvasPlayerBehavior.Action,Entry>(CanvasPlayerBehavior.Action.class);
        for(var action:CanvasPlayerBehavior.Action.values()){
            var selected=rules.stream().filter(CanvasPlayerBehavior::enabled)
                    .filter(r->r.nodes().stream().anyMatch(n->n.action()==action)).toList();
            if(!selected.isEmpty())next.put(action,new Entry(selected,selected.stream().flatMap(r->r.references().stream()).distinct().toList(),
                    selected.stream().flatMap(r->r.nodes().stream()).anyMatch(n->n.region()!=null)));
        }
        index=Map.copyOf(next);warned.clear();memos.clear();policies.clear();syncOnline();
    }
    static void clear(){index=Map.of();warned.clear();memos.clear();policies.clear();syncOnline();}
    public static boolean allows(ServerPlayer actor,CanvasPlayerBehavior.Action action){
        return allows(actor,action,"",null);
    }
    public static boolean hasRules(CanvasPlayerBehavior.Action action){return index.containsKey(action)||PlayerBehaviorTimedEvents.hasRules(action);}
    public static boolean allows(ServerPlayer actor,CanvasPlayerBehavior.Action action,String targetId,ServerPlayer target){
        var outputs=select(actor,action);if(outputs==null)return false;
        return decide(outputs,targetId,input(outputs,target));
    }
    private static TargetInput input(List<CanvasPlayerBehavior.Output> outputs,ServerPlayer target){
        if(target==null)return NO_TARGET;
        var refs=new LinkedHashSet<StudioDataInput>();for(var output:outputs)refs.addAll(output.node().targets().references());
        if(refs.isEmpty())return NO_TARGET;
        var values=new HashMap<VariableId,OptionalDouble>();
        var state=RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().get(target.getUUID());
        for(var ref:refs){var id=VariableId.parse(ref.key());values.put(id,state.isPresent()?state.get().effectiveRaw(id):OptionalDouble.empty());}
        return new TargetInput(true,Map.copyOf(values));
    }
    private static boolean decide(List<CanvasPlayerBehavior.Output> outputs,String targetId,TargetInput input){
        CanvasPlayerBehavior.Decision result=null;var ids=targetId.isEmpty()?Set.<String>of():Set.of(targetId);
        for(var output:outputs){var next=output.decide(input,ids);result=result==null?next:result.merge(next);}
        return result==null||result.allowed();
    }
    private static List<CanvasPlayerBehavior.Output> select(ServerPlayer actor,CanvasPlayerBehavior.Action action){
        if(!ExternalRuleService.behaviorServiceActive(actor.getServer()))return List.of();
        var live=selectConditional(actor,action);if(live==null)return null;
        var timed=PlayerBehaviorTimedEvents.outputs(actor,action);if(timed.isEmpty())return live;if(live.isEmpty())return timed;
        var all=new ArrayList<>(live);all.addAll(timed);return List.copyOf(all);
    }
    /** Lists active top-priority controls without evaluating or revealing another player's values. */
    public static List<com.reality.core.creator.effect.CanvasStatusDisplay> statusDisplays(ServerPlayer player){
        var result=new LinkedHashMap<String,com.reality.core.creator.effect.CanvasStatusDisplay>();
        for(var action:CanvasPlayerBehavior.Action.values()){
            var outputs=select(player,action);if(outputs==null||outputs.isEmpty())continue;
            int priority=outputs.stream().mapToInt(CanvasPlayerBehavior.Output::priority).max().orElse(Integer.MIN_VALUE);
            for(var output:outputs){var node=output.node();var p=node.presentation();if(output.priority()!=priority||!com.reality.core.creator.effect.CanvasStatusPresentation.shown(p))continue;
                String key="behavior:"+action.wire()+":"+node.key()+":"+Integer.toUnsignedString(Objects.hash(p,node.allowed(),node.targets()));
                var expiry=PlayerBehaviorTimedEvents.displayExpiry(player,output);
                String fallback=node.allowed()?"行为允许":"行为限制";
                result.putIfAbsent(key,new com.reality.core.creator.effect.CanvasStatusDisplay(key,"behavior",p.displayName(fallback),p.description(),p.icon(),expiry,0));
            }
        }
        return List.copyOf(result.values());
    }
    private static List<CanvasPlayerBehavior.Output> selectConditional(ServerPlayer actor,CanvasPlayerBehavior.Action action){
        if(!ExternalRuleService.behaviorServiceActive(actor.getServer()))return List.of();
        var entry=index.get(action);if(entry==null)return List.of();
        // Read only dependencies. Repeated collision pairs reuse the graph result, but
        // still observe same-tick value changes; no inventory/world scan or saved grant.
        try{
            var context=new BlueprintContext(ItemStack.EMPTY,actor.level(),actor,entry.references());
            var values=entry.references().stream().map(ref->ref.read(context)).toList();
            var position=entry.spatial()?context.position("actor"):null;
            var cache=memos.computeIfAbsent(actor.getUUID(),id->new EnumMap<>(CanvasPlayerBehavior.Action.class));
            var previous=cache.get(action);
            if(previous!=null&&previous.plan()==entry&&previous.values().equals(values)&&Objects.equals(previous.position(),position))return previous.outputs();
            var outputs=new ArrayList<CanvasPlayerBehavior.Output>();for(var rule:entry.rules())if(rule.matchesPlayer(actor.getUUID(),actor.getGameProfile().getName()))outputs.addAll(rule.select(action,context));
            var selected=List.copyOf(outputs);cache.put(action,new Memo(entry,values,position,selected));return selected;
        }catch(RuntimeException error){
            long now=actor.serverLevel().getGameTime();Long previous=warned.putIfAbsent(actor.getUUID(),now);
            if(previous==null||now<previous||now-previous>=200){warned.put(actor.getUUID(),now);RealityMod.LOGGER.warn("Player behavior check failed; denying current action {} for {}",action,actor.getUUID(),error);}
            return null;
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void startBreaking(PlayerInteractEvent.LeftClickBlock event){
        if(!PlayerContacts.canUseBlock(event.getEntity(),event.getLevel(),event.getPos(),true))event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void breakBlock(BlockEvent.BreakEvent event){
        if(!PlayerContacts.canUseBlock(event.getPlayer(),event.getLevel(),event.getPos(),true))event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void pickup(ItemEntityPickupEvent.Pre event){
        if(event.getPlayer() instanceof ServerPlayer player&&!allows(player,CanvasPlayerBehavior.Action.PICKUP_ITEM,net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(event.getItemEntity().getItem().getItem()).toString(),null))event.setCanPickup(TriState.FALSE);
        // Never set TRUE: native delay/ownership and other Mods' denials remain authoritative.
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent event){
        if(!PlayerContacts.canAttack(event.getEntity(),event.getTarget()))event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interactBlock(PlayerInteractEvent.RightClickBlock event){
        if(!PlayerActions.canInteractBlock(event.getEntity(),event.getLevel(),event.getPos())){event.setCanceled(true);event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);}
        else if(!PlayerActions.canUse(event.getEntity(),event.getItemStack()))event.setUseItem(TriState.FALSE);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void useItem(PlayerInteractEvent.RightClickItem event){
        if(!PlayerActions.canUse(event.getEntity(),event.getItemStack())){event.setCanceled(true);event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void useOnEntity(PlayerInteractEvent.EntityInteract event){
        if (blocksEntityUse(event.getEntity(), event.getTarget(), event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void useOnEntityPart(PlayerInteractEvent.EntityInteractSpecific event){
        if (blocksEntityUse(event.getEntity(), event.getTarget(), event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void startUsing(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start event){
        if(event.getEntity() instanceof Player player&&!PlayerActions.canContinueUse(player,event.getItem()))event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void continueUsing(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Tick event){
        if(event.getEntity() instanceof Player player&&!PlayerActions.canContinueUse(player,event.getItem())){event.setCanceled(true);player.stopUsingItem();}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void releaseUsing(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Stop event){
        if(event.getEntity() instanceof Player player&&!PlayerActions.canContinueUse(player,event.getItem()))event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void placeBlock(BlockEvent.EntityPlaceEvent event){
        if(event.getEntity() instanceof Player player&&!PlayerActions.canPlace(player,event.getPlacedBlock().getBlock()))event.setCanceled(true);
    }

    /** Native player metadata follows tracking, respawn and dimension lifecycle.
     * Only resolved permission bits are sent, never predicates or private values. */
    public static void syncContactState(ServerPlayer player){
        var selected=new EnumMap<CanvasPlayerBehavior.Action,List<CanvasPlayerBehavior.Output>>(CanvasPlayerBehavior.Action.class);
        var candidates=new LinkedHashSet<String>();boolean targetValues=false;int defaults=0;
        for(var action:CanvasPlayerBehavior.Action.values()){
            if(action==CanvasPlayerBehavior.Action.DEATH)continue; // The server decides this during die(), with live values.
            var outputs=select(player,action);
            if(outputs==null){defaults|=PlayerBehaviorPolicy.bit(action);continue;}
            selected.put(action,outputs);if(!decide(outputs,"",NO_TARGET))defaults|=PlayerBehaviorPolicy.bit(action);
            for(var output:outputs){candidates.addAll(output.node().targets().ids());targetValues|=!output.node().targets().references().isEmpty();}
        }
        var previous=policies.get(player.getUUID());
        if(previous!=null&&previous.defaults()==defaults&&previous.selected().equals(selected)&&!targetValues)return;
        Map<String,Integer> ids;
        if(previous!=null&&previous.defaults()==defaults&&previous.selected().equals(selected))ids=previous.ids();
        else {var next=new HashMap<String,Integer>();for(String id:candidates){int mask=mask(selected,id,null,defaults);if(mask!=defaults)next.put(id,mask);}ids=Map.copyOf(next);}
        policies.put(player.getUUID(),new StaticPolicy(Map.copyOf(selected),defaults,ids,targetValues));
        var targets=new HashMap<UUID,Integer>();
        if(targetValues)for(var target:player.getServer().getPlayerList().getPlayers())if(target.level()==player.level()&&target.distanceToSqr(player)<=512*512){
            int mask=mask(selected,"minecraft:player",target,defaults);
            if(mask!=ids.getOrDefault("minecraft:player",defaults))targets.put(target.getUUID(),mask);
        }
        var policy=new PlayerBehaviorPolicy(defaults,ids,targets);var state=(PlayerContactState)player;
        state.reality$contactPolicy(policy);
        state.reality$contactFlags((!policy.allows(CanvasPlayerBehavior.Action.HURT_PLAYER,"",null)?PlayerContactState.NO_ATTACK_CONTACT:0)
                |(!policy.allows(CanvasPlayerBehavior.Action.ENTITY_COLLISION,"",null)?PlayerContactState.NO_ENTITY_COLLISION:0));
    }
    private static int mask(Map<CanvasPlayerBehavior.Action,List<CanvasPlayerBehavior.Output>> selected,String id,ServerPlayer target,int defaults){
        int mask=defaults;for(var entry:selected.entrySet())if(decide(entry.getValue(),id,input(entry.getValue(),target)))mask&=~PlayerBehaviorPolicy.bit(entry.getKey());else mask|=PlayerBehaviorPolicy.bit(entry.getKey());return mask;
    }
    private static void syncOnline(){var server=ServerLifecycleHooks.getCurrentServer();if(server!=null)for(var player:server.getPlayerList().getPlayers())syncContactState(player);}
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){
        if(!(event.getEntity() instanceof ServerPlayer player)||index.isEmpty()&&!PlayerBehaviorTimedEvents.hasRules()&&!policies.containsKey(player.getUUID())&&((PlayerContactState)player).reality$contactFlags()==0)return;
        syncContactState(player);
        if(index.isEmpty()&&!PlayerBehaviorTimedEvents.hasRules())policies.remove(player.getUUID());
        if(player.isSprinting()&&!PlayerActions.canSprint(player))player.setSprinting(false);
        if(player.isShiftKeyDown()&&!PlayerActions.canSneak(player))player.setShiftKeyDown(false);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event){policies.remove(event.getEntity().getUUID());if(event.getEntity() instanceof ServerPlayer player)syncContactState(player);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event){policies.remove(event.getEntity().getUUID());if(event.getEntity() instanceof ServerPlayer player)syncContactState(player);}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event){policies.remove(event.getEntity().getUUID());if(event.getEntity() instanceof ServerPlayer player)syncContactState(player);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){memos.remove(event.getEntity().getUUID());policies.remove(event.getEntity().getUUID());warned.remove(event.getEntity().getUUID());PlayerBehaviorTimedEvents.forget(event.getEntity().getUUID());}
    private PlayerBehaviorEvents() {}
    private static boolean blocksEntityUse(Player player, net.minecraft.world.entity.Entity target, ItemStack stack) {
        return !PlayerActions.canInteract(player, target) || !stack.isEmpty() && !PlayerActions.canUse(player, stack);
    }
}
