package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;

import com.google.gson.*;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** One world-owned effective-definition resolver for physical blocks and their durable waits. */
public final class BlueprintBlockOverrides {
    public record Snapshot(BlockInstanceOverrideStore.Locator locator,long revision,String effectiveHash,
                           String mode,BlockBlueprint template,BlockBlueprint effective,String warning){
        public Snapshot(BlockInstanceOverrideStore.Locator locator,long revision,String effectiveHash,String mode,BlockBlueprint template,BlockBlueprint effective){this(locator,revision,effectiveHash,mode,template,effective,"");}
    }
    private record Tracked(BlockBlueprint definition,Set<String> keys){}
    private static MinecraftServer server;
    private static BlockInstanceOverrideStore store;
    private static final Map<BlueprintBlockEntity,Tracked> loaded=new IdentityHashMap<>();
    private static final Map<String,Integer> worldKeys=new HashMap<>();
    private static final int MAX_LOADED=16_384,MAX_WORLD_KEYS=1024;
    private BlueprintBlockOverrides(){}
    public static void start(MinecraftServer current,Path data)throws IOException{stop();store=new BlockInstanceOverrideStore(data);server=current;}
    public static void stop(){server=null;store=null;loaded.clear();worldKeys.clear();}
    private static void ready(MinecraftServer current){if(server!=current||store==null)throw new IllegalStateException("实例覆盖库未就绪；禁止静默退回模板");}
    public static BlockInstanceOverrideStore.Locator locator(BlueprintBlockEntity block){
        return new BlockInstanceOverrideStore.Locator(UUID.fromString(block.holderId()),block.getLevel().dimension().location().toString(),block.getBlockPos().asLong(),block.itemId(),block.flowId());
    }
    private static BlockBlueprint template(MinecraftServer current,BlockInstanceOverrideStore.Locator target,String itemReference){return BlueprintItemOverrides.find(current,target.item(),itemReference).flatMap(item->item.placements().values().stream().filter(flow->flow.id().equals(target.flow())).findFirst()).orElse(null);}
    private static String sourceReference(BlueprintBlockEntity block){return BlueprintItemOverrides.reference(block.source());}
    /** No world lookup or chunk loads; also works for an unloaded or already removed source. */
    public static Optional<BlockBlueprint> resolve(MinecraftServer current,BlockInstanceOverrideStore.Locator target){
        return resolve(current,target,"");
    }
    /** A placement inherits its captured item's immutable snapshot, below any block-local layer. */
    public static Optional<BlockBlueprint> resolve(MinecraftServer current,BlockInstanceOverrideStore.Locator target,String itemReference){
        if(!CreatorWorkbenchService.contentActive(current,target.item()))return Optional.empty();
        if(server!=current||store==null)return Optional.empty();var override=store.find(target).map(BlockInstanceOverrideStore.Entry::definition).orElse(null);
        return Optional.ofNullable(override!=null?override:template(current,target,itemReference));
    }
    public static Optional<BlockBlueprint> resolve(BlueprintBlockEntity block){
        if(!CreatorWorkbenchService.contentActive(block.getLevel().getServer(),block.itemId()))return Optional.empty();
        if(server!=block.getLevel().getServer()||store==null)return Optional.empty();var target=locator(block);var row=store.find(target).orElse(null);
        var reference=sourceReference(block);var override=row==null?null:row.definition();var effective=override!=null?override:template(server,target,reference);
        track(block,override!=null||!reference.isEmpty()?effective:null);return Optional.ofNullable(effective);
    }
    /** Pure alternate-view lookup: no holderId(), index registration, timers or chunk writes. */
    public static Optional<BlockBlueprint> preview(BlueprintBlockEntity block){
        if(block.getLevel()==null||server!=block.getLevel().getServer()||store==null||block.itemId()==null||block.flowId()==null)return Optional.empty();
        if(!CreatorWorkbenchService.contentActive(server,block.itemId()))return Optional.empty();
        var existing=block.existingBlockInstance();
        if(existing!=null)return resolve(server,new BlockInstanceOverrideStore.Locator(existing,block.getLevel().dimension().location().toString(),block.getBlockPos().asLong(),block.itemId(),block.flowId()),sourceReference(block));
        return BlueprintItemOverrides.find(server,block.itemId(),sourceReference(block)).flatMap(item->item.placements().values().stream().filter(flow->flow.id().equals(block.flowId())).findFirst());
    }
    public static Snapshot readLoaded(ServerPlayer actor,String dimension,BlockPos position){
        authorize(actor);var block=loadedBlock(actor,dimension,position);return snapshot(block);
    }
    private static Snapshot snapshot(BlueprintBlockEntity block){var target=locator(block);var inherited=template(server,target,sourceReference(block));var effective=resolve(block).orElseThrow(()->new IllegalStateException("原模板流程或放置来源快照不存在"));var entry=store.find(target).orElse(null);return new Snapshot(target,entry==null?0:entry.revision(),fingerprint(effective),entry!=null&&entry.overridden()?"override":"inherited",inherited,effective);}
    public static Snapshot apply(ServerPlayer actor,BlockInstanceOverrideStore.Locator target,long expectedRevision,String expectedHash,BlockBlueprint effective)throws IOException{
        Objects.requireNonNull(effective);return change(actor,target,expectedRevision,expectedHash,effective);
    }
    public static Snapshot restore(ServerPlayer actor,BlockInstanceOverrideStore.Locator target,long expectedRevision,String expectedHash)throws IOException{return change(actor,target,expectedRevision,expectedHash,null);}
    private record PreparedChange(BlueprintBlockEntity block,Snapshot accepted){}
    /** Validate against the candidate library without importing it, touching the override file,
     * or granting any values. change() repeats the checks immediately before its actual commit. */
    public static void validateApply(ServerPlayer actor,BlockInstanceOverrideStore.Locator target,long expectedRevision,String expectedHash,BlockBlueprint effective,List<com.reality.core.variable.VariableDefinition> definitions)throws IOException{
        prepareChange(actor,target,expectedRevision,expectedHash,Objects.requireNonNull(effective),definitions);
    }
    private static PreparedChange prepareChange(ServerPlayer actor,BlockInstanceOverrideStore.Locator target,long expectedRevision,String expectedHash,BlockBlueprint effective,List<com.reality.core.variable.VariableDefinition> definitions)throws IOException{
        authorize(actor);var block=loadedBlock(actor,target.dimension(),BlockPos.of(target.position()));
        if(!locator(block).equals(target))throw new IllegalStateException("原位置的方块已更换，拒绝修改另一个实例");
        var before=snapshot(block);if(before.revision()!=expectedRevision||!before.effectiveHash().equals(expectedHash))throw new IllegalStateException("实例或模板已变化，请重新读取后编辑");
        var next=effective==null?before.template():effective;if(next==null)throw new IllegalStateException("继承模板流程不存在，原覆盖保留");
        if(!next.id().equals(target.flow()))throw new IllegalArgumentException("覆盖必须保留原放置流程 ID，不能改成另一模板");
        CreatorWorkbenchService.validateExternalBlock(actor,next,definitions);
        // Account for durable overrides in unloaded chunks too. Reading a block later must
        // never throw just because two independently accepted image sets meet in view.
        var assets=new HashSet<>(store.visualAssetsAfter(target.instance(),effective));
        assets.addAll(CreatorWorkbenchService.templateVisualAssets());assets.addAll(com.reality.neoforge.entity.BlueprintEntityOverrides.visualAssets());assets.addAll(BlueprintItemOverrides.visualAssets());com.reality.common.creator.assets.VisualAssetBudget.validateVisualAssetReferences(assets);
        block.checkConfigurationCapacity(next);
        checkTrackingCapacity(block,effective!=null||!sourceReference(block).isEmpty()?next:null);
        // Prepare the receipt and public projection before crossing the durable commit point.
        // A notification failure after the commit must not be mistaken for a rejected write.
        clientProjection(next);
        var accepted=new Snapshot(target,Math.addExact(expectedRevision,1),fingerprint(next),effective==null?"inherited":"override",before.template(),next);
        store.validateReplace(target,expectedRevision,effective);
        return new PreparedChange(block,accepted);
    }
    private static Snapshot change(ServerPlayer actor,BlockInstanceOverrideStore.Locator target,long expectedRevision,String expectedHash,BlockBlueprint effective)throws IOException{
        var prepared=prepareChange(actor,target,expectedRevision,expectedHash,effective,List.of());var block=prepared.block();var accepted=prepared.accepted();
        // Commit configuration first. No initialize(), state replacement, inventory seeding, or
        // progress reset is part of applying/restoring this layer.
        store.replace(target,expectedRevision,effective);
        return refreshCommitted(accepted,()->{track(block,effective!=null||!sourceReference(block).isEmpty()?accepted.effective():null);block.definitionChanged();},error->com.reality.neoforge.RealityMod.LOGGER.error("Block instance configuration committed at revision {}; client refresh failed. Do not replay the edit: {}",accepted.revision(),target,error));
    }
    static Snapshot refreshCommitted(Snapshot accepted,Runnable refresh,java.util.function.Consumer<RuntimeException> diagnostic){
        try{refresh.run();return accepted;}catch(RuntimeException error){diagnostic.accept(error);return new Snapshot(accepted.locator(),accepted.revision(),accepted.effectiveHash(),accepted.mode(),accepted.template(),accepted.effective(),"配置已保存并生效，但客户端刷新失败；请重新进入该区块或重连查看，勿重复提交。详情见服务端日志。");}
    }
    private static void authorize(ServerPlayer actor){if(!actor.hasPermissions(2))throw new IllegalStateException("需要创作权限");ready(actor.getServer());}
    private static BlueprintBlockEntity loadedBlock(ServerPlayer actor,String dimension,BlockPos position){
        var id=ResourceLocation.tryParse(dimension);if(id==null)throw new IllegalArgumentException("维度无效");
        var level=actor.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,id));
        if(level==null||!level.hasChunkAt(position))throw new IllegalStateException("目标区块尚未加载；不会为编辑强制加载区块");
        if(!(level.getBlockEntity(position) instanceof BlueprintBlockEntity block)||block.isRemoved())throw new IllegalStateException("此位置没有可编辑的已放置对象");return block;
    }
    private static Set<String> references(BlockBlueprint definition){var keys=new HashSet<String>();if(definition!=null)for(var ref:definition.canvas().references())if(ref.kind()==StudioDataInput.Kind.VARIABLE&&ref.source()==VariableDomain.WORLD)keys.add(ref.key());return Set.copyOf(keys);}
    private static void checkTrackingCapacity(BlueprintBlockEntity block,BlockBlueprint definition){
        if(definition==null)return;if(!loaded.containsKey(block)&&loaded.size()>=MAX_LOADED)throw new IllegalStateException("已加载的独立配置超过容量，未覆盖旧数据");
        var keys=new HashSet<>(worldKeys.keySet());keys.addAll(CreatorWorkbenchService.templateWorldReferences());keys.addAll(BlueprintItemOverrides.worldReferences());keys.addAll(references(definition));
        if(keys.size()>MAX_WORLD_KEYS)throw new IllegalStateException("独立配置的世界显示引用超过同步容量");
    }
    private static void track(BlueprintBlockEntity block,BlockBlueprint definition){var previous=loaded.get(block);if(previous!=null&&previous.definition()==definition||previous==null&&definition==null)return;
        checkTrackingCapacity(block,definition);untrack(block);if(definition==null)return;var refs=references(definition);loaded.put(block,new Tracked(definition,refs));refs.forEach(key->worldKeys.merge(key,1,Integer::sum));}
    public static void untrack(BlueprintBlockEntity block){var old=loaded.remove(block);if(old!=null)for(var key:old.keys())worldKeys.computeIfPresent(key,(k,count)->count==1?null:count-1);}
    public static Set<String> worldReferences(){return Set.copyOf(worldKeys.keySet());}
    public static Set<VisualAssetReference> visualAssets(){return store==null?Set.of():store.visualAssets();}
    public static int loadedOverrides(){return loaded.size();}
    /** Only the public visual/collision/mining projection travels in a block update. */
    public static BlockBlueprint clientProjection(BlueprintBlockEntity block){
        if(server!=block.getLevel().getServer()||store==null)return null;var target=locator(block);var definition=store.find(target).map(BlockInstanceOverrideStore.Entry::definition).orElse(null);
        if(definition==null){var reference=sourceReference(block);if(reference.isEmpty())return null;definition=template(server,target,reference);}
        if(definition==null)return null;
        return clientProjection(definition);
    }
    static BlockBlueprint clientProjection(BlockBlueprint definition){
        var properties=new LinkedHashMap<UUID,BlockBlueprint.Properties>();definition.properties().forEach((id,p)->properties.put(id,new BlockBlueprint.Properties(p.visible(),p.interactable(),p.passable(),p.unbreakable(),p.hardness(),"inherit")));
        return new BlockBlueprint(definition.id(),com.reality.core.creator.trigger.CanvasBudgetView.projection(definition.canvas()),properties,Map.of(),List.of());
    }
    /** The client only needs an owner-level consumption hint, not server actions or chest seeds. */
    public static Set<UUID> interactionOwners(BlockBlueprint definition){
        var owners=new HashSet<UUID>();definition.properties().forEach((id,p)->{if(p.container()!=null)owners.add(id);});
        for(var event:definition.events())if(event.program().accepts(com.reality.core.event.EventType.ON_INTERACT))owners.add(event.program().owner());return Set.copyOf(owners);
    }
    public static String fingerprint(BlockBlueprint definition){
        return com.reality.common.creator.content.BlockAuthoringSourceStore.fingerprint(definition);
    }
}
