package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemBudgetView;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;

import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.ItemBudgetViewsPayload;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Native tracking + own inventory/open slots. No world scan, per-frame IO or client counter.
 * Each viewer gets only a bounded delta of selected object identities. */
@EventBusSubscriber(modid="reality")
public final class BlueprintItemBudgetViews {
    private static final int LIMIT=4096, ENTITY_BATCH=64;
    private static final UUID INVENTORY=new UUID(0,0);
    private record Plan(String revision,Set<ItemBlueprint.Form> forms){}
    private static final Map<DefinitionIdentity<ItemBlueprint>,Plan> plans=new LinkedHashMap<>(32,.75f,true);
    private static final ItemResolutionCache selections=new ItemResolutionCache(128,64);
    private static final class Tracking {
        final String dimension;
        final LinkedHashSet<UUID> targets=new LinkedHashSet<>();
        final Map<UUID,Map<ItemBudgetView.Key,ItemBudgetView>> sources=new LinkedHashMap<>();
        final Map<ItemBudgetView.Key,ItemBudgetView> sent=new HashMap<>();
        long lastWarning=Long.MIN_VALUE/2;
        Tracking(ServerPlayer p){dimension=p.level().dimension().location().toString();}
    }
    private static final Map<UUID,Tracking> tracking=new HashMap<>();
    private static long sentUpdates;
    public static long sentUpdates(){return sentUpdates;}
    private BlueprintItemBudgetViews(){}
    private static Tracking state(ServerPlayer p){return tracking.compute(p.getUUID(),(id,old)->old!=null&&old.dimension.equals(p.level().dimension().location().toString())?old:new Tracking(p));}
    public static void invalidate(ServerPlayer player){state(player).sent.clear();}
    private static Plan plan(ItemBlueprint item){
        var identity=new DefinitionIdentity<>(item);var cached=plans.get(identity);if(cached!=null)return cached;
        var forms=EnumSet.noneOf(ItemBlueprint.Form.class);for(var form:ItemBlueprint.Form.values())if(CanvasBudgetView.needed(CanvasBudgetView.canvas(item,form)))forms.add(form);
        var next=new Plan(forms.isEmpty()?"":ItemDefinitionSnapshotStore.fingerprint(item),Set.copyOf(forms));
        plans.put(identity,next);if(plans.size()>256)plans.remove(plans.keySet().iterator().next());return next;
    }
    /** Pure, exact same selection as use/equipment/placement; callers supply the actual viewer. */
    public static Optional<ItemBudgetView> project(ItemStack stack,ServerPlayer viewer,ItemBlueprint.Form form){
        if(stack.getCount()!=1)return Optional.empty();var item=BlueprintItem.definition(stack,viewer.level()).orElse(null);if(item==null)return Optional.empty();
        var plan=plan(item);if(!plan.forms().contains(form))return Optional.empty();
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();if(!tag.hasUUID("reality:holder_id"))return Optional.empty();
        String ref=BlueprintItemOverrides.reference(stack);
        var key=new ItemBudgetView.Key(tag.getUUID("reality:holder_id"),item.id(),ref,plan.revision(),form);
        var refs=selections.references(item,form);var context=new BlueprintContext(stack,viewer.level(),viewer,refs);
        // Unknown/unactivated/corrupt clocks cannot enable the default object's capabilities.
        for(var input:refs)if(input.kind()==StudioDataInput.Kind.TIMER&&input.read(context).isEmpty())return Optional.of(new ItemBudgetView(key,false,false,null));
        return Optional.of(new ItemBudgetView(key,false,true,selections.resolve(item,context,form).stateId()));
    }
    private static boolean tracked(Entity entity){return entity instanceof LivingEntity||entity instanceof ItemEntity||entity instanceof ItemFrame;}
    @SubscribeEvent public static void start(PlayerEvent.StartTracking e){if(e.getEntity() instanceof ServerPlayer p&&tracked(e.getTarget()))state(p).targets.add(e.getTarget().getUUID());}
    @SubscribeEvent public static void stop(PlayerEvent.StopTracking e){if(e.getEntity() instanceof ServerPlayer p){var t=tracking.get(p.getUUID());if(t!=null){t.targets.remove(e.getTarget().getUUID());t.sources.remove(e.getTarget().getUUID());}}}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){tracking.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){tracking.remove(e.getEntity().getUUID());}
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent e){tracking.clear();plans.clear();selections.clear();sentUpdates=0;}
    @SubscribeEvent public static void tick(PlayerTickEvent.Post e){if(e.getEntity() instanceof ServerPlayer p&&p.tickCount%5==0)refresh(p);}
    public static void refresh(ServerPlayer p){
        if(!com.reality.neoforge.creator.editor.CreatorWorkbenchService.hasItemBudgetViews(p.getServer())&&!BlueprintItemOverrides.hasBudgetViews(p.getServer())){
            var inactive=tracking.get(p.getUUID());if(inactive!=null){inactive.sources.clear();inactive.sent.clear();}return;
        }
        var t=state(p);var own=new LinkedHashMap<ItemBudgetView.Key,ItemBudgetView>();var seen=Collections.newSetFromMap(new IdentityHashMap<ItemStack,Boolean>());
        for(int i=0;i<p.getInventory().getContainerSize();i++)add(p,p.getInventory().getItem(i),ItemBlueprint.Form.HELD,own,seen,t);
        for(var slot:p.containerMenu.slots)add(p,slot.getItem(),ItemBlueprint.Form.HELD,own,seen,t);
        add(p,p.containerMenu.getCarried(),ItemBlueprint.Form.HELD,own,seen,t);source(t,INVENTORY,own);
        int count=Math.min(ENTITY_BATCH,t.targets.size());
        for(int i=0;i<count;i++){
            var id=t.targets.iterator().next();t.targets.remove(id);var entity=p.serverLevel().getEntity(id);
            if(entity==null||entity.isRemoved()){t.sources.remove(id);continue;}t.targets.add(id);
            var views=new LinkedHashMap<ItemBudgetView.Key,ItemBudgetView>();seen.clear();
            if(entity instanceof ItemEntity drop)add(p,drop.getItem(),ItemBlueprint.Form.GROUND,views,seen,t);
            else if(entity instanceof ItemFrame frame)add(p,frame.getItem(),ItemBlueprint.Form.HELD,views,seen,t);
            else if(entity instanceof LivingEntity living)for(var stack:living.getAllSlots())add(p,stack,ItemBlueprint.Form.HELD,views,seen,t);
            source(t,id,views);
        }
        var next=new LinkedHashMap<ItemBudgetView.Key,ItemBudgetView>();
        for(var source:t.sources.values())for(var entry:source.values()){
            if(!next.containsKey(entry.key())&&next.size()>=LIMIT){warn(p,t,"当前可见储量物品超过 4096 个，超出部分暂不预测能力");continue;}
            var previous=next.putIfAbsent(entry.key(),entry);
            if(previous!=null&&!previous.equals(entry))next.put(entry.key(),new ItemBudgetView(entry.key(),false,false,null));
        }
        var changed=new ArrayList<ItemBudgetView>();
        t.sent.forEach((key,value)->{if(!next.containsKey(key))changed.add(new ItemBudgetView(key,true,false,null));});
        next.forEach((key,value)->{if(!value.equals(t.sent.get(key)))changed.add(value);});
        for(int i=0;i<changed.size();i+=ItemBudgetViewsPayload.MAX_ENTRIES)PacketDistributor.sendToPlayer(p,new ItemBudgetViewsPayload(t.dimension,changed.subList(i,Math.min(changed.size(),i+ItemBudgetViewsPayload.MAX_ENTRIES))));
        sentUpdates+=changed.size();
        t.sent.clear();t.sent.putAll(next);
    }
    private static void source(Tracking t,UUID id,Map<ItemBudgetView.Key,ItemBudgetView> views){if(views.isEmpty())t.sources.remove(id);else t.sources.put(id,Map.copyOf(views));}
    private static void add(ServerPlayer viewer,ItemStack stack,ItemBlueprint.Form form,Map<ItemBudgetView.Key,ItemBudgetView> output,Set<ItemStack> seen,Tracking t){
        if(stack.isEmpty()||!(stack.getItem() instanceof BlueprintItem)||!seen.add(stack)||output.size()>=LIMIT)return;
        try{
            var definition=BlueprintItem.definition(stack,viewer.level()).orElse(null);if(definition==null||!plan(definition).forms().contains(form))return;
            // Actual visible server stack observation, outside the pure projection path.
            if(!BlueprintStacks.prepareRuntime(stack,definition,viewer.level(),null))return;
            project(stack,viewer,form).ifPresent(view->output.put(view.key(),view));
        }catch(RuntimeException error){warn(viewer,t,error.getMessage());}
    }
    private static void warn(ServerPlayer player,Tracking t,String message){long now=player.level().getGameTime();if(now-t.lastWarning>=100){t.lastWarning=now;RealityMod.LOGGER.warn("Item budget view withheld; source unchanged: {}",message);}}
}
