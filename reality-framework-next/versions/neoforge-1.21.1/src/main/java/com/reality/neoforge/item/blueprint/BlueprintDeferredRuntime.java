package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.CanvasChangeProgress;
import com.reality.common.creator.trigger.CanvasDeferredDiagnostics;
import com.reality.common.creator.trigger.CanvasDeferredSchedule;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.common.creator.trigger.CanvasEventSubjects;
import com.reality.common.creator.trigger.CanvasItemLocationStore;
import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasBudgetReferences;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasSequenceBudget;

import com.reality.core.event.EventContext;
import com.reality.core.holder.VariableHolder;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;

/** Server/world-owned waits survive consumption. Original actor and physical item never retarget
 * to another player or to another item sharing a blueprint. No renderer participates. */
@EventBusSubscriber(modid="reality")
public final class BlueprintDeferredRuntime {
    private static MinecraftServer server;
    private static CanvasDeferredStore store;
    private static CanvasItemLocationStore locations;
    private static Set<UUID> retainedLocations=Set.of();
    private static final Map<CanvasItemLocationStore.Location,Set<UUID>> pendingLocations=new HashMap<>();
    private static Map<UUID,CanvasDeferredStore.Task> tasks=Map.of();
    private static Map<UUID,CanvasDeferredStore.Task> sequenceGuards=Map.of();
    private static Set<UUID> itemIds=Set.of();
    private static Set<UUID> entityIds=Set.of();
    private static Set<UUID> blockIds=Set.of();
    private static Set<UUID> potionTargetIds=Set.of();
    private static final Set<UUID> destroyedPotionTargets=new HashSet<>();
    private static final Map<UUID,Map<Integer,WeakReference<Entity>>> carriers=new HashMap<>();
    private static final DeferredCarrierPool carrierPool=new DeferredCarrierPool();
    private static final Map<UUID,WeakReference<ItemStack>> exactSources=new HashMap<>();
    private static final Set<UUID> unresolvedSources=new HashSet<>();
    private static DeferredItemSources.Scan sourceScan;
    private static Set<UUID> sourceScanIds=Set.of();
    private static int sourceScanTick=Integer.MIN_VALUE,sourceScanBuilds;
    private static long sourceScanCount;
    private static long transferObservationCount;
    private record SourceWait(int attempts,long next){}
    private static final Map<UUID,SourceWait> missingSources=new HashMap<>();
    private static final String AMBIGUOUS_SOURCE="原物品身份歧义：存在重复 UUID，或来源／容器位置查询未完成或未成功保存；无法确认原件时保留等待，不选择存活副本";
    private static boolean sourceAmbiguous(String error){return error.startsWith("原物品身份歧义：");}
    private static final CanvasDeferredSchedule schedule=new CanvasDeferredSchedule();
    private static long lastTick=Long.MIN_VALUE,lastError=Long.MIN_VALUE/2;
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    private static final Map<CanvasDeferredStore.Group,UUID> scriptedGroups=new HashMap<>();
    public static boolean codeBusy(UUID source){return source!=null&&scriptedGroups.keySet().stream().anyMatch(g->g.item().equals(source));}
    private record Signature(ItemBlueprint definition,Map<UUID,String> values){}
    private static final Map<DefinitionIdentity<ItemBlueprint>,Signature> signatures=new LinkedHashMap<>(16,.75f,true);
    public static void start(MinecraftServer current,Path data){stop();server=current;carrierPool.start(current);try{var queue=new CanvasDeferredStore(data);locations=new CanvasItemLocationStore(data);store=queue;reindex();for(var task:tasks.values())if(Set.of("FAILED","EXECUTING").contains(task.status())||sourceAmbiguous(task.error()))RealityMod.LOGGER.warn("Deferred task {} retained as {}: {}",task.id(),task.status(),task.error());}catch(Exception error){stop();RealityMod.LOGGER.error("Deferred queue disabled; original files preserved",error);}}
    public static void stop(){scriptedGroups.clear();potionTargetIds=Set.of();destroyedPotionTargets.clear();server=null;store=null;locations=null;retainedLocations=Set.of();pendingLocations.clear();tasks=Map.of();sequenceGuards=Map.of();itemIds=Set.of();entityIds=Set.of();blockIds=Set.of();carriers.clear();carrierPool.clear();exactSources.clear();unresolvedSources.clear();sourceScan=null;sourceScanIds=Set.of();sourceScanTick=Integer.MIN_VALUE;sourceScanBuilds=0;sourceScanCount=0;transferObservationCount=0;missingSources.clear();schedule.clear();signatures.clear();lastTick=Long.MIN_VALUE;lastError=Long.MIN_VALUE/2;}
    /** Counts bounded source-index builds, not sleeping queue polls or candidate reads. */
    public static long sourceScanCount(){return sourceScanCount;}
    public static long transferObservationCount(){return transferObservationCount;}
    public static long carrierWorldScanCount(){return carrierPool.worldScans();}
    public static long carrierWorldVisitCount(){return carrierPool.worldVisits();}
    public static long carrierDiscoveryVisitCount(){return carrierPool.carrierVisits();}
    private static boolean trackingTransfers(){return store!=null&&server!=null&&server.isSameThread()&&!itemIds.isEmpty();}
    public static boolean watchesTransfer(ItemStack stack){return trackingTransfers()&&DeferredItemSources.mayContain(stack,itemIds);}
    /** Only used for the five native hopper slots; no full-world inventory polling. */
    public static boolean watchesTransfer(net.minecraft.world.Container container){
        if(!trackingTransfers())return false;
        if(container.getContainerSize()>DeferredItemSources.MAX_SCANNED_SLOTS)return true;
        for(int slot=0;slot<container.getContainerSize();slot++)if(DeferredItemSources.mayContain(container.getItem(slot),itemIds))return true;
        return false;
    }
    public static void transferred(net.minecraft.world.Container source,net.minecraft.world.Container destination){
        if(!trackingTransfers())return;
        // Native transport has already succeeded. Observation errors must not repeat, undo,
        // or crash that transport; preserve uncertain waits instead of inventing an owner.
        try{
            sourceScan=null;var observed=DeferredItemSources.observeTransfer(source,destination,itemIds);
            if(observed.observations().isEmpty()&&observed.complete())return;
            transferObservationCount++;
            if(!observed.complete()||!observed.current()){
                for(var id:List.copyOf(itemIds))itemAmbiguity(id,true);
                RealityMod.LOGGER.warn("Incomplete native transfer observation; waits retained: {}",observed.diagnostic());
            }else{
                remember(observed);
                var found=new HashSet<UUID>();observed.observations().values().forEach(found::addAll);wakeSources(found);
            }
        }catch(Exception error){
            for(var id:List.copyOf(itemIds))try{itemAmbiguity(id,true);}catch(Exception save){error.addSuppressed(save);}
            warn(error);
        }
    }
    /** Explicit editor restoration only, never a tick scan. Keep uncertain/failed provenance too. */
    public static boolean retainsIdentity(ItemStack stack){var id=identity(stack);return id!=null&&tasks.values().stream().anyMatch(t->t.physicalItem()&&t.item().equals(id));}
    static String signature(ItemBlueprint item,CanvasEventProgram p){
        var key=new DefinitionIdentity<>(item);var cached=signatures.get(key);if(cached==null){var values=new HashMap<UUID,String>();for(var e:item.events())if(e.delay()!=null||e.sequence()!=null&&e.sequence().stages().stream().anyMatch(s->s.cancellation()!=null)){var binding=item.budgets().get(e.id());String execution=e.toString()+(binding==null?"":"|budget:"+binding.privateDefinition())+(e.sequence()==null?"":CanvasBudgetReferences.delayDependencies(e,item.budgets().values()));values.put(e.id(),UUID.nameUUIDFromBytes(execution.getBytes(StandardCharsets.UTF_8)).toString());}cached=new Signature(item,Map.copyOf(values));signatures.put(key,cached);if(signatures.size()>128)signatures.remove(signatures.keySet().iterator().next());}return cached.values().get(p.id());
    }
    private static CanvasBlockEvent blockEvent(CanvasDeferredStore.Task task,ItemBlueprint item){return task.blockSource()==null?null:BlueprintBlockOverrides.resolve(server,new BlockInstanceOverrideStore.Locator(task.item(),task.dimension(),task.blockSource().position(),task.blueprint(),task.blockSource().flow()),task.itemReference()).flatMap(flow->flow.events().stream().filter(e->e.program().id().equals(task.program())).findFirst()).orElse(null);}
    private static CanvasEntityEvent entityEvent(CanvasDeferredStore.Task task){return com.reality.neoforge.entity.BlueprintEntityOverrides.resolve(server,task.item(),task.blueprint()).flatMap(d->d.events().stream().filter(e->e.program().id().equals(task.program())).findFirst()).orElse(null);}
    public static String entitySignature(CanvasEntityEvent event){if(event.program().delay()!=null&&event.budget()!=null)event=new CanvasEntityEvent(event.program(),event.players(),event.budget().privateDefinition());return UUID.nameUUIDFromBytes(event.toString().getBytes(StandardCharsets.UTF_8)).toString();}
    public static String entityDelaySignature(CanvasEntityEvent event,EntityBlueprint definition){var suffix=CanvasBudgetReferences.delayDependencies(event.program(),CanvasBudgetSources.bindings(definition.events().stream().map(CanvasEntityEvent::program).toList(),definition.events().stream().map(CanvasEntityEvent::budget).filter(Objects::nonNull).toList()));var base=entitySignature(event);return suffix.isEmpty()?base:UUID.nameUUIDFromBytes((base+suffix).getBytes(StandardCharsets.UTF_8)).toString();}
    private static CanvasEventProgram program(CanvasDeferredStore.Task task,ItemBlueprint item){if(task.entitySource()!=null){var entity=entityEvent(task);return entity==null?null:entity.program();}if(task.blockSource()!=null){var block=blockEvent(task,item);return block==null?null:block.program();}return item==null?null:item.events().stream().filter(e->task.program().equals(e.id())).findFirst().orElse(null);}
    private static String signature(CanvasDeferredStore.Task task,ItemBlueprint item,CanvasEventProgram p){
        if(task.entitySource()!=null){var definition=com.reality.neoforge.entity.BlueprintEntityOverrides.resolve(server,task.item(),task.blueprint()).orElseThrow();return entityDelaySignature(Objects.requireNonNull(entityEvent(task)),definition);}
        if(task.blockSource()!=null){var definition=BlueprintBlockOverrides.resolve(server,new BlockInstanceOverrideStore.Locator(task.item(),task.dimension(),task.blockSource().position(),task.blueprint(),task.blockSource().flow()),task.itemReference()).orElseThrow();return BlueprintBlockCombinations.delaySignature(Objects.requireNonNull(blockEvent(task,item)),definition);}
        return signature(item,p);
    }
    /** null means no proven live source; an empty live reference explicitly restores inheritance.
     * Missing private snapshots fail closed: never substitute the public template. */
    static Optional<ItemBlueprint> itemDefinition(CanvasDeferredStore.Task task,String liveReference,
            java.util.function.BiFunction<UUID,String,Optional<ItemBlueprint>> lookup){
        return task.physicalItem()?lookup.apply(task.blueprint(),liveReference==null?task.itemReference():liveReference):Optional.empty();
    }
    private static ItemBlueprint itemDefinition(CanvasDeferredStore.Task task,Located located){
        String live=located==null||located.stack().isEmpty()?null:BlueprintItemOverrides.reference(located.stack());
        return itemDefinition(task,live,(template,reference)->BlueprintItemOverrides.find(server,template,reference)).orElse(null);
    }
    private static void reindex(){
        var potionTargets=new HashSet<UUID>();if(store!=null)for(var task:store.catalog().tasks())if(task.potionSource()!=null&&!task.potionSource().player()&&!task.potionSource().destroyed()&&task.status().equals("PENDING"))potionTargets.add(task.target());potionTargetIds=Set.copyOf(potionTargets);
        var rows=new HashMap<UUID,CanvasDeferredStore.Task>();var ids=new HashSet<UUID>();var entities=new HashSet<UUID>();var blocks=new HashSet<UUID>();var ranges=new HashSet<UUID>();
        if(store!=null)for(var t:store.catalog().tasks()){rows.put(t.id(),t);if(t.status().equals("PENDING")){if(t.physicalItem())ids.add(t.item());if(t.entitySource()!=null)entities.add(t.item());if(t.blockSource()!=null)blocks.add(t.item());var item=itemDefinition(t,null);var p=program(t,item);if(p!=null&&p.delay()!=null&&p.delay().range()!=null&&p.delay().range().enabled()&&p.delay().timer().exit().equals("cancel"))ranges.add(t.id());}}
        var newlyWatched=new HashSet<>(ids);newlyWatched.removeAll(itemIds);
        tasks=Map.copyOf(rows);itemIds=Set.copyOf(ids);entityIds=Set.copyOf(entities);blockIds=Set.copyOf(blocks);carriers.keySet().retainAll(itemIds);exactSources.keySet().retainAll(itemIds);missingSources.keySet().retainAll(itemIds);
        var guards=new HashMap<UUID,CanvasDeferredStore.Task>();for(var task:rows.values())if(task.sequenceWait()&&task.status().equals("PENDING"))guards.put(task.id(),task);sequenceGuards=Map.copyOf(guards);
        var retained=new HashSet<UUID>();for(var task:tasks.values())if(task.physicalItem()&&!task.destroyed())retained.add(task.item());
        retainedLocations=Set.copyOf(retained);
        // Cleanup is best-effort after a queue commit. Stale hints never grant execution and are
        // filtered by wanted IDs; a cleanup failure must not roll back a committed effect.
        if(locations!=null)try{locations.reconcile(retainedLocations,Set.of(),Map.of());}catch(Exception error){warn(error);}
        unresolvedSources.retainAll(itemIds);for(var task:tasks.values())if(task.physicalItem()&&sourceAmbiguous(task.error()))unresolvedSources.add(task.item());
        carrierPool.discover(newlyWatched,BlueprintDeferredRuntime::observe);
        schedule.sync(store==null?List.of():store.catalog().tasks(),ranges,server.overworld().getGameTime());
    }
    private static UUID identity(ItemStack stack){var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();return tag.hasUUID("reality:holder_id")?tag.getUUID("reality:holder_id"):null;}
    public static void observe(ItemStack stack,Entity carrier){
        if(store==null||carrier==null||carrier.level().isClientSide()||carrier.getServer()!=server||!server.isSameThread())return;
        carrierPool.joined(carrier);
        var id=identity(stack);if(id==null||!itemIds.contains(id))return;
        // Existing native inventory ticks already tell us about genuinely carried blueprint
        // stacks. Use that signal only to wake a missing source, never as uniqueness evidence.
        if(missingSources.containsKey(id))wakeSources(Set.of(id));if(carrier instanceof ServerPlayer||carrier instanceof ItemEntity)return;
        var tracked=carriers.computeIfAbsent(id,ignored->new HashMap<>());
        if(!tracked.containsKey(carrier.getId()))tracked.entrySet().removeIf(e->{var old=e.getValue().get();return old==null||old.isRemoved();});
        tracked.put(carrier.getId(),new WeakReference<>(carrier));
    }
    @SubscribeEvent public static void itemJoined(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event){
        if(event.getLevel().isClientSide()||event.getLevel().getServer()!=server)return;
        var entity=event.getEntity();carrierPool.joined(entity);
        if(entity instanceof ItemEntity item){
            observe(item.getItem(),item);
            // A dropped vanilla bundle/shulker has no identity of its own. Its contents can
            // nevertheless restore a missing original. This only wakes existing requests.
            if(!missingSources.isEmpty()&&DeferredItemSources.mayContain(item.getItem(),missingSources.keySet())){sourceScan=null;wakeSources(Set.copyOf(missingSources.keySet()));}
        }
    }
    @SubscribeEvent public static void containerLeft(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event){
        if(event.getLevel().isClientSide()||event.getLevel().getServer()!=server)return;
        carrierPool.left(event.getEntity());
        if(!trackingTransfers())return;
        try{
            var observed=DeferredItemSources.observeRemoval(event.getEntity());if(observed.observations().isEmpty())return;
            var known=locations.locations(itemIds);var affected=new HashSet<UUID>();for(var address:observed.observations().keySet())affected.addAll(known.getOrDefault(address,Set.of()));if(affected.isEmpty())return;
            sourceScan=null;if(remember(observed))wakeSources(affected);
        }catch(Exception error){warn(error);} // Never repeat or prevent the native destruction/drop.
    }
    @SubscribeEvent public static void menuOpened(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open event){
        observeMenu(event);
    }
    @SubscribeEvent public static void menuClosed(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Close event){
        observeMenu(event);
    }
    private static void observeMenu(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent event){
        if(!(event.getEntity() instanceof ServerPlayer player)||player.getServer()!=server||store==null||itemIds.isEmpty())return;
        sourceScan=null;var observed=DeferredItemSources.observeMenu(event.getContainer(),itemIds);
        if(!observed.complete()||!observed.current()){
            for(var id:List.copyOf(itemIds))itemAmbiguity(id,true);
            RealityMod.LOGGER.warn("Incomplete closing/opening container observation; deferred identities retained: {}",observed.diagnostic());
        }else remember(observed);
        if(!missingSources.isEmpty())wakeSources(Set.copyOf(missingSources.keySet()));
    }
    private static boolean remember(DeferredItemSources.Scan observed){
        pendingLocations.putAll(observed.observations());
        try{locations.reconcile(retainedLocations,itemIds,pendingLocations);pendingLocations.clear();return true;}
        catch(Exception error){
            // Keep unsaved observations in-session and persist ambiguity in the independent queue.
            // If both writes fail, the log is authoritative: no crash-durability claim is possible.
            var affected=new HashSet<UUID>();pendingLocations.values().forEach(affected::addAll);
            for(var id:affected)itemAmbiguity(id,true);warn(error);return false;
        }
    }
    @SubscribeEvent public static void playerJoined(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event){
        if(event.getEntity() instanceof ServerPlayer player&&player.getServer()==server&&!missingSources.isEmpty())wakeSources(Set.copyOf(missingSources.keySet()));
    }
    private static void wakeSources(Set<UUID> requested){
        if(missingSources.isEmpty())return;var awakened=new HashSet<UUID>();for(var id:requested)if(missingSources.remove(id)!=null)awakened.add(id);
        if(awakened.isEmpty())return;long now=server.overworld().getGameTime();
        for(var task:tasks.values())if(task.physicalItem()&&task.status().equals("PENDING")&&awakened.contains(task.item()))schedule.retry(task.id(),now);
    }
    public static boolean waiting(ItemStack stack,UUID program){var id=identity(stack);return id!=null&&schedule.blocked(id,program);}
    static boolean waiting(BlueprintContext input,UUID program){var id=identity(input.runtimeStack());var target=input.runtimePotionTarget();return id!=null&&(target==null?schedule.blocked(id,program):schedule.blockedPotion(id,program,target.getUUID()));}
    static boolean waitingBlock(BlueprintBlockEntity block,UUID program,UUID target,UUID participant){return schedule.blockedBlock(UUID.fromString(block.holderId()),program,target,participant);}
    public static boolean waitingEntity(UUID entity,UUID program,UUID target,UUID participant){return schedule.blockedEntity(entity,program,target,participant);}
    static boolean waitingBlockBudget(BlueprintBlockEntity block,UUID program,UUID participant){return schedule.blockedBlockParticipant(UUID.fromString(block.holderId()),program,participant);}
    public static boolean waitingEntityBudget(UUID entity,UUID program,UUID participant){return schedule.blockedEntityParticipant(entity,program,participant);}
    /** A range-cancelled middle wait is not an output task: READY opens an input gate,
     * CANCELLED resets its event progress. Neither state grants a remembered condition. */
    public record SequenceSource(UUID blueprint,UUID item,UUID actor,String dimension,CanvasRegion.Position origin,
                                 CanvasDeferredStore.BlockSource block,CanvasDeferredStore.EntitySource entity,
                                 CanvasDeferredStore.Participant participant,String itemReference,String signature,String key,CanvasDeferredStore.PotionSource potion){
        public SequenceSource(UUID blueprint,UUID item,UUID actor,String dimension,CanvasRegion.Position origin,CanvasDeferredStore.BlockSource block,CanvasDeferredStore.EntitySource entity,CanvasDeferredStore.Participant participant,String itemReference,String signature,String key){this(blueprint,item,actor,dimension,origin,block,entity,participant,itemReference,signature,key,null);}
    }
    public record SequenceGate(boolean blocked,CanvasEventCombination.State state){}
    private static UUID sequenceId(SequenceSource source,CanvasEventProgram program,CanvasEventCombination.State state){
        return UUID.nameUUIDFromBytes(("sequence-wait:"+source.item()+":"+program.id()+":"+source.key()+":"+source.signature()+":"+state.cursor()+":"+state.time()+":"+state.readyAt()+":"+state.lastToken()).getBytes(StandardCharsets.UTF_8));
    }
    public static SequenceGate sequenceGate(SequenceSource source,CanvasEventProgram program,CanvasEventCombination.State previous){
        if(program.sequence()==null||program.sequence().cancellation(previous)==null)return new SequenceGate(false,previous);
        if(store==null)throw new IllegalStateException("步骤等待队列不可用，未推进连续流程");
        var id=sequenceId(source,program,previous);var task=tasks.get(id);
        // A native input may arrive before ServerTick.Post on the due tick. Observe the
        // already accepted wait now; do not drop that real input behind a one-tick lag.
        if(task!=null&&task.status().equals("PENDING")){executeGroup(List.of(task),server.overworld().getGameTime());task=tasks.get(id);}
        if(task==null)throw new IllegalStateException("步骤等待记录缺失，未把未知等待当作通过");
        return switch(task.status()){
            case "READY"->new SequenceGate(false,previous);
            case "CANCELLED"->new SequenceGate(false,CanvasEventCombination.State.empty());
            default->new SequenceGate(true,previous);
        };
    }
    public static final class SequenceChanges {
        private final Map<UUID,CanvasDeferredStore.Task> removals=new LinkedHashMap<>(),additions=new LinkedHashMap<>();
        public void advance(SequenceSource source,CanvasEventProgram program,CanvasEventCombination.State previous,CanvasEventCombination.State next,StudioDataInput.Context context){
            if(program.sequence()==null||previous.equals(next))return;
            if(program.sequence().cancellation(previous)!=null){var id=sequenceId(source,program,previous);var old=tasks.get(id);if(old==null)throw new IllegalStateException("步骤等待记录已变化");removals.put(id,old);}
            var mounts=program.sequence().cancellation(next);if(mounts==null)return;
            if(store==null)throw new IllegalStateException("步骤等待队列不可用");
            var inside=mounts.range().region().contains(context);if(inside==null)throw new IllegalArgumentException("无法确认步骤等待开始时的范围位置");
            var id=sequenceId(source,program,next);
            var task=new CanvasDeferredStore.Task(id,source.blueprint(),program.id(),source.item(),source.actor(),source.dimension(),next.time(),next.readyAt(),-1,source.signature(),false,source.origin(),"PENDING","",source.block(),source.entity(),id,source.participant(),source.itemReference(),inside).withSequenceStage(next.cursor()-1).withPotionSource(source.potion());
            task=task.withChangeTrace(com.reality.common.creator.trigger.CanvasChangeProgress.trace(next));
            additions.put(id,task);validate();
        }
        private List<CanvasDeferredStore.Task> replacement(){
            var rows=new ArrayList<CanvasDeferredStore.Task>();for(var task:store.catalog().tasks())if(!removals.containsKey(task.id()))rows.add(task);rows.addAll(additions.values());return rows;
        }
        private void validate(){new CanvasDeferredStore.Catalog(CanvasDeferredStore.FORMAT,replacement());}
        public void commit(Runnable progressWrite){
            if(removals.isEmpty()&&additions.isEmpty()){progressWrite.run();return;}
            // Final-output waits may already have been saved by the enclosing event. Merge
            // only our exact rows; do not overwrite that sibling transaction's additions.
            for(var entry:removals.entrySet())if(!entry.getValue().equals(tasks.get(entry.getKey())))throw new IllegalStateException("步骤等待在提交前改变");
            var before=store.catalog();boolean saved=false;
            try{store.replace(before,replacement());saved=true;reindex();progressWrite.run();}
            catch(Exception error){if(saved)try{var current=store.catalog();store.replace(current,before.tasks());reindex();}catch(Exception rollback){error.addSuppressed(rollback);}throw new IllegalStateException("步骤等待或进度保存失败，未执行后续步骤",error);}
        }
    }
    static SequenceSource sequenceSource(BlueprintContext input,ItemBlueprint definition,CanvasEventProgram program){
        return sequenceSource(input,definition,program,true);
    }
    static SequenceSource sequenceSource(BlueprintContext input,ItemBlueprint definition,CanvasEventProgram program,boolean includeTarget){
        var stack=input.runtimeStack();var item=identity(stack);if(item==null)throw new IllegalStateException("连续等待需要原物品身份");var actor=input.runtimeActor();
        var target=includeTarget?input.runtimePotionTarget():null;var potion=target==null?null:new CanvasDeferredStore.PotionSource(target.getUUID(),target instanceof ServerPlayer,false);
        String key=program.id()+(program.potionInputs()?":potion:"+input.runtimeActorId()+":"+(target==null?"pending":target.getUUID()):program.changeWatch()!=null?":"+input.runtimeActorId():"");
        return new SequenceSource(definition.id(),item,input.runtimeActorId(),input.runtimeLevel().dimension().location().toString(),input.position("self"),null,null,null,BlueprintItemOverrides.reference(stack),signature(definition,program),key,potion);
    }
    public static Pending prepareEntity(List<CanvasDeferredStore.Task> additions){if(additions.stream().anyMatch(t->t.entitySource()==null))throw new IllegalArgumentException("等待来源不是生物");return prepareBlock(additions);}
    static Pending prepareBlock(List<CanvasDeferredStore.Task> additions){
        if(store==null)throw new IllegalStateException("延迟队列不可用，未接受对象等待");var before=store.catalog();var all=new ArrayList<>(before.tasks());all.addAll(additions);new CanvasDeferredStore.Catalog(CanvasDeferredStore.FORMAT,all);
        return new Pending(before,List.copyOf(additions),ItemStack.EMPTY,null);
    }
    public static final class Pending {
        private final CanvasDeferredStore.Catalog before;
        private final List<CanvasDeferredStore.Task> additions;
        private final ItemStack stack;private final Entity carrier;
        private boolean committed;
        private Pending(CanvasDeferredStore.Catalog before,List<CanvasDeferredStore.Task> additions,ItemStack stack,Entity carrier){this.before=before;var trace=additions.isEmpty()?null:com.reality.neoforge.creator.rule.ExternalRuleService.captureChanges();this.additions=trace==null?additions:additions.stream().map(t->t.withChangeTrace(trace)).toList();this.stack=stack;this.carrier=carrier;}
        public boolean current(){return additions.isEmpty()||store!=null&&before.equals(store.catalog());}
        public Set<UUID> programs(){return additions.stream().map(CanvasDeferredStore.Task::program).collect(java.util.stream.Collectors.toUnmodifiableSet());}
        public void commit(){if(additions.isEmpty())return;try{var all=new ArrayList<>(before.tasks());all.addAll(additions);store.replace(before,all);committed=true;reindex();var id=identity(stack);if(id!=null&&!stack.isEmpty())exactSources.putIfAbsent(id,new WeakReference<>(stack));observe(stack,carrier);}catch(java.io.IOException error){throw new IllegalStateException("延迟任务保存失败；本次输出撤销",error);}}
        public void rollback(){if(!committed)return;try{var added=new HashSet<UUID>();additions.forEach(t->added.add(t.id()));var current=store.catalog();store.replace(current,current.tasks().stream().filter(t->!added.contains(t.id())).toList());reindex();committed=false;}catch(java.io.IOException error){throw new IllegalStateException("对象延迟回滚失败，必须核对等待队列",error);}}
        /** Used inside a budget settlement: it may refund only after queue compensation.
         * A suppressed compensation error makes that settlement retain its EXECUTING lock. */
        public void commitOrRollback(){try{commit();}catch(RuntimeException error){try{rollback();}catch(RuntimeException rollback){error.addSuppressed(rollback);}throw error;}}
    }
    public static Pending prepare(BlueprintContext input,ItemBlueprint definition,UUID owner,EventContext event,Predicate<CanvasEventProgram> ready){
        return prepare(input,definition,owner,event,ready,Map.of());
    }
    public static Pending prepare(BlueprintContext input,ItemBlueprint definition,UUID owner,EventContext event,Predicate<CanvasEventProgram> ready,Map<UUID,Integer> paid){
        return prepare(input,definition,owner,event,ready,paid,input);
    }
    public static Pending prepare(BlueprintContext input,ItemBlueprint definition,UUID owner,EventContext event,Predicate<CanvasEventProgram> ready,Map<UUID,Integer> paid,StudioDataInput.Context roles){
        return prepare(input,definition,owner,List.of(event),ready,paid,roles);
    }
    static Pending prepare(BlueprintContext input,ItemBlueprint definition,UUID owner,List<EventContext> events,Predicate<CanvasEventProgram> ready,Map<UUID,Integer> paid,StudioDataInput.Context roles){
        var stack=input.runtimeStack();var additions=new ArrayList<CanvasDeferredStore.Task>();
        UUID pulse=null;
        for(var p:definition.events())if(p.delay()!=null&&p.owner().equals(owner)&&ready.test(p)){
            var event=events.stream().filter(e->BlueprintFunctionRuntime.acceptsInput(p,e)).findFirst().orElse(null);if(event==null)continue;
            Integer priority=definition.budgets().containsKey(p.id())||!CanvasSequenceBudget.of(p).isEmpty()?paid.get(p.id()):p.triggerPriority(roles);if(priority==null)continue;
            if(store==null||input.runtimeLevel().getServer()!=server)throw new IllegalStateException("延迟队列不可用，未执行这次输出");
            var instance=identity(stack);if(instance==null||stack.getCount()!=1)throw new IllegalStateException("延迟事件需要独立物品身份");
            var target=input.runtimePotionTarget();if(CanvasEventProgram.potionEvent(event.eventType())&&target==null)throw new IllegalStateException("药剂等待缺少实际命中目标");
            if(waiting(input,p.id()))continue;
            if(pulse==null)pulse=event.deduplicationKey().map(k->UUID.nameUUIDFromBytes((event.eventType()+":"+k).getBytes(StandardCharsets.UTF_8))).orElseGet(UUID::randomUUID);
            UUID id=UUID.nameUUIDFromBytes((instance+":"+p.id()+":"+pulse).getBytes(StandardCharsets.UTF_8));if(tasks.containsKey(id)||additions.stream().anyMatch(t->t.id().equals(id)))continue;
            long now=server.overworld().getGameTime();var actor=input.runtimeActor();
            additions.add(new CanvasDeferredStore.Task(id,definition.id(),p.id(),instance,input.runtimeActorId(),input.runtimeLevel().dimension().location().toString(),now,Math.addExact(now,p.delay().timer().duration()),priority,signature(definition,p),Boolean.TRUE.equals(event.getAttribute("studio_item_consumed").orElse(false)),input.position("self"),"PENDING","").withPulse(pulse).withItemReference(BlueprintItemOverrides.reference(stack)).withRangeInside(p.acceptedRangeInside(roles)).withPotionSource(target==null?null:new CanvasDeferredStore.PotionSource(target.getUUID(),target instanceof ServerPlayer,false)));
        }
        return new Pending(store==null?null:store.catalog(),List.copyOf(additions),stack,input.runtimeCarrier());
    }
    private record Located(ItemStack stack,Entity carrier,boolean ambiguous,boolean incomplete,DeferredItemSources.SourceLease lease){
        Located(ItemStack stack,Entity carrier,boolean ambiguous){this(stack,carrier,ambiguous,false,null);}
    }
    private record Candidate(ItemStack stack,Entity carrier,DeferredItemSources.SourceLease lease){Candidate(ItemStack stack,Entity carrier){this(stack,carrier,null);}}
    private static DeferredItemSources.Scan sources(){
        int now=server.getTickCount();if(sourceScanTick!=now){sourceScanTick=now;sourceScan=null;sourceScanBuilds=0;}
        // Completing one group only shrinks the watched IDs; its already-built index remains
        // valid for all remaining groups. New IDs or actual slot changes still require a rebuild.
        if(sourceScan==null||!sourceScanIds.containsAll(itemIds)||!sourceScan.current()){
            sourceScanIds=itemIds;
            if(++sourceScanBuilds>4)sourceScan=DeferredItemSources.incomplete("同一 tick 的原物品定位反复变化，等待下一轮完整查询");
            else{
                // An unsaved close observation must not disappear from the next source lookup.
                try{locations.reconcile(retainedLocations,itemIds,pendingLocations);pendingLocations.clear();}
                catch(Exception error){warn(error);return sourceScan=DeferredItemSources.incomplete("原物品容器索引尚未成功保存，保留等待");}
                var ground=carrierPool.items();
                sourceScan=DeferredItemSources.scan(server,itemIds,locations.locations(itemIds),ground,()->ground.equals(carrierPool.items()));sourceScanCount++;
                if(!sourceScan.current()||!remember(sourceScan))sourceScan=DeferredItemSources.incomplete("原物品容器定位发生变化或保存失败，保留等待");
            }
        }
        return sourceScan;
    }
    private static List<Candidate> candidates(UUID id,DeferredItemSources.Scan scan){
        var found=new ArrayList<Candidate>();
        for(var lease:scan.findValidated(id))found.add(new Candidate(lease.evidence()==null?lease.working():lease.evidence(),null,lease));
        var tracked=carriers.get(id);
        if(tracked!=null)for(var entry:List.copyOf(tracked.entrySet())){
            var carrier=entry.getValue().get();
            if(carrier==null||carrier.isRemoved()){tracked.remove(entry.getKey());continue;}
            if(!(carrier.level() instanceof net.minecraft.server.level.ServerLevel level)||level.getServer()!=server||level.getEntity(carrier.getId())!=carrier)continue;
            var stack=carrier instanceof ItemEntity ground?ground.getItem():BlueprintPotionRuntime.payloadStack(carrier);
            if(!stack.isEmpty()&&id.equals(identity(stack)))found.add(new Candidate(stack,carrier));
            else tracked.remove(entry.getKey());
        }
        return List.copyOf(found);
    }
    private static Located locate(UUID id,UUID blueprint){
        var scan=sources();var found=candidates(id,scan);
        boolean incomplete=!scan.complete(id);
        if(found.isEmpty())return new Located(ItemStack.EMPTY,null,false,incomplete,null);
        // Count locations, not just Java references: two live entities/slots containing the same
        // stack object are still two physical sources. A snapshot is never a writable candidate.
        var first=found.getFirst();boolean ambiguous=found.size()!=1||first.stack().getCount()!=1||!BlueprintItem.id(first.stack()).filter(blueprint::equals).isPresent();
        var exact=exactSources.get(id);if(found.size()>1&&exact!=null&&found.stream().filter(c->c.stack()==exact.get()).count()>1)exactSources.remove(id);
        return new Located(first.stack(),first.carrier(),ambiguous,incomplete,first.lease());
    }
    private static boolean itemAmbiguity(UUID id,boolean uncertain){
        if(uncertain)unresolvedSources.add(id);
        try{
            var before=store.catalog();var after=before.tasks().stream().map(t->{
                if(!t.physicalItem()||!t.item().equals(id)||!t.status().equals("PENDING")||t.destroyed())return t;
                if(uncertain)return t.error().equals(AMBIGUOUS_SOURCE)?t:t.state("PENDING",AMBIGUOUS_SOURCE);
                return sourceAmbiguous(t.error())?t.state("PENDING",""):t;
            }).toList();
            if(!after.equals(before.tasks())){
                store.replace(before,after);reindex();
                if(uncertain)RealityMod.LOGGER.warn("Deferred item {} retained: {}",id,AMBIGUOUS_SOURCE);
            }
            if(!uncertain)unresolvedSources.remove(id);return true;
        }catch(Exception error){warn(error);return false;}
    }
    private static void update(CanvasDeferredStore.Task task,CanvasDeferredStore.Task next)throws java.io.IOException{
        var before=store.catalog();var rows=new ArrayList<>(before.tasks());rows.removeIf(t->t.id().equals(task.id()));if(next!=null)rows.add(next);store.replace(before,rows);reindex();
    }
    public static void destroyed(ItemStack stack){
        var id=identity(stack);if(id==null||!itemIds.contains(id)||store==null)return;
        var scan=sources();var live=candidates(id,scan);var exact=exactSources.get(id);
        if(!scan.complete(id)){itemAmbiguity(id,true);return;}
        // Damage callbacks can arrive before the dying entity is marked removed. Exclude only
        // that exact stack; another copy with the same UUID is not proof that the original died.
        if(stack.getCount()>1||live.stream().anyMatch(c->c.stack()!=stack)||live.stream().filter(c->c.stack()==stack).count()>1){itemAmbiguity(id,true);return;}
        boolean uncertain=unresolvedSources.contains(id)||tasks.values().stream().anyMatch(t->t.physicalItem()&&t.item().equals(id)&&sourceAmbiguous(t.error()));
        if(uncertain&&(exact==null||exact.get()!=stack)){itemAmbiguity(id,true);return;}
        try{var before=store.catalog();store.replace(before,before.tasks().stream().map(t->t.physicalItem()&&t.item().equals(id)?t.withoutItem():t).toList());reindex();}catch(Exception error){warn(error);}
    }
    /** Native block replacement is proof of removal; a chunk unload is not. Never create
     * an identity while observing removal of a source that has no accepted waits. */
    static void destroyedBlock(BlueprintBlockEntity block){
        var id=block.existingBlockInstance();if(store==null||id==null||!blockIds.contains(id)||block.getLevel()==null||block.getLevel().isClientSide())return;
        try{var before=store.catalog();store.replace(before,before.tasks().stream().map(t->t.blockSource()!=null&&t.item().equals(id)&&t.dimension().equals(block.getLevel().dimension().location().toString())&&t.blockSource().position()==block.getBlockPos().asLong()?t.withoutItem():t).toList());reindex();}catch(Exception error){warn(error);}
    }
    public static void destroyedEntity(net.minecraft.world.entity.LivingEntity entity){
        if(store==null||!entityIds.contains(entity.getUUID()))return;
        try{var before=store.catalog();store.replace(before,before.tasks().stream().map(t->t.entitySource()!=null&&t.item().equals(entity.getUUID())?t.withoutItem():t).toList());reindex();}catch(Exception error){warn(error);}
    }
    private static void flushDestroyedPotionTargets(){
        if(store==null||destroyedPotionTargets.isEmpty())return;
        try{var before=store.catalog();store.replace(before,before.tasks().stream().map(t->t.potionSource()!=null&&!t.potionSource().player()&&destroyedPotionTargets.contains(t.target())?t.withPotionSource(new CanvasDeferredStore.PotionSource(t.target(),false,true)):t).toList());destroyedPotionTargets.clear();reindex();}
        catch(Exception error){warn(error);} // Keep the in-session tombstone until the queue can save.
    }
    @SubscribeEvent public static void itemRemoved(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event){
        var removed=event.getEntity();if(store!=null&&removed.getServer()==server&&!(removed instanceof ServerPlayer)&&potionTargetIds.contains(removed.getUUID())&&removed.getRemovalReason()!=null&&removed.getRemovalReason().shouldDestroy()){destroyedPotionTargets.add(removed.getUUID());flushDestroyedPotionTargets();}
        if(event.getEntity() instanceof ItemEntity item&&!item.level().isClientSide()&&!item.getItem().isEmpty()&&item.getRemovalReason()!=null&&item.getRemovalReason().shouldDestroy())destroyed(item.getItem());
        if(event.getEntity() instanceof net.minecraft.world.entity.LivingEntity entity&&!entity.level().isClientSide()&&entity.getRemovalReason()!=null&&entity.getRemovalReason().shouldDestroy())destroyedEntity(entity);
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){tick(event.getServer());}
    public static void tick(MinecraftServer current){
        if(current!=server||store==null)return;long now=current.overworld().getGameTime();if(lastTick==now)return;lastTick=now;
        flushDestroyedPotionTargets();
        // Only live cancellation waits, never every authored object/graph. Actor-only
        // checks use positions and do not scan inventories. Completed guards sleep.
        for(var task:sequenceGuards.values())executeGroup(List.of(task),now);
        if(now<schedule.nextWake())return;
        for(var group:schedule.pollGroups(now,32))executeGroup(group,now);
    }
    private record Plan(boolean retry,boolean cancel,List<CanvasEventProgram.Effect> effects,CanvasEffectEngine.Holders holders,boolean skipped,DeferredItemSources.SourceLease lease,com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput output){
        Plan(boolean retry,boolean cancel,List<CanvasEventProgram.Effect> effects,CanvasEffectEngine.Holders holders,boolean skipped){this(retry,cancel,effects,holders,skipped,null,null);}
    }
    /** Evaluate every branch before any write. Cancellation/conditions remain branch-local, while
     * shared effect-card identity and priority are resolved once for the exact causal pulse. */
    private static void executeGroup(List<CanvasDeferredStore.Task> candidates,long now){
        if(!candidates.isEmpty()&&scriptedGroups.containsKey(candidates.getFirst().group()))return;
        // Different recipients of one accepted source may write the same actor/world/self.
        // Explicit waits are already durable: reserve that source before capturing another
        // worker, rather than let the first success invalidate all its sibling recipients.
        if(!candidates.isEmpty()){
            var item=candidates.getFirst().item();
            if(candidates.getFirst().physicalItem()&&BlueprintPotionRuntime.pendingSource(item)||codeBusy(item)){
                for(var task:candidates)schedule.retry(task.id(),now+1);return;
            }
        }
        var accepted=new ArrayList<CanvasDeferredStore.Task>();var plans=new ArrayList<Plan>();var stagedSources=new HashMap<UUID,DeferredItemSources.SourceLease>();boolean retry=false,saveFailed=false;
        for(var task:candidates){
            if(!task.equals(tasks.get(task.id())))continue;
            try{
                // A due wait checks the exact physical source before choosing its effective
                // definition. Pre-due actor-only gates keep their cheap no-inventory-scan path.
                boolean lookupReady=(task.actor()==null||server.getPlayerList().getPlayer(task.actor())!=null)&&(task.potionSource()==null||task.potionSource().destroyed()||potionTarget(task)!=null);
                Located located=task.physicalItem()&&!task.destroyed()&&now>=task.due()&&lookupReady?locate(task.item(),task.blueprint()):null;
                var sourceProblem=located==null?null:sourceProblem(task,located);
                if(sourceProblem!=null){accepted.add(task);plans.add(sourceProblem);retry=true;continue;}
                var definition=itemDefinition(task,located);
                var p=program(task,definition);
                if(p==null||task.mounts(p)==null||!task.signature().equals(signature(task,definition,p))){update(task,task.state("FAILED","定义已更改，原等待不执行新配置"));continue;}
                if(task.sequenceWait()&&task.destroyed()){update(task,task.state("CANCELLED","原对象已消失，连续流程取消"));continue;}
                Plan plan;
                if(task.entitySource()!=null){var value=com.reality.neoforge.entity.BlueprintEntityDeferredPlan.evaluate(task,p,server,now);plan=new Plan(value.retry(),value.cancel(),value.effects(),value.holders(),value.skipped(),null,value.output());}
                else if(task.blockSource()!=null){var value=BlueprintBlockDeferredPlan.evaluate(task,p,server,now);plan=new Plan(value.retry(),value.cancel(),value.effects(),value.holders(),value.skipped(),null,value.output());}
                else plan=prepareItem(task,p,now,stagedSources,located);
                if(plan.cancel()){update(task,task.sequenceWait()?task.state("CANCELLED","等待期间已离开要求的范围"):null);continue;}
                if(task.sequenceWait()){if(now>=task.due()&&!plan.retry())update(task,task.state("READY","等待结束，仍需下一次真实事件"));continue;}
                if(now<task.due()){var mounts=task.mounts(p);var range=mounts.range();boolean watch=range!=null&&range.enabled()&&mounts.timer().exit().equals("cancel");schedule.retry(task.id(),plan.retry()?retryTime(task,now):watch?now+1:task.due());continue;}
                accepted.add(task);plans.add(plan);retry|=plan.retry();
            }catch(Exception error){saveFailed|=!fail(List.of(task),error);}
        }
        if(saveFailed){for(var task:candidates)schedule.retry(task.id(),now+20);return;}
        // sync() also blocks pending siblings of an uncertain row after save/restart.
        if(candidates.stream().map(t->tasks.get(t.id())).filter(Objects::nonNull).anyMatch(t->t.status().equals("EXECUTING")))return;
        if(accepted.isEmpty())return;
        // A temporarily missing dependency postpones the whole pulse, not half its shared outputs.
        if(retry){for(var task:accepted)schedule.retry(task.id(),retryTime(task,now));return;}
        // Clear recovered source diagnostics only after every sibling plan has been evaluated.
        // Editing all sibling rows inside prepareItem would make later candidate snapshots stale
        // and could split one causal group into separate, duplicate-producing executions.
        for(var id:accepted.stream().filter(CanvasDeferredStore.Task::physicalItem).map(CanvasDeferredStore.Task::item).distinct().toList())if(unresolvedSources.contains(id)&&!itemAmbiguity(id,false)){
            for(var task:accepted)schedule.retry(task.id(),now+20);return;
        }
        if(plans.stream().anyMatch(p->p.output()!=null&&!p.output().plan().scripts().isEmpty())){executeScriptGroup(accepted,plans,now);return;}
        try{commitGroup(accepted,plans,plans.stream().flatMap(p->p.effects().stream()).toList());}catch(Exception error){fail(accepted,error);}
    }
    private static void executeScriptGroup(List<CanvasDeferredStore.Task> accepted,List<Plan> plans,long now){
        var acceptedTasks=List.copyOf(accepted);var acceptedPlans=List.copyOf(plans);var acceptedServer=server;var acceptedStore=store;var group=accepted.getFirst().group();var token=UUID.randomUUID();
        if(scriptedGroups.size()>=32){for(var task:accepted)schedule.retry(task.id(),now+20);return;}
        scriptedGroups.put(group,token);for(var task:accepted)schedule.retry(task.id(),now+20);
        java.util.function.BooleanSupplier current=()->server==acceptedServer&&store==acceptedStore&&Objects.equals(scriptedGroups.get(group),token)&&acceptedTasks.stream().allMatch(t->{if(!t.equals(tasks.get(t.id())))return false;if(t.physicalItem())return true;var p=program(t,null);return p!=null&&t.signature().equals(signature(t,null,p));});
        try{
            var outputs=plans.stream().map(Plan::output).filter(Objects::nonNull).toList();
            var future=com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.executeGraph(outputs,current,resolved->{
                var effects=new ArrayList<CanvasEventProgram.Effect>();int i=0;
                for(var plan:acceptedPlans)effects.addAll(plan.output()==null?plan.effects():resolved.get(i++));
                try{commitGroup(acceptedTasks,acceptedPlans,effects);}catch(Exception error){throw new IllegalStateException(error);}
            });
            future.whenComplete((unused,error)->acceptedServer.execute(()->{
                if(!Objects.equals(scriptedGroups.get(group),token))return;scriptedGroups.remove(group);
                if(error!=null&&server==acceptedServer&&store==acceptedStore)fail(acceptedTasks,new IllegalStateException("延迟代码整次未提交，不自动重播",error));
            }));
        }catch(RuntimeException error){scriptedGroups.remove(group,token);fail(acceptedTasks,error);}
    }
    private static void commitGroup(List<CanvasDeferredStore.Task> accepted,List<Plan> plans,List<CanvasEventProgram.Effect> effects)throws java.io.IOException{
        try(var cause=com.reality.neoforge.creator.rule.ExternalRuleService.resumeChanges(accepted.getFirst().changeTrace())){
            var writes=ENGINE.planEffectsForSubjects(effects,com.reality.neoforge.creator.content.ContentApplicationEffects.holders(accepted.getFirst().blueprint(),holders(plans)),RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find);
            // Every sibling shares one working leaf; the engine may select any equivalent holder
            // without committing a different, unchanged working copy from another branch.
            var leases=new LinkedHashMap<UUID,DeferredItemSources.SourceLease>();for(var plan:plans)if(plan.lease()!=null)leases.putIfAbsent(plan.lease().identity(),plan.lease());
            for(var lease:leases.values())lease.validate();
            // One durable transition per group. On process interruption every row remains blocked;
            // in-process output or queue failure restores all already applied holder writes.
            try(var transaction=com.reality.core.holder.VariableChangeJournal.batch()){
                updateGroup(accepted,"EXECUTING","");ENGINE.apply(writes);
                try{
                    for(var lease:leases.values())lease.commit();
                    for(var lease:leases.values())if(sourceScan!=null)sourceScan.committed(lease);
                    updateGroup(accepted,null,"");
                }catch(Exception error){
                    try{ENGINE.restore(writes);}catch(Exception rollback){error.addSuppressed(rollback);}
                    var reverse=new ArrayList<>(leases.values());Collections.reverse(reverse);for(var lease:reverse)try{lease.rollback();}catch(Exception rollback){error.addSuppressed(rollback);}
                    throw error;
                }
                transaction.commit();
            }
            if(plans.stream().anyMatch(Plan::skipped)){var task=accepted.getFirst();String message="延迟效果已执行；原对象已消失，跳过其自身数值输出，保留原玩家与世界输出";var actor=task.actor()==null?null:server.getPlayerList().getPlayer(task.actor());if(actor!=null&&task.physicalItem())actor.displayClientMessage(net.minecraft.network.chat.Component.literal(message),true);RealityMod.LOGGER.info("{} ({})",message,task.item());}
        }
    }
    /** Ambiguous/partial reads are not evidence of destruction or a different definition. */
    private static Plan sourceProblem(CanvasDeferredStore.Task task,Located located){
        if(located.incomplete())return waitForSource(task,"原物品查询未完成："+sourceScan.diagnostic());
        if(!located.stack().isEmpty())missingSources.remove(task.item());
        if(located.ambiguous()){itemAmbiguity(task.item(),true);return new Plan(true,false,List.of(),null,false);}
        if(sourceAmbiguous(task.error())||unresolvedSources.contains(task.item())){
            var exact=exactSources.get(task.item());
            // Restart discards runtime ownership evidence, so never choose an arbitrary survivor.
            if(located.stack().isEmpty()||exact==null||exact.get()!=located.stack())return new Plan(true,false,List.of(),null,false);
        }
        return null;
    }
    private static Plan prepareItem(CanvasDeferredStore.Task task,CanvasEventProgram p,long now,Map<UUID,DeferredItemSources.SourceLease> stagedSources,Located acceptedLocation){
        var mounts=task.mounts(p);var range=mounts.range();boolean cancel=range!=null&&range.enabled()&&mounts.timer().exit().equals("cancel");
        if(now<task.due()&&!cancel)return new Plan(false,false,List.of(),null,false);
        var actor=task.actor()==null?null:server.getPlayerList().getPlayer(task.actor());
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(task.dimension())));
        if(level==null||task.actor()!=null&&actor==null)return new Plan(true,false,List.of(),null,false);
        var target=potionTarget(task);
        if(task.potionSource()!=null&&!task.potionSource().destroyed()&&target==null)return new Plan(true,false,List.of(),null,false);
        boolean targetGone=task.potionSource()!=null&&task.potionSource().destroyed();
        if(targetGone&&(task.sequenceWait()||cancel&&(range.region().subject().equals("target")||range.region().shape().equals("sphere")&&range.region().origin().equals("target"))))return new Plan(false,true,List.of(),null,false);
        boolean selfRange=range!=null&&range.enabled()&&(range.region().subject().equals("self")||range.region().origin().equals("self"));
        // A pre-due actor-only cancellation gate needs the actor's position, not a complete
        // inventory lookup. Self-relative cancellation still must observe the real item location.
        if(now<task.due()&&!selfRange){var base=new BlueprintContext(ItemStack.EMPTY,level,actor,List.of());if(target!=null)base.withPotionTarget(target);var inside=range.region().contains(itemContext(base,null));return new Plan(inside==null,inside!=null&&inside!=task.expectedInside(range.mode()),List.of(),null,false);}
        boolean needsItem=task.sequenceWait()||p.references().stream().anyMatch(r->r.source()==VariableDomain.ITEM||r.kind()==StudioDataInput.Kind.TIMER)||p.nodes().stream().anyMatch(n->n.effect()!=null&&(n.effect().target()==VariableDomain.ITEM||n.effect().timingValue()))||selfRange;
        var located=task.destroyed()?new Located(ItemStack.EMPTY,null,false):acceptedLocation!=null?acceptedLocation:locate(task.item(),task.blueprint());
        if(!task.destroyed()){
            var problem=sourceProblem(task,located);if(problem!=null)return problem;
            if(!located.stack().isEmpty()){
                var effective=itemDefinition(task,located);var current=program(task,effective);
                if(current==null||task.mounts(current)==null||!task.signature().equals(signature(task,effective,current)))
                    throw new IllegalStateException("原物品配置已更改，原等待不执行新配置");
            }
            if(needsItem&&located.stack().isEmpty()){
                var previous=missingSources.get(task.item());
                if(previous==null||now>=previous.next()){int attempts=previous==null?1:Math.min(5,previous.attempts()+1);long delay=Math.min(200,20L<<(attempts-1));missingSources.put(task.item(),new SourceWait(attempts,Math.addExact(now,delay)));}
                return waitForSource(task,"未找到可写原物品：仅查询在线库存、末影箱、已打开或已记录的原版容器和已跟踪载体；未记录、卸载、离线或私有容器保留等待"+(sourceScan.diagnostic().isEmpty()?"":"；"+sourceScan.diagnostic()));
            }
            if(!located.stack().isEmpty()&&(located.lease()==null||located.lease().evidence()!=null))exactSources.put(task.item(),new WeakReference<>(located.stack()));
        }
        var lease=located.lease();
        if(lease!=null){var existing=stagedSources.putIfAbsent(task.item(),lease);if(existing!=null){if(!existing.sameSource(lease))throw new IllegalStateException("同次延迟事件的原物品槽位发生变化");existing.validate();lease=existing;}}
        var stack=lease==null?located.stack():lease.working();
        var base=new BlueprintContext(stack,level,actor,now>=task.due()&&!task.sequenceWait()?p.references():List.of());if(target!=null)base.withPotionTarget(target);
        var bridge=RealityMod.getInstance().getHolderBridge();var targetHolder=target==null?null:target instanceof ServerPlayer player?bridge.ofPlayer(player):bridge.ofEntity(target);
        var context=EventContext.builder(p.event(),"reality:deferred-potion").withExecutor(actor==null?null:bridge.ofPlayer(actor)).withTarget(targetHolder).withGameTime(now).build();
        var itemInput=itemContext(base,task.destroyed()?task.origin():lease!=null?lease.position():located.carrier()==null?null:new CanvasRegion.Position(located.carrier().getX(),located.carrier().getY(),located.carrier().getZ(),located.carrier().level().dimension().location().toString()));
        var input=task.potionSource()==null?itemInput:CanvasEventSubjects.freeze(context,itemInput,p.references());
        if(cancel){var inside=range.region().contains(input);if(inside==null)return new Plan(true,false,List.of(),null,false);if(inside!=task.expectedInside(range.mode()))return new Plan(false,true,List.of(),null,false);}
        if(now<task.due()||task.sequenceWait())return new Plan(false,false,List.of(),null,false);
        var evaluation=p.evaluatePlanFromTrigger(input,task.priority());var effects=new ArrayList<>(evaluation.effects());boolean skipped=task.destroyed()&&effects.removeIf(e->e.target()==VariableDomain.ITEM||e.timingValue());
        skipped|=task.destroyed()&&evaluation.scripts().stream().anyMatch(call->call.script().permissions().containsKey("self"));
        if(task.potionSource()!=null&&task.potionSource().destroyed())effects.removeIf(e->e.role()==StudioDataInput.Role.TARGET);
        var subjects=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
        // locate/sourceProblem already proved this is the unique original. NBT reloads and
        // native inventory drops replace the Java stack object, not the physical identity.
        // The general bridge's copy detector must not mint an ID between sibling branches.
        subjects.put(VariableDomain.WORLD,bridge.ofLevel(level));if(actor!=null)subjects.put(VariableDomain.PLAYER,bridge.ofPlayer(actor));if(!stack.isEmpty())subjects.put(VariableDomain.ITEM,com.reality.neoforge.holder.DeferredItemHolder.verified(stack,task.item()));
        CanvasEffectEngine.Holders targets=new CanvasEffectEngine.Holders(){
            public VariableHolder resolve(StudioDataInput.Subject subject){return subject.role()==StudioDataInput.Role.TARGET?targetHolder!=null&&subject.domain().accepts(targetHolder.type())?targetHolder:null:subject.role()==StudioDataInput.Role.OBSERVER?null:subjects.get(subject.domain());}
            public CanvasBudgetTarget budget(StudioDataInput.Subject subject,com.reality.core.id.VariableId id){return task.destroyed()?null:BlueprintItemTimeBudgets.target(stack,level,subject,id,task.actor());}
        };
        com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput output=null;
        // Capture ordinary siblings as well: if any sibling runs asynchronously,
        // all of the group's conditions and holders must still be current at commit.
        {
            var acceptedServer=server;var acceptedStore=store;var verifiedLease=lease;
            java.util.function.BooleanSupplier current=()->{
                if(server!=acceptedServer||store!=acceptedStore||!task.equals(tasks.get(task.id()))||actor!=null&&acceptedServer.getPlayerList().getPlayer(actor.getUUID())!=actor)return false;
                if(target!=null&&(target.isRemoved()||potionTarget(task)!=target))return false;
                try{if(verifiedLease!=null)verifiedLease.validate();
                    var definition=itemDefinition(task,located);
                    var latest=program(task,definition);return latest!=null&&task.signature().equals(signature(task,definition,latest));
                }catch(RuntimeException stale){return false;}
            };
            java.util.function.Supplier<StudioDataInput.Context> fresh=()->{
                var next=new BlueprintContext(stack,level,actor,p.references());if(target!=null)next.withPotionTarget(target);
                var itemFresh=itemContext(next,task.destroyed()?task.origin():verifiedLease!=null?verifiedLease.position():located.carrier()==null?null:new CanvasRegion.Position(located.carrier().getX(),located.carrier().getY(),located.carrier().getZ(),located.carrier().level().dimension().location().toString()));
                return task.potionSource()==null?itemFresh:CanvasEventSubjects.freeze(context,itemFresh,p.references());
            };
            var absent=EnumSet.noneOf(com.reality.common.script.javascript.JavaScriptRole.class);
            if(task.destroyed())absent.add(com.reality.common.script.javascript.JavaScriptRole.SELF);
            if(targetGone)absent.add(com.reality.common.script.javascript.JavaScriptRole.TARGET);
            output=new com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput(task.item(),task.actor()==null?new UUID(0,0):task.actor(),VariableDomain.ITEM,p,
                new CanvasEventProgram.Evaluation(List.copyOf(effects),evaluation.scripts()),input,fresh,targets,current,absent);
        }
        return new Plan(false,false,List.copyOf(effects),targets,skipped,lease,output);
    }
    private static net.minecraft.world.entity.LivingEntity potionTarget(CanvasDeferredStore.Task task){
        var source=task.potionSource();if(source==null||source.destroyed()||destroyedPotionTargets.contains(source.target()))return null;
        if(source.player()){var player=server.getPlayerList().getPlayer(source.target());return player!=null&&player.isAlive()?player:null;}
        for(var level:server.getAllLevels())if(level.getEntity(source.target()) instanceof net.minecraft.world.entity.LivingEntity entity&&!(entity instanceof ServerPlayer)&&entity.isAlive())return entity;
        return null;
    }
    private static Plan waitForSource(CanvasDeferredStore.Task task,String reason){
        if(!sourceAmbiguous(task.error())&&!task.error().equals(reason))try{update(task,task.state("PENDING",reason));}catch(java.io.IOException error){throw new IllegalStateException("原物品等待诊断保存失败",error);}
        return new Plan(true,false,List.of(),null,false);
    }
    private static long retryTime(CanvasDeferredStore.Task task,long now){var wait=task.physicalItem()?missingSources.get(task.item()):null;return wait==null||wait.next()<=now?now+20:wait.next();}
    private static StudioDataInput.Context itemContext(BlueprintContext base,CanvasRegion.Position self){
        return new StudioDataInput.Context(){
            public CanvasRegion.Position position(String role){return role.equals("self")?self:base.position(role);}
            public boolean available(VariableDomain domain){return base.available(domain);}
            public OptionalDouble variable(VariableDomain domain,com.reality.core.id.VariableId id){return base.variable(domain,id);}
            public OptionalDouble builtin(VariableDomain domain,String key){return base.builtin(domain,key);}
            public boolean available(StudioDataInput.Subject subject){return base.available(subject);}
            public OptionalDouble variable(StudioDataInput.Subject subject,com.reality.core.id.VariableId id){return base.variable(subject,id);}
            public OptionalDouble builtin(StudioDataInput.Subject subject,String key){return base.builtin(subject,key);}
            public OptionalDouble timer(StudioDataInput.Subject subject,com.reality.core.id.VariableId id){return base.timer(subject,id);}
        };
    }
    private static CanvasEffectEngine.Holders holders(List<Plan> plans){
        var resolved=new HashMap<StudioDataInput.Subject,VariableHolder>();
        return new CanvasEffectEngine.Holders(){
            public VariableHolder resolve(StudioDataInput.Subject subject){if(resolved.containsKey(subject))return resolved.get(subject);VariableHolder result=null;
                for(var plan:plans){var next=plan.holders()==null?null:plan.holders().resolve(subject);if(next==null)continue;if(result!=null&&(result.type()!=next.type()||!result.holderId().equals(next.holderId())))throw new IllegalStateException("同次延迟事件出现不一致的原目标，禁止选择任意对象");result=next;}
                resolved.put(subject,result);return result;
            }
            public CanvasBudgetTarget budget(StudioDataInput.Subject subject,com.reality.core.id.VariableId id){
                CanvasBudgetTarget result=null;
                for(var plan:plans){var next=plan.holders()==null?null:plan.holders().budget(subject,id);if(next==null)continue;if(result!=null&&!result.identity().equals(next.identity()))throw new IllegalStateException("同次延迟的储量来源不一致，未借用其它原件");result=next;}
                return result;
            }
        };
    }
    private static void updateGroup(List<CanvasDeferredStore.Task> group,String state,String error)throws java.io.IOException{
        var ids=new HashSet<UUID>();group.forEach(t->ids.add(t.id()));var before=store.catalog();var next=new ArrayList<CanvasDeferredStore.Task>();
        for(var row:before.tasks())if(!ids.contains(row.id()))next.add(row);else if(state!=null)next.add(row.state(state,error));
        store.replace(before,next);reindex();
    }
    private static boolean fail(List<CanvasDeferredStore.Task> group,Exception error){
        String message=String.valueOf(error.getMessage());if(message.length()>1000)message=message.substring(0,1000);
        boolean saved=true;try{updateGroup(group,group.stream().noneMatch(CanvasDeferredStore.Task::sequenceWait)&&uncertain(error)?"EXECUTING":"FAILED",message);}catch(Exception save){saved=false;error.addSuppressed(save);}
        warn(error);return saved;
    }
    private static boolean uncertain(Throwable error){
        for(Throwable current=error;current!=null;current=current.getCause())if(current.getSuppressed().length>0)return true;
        return false;
    }
    private static void warn(Exception error){long now=server==null?0:server.getTickCount();if(now-lastError>=100){lastError=now;RealityMod.LOGGER.warn("Deferred canvas event paused; preserved diagnostic record",error);}}
    public static List<CanvasDeferredStore.Task> rows(){return store==null?List.of():store.catalog().tasks();}
    /** Hot stop revokes unexecuted effects, but never refunds paid values or deletes a source. */
    public static void deactivateTemplate(UUID blueprint)throws java.io.IOException{
        if(store==null)return;var before=store.catalog();
        var next=before.tasks().stream().map(t->t.blueprint().equals(blueprint)&&Set.of("PENDING","READY").contains(t.status())?t.state("CANCELLED","内容已关闭或撤销应用；实物及自身数值保留"):t).toList();
        if(!next.equals(before.tasks())){store.replace(before,next);reindex();}
    }
    public static Optional<CanvasDeferredStore.Recovery> recovery(MinecraftServer current,UUID task){
        if(current!=server||store==null)return Optional.empty();var row=tasks.get(task);
        if(row==null||row.status().equals("CANCELLED")||scriptedGroups.containsKey(row.group()))return Optional.empty();
        return Optional.of(store.recovery(task));
    }
    public static CanvasDeferredStore.RecoveryReceipt abandon(ServerPlayer author,UUID task,String token,String reason)throws java.io.IOException{
        if(!author.hasPermissions(2)||author.getServer()!=server||server==null||!server.isSameThread()||store==null)throw new IllegalStateException("没有有效创作权限或等待运行器未就绪");
        if(recovery(server,task).isEmpty())throw new IllegalStateException("等待已变化或正在执行代码，请重新读取；本次未处置");
        var result=store.abandon(task,token,author.getUUID(),reason,server.overworld().getGameTime());reindex();
        RealityMod.LOGGER.warn("Creator {} abandoned deferred group {} ({} branches), backup {}; no effects replayed/refunded",author.getUUID(),task,result.branches(),result.archive());return result;
    }
    public static CanvasDeferredDiagnostics.Snapshot diagnostics(MinecraftServer current){
        if(!current.isSameThread())throw new IllegalStateException("运行诊断必须在服务端线程读取");
        long now=current.overworld().getGameTime();
        return CanvasDeferredDiagnostics.project(current==server&&store!=null,now,current==server?rows():List.of(),task->{
            if(task.actor()!=null&&current.getPlayerList().getPlayer(task.actor())==null)return "原发起者不在线；保留等待，不转给其他玩家。";
            if(task.potionSource()!=null){
                var potion=task.potionSource();
                if(potion.destroyed()||destroyedPotionTargets.contains(potion.target()))return "原药剂命中生物已确认销毁；不改投其他目标，跳过目标输出并按原条件处理剩余分支。";
                if(potionTarget(task)==null)return potion.player()?"原药剂命中玩家不在线或尚未重生；保留等待，不重新选择其他玩家。":"原药剂命中生物当前未加载或不可用；保留等待，不强载、不把卸载当作死亡。";
            }else if(task.target()!=null&&current.getPlayerList().getPlayer(task.target())==null)return "原接收者不在线；保留等待，不重新选择附近玩家。";
            if(task.destroyed())return "原来源已确认销毁；运行器将跳过自身输出，按规则处理不依赖它的玩家／世界分支。";
            if(task.physicalItem())return missingSources.containsKey(task.item())?"尚未定位原物品，等待原件再次可见；未借用同款物品，也未判定销毁。":"已到期，等待原件与依赖核验；本次读取不扫描库存。";
            var level=current.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,net.minecraft.resources.ResourceLocation.parse(task.dimension())));
            if(level==null)return "来源维度未加载；不强制加载。";
            if(task.blockSource()!=null&&!level.hasChunkAt(net.minecraft.core.BlockPos.of(task.blockSource().position())))return "来源区块未加载；等待正常加载，不强制加载区块。";
            if(task.entitySource()!=null&&level.getEntity(task.item())==null)return "原生物当前未加载或未找到；未将未知位置当作死亡。";
            return "已到期，等待运行器核验依赖或同一批次其它分支；只读快照不保证本 tick 已结算。";
        });
    }
    private BlueprintDeferredRuntime(){}
}
