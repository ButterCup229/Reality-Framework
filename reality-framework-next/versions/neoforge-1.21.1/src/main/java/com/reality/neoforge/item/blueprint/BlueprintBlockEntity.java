package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import com.reality.core.holder.*;
import com.reality.neoforge.holder.TemporaryModifierData;
/** Chunk-owned values; a server ticker maintains clocks/expiry, never reevaluates idle graphs. */
public final class BlueprintBlockEntity extends BlockEntity implements VariableHolder {
    private UUID itemId,flowId,containerInstance;
    private String containerLocation;
    private ItemBlueprint cachedItem;private BlockBlueprint cachedFlow,clientOverride;private List<StudioDataInput> inheritedRefs=List.of();
    private Set<UUID> clientInteractionOwners=Set.of();
    private CompoundTag values=new CompoundTag();
    private ItemStack source=ItemStack.EMPTY;
    private UUID blockInstance,clientBudgetSource;private String blockLocation;
    public UUID budgetViewSource(){return level!=null&&level.isClientSide()?clientBudgetSource:existingBlockInstance();}
    private Map<VariableId,String> grants=Map.of();private List<TemporaryModifier> statuses=List.of();private long nextExpiry=Long.MAX_VALUE;
    private long eventStart=-1;
    private CompoundTag combinations=new CompoundTag();
    private CompoundTag timers=new CompoundTag();
    private CompoundTag budgets=new CompoundTag();
    CompoundTag budgetData(){return budgets.copy();}
    void budgetData(CompoundTag data){requireServer();budgets=data.copy();setChanged();}
    private CompoundTag sustainHalted=new CompoundTag();
    CompoundTag sustainHalted(){return sustainHalted.copy();}
    void sustainHalted(CompoundTag data){requireServer();if(data.size()>4096)throw new IllegalStateException("方块持续状态历史超过容量，旧记录保留");sustainHalted=data.copy();setChanged();}
    CompoundTag timerData(){return timers.copy();}
    void timerData(CompoundTag data){requireServer();if(data.size()>4096)throw new IllegalStateException("方块定时历史超过容量，旧记录保留");timers=data.copy();setChanged();}
    CompoundTag combination(String key){return combinations.getCompound(key);}
    void checkCombinationCapacity(Set<String> keys){var all=new HashSet<>(combinations.getAllKeys());all.addAll(keys);if(all.size()>4096)throw new IllegalStateException("此方块的玩家事件进度超过安全容量，未覆盖旧进度");}
    void commitCombinations(Map<String,CompoundTag> updates){requireServer();checkCombinationCapacity(updates.keySet());updates.forEach(combinations::put);setChanged();}
    void checkConfigurationCapacity(BlockBlueprint definition){
        var timerKeys=new HashSet<>(timers.getAllKeys());for(var e:definition.events())for(var source:e.program().eventSources())if(source.clock()!=null)timerKeys.add(BlueprintBlockTimers.key(source));
        if(timerKeys.size()>4096)throw new IllegalStateException("此实例的定时配置历史已满；未删除历史或修改覆盖");
        if(combinations.size()>=4096&&!definition.events().stream().filter(e->e.program().combination()!=null).allMatch(e->combinations.getAllKeys().stream().anyMatch(key->key.startsWith(e.program().id()+":")&&key.endsWith(":"+BlueprintBlockCombinations.signature(e)))))throw new IllegalStateException("此实例的组合进度历史已满；未删除旧进度");
    }
    public BlueprintBlockEntity(BlockPos pos,BlockState state){super(BlueprintBlocks.ENTITY.get(),pos,state);}
    public void initialize(ItemBlueprint item,BlockBlueprint block,ItemStack stack){BlueprintBlockRuntime.remove(this);cachedItem=null;cachedFlow=null;itemId=item.id();flowId=block.id();source=stack.copyWithCount(1);values=new CompoundTag();block.initialValues().forEach(values::putDouble);blockInstance=null;blockLocation=null;grants=Map.of();statuses=List.of();nextExpiry=Long.MAX_VALUE;eventStart=-1;combinations=new CompoundTag();timers=new CompoundTag();budgets=new CompoundTag();sustainHalted=new CompoundTag();setChanged();}
    public double setVariable(VariableId id,double value){
        if(level==null||level.isClientSide())throw new IllegalStateException("方块数值只能由服务器修改");if(!values.contains(id.toString(),Tag.TAG_ANY_NUMERIC))throw new IllegalArgumentException("此方块没有绑定该数值");
        return set(id,value);
    }
    @Override public HolderType type(){return HolderType.REALITY_OBJECT;}
    @Override public String holderId(){
        requireServer();String here=level.dimension().location()+":"+worldPosition.asLong();
        if(blockInstance==null||!here.equals(blockLocation)){blockInstance=UUID.randomUUID();blockLocation=here;combinations=new CompoundTag();timers=new CompoundTag();budgets=new CompoundTag();eventStart=-1;setChanged();}
        return blockInstance.toString();
    }
    /** A preview never creates/rekeys an identity or resets progress on a copied/moved block. */
    UUID existingBlockInstance(){return level!=null&&(level.dimension().location()+":"+worldPosition.asLong()).equals(blockLocation)?blockInstance:null;}
    private void requireServer(){if(level==null||level.isClientSide())throw new IllegalStateException("方块数据只能由服务端修改");}
    private void sync(){setChanged();if(level!=null&&!level.isClientSide())level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);}
    @Override public long gameTime(){return level==null?0:level.getGameTime();}
    @Override public double get(VariableId id){return effectiveRaw(id).orElse(0);}
    @Override public OptionalDouble getRaw(VariableId id){String key=id.toString();return values.contains(key,Tag.TAG_ANY_NUMERIC)&&Double.isFinite(values.getDouble(key))?OptionalDouble.of(values.getDouble(key)):OptionalDouble.empty();}
    @Override public boolean has(VariableId id){return getRaw(id).isPresent();}
    private com.reality.core.variable.VariableDefinition variableDefinition(VariableId id){var d=RealityMod.getInstance().getPlayerStateManager().getVariableRegistry().find(id).orElseThrow();d.domain().require(type());return d;}
    @Override public double set(VariableId id,double value){requireServer();double next=variableDefinition(id).set(value);var before=VariableChangeJournal.value(effectiveRaw(id));if(!has(id)||getRaw(id).getAsDouble()!=next){values.putDouble(id.toString(),next);sync();}if(VariableChangeJournal.active())VariableChangeJournal.record(type(),holderId(),id,before,VariableChangeJournal.value(effectiveRaw(id)));return next;}
    @Override public double add(VariableId id,double delta){return set(id,variableDefinition(id).add(getRaw(id).orElse(0),delta));}
    @Override public void reset(VariableId id){set(id,variableDefinition(id).defaultValue());}
    @Override public Map<VariableId,Double> snapshot(){var result=new LinkedHashMap<VariableId,Double>();for(String key:values.getAllKeys()){var id=VariableId.parse(key);getRaw(id).ifPresent(v->result.put(id,v));}return Map.copyOf(result);}
    @Override public void removeExplicit(VariableId id){requireServer();var before=VariableChangeJournal.value(effectiveRaw(id));try(var batch=VariableChangeJournal.batch()){values.remove(id.toString());statuses=TemporaryModifier.withoutVariable(statuses,id);expiry();grantSource(id,null);sync();if(VariableChangeJournal.active())VariableChangeJournal.record(type(),holderId(),id,before,null);batch.commit();}}
    @Override public Map<VariableId,String> grantSources(){return grants;}
    @Override public void grantSource(VariableId id,String source){requireServer();if(source!=null&&(source.isBlank()||source.length()>256||!has(id)))throw new IllegalArgumentException("方块临时绑定无效");var next=new LinkedHashMap<>(grants);if(source==null)next.remove(id);else next.put(id,source);if(!next.equals(grants)){grants=Map.copyOf(next);setChanged();}}
    @Override public List<TemporaryModifier> modifiers(){return level!=null&&level.isClientSide()?statuses:TemporaryModifierData.active(statuses);}
    @Override public void modifiers(List<TemporaryModifier> entries){requireServer();var next=TemporaryModifier.validate(entries);for(var m:next)if(!has(VariableId.parse(m.variable())))throw new IllegalArgumentException("临时状态需要已绑定的方块数值");if(next.equals(statuses))return;var previous=statuses;statuses=next;expiry();sync();if(VariableChangeJournal.active())VariableChangeJournal.modifiers(type(),holderId(),snapshot(),previous,next,gameTime(),gameTime());}
    private void expiry(){nextExpiry=statuses.stream().mapToLong(TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);}
    void expireModifiers(boolean fresh){var active=TemporaryModifierData.active(statuses);if(nextExpiry>gameTime()&&active==statuses)return;long first=nextExpiry;var previous=statuses;statuses=active.stream().filter(m->m.expiresAt()>gameTime()).toList();expiry();sync();if(!fresh&&VariableChangeJournal.active())VariableChangeJournal.modifiers(type(),holderId(),snapshot(),previous,statuses,first-1,gameTime());}
    long eventStart(){if(eventStart<0||eventStart>gameTime()){eventStart=gameTime();setChanged();}return eventStart;}
    public UUID itemId(){return itemId;}
    public UUID flowId(){return flowId;}
    public boolean predictsInteraction(UUID owner){return level!=null&&level.isClientSide()?clientOverride!=null?clientInteractionOwners.contains(owner):com.reality.neoforge.client.state.ClientItemBlueprintCache.predictsInteraction(itemId,flowId,owner):definition().map(d->BlueprintBlockOverrides.interactionOwners(d).contains(owner)).orElse(false);}
    /** Configuration invalidation never initializes or replaces physical state. */
    public void definitionChanged(){requireServer();cachedItem=null;cachedFlow=null;BlueprintBlockRuntime.remove(this);sync();}
    public UUID existingContainerInstance(){return containerInstance;}
    public UUID containerInstance(){
        if(level==null||level.isClientSide())throw new IllegalStateException("库存身份只能由服务端创建");
        String here=level.dimension().location()+":"+worldPosition.asLong();
        if(containerInstance==null||!here.equals(containerLocation)){containerInstance=UUID.randomUUID();containerLocation=here;setChanged();}
        return containerInstance;
    }
    public ItemStack source(){return source;}
    public Optional<BlockBlueprint> definition(){
        if(level==null||itemId==null||flowId==null)return Optional.empty();
        if(level.isClientSide()&&!com.reality.neoforge.client.state.ClientItemBlueprintCache.active(itemId))return Optional.empty();
        if(!level.isClientSide()){var effective=BlueprintBlockOverrides.resolve(this);if(cachedFlow!=effective.orElse(null)){cachedFlow=effective.orElse(null);inheritedRefs=cachedFlow==null?List.of():cachedFlow.canvas().references().stream().filter(r->r.source()!=VariableDomain.BLOCK).toList();}return effective;}
        if(clientOverride!=null){if(cachedFlow!=clientOverride){cachedFlow=clientOverride;inheritedRefs=cachedFlow.canvas().references().stream().filter(r->r.source()!=VariableDomain.BLOCK).toList();}return Optional.of(clientOverride);}
        // A private placement carries only a definition hash in its source stack. Until its
        // public projection arrives, never display the unrelated public template as a fallback.
        var item=source.isEmpty()?com.reality.neoforge.client.state.ClientItemBlueprintCache.find(itemId):BlueprintItemOverrides.resolve(source,level).filter(d->d.id().equals(itemId));
        var definition=item.orElse(null);if(definition!=cachedItem||cachedFlow!=null&&!cachedFlow.id().equals(flowId)){cachedItem=definition;cachedFlow=definition==null?null:definition.placements().values().stream().filter(b->b.id().equals(flowId)).findFirst().orElse(null);inheritedRefs=cachedFlow==null?List.of():cachedFlow.canvas().references().stream().filter(r->r.source()!=VariableDomain.BLOCK).toList();}
        return Optional.ofNullable(cachedFlow);
    }
    public StudioDataInput.Context context(Player player,BlockBlueprint definition){
        var refs=definition==cachedFlow?inheritedRefs:definition.canvas().references().stream().filter(r->r.source()!=VariableDomain.BLOCK).toList();
        var inherited=new BlueprintContext(source,level,player,refs);
        var own=new CompoundTag();for(var ref:definition.canvas().references())if(ref.source()==VariableDomain.BLOCK&&ref.kind()==StudioDataInput.Kind.VARIABLE)effectiveRaw(VariableId.parse(ref.key())).ifPresent(v->own.putDouble(ref.key(),v));return new StudioDataInput.Context(){
            public CanvasRegion.Position position(String subject){return subject.equals("self")?new CanvasRegion.Position(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5,level.dimension().location().toString()):inherited.position(subject);}
            public boolean available(VariableDomain d){return d==VariableDomain.BLOCK||inherited.available(d);}
            public OptionalDouble variable(VariableDomain d,VariableId id){if(d!=VariableDomain.BLOCK)return inherited.variable(d,id);return own.contains(id.toString(),Tag.TAG_ANY_NUMERIC)?OptionalDouble.of(own.getDouble(id.toString())):OptionalDouble.empty();}
            public OptionalDouble builtin(VariableDomain d,String key){return inherited.builtin(d,key);}
            public boolean available(StudioDataInput.Subject s){return s.role()==StudioDataInput.Role.DEFAULT?available(s.domain()):inherited.available(s);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return s.role()==StudioDataInput.Role.DEFAULT?variable(s.domain(),id):inherited.variable(s,id);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return inherited.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){var subject=s.role()==StudioDataInput.Role.OBSERVER?new StudioDataInput.Subject(s.domain(),null):s;return player instanceof net.minecraft.server.level.ServerPlayer viewer?BlueprintBlockRuntime.timerValue(BlueprintBlockEntity.this,subject,id,viewer,viewer):BlueprintBlockRuntime.timerValue(BlueprintBlockEntity.this,subject,id,null,null);}
        };
    }
    public ItemBlueprint.Resolved resolve(Player player){return definition().map(d->level.isClientSide()?CanvasBudgetView.serverSelected(d.canvas())?com.reality.neoforge.client.render.block.ClientBlueprintBlocks.selectedBudget(this,d):d.canvas().resolve("放置对象","",context(player,d)):com.reality.neoforge.creator.editor.CreatorWorkbenchService.resolveBlock(level.getServer(),d,context(player,d))).orElse(null);}
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider provider){super.saveAdditional(tag,provider);if(itemId!=null)tag.putUUID("item",itemId);if(flowId!=null)tag.putUUID("flow",flowId);tag.put("values",values.copy());if(!source.isEmpty())tag.put("source",source.save(provider));if(containerInstance!=null){tag.putUUID("containerInstance",containerInstance);tag.putString("containerLocation",containerLocation);}if(blockInstance!=null){tag.putUUID("blockInstance",blockInstance);tag.putString("blockLocation",blockLocation);}tag.putLong("eventStart",eventStart);tag.putInt("combinationFormat",1);tag.put("combinations",combinations.copy());tag.put("blockTimers",timers.copy());tag.put("timeBudgets",budgets.copy());tag.put("sustainHalted",sustainHalted.copy());TemporaryModifierData.write(tag,statuses);var sources=new CompoundTag();grants.forEach((id,s)->sources.putString(id.toString(),s));tag.put("grantSources",sources);}
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider provider){
        super.loadAdditional(tag,provider);clientBudgetSource=tag.hasUUID("budgetViewSource")?tag.getUUID("budgetViewSource"):null;BlueprintBlockRuntime.remove(this);cachedItem=null;cachedFlow=null;clientOverride=null;clientInteractionOwners=Set.of();
        if(tag.contains("instanceFlow",Tag.TAG_STRING)){
            String encoded=tag.getString("instanceFlow");if(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>com.reality.common.creator.content.BlockInstanceOverrideStore.MAX_RECORD_BYTES)throw new IllegalArgumentException("实例投影超过容量");
            clientOverride=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(encoded,BlockBlueprint.class);
            var hints=tag.getList("instanceInteractions",Tag.TAG_STRING);if(hints.size()>clientOverride.canvas().nodes().size())throw new IllegalArgumentException("实例互动预测超过容量");
            var owners=new HashSet<UUID>();for(var hint:hints){var id=UUID.fromString(hint.getAsString());if(clientOverride.canvas().nodes().stream().noneMatch(n->n.object()&&n.id().equals(id))||!owners.add(id))throw new IllegalArgumentException("实例互动预测对象无效");}clientInteractionOwners=Set.copyOf(owners);
        }
        itemId=tag.hasUUID("item")?tag.getUUID("item"):null;flowId=tag.hasUUID("flow")?tag.getUUID("flow"):null;if(clientOverride!=null&&!clientOverride.id().equals(flowId))throw new IllegalArgumentException("实例投影与原流程不符");containerInstance=tag.hasUUID("containerInstance")?tag.getUUID("containerInstance"):null;containerLocation=tag.getString("containerLocation");values=tag.getCompound("values").copy();source=tag.contains("source")?ItemStack.parseOptional(provider,tag.getCompound("source")):ItemStack.EMPTY;blockInstance=tag.hasUUID("blockInstance")?tag.getUUID("blockInstance"):null;blockLocation=tag.getString("blockLocation");eventStart=tag.contains("eventStart")?tag.getLong("eventStart"):-1;if(tag.contains("combinationFormat")&&tag.getInt("combinationFormat")!=1)throw new IllegalArgumentException("方块组合进度版本不支持");combinations=tag.getCompound("combinations").copy();timers=tag.getCompound("blockTimers").copy();if(tag.contains("timeBudgets")&&!tag.contains("timeBudgets",Tag.TAG_COMPOUND))throw new IllegalArgumentException("方块计时储量记录损坏");budgets=tag.getCompound("timeBudgets").copy();if(tag.contains("sustainHalted")&&!tag.contains("sustainHalted",Tag.TAG_COMPOUND))throw new IllegalArgumentException("方块持续状态停用记录损坏");sustainHalted=tag.getCompound("sustainHalted").copy();checkCombinationCapacity(Set.of());statuses=TemporaryModifierData.read(tag);expiry();var next=new LinkedHashMap<VariableId,String>();var sources=tag.getCompound("grantSources");for(String key:sources.getAllKeys())next.put(VariableId.parse(key),sources.getString(key));grants=Map.copyOf(next);if(level!=null&&level.isClientSide())com.reality.neoforge.client.render.block.ClientBlueprintBlocks.track(this);
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider){
        var tag=saveWithoutMetadata(provider);tag.remove("containerInstance");tag.remove("containerLocation");tag.remove("blockInstance");tag.remove("blockLocation");tag.remove("eventStart");tag.remove("grantSources");tag.remove("combinations");tag.remove("combinationFormat");tag.remove("blockTimers");tag.remove("timeBudgets");tag.remove("sustainHalted");
        if(level!=null&&!level.isClientSide()&&itemId!=null&&flowId!=null){definition().filter(d->CanvasBudgetView.needed(d.canvas())).ifPresent(d->tag.putUUID("budgetViewSource",UUID.fromString(holderId())));var projection=BlueprintBlockOverrides.clientProjection(this);if(projection!=null){tag.putString("instanceFlow",com.reality.common.creator.schema.CreatorJson.JSON.toJson(projection));var hints=new ListTag();definition().ifPresent(d->BlueprintBlockOverrides.interactionOwners(d).stream().sorted().forEach(id->hints.add(StringTag.valueOf(id.toString()))));tag.put("instanceInteractions",hints);}}return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    @Override public void onLoad(){super.onLoad();if(level!=null&&level.isClientSide())com.reality.neoforge.client.render.block.ClientBlueprintBlocks.track(this);}
    @Override public void setRemoved(){BlueprintBlockRuntime.remove(this);BlueprintBlockOverrides.untrack(this);if(level!=null&&level.isClientSide())com.reality.neoforge.client.render.block.ClientBlueprintBlocks.untrack(this);super.setRemoved();}
    @Override public void onChunkUnloaded(){BlueprintBlockRuntime.remove(this);BlueprintBlockOverrides.untrack(this);super.onChunkUnloaded();}
}
