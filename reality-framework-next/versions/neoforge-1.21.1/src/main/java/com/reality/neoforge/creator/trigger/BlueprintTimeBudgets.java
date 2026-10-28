package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasBudgetTarget;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.common.creator.trigger.CanvasTimeBudgetRuntime;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.*;

/** Private, source-bound clocks. Only actual activation writes; reads and idle polls do not. */
public final class BlueprintTimeBudgets {
    public record Entry(CanvasEventProgram program,CanvasTimeBudgetBinding binding,String audience) {}
    public record Ready(Entry entry,CanvasTimeBudgetRuntime runtime,CanvasTimeBudgetRuntime.Ticket ticket) {}
    private record Clock(Entry entry,CanvasTimeBudgetRuntime runtime) {}
    private final Map<UUID,Clock> programs=new LinkedHashMap<>();
    private final Map<String,Clock> references=new HashMap<>();
    private final Set<UUID> sequential=new HashSet<>();
    private final Map<String,CanvasSequenceBudgetPlanner> sequenceInputs=new LinkedHashMap<>();
    private long sequenceTick=Long.MIN_VALUE;
    /** No background work for idle clocks or partial action combinations. Physical waits
     * already moved to the shared deferred queue do not remain in this poll set. */
    private final Set<UUID> pendingPrograms=new LinkedHashSet<>();
    private long nextPoll=Long.MAX_VALUE,pendingPolls;
    private final VariableDomain domain;
    private final LongSupplier time;
    private CompoundTag stored;
    private long revision;
    private static final int MAX_BYTES=4_194_304;

    public BlueprintTimeBudgets(UUID source,VariableDomain domain,List<Entry> entries,long activation,
                               LongSupplier time,CompoundTag data,Consumer<CompoundTag> save) {
        this.domain=domain;this.time=time;stored=validated(data);
        var sourceBindings=new LinkedHashMap<UUID,CanvasTimeBudgetBinding>();for(var e:entries)if(e.binding()!=null)sourceBindings.put(e.program().id(),e.binding());
        var sourceEntries=CanvasBudgetSources.entries(entries.stream().map(Entry::program).toList(),sourceBindings);
        for(var entry:entries)if(CanvasBudgetSources.sequential(entry.program(),sourceEntries)||entry.binding()!=null&&CanvasPhysicalScripts.scripted(entry.program()))sequential.add(entry.program().id());
        var expanded=new ArrayList<Entry>();for(var e:sourceEntries.values()){
            String audience=entries.stream().filter(v->Objects.equals(v.program().id(),e.program().id())||CanvasSequenceBudget.of(v.program()).stream().anyMatch(b->b.id().equals(e.program().id()))).map(Entry::audience).findFirst().orElseThrow();
            expanded.add(new Entry(e.program(),e.binding(),audience));
        }
        if(stored.hasUUID("source")&&!stored.getUUID("source").equals(source))
            stored=new CompoundTag(); // a new physical identity cannot inherit a copied object's progress
        var rows=stored.getCompound("rows");
        for(var entry:expanded){
            String generation=signature(entry),key=entry.program().id()+":"+generation;
            var restored=rows.contains(key)?com.reality.common.creator.schema.CreatorJson.JSON.fromJson(rows.getString(key),CanvasTimeBudgetRuntime.Snapshot.class):null;
            if(rows.contains(key)&&restored==null)throw new IllegalArgumentException("计时储量记录不能是空值，原记录保留");
            var actions=entry.program().combination()==null?new CanvasEventCombination("any",List.of(entry.program().event()),0):entry.program().combination();
            var runtime=new CanvasTimeBudgetRuntime(source,generation,entry.binding().value(),actions,activation,restored,next->{
                String json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(next);var updated=stored.copy();var records=updated.getCompound("rows").copy();records.putString(key,json);
                if(records.size()>4096||json.length()>MAX_BYTES||records.getAllKeys().stream().mapToLong(k->records.getString(k).getBytes(StandardCharsets.UTF_8).length).sum()>MAX_BYTES)
                    throw new IllegalStateException("计时储量历史超过容量，原数据保留");
                updated.putUUID("source",source);updated.putInt("format",2);updated.put("rows",records);save.accept(updated);stored=updated;revision++;pending(entry.program().id(),next);
            });
            if(programs.put(entry.program().id(),new Clock(entry,runtime))!=null||references.put(entry.binding().id(),new Clock(entry,runtime))!=null)
                throw new IllegalArgumentException("重复计时入口或储量名称");
            pending(entry.program().id(),runtime.snapshot());
        }
        // Validate every restored entry before the first activation writes anything.
        for(var clock:programs.values())clock.runtime().checkpoint();
    }
    private static CompoundTag validated(CompoundTag data){
        var copy=data.copy();if(copy.isEmpty())return copy;
        if(!copy.hasUUID("source")||!copy.contains("format",Tag.TAG_INT)||copy.getInt("format")<1||copy.getInt("format")>2||!copy.contains("rows",Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("计时储量存档来源、版本或记录类型损坏，原数据保留");
        var rows=copy.getCompound("rows");if(rows.size()>4096)throw new IllegalArgumentException("计时配置历史超过容量");
        long bytes=0;for(String key:rows.getAllKeys()){
            if(!rows.contains(key,Tag.TAG_STRING)||rows.getString(key).isBlank())throw new IllegalArgumentException("计时储量记录损坏，不能重置为初始存量");
            bytes+=rows.getString(key).getBytes(StandardCharsets.UTF_8).length;
            if(bytes>MAX_BYTES)throw new IllegalArgumentException("计时储量历史超过容量，原数据保留");
            var snapshot=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(rows.getString(key),CanvasTimeBudgetRuntime.Snapshot.class);
            if(snapshot==null||copy.getInt("format")<2&&snapshot.format()>1)throw new IllegalArgumentException("计时储量内部记录版本不符");
        }
        return copy;
    }
    public static String signature(Entry entry) {
        // Presentation authorization does not grant another initial balance or erase action steps.
        var execution=new Entry(entry.program(),entry.binding().privateDefinition(),entry.audience());
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(com.reality.common.creator.schema.CreatorJson.JSON.toJson(execution).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public CanvasTimeBudgetRuntime runtime(UUID program){var c=programs.get(program);return c==null?null:c.runtime();}
    public boolean sequential(CanvasEventProgram program){return sequential.contains(program.id());}
    public CanvasSequenceBudget binding(CanvasEventProgram program){var c=programs.get(program.id());return c==null?null:new CanvasSequenceBudget(program.id(),c.entry().binding());}
    public CanvasSequenceBudgetPlanner sequenceInput(String token){
        if(sequential.isEmpty())return new CanvasSequenceBudgetPlanner(time.getAsLong(),this::runtime);
        long now=time.getAsLong();if(sequenceTick!=now){sequenceTick=now;sequenceInputs.clear();}
        var found=sequenceInputs.get(token);if(found!=null){found.nextDelivery();return found;}
        if(sequenceInputs.size()>=1024)throw new IllegalStateException("本对象同 tick 连续输入超过安全容量");
        var next=new CanvasSequenceBudgetPlanner(now,this::runtime);sequenceInputs.put(token,next);return next;
    }
    private void pending(UUID program,CanvasTimeBudgetRuntime.Snapshot snapshot){
        if(snapshot.pending().stream().anyMatch(p->!p.executing())){pendingPrograms.add(program);nextPoll=Long.MIN_VALUE;}
        else{pendingPrograms.remove(program);if(pendingPrograms.isEmpty())nextPoll=Long.MAX_VALUE;}
    }
    public long pendingPolls(){return pendingPolls;}
    public long revision(){return revision;}
    public boolean hasDisplays(){return programs.values().stream().anyMatch(c->c.entry().binding().playerVisible());}
    public List<CanvasBudgetDisplay> displays(String kind,UUID source,String name,ServerPlayer viewer,UUID owner){
        if(viewer==null||owner==null)return List.of();var result=new ArrayList<CanvasBudgetDisplay>();long now=time.getAsLong();
        for(var c:programs.values())if(c.entry().binding().playerVisible()&&c.entry().program().owner().equals(owner)){
            var b=c.entry().binding();result.add(CanvasBudgetDisplay.of(kind,source,name,b,c.runtime().balance(viewer.getUUID(),now)));
        }
        return List.copyOf(result);
    }
    /** For timer-only visual graphs, no input can change before this game tick unless a write
     * changes revision. At capacity even a fixed clock need not wake the visual evaluator. */
    public long nextVisualChange(List<StudioDataInput> refs,ServerPlayer viewer){
        long next=Long.MAX_VALUE,now=time.getAsLong();
        for(var ref:refs){var c=references.get(ref.key());if(c==null)continue;var budget=c.entry().binding().value();
            if(budget.scope().equals("player")&&viewer==null)continue;
            var state=c.runtime().balance(budget.scope().equals("player")?viewer.getUUID():null,now);
            if(state.nextTick()!=null&&state.balance().compareTo(java.math.BigDecimal.valueOf(budget.capacity()))<0)next=Math.min(next,state.nextTick());
        }
        return next;
    }
    public List<Ready> ready(){
        if(pendingPrograms.isEmpty())return List.of();long now=time.getAsLong();if(now<nextPoll)return List.of();
        var out=new ArrayList<Ready>();long next=Long.MAX_VALUE;
        // ready() may remove a no-longer-funded request and update this set through save.
        for(var id:List.copyOf(pendingPrograms)){
            var c=programs.get(id);pendingPolls++;for(var t:c.runtime().ready(now))out.add(new Ready(c.entry(),c.runtime(),t));
            next=Math.min(next,c.runtime().nextWake());
        }
        nextPoll=next;return List.copyOf(out);
    }
    private UUID player(StudioDataInput.Subject subject,ServerPlayer actor,ServerPlayer target){return subject.role()==StudioDataInput.Role.TARGET?target==null?null:target.getUUID():subject.role()==StudioDataInput.Role.OBSERVER?null:actor==null?null:actor.getUUID();}
    public OptionalDouble read(StudioDataInput.Subject subject,VariableId id,ServerPlayer actor,ServerPlayer target){
        var c=references.get(id.toString());if(c==null)return OptionalDouble.empty();
        boolean personal=c.entry().binding().value().scope().equals("player");var p=player(subject,actor,target);
        if(personal&&(subject.domain()!=VariableDomain.PLAYER||p==null)||!personal&&(subject.domain()!=domain||subject.role()!=StudioDataInput.Role.DEFAULT))return OptionalDouble.empty();
        return OptionalDouble.of(c.runtime().balance(personal?p:null,time.getAsLong()).balance().doubleValue());
    }
    public CanvasBudgetTarget target(StudioDataInput.Subject subject,VariableId id,ServerPlayer actor,ServerPlayer target){
        if(read(subject,id,actor,target).isEmpty())return null;
        var c=references.get(id.toString());return c.runtime().target(c.entry().binding().value().scope().equals("player")?player(subject,actor,target):null,time.getAsLong());
    }
    public CanvasEffectEngine.Holders holders(CanvasEffectEngine.Holders nativeHolders,ServerPlayer actor,ServerPlayer target){
        return new CanvasEffectEngine.Holders(){
            public com.reality.core.holder.RuleEffectSource statusSource(){return nativeHolders.statusSource();}
            public com.reality.core.holder.VariableHolder resolve(StudioDataInput.Subject s){return nativeHolders.resolve(s);}
            public com.reality.core.holder.VariableHolder nativeTarget(StudioDataInput.Subject s){return nativeHolders.nativeTarget(s);}
            public CanvasBudgetTarget budget(StudioDataInput.Subject s,VariableId id){return BlueprintTimeBudgets.this.target(s,id,actor,target);}
        };
    }
    public StudioDataInput.Context freeze(StudioDataInput.Context base,List<StudioDataInput> refs,ServerPlayer actor,ServerPlayer target){
        var values=new HashMap<StudioDataInput,OptionalDouble>();for(var ref:refs)if(ref.kind()==StudioDataInput.Kind.TIMER)values.put(ref,read(ref.subject(),VariableId.parse(ref.key()),actor,target));
        return new StudioDataInput.Context(){
            public boolean eventSource(UUID id){return base.eventSource(id);}
            public CanvasRegion.Position position(String s){return base.position(s);}
            public boolean available(VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(VariableDomain d,VariableId id){return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return base.variable(s,id);}
            public OptionalDouble builtin(VariableDomain d,String key){return base.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return base.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return values.getOrDefault(StudioDataInput.timer(s,id.toString()),OptionalDouble.empty());}
        };
    }
}
