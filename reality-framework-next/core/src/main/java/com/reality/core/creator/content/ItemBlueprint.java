package com.reality.core.creator.content;

import com.reality.core.creator.appearance.ItemVisuals;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.graph.StudioCondition;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.core.rule.model.TargetKey;
import java.util.*;

/** A reusable ITEM definition. Appearance is not the physical item's behavior. */
public record ItemBlueprint(UUID id, String name, String appearance, String description, Capabilities capabilities,
                            List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout,CanvasItemProgram canvas,List<CanvasEventProgram> events,Map<UUID,BlockBlueprint> placements,CanvasItemProgram ground,Map<UUID,CanvasTimeBudgetBinding> timeBudgets,Map<UUID,com.reality.core.creator.trigger.CanvasItemArea> proximity) {
    public enum Form { HELD, GROUND }
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout,CanvasItemProgram canvas,List<CanvasEventProgram> events,Map<UUID,BlockBlueprint> placements,CanvasItemProgram ground,Map<UUID,CanvasTimeBudgetBinding> timeBudgets){this(id,name,appearance,description,capabilities,states,initialValues,layout,canvas,events,placements,ground,timeBudgets,null);}
    public Map<UUID,com.reality.core.creator.trigger.CanvasItemArea> areas(){return proximity==null?Map.of():proximity;}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout,CanvasItemProgram canvas,List<CanvasEventProgram> events,Map<UUID,BlockBlueprint> placements,CanvasItemProgram ground){this(id,name,appearance,description,capabilities,states,initialValues,layout,canvas,events,placements,ground,null);}
    /** Gson serializes record accessors. Keep the actual nullable component untouched and use
     * a separate convenience method, so old immutable JSON/hash records omit the new field. */
    public Map<UUID,CanvasTimeBudgetBinding> budgets(){return timeBudgets==null?Map.of():timeBudgets;}
    @Override public String toString(){return "ItemBlueprint[id="+id+", name="+name+", appearance="+appearance+", description="+description+", capabilities="+capabilities+", states="+states+", initialValues="+initialValues+", layout="+layout+", canvas="+canvas+", events="+events+", placements="+placements+", ground="+ground+(timeBudgets==null?"":", timeBudgets="+timeBudgets)+(proximity==null?"":", proximity="+proximity)+"]";}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout,CanvasItemProgram canvas,List<CanvasEventProgram> events,Map<UUID,BlockBlueprint> placements){this(id,name,appearance,description,capabilities,states,initialValues,layout,canvas,events,placements,null);}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout,CanvasItemProgram canvas,List<CanvasEventProgram> events){this(id,name,appearance,description,capabilities,states,initialValues,layout,canvas,events,Map.of());}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout,CanvasItemProgram canvas){this(id,name,appearance,description,capabilities,states,initialValues,layout,canvas,List.of());}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues,Map<UUID,Position> layout){this(id,name,appearance,description,capabilities,states,initialValues,layout,null);}
    public record Position(double x,double y){public Position{if(!Double.isFinite(x)||!Double.isFinite(y)||Math.abs(x)>100000||Math.abs(y)>100000)throw new IllegalArgumentException("卡片坐标无效");}}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities,List<ItemState> states,Map<String,Double> initialValues){this(id,name,appearance,description,capabilities,states,initialValues,Map.of());}
    public ItemBlueprint(UUID id,String name,String appearance,String description,Capabilities capabilities){this(id,name,appearance,description,capabilities,List.of(),Map.of());}
    public ItemBlueprint {
        proximity=proximity==null||proximity.isEmpty()?null:Map.copyOf(proximity);
        var areaInputs=proximity==null?Map.<UUID,com.reality.core.creator.trigger.CanvasItemArea>of():proximity;
        timeBudgets=timeBudgets==null||timeBudgets.isEmpty()?null:Map.copyOf(timeBudgets);
        var budgets=timeBudgets;
        placements=placements==null?Map.of():Map.copyOf(placements);
        events=events==null?List.of():List.copyOf(events);if(events.size()>128)throw new IllegalArgumentException("事件超过安全容量");
        CanvasEventProgram.validateClocks(events);
        var stageFlows=java.util.stream.Stream.of(canvas,ground).filter(Objects::nonNull).toList();
        for(var flow:stageFlows)if(flow.stages()!=null&&flow.stages().domain()!=com.reality.core.variable.VariableDomain.ITEM)throw new IllegalArgumentException("物品阶段只能属于物品自身");
        for(var event:events)for(var node:event.nodes())if(node.effect()!=null&&node.effect().operation().equals("object_stage")){
            var stage=CanvasObjectStage.parse(node.effect().variable());
            if(node.effect().target()!=com.reality.core.variable.VariableDomain.ITEM||stageFlows.stream().noneMatch(flow->flow.stages()!=null&&flow.nodes().getFirst().id().equals(stage.flow())&&flow.stages().entries().contains(stage.node())&&flow.nodes().stream().anyMatch(n->n.object()&&n.id().equals(event.owner()))))throw new IllegalArgumentException("物品阶段输出必须指向同一流程内的后续对象");
        }
        for(var p:events)if(p.sequence()!=null)for(var stage:p.sequence().stages())if(stage.budget()!=null)stage.budget().validate(stage,Set.of(com.reality.core.event.EventType.ON_EAT_COMPLETE,com.reality.core.event.EventType.ON_DAMAGE,com.reality.core.event.EventType.ON_DAMAGED,com.reality.core.event.EventType.ON_USE_COMPLETE,com.reality.core.event.EventType.ON_USE_AIR,com.reality.core.event.EventType.ON_SNEAK_USE,com.reality.core.event.EventType.ON_ATTACK_AIR,com.reality.core.event.EventType.ON_SNEAK_ATTACK_AIR,com.reality.core.event.EventType.ON_KEY_PRESS,com.reality.core.event.EventType.ON_KEY_RELEASE,com.reality.core.event.EventType.ON_JUMP,com.reality.core.event.EventType.ON_SNEAK_START,com.reality.core.event.EventType.ON_SNEAK_END,com.reality.core.event.EventType.ON_SPRINT_START,com.reality.core.event.EventType.ON_SPRINT_END,com.reality.core.event.EventType.ON_DROP,com.reality.core.event.EventType.ON_PICKUP,com.reality.core.event.EventType.ON_EQUIP,com.reality.core.event.EventType.ON_UNEQUIP,com.reality.core.event.EventType.ON_INTERACT,com.reality.core.event.EventType.ON_PLACE_COMPLETE,com.reality.core.event.EventType.ON_BREAK_COMPLETE,com.reality.core.event.EventType.ON_POTION_DRINK,com.reality.core.event.EventType.ON_POTION_HIT,com.reality.core.event.EventType.ON_POTION_PULSE));
        for(var p:events)for(var b:CanvasSequenceBudget.of(p))if(budgets==null||!b.binding().equals(budgets.get(b.id())))throw new IllegalArgumentException("物品步骤储量缺少对应账户");
        if(budgets!=null){
            var programs=new HashMap<UUID,CanvasEventProgram>();
            for(var event:events)if(event.id()!=null&&programs.put(event.id(),event)!=null)throw new IllegalArgumentException("物品事件身份重复");
            for(var entry:CanvasBudgetSources.entries(events,budgets).values()){
                var p=entry.program();var b=entry.binding();
                b.validateEvent(p,Set.of(com.reality.core.event.EventType.ON_EAT_COMPLETE,com.reality.core.event.EventType.ON_DAMAGE,com.reality.core.event.EventType.ON_DAMAGED,com.reality.core.event.EventType.ON_USE_COMPLETE,com.reality.core.event.EventType.ON_USE_AIR,com.reality.core.event.EventType.ON_SNEAK_USE,com.reality.core.event.EventType.ON_ATTACK_AIR,com.reality.core.event.EventType.ON_SNEAK_ATTACK_AIR,com.reality.core.event.EventType.ON_KEY_PRESS,com.reality.core.event.EventType.ON_KEY_RELEASE,com.reality.core.event.EventType.ON_JUMP,com.reality.core.event.EventType.ON_SNEAK_START,com.reality.core.event.EventType.ON_SNEAK_END,com.reality.core.event.EventType.ON_SPRINT_START,com.reality.core.event.EventType.ON_SPRINT_END,com.reality.core.event.EventType.ON_DROP,com.reality.core.event.EventType.ON_PICKUP,com.reality.core.event.EventType.ON_EQUIP,com.reality.core.event.EventType.ON_UNEQUIP,com.reality.core.event.EventType.ON_INTERACT,com.reality.core.event.EventType.ON_PLACE_COMPLETE,com.reality.core.event.EventType.ON_BREAK_COMPLETE,com.reality.core.event.EventType.ON_POTION_DRINK,com.reality.core.event.EventType.ON_POTION_HIT,com.reality.core.event.EventType.ON_POTION_PULSE),true,true);
                if(ground!=null&&ground.nodes().stream().anyMatch(n->n.id().equals(p.owner())))throw new IllegalArgumentException("地面物品没有实际持有人，计时动作请配置在手持流程");
            }
        }
        for(var entry:areaInputs.entrySet()){var event=events.stream().filter(p->entry.getKey().equals(p.id())).findFirst().orElseThrow(()->new IllegalArgumentException("物品范围来源已失效"));entry.getValue().validate(event);}
        events.stream().filter(p->p.id()==null||!areaInputs.containsKey(p.id())).forEach(CanvasEventProgram::validateItemRoles);
        for(var e:events)if(e.changeWatch()!=null){
            var refs=new ArrayList<>(e.references());refs.addAll(e.changeWatch().references());
            if(refs.stream().anyMatch(r->r.source()==com.reality.core.variable.VariableDomain.BLOCK||r.source()==com.reality.core.variable.VariableDomain.ENTITY&&(r.role()!=StudioDataInput.Role.TARGET||!e.potionInputs())||r.role()==StudioDataInput.Role.TARGET&&!e.potionInputs())||!e.potionInputs()&&e.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().role()==StudioDataInput.Role.TARGET))throw new IllegalArgumentException("普通物品数值改变没有命中目标；药剂仅可沿真实命中过的原目标继续流程");
        }
        Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(appearance);
        Objects.requireNonNull(description); Objects.requireNonNull(capabilities);
        if (name.isBlank() || name.length() > 128) throw new IllegalArgumentException("物品名称不能为空，最多 128 字符");
        if (description.length() > 512) throw new IllegalArgumentException("物品说明最多 512 字符");
        if (appearance.length() > 256) throw new IllegalArgumentException("外观标识过长");
        TargetKey.parse(appearance);
        // Missing fields occur only in v1 data; normal reads are converted in memory, not written on load.
        states=states==null?List.of():List.copyOf(states);initialValues=initialValues==null?Map.of():Map.copyOf(initialValues);
        layout=layout==null?Map.of():Map.copyOf(layout);if(layout.size()>4096)throw new IllegalArgumentException("卡片布局超过安全容量");
        if(states.size()>32||initialValues.size()>128)throw new IllegalArgumentException("物品状态 / 初始数值超过安全容量");
        var identities=new HashSet<UUID>();for(var s:states)if(!identities.add(s.id()))throw new IllegalArgumentException("状态身份重复");
        initialValues.forEach((key,value)->{com.reality.core.id.VariableId.parse(key);if(!Double.isFinite(value))throw new IllegalArgumentException("物品初始值必须有限");});
        for(var flow:java.util.stream.Stream.of(canvas,ground).filter(Objects::nonNull).toList())
            if(flow.nodes().stream().anyMatch(n->n.visualAsset()!=null&&n.visualAsset().kind("entity")))
                throw new IllegalArgumentException("物品流程不能使用生物贴图资产");
        if(ground!=null){
            var heldIds=new HashSet<UUID>();if(canvas!=null)canvas.nodes().forEach(n->heldIds.add(n.id()));
            for(var node:ground.nodes())if(heldIds.contains(node.id()))throw new IllegalArgumentException("手持与地面流程卡片身份重叠");
            var groundIds=new HashSet<UUID>();ground.nodes().forEach(n->groundIds.add(n.id()));
            for(var e:events)if(groundIds.contains(e.owner())){
                if(!(e.combination()==null?List.of(e.event()):e.combination().events()).stream().allMatch(event->Set.of(com.reality.core.event.EventType.INTERVAL,com.reality.core.event.EventType.ON_ENTER_RANGE,
                        com.reality.core.event.EventType.ON_LEAVE_RANGE,com.reality.core.event.EventType.VARIABLE_CHANGED,
                        com.reality.core.event.EventType.CONDITION_SUSTAINED).contains(event)))
                    throw new IllegalArgumentException("地面流程只接受自动事件，不能借用手持动作");
                CanvasPhysicalScripts.ground(e);
            }
        }
    }

    public record Resolved(UUID stateId,String stateName,String name,String appearance,String description,Capabilities capabilities,List<StudioCondition.Trace> trace,String handAppearance,VisualAssetReference visualAsset) {
        public Resolved(UUID stateId,String stateName,String name,String appearance,String description,Capabilities capabilities,List<StudioCondition.Trace> trace,String handAppearance){this(stateId,stateName,name,appearance,description,capabilities,trace,handAppearance,null);}
        public Resolved(UUID stateId,String stateName,String name,String appearance,String description,Capabilities capabilities,List<StudioCondition.Trace> trace){this(stateId,stateName,name,appearance,description,capabilities,trace,appearance);}
        public Resolved {trace=List.copyOf(trace);handAppearance=handAppearance==null?appearance:handAppearance;}
    }
    public Resolved resolve(StudioDataInput.Context context,Form form){return form==Form.GROUND&&ground!=null?resolveCanvas(ground,context):resolve(context);}
    private Resolved resolveCanvas(CanvasItemProgram graph,StudioDataInput.Context context){
        for(var ref:graph.references())if(ref.kind()==StudioDataInput.Kind.TIMER&&ref.read(context).isEmpty())return CanvasBudgetView.pending(name,description);
        return graph.resolve(name,description,context);
    }
    public Resolved resolve(StudioDataInput.Context context){
        if(canvas!=null)return resolveCanvas(canvas,context);
        var trace=new ArrayList<StudioCondition.Trace>();
        for(var state:states)if(state.enabled()&&state.condition().evaluate(context,trace)==StudioCondition.Verdict.YES){
            var food=switch(state.foodMode()){case INHERIT->capabilities.food();case DISABLED->null;case OVERRIDE->state.food();};
            return new Resolved(state.id(),state.name(),state.displayName()==null?name:state.displayName(),
                    state.appearance()==null?appearance:state.appearance(),state.description()==null?description:state.description(),new Capabilities(food,capabilities.attackDamage(),capabilities.durability(),capabilities.actions(),capabilities.equipment(),capabilities.potion(),capabilities.peek(),capabilities.book(),capabilities.visuals(),capabilities.maxStackSize()),trace);
        }
        return new Resolved(null,"默认状态",name,appearance,description,capabilities,trace);
    }

    /** Physical content boundary. Global rules reuse the graph container, not the item runtime. */
    public void validatePhysicalItem(){
        if (canvas != null && canvas.nodes().stream().filter(n -> n.object()).anyMatch(n -> n.capabilities().maxStackSize() != null && n.capabilities().stackLimit() != capabilities.stackLimit()))
            throw new IllegalArgumentException("同一物品的堆叠数量由入口对象决定，后续状态不能设置不同上限");
        if (ground != null && ground.nodes().stream().filter(n -> n.object()).anyMatch(n -> n.capabilities().maxStackSize() != null && n.capabilities().stackLimit() != capabilities.stackLimit()))
            throw new IllegalArgumentException("地面与手持状态必须共用同一堆叠数量");
        if (requiresIndividual() && capabilities.maxStackSize() != null && capabilities.stackLimit() > 1)
            throw new IllegalArgumentException("独立数值、耐久、装备或可编辑书籍需要单件保存，堆叠数量只能为 1");
        for(var p:events){
            if(p.id()!=null&&areas().containsKey(p.id())){areas().get(p.id()).validate(p);continue;}
            if(ground!=null&&ground.nodes().stream().anyMatch(n->n.id().equals(p.owner())))CanvasPhysicalScripts.ground(p);else CanvasPhysicalScripts.item(p);
            if(p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().worldAction()!=null))throw new IllegalArgumentException("世界设置子卡请在世界规则画板使用");
            // A consumed item can leave a timed permission lease, owned by this content application.
            for(var n:p.nodes())if(n.effect()!=null&&(n.effect().behaviorAction()!=null||n.effect().displayAction()!=null||n.effect().inventoryAction()!=null)){
                var effect=n.effect();
                var source=effect.behaviorAction()!=null?effect.behaviorAction().rule():effect.displayAction()!=null?effect.displayAction().rule():effect.inventoryAction().source();
                var card=effect.behaviorAction()!=null?effect.behaviorAction().card():effect.displayAction()!=null?effect.displayAction().card():effect.inventoryAction().card();
                if(!id.equals(source)||!Objects.equals(effect.sourceId(),card))
                    throw new IllegalArgumentException("物品行为输出必须属于本物品及原效果子卡");
                if(ground!=null&&ground.nodes().stream().anyMatch(g->g.id().equals(p.owner())))
                    throw new IllegalArgumentException("地面物品没有食用或操作玩家，不能给予玩家行为限制");
            }
            if(Set.of(com.reality.core.event.EventType.DAY_CHANGED,com.reality.core.event.EventType.PLAYER_JOIN,com.reality.core.event.EventType.PLAYER_LEAVE,com.reality.core.event.EventType.ON_ENTER_DIMENSION,com.reality.core.event.EventType.ON_LEAVE_DIMENSION,com.reality.core.event.EventType.WORLD_LOAD,com.reality.core.event.EventType.WEATHER_CHANGED).stream().anyMatch(p::accepts))throw new IllegalArgumentException("全局生命周期事件不能作为物品事件发布");
            validateEventBudgets(p);
        }
        for(var form:Form.values())for(var ref:references(form))if(ref.kind()==StudioDataInput.Kind.TIMER){
            if(CanvasBudgetView.canvas(this,form)==null)throw new IllegalArgumentException("物品储量外观请使用对象卡画板");
            var binding=budgets().values().stream().filter(b->b.id().equals(ref.key())).findFirst().orElseThrow(()->new IllegalArgumentException("物品外观引用了未绑定的计时储量"));
            boolean own=binding.value().scope().equals("player")?ref.source()==com.reality.core.variable.VariableDomain.PLAYER&&ref.subject().role()!=StudioDataInput.Role.TARGET:ref.source()==com.reality.core.variable.VariableDomain.ITEM&&ref.subject().role()==StudioDataInput.Role.DEFAULT;
            if(!own)throw new IllegalArgumentException("物品外观储量：个人按观看者，共用按本物品；不能借用命中目标");
        }
    }
    public List<StudioDataInput> references(){return canvas!=null?canvas.references():states.stream().flatMap(s->s.condition().references().stream()).distinct().toList();}
    public List<StudioDataInput> references(Form form){return form==Form.GROUND&&ground!=null?ground.references():references();}
    private void validateEventBudgets(CanvasEventProgram program) {
        var binding = program.id() == null ? null : budgets().get(program.id());
        boolean hasSequenceBudget = !CanvasSequenceBudget.of(program).isEmpty();
        if (binding == null && !hasSequenceBudget) {
            program.validateItemTargets();
            return;
        }

        program.validateItemRoles();
        var refs = new ArrayList<>(program.references());
        for (var node : program.nodes()) {
            var effect = node.effect();
            if (effect != null && effect.timingValue()) refs.add(StudioDataInput.timer(effect.subject(), effect.variable()));
        }
        for (var ref : refs) {
            if (ref.kind() != StudioDataInput.Kind.TIMER) continue;
            if (hasSequenceBudget) {
                var owner = budgets().values().stream().filter(value -> value.id().equals(ref.key())).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("连续物品流程引用未绑定的储量"));
                if (!ownsEventTimer(owner, ref)) throw new IllegalArgumentException("物品步骤储量只能使用原发起者或本物品");
            } else if (!ownsEventTimer(binding, ref) || !ref.key().equals(binding.id())) {
                throw new IllegalArgumentException("物品计时事件只能读写本入口的储量：个人选发起者，共用选本物品");
            }
        }
    }

    private static boolean ownsEventTimer(CanvasTimeBudgetBinding binding, StudioDataInput ref) {
        if (binding.value().scope().equals("player")) {
            return ref.source() == com.reality.core.variable.VariableDomain.PLAYER
                    && Set.of(StudioDataInput.Role.DEFAULT, StudioDataInput.Role.ACTOR).contains(ref.subject().role());
        }
        return ref.source() == com.reality.core.variable.VariableDomain.ITEM
                && ref.subject().role() == StudioDataInput.Role.DEFAULT;
    }

    /** Ground forms have no holder. Never guess a player or execute a viewer-dependent branch. */
    public boolean automaticAllowed(CanvasEventProgram program,Form form){
        if(program.id()!=null&&areas().containsKey(program.id()))return false;
        if(form==Form.HELD)return ground==null||ground.nodes().stream().noneMatch(n->n.id().equals(program.owner()));
        return ground!=null&&ground.nodes().stream().anyMatch(n->n.id().equals(program.owner()))
                &&ground.references().stream().noneMatch(r->r.source()==com.reality.core.variable.VariableDomain.PLAYER)
                &&program.references().stream().noneMatch(r->r.source()==com.reality.core.variable.VariableDomain.PLAYER)
                &&(program.changeWatch()==null||program.changeWatch().references().stream().noneMatch(r->r.source()==com.reality.core.variable.VariableDomain.PLAYER))
                &&program.nodes().stream().noneMatch(n->n.region()!=null&&!groundRegion(n.region()))
                &&program.eventSources().stream().allMatch(s->s.range()==null||groundRegion(s.range().region()))
                &&(program.sequence()==null||program.sequence().stages().stream().allMatch(s->s.cancellation()==null||groundRegion(s.cancellation().range().region())))
                &&(program.delay()==null||program.delay().range()==null||!program.delay().range().enabled()||groundRegion(program.delay().range().region()))
                &&program.nodes().stream().noneMatch(n->n.effect()!=null&&n.effect().target()==com.reality.core.variable.VariableDomain.PLAYER);
    }
    private static boolean groundRegion(CanvasRegion region){return region.subject().equals("self")&&(!region.shape().equals("sphere")||Set.of("fixed","self").contains(region.origin()));}

    /** Includes event-granted skins so catalogs and instance overlays share asset authorization/budgets. */
    public Set<VisualAssetReference> eventVisualAssets(){
        var assets=new LinkedHashSet<VisualAssetReference>();
        for(var program:events)for(var node:program.nodes())if(node.effect()!=null&&node.effect().displayAction()!=null){var skin=node.effect().displayAction().display().skin();if(skin!=null&&skin.asset()!=null)assets.add(skin.asset());}
        return Set.copyOf(assets);
    }
    public List<StudioDataInput> visualReferences(){var result=new LinkedHashSet<StudioDataInput>(references());if(ground!=null)result.addAll(ground.references());for(var b:placements.values())result.addAll(b.canvas().references());return List.copyOf(result);}

    /** Definition-level requirement, shared by new-item creation and safe hot-update migration. */
    public boolean requiresIndividual(){
        return !budgets().isEmpty()||!initialValues.isEmpty()||capabilities.durability()!=null||capabilities.equipment()!=null||capabilities.book()!=null&&capabilities.book().editable()
                  ||events.stream().anyMatch(e->e.event()==com.reality.core.event.EventType.CONDITION_SUSTAINED||e.changeWatch()!=null||e.schedule()!=null||e.delay()!=null||e.transition()!=null||e.combination()!=null&&e.combination().persistent()||e.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().target()==com.reality.core.variable.VariableDomain.ITEM||n.script()!=null&&n.script().permissions().containsKey("self")))
                ||canvas!=null&&canvas.nodes().stream().anyMatch(n->n.capabilities().durability()!=null||n.capabilities().equipment()!=null||n.capabilities().book()!=null&&n.capabilities().book().editable());
    }

    // Capability groups are independent of appearance and of each other. Null food means not attached.
    // Future groups must be versioned, not folded into a mutually exclusive legacy useType.
    public record Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions,Equipment equipment,Potion potion,CanvasPeek peek,BookContent book,ItemVisuals visuals,Integer maxStackSize) {
        public Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions,Equipment equipment,Potion potion,CanvasPeek peek,BookContent book,ItemVisuals visuals){this(food,attackDamage,durability,actions,equipment,potion,peek,book,visuals,null);}
        public int stackLimit(){return maxStackSize==null?64:maxStackSize;}
        public Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions,Equipment equipment,Potion potion,CanvasPeek peek,BookContent book){this(food,attackDamage,durability,actions,equipment,potion,peek,book,null);}
        public Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions,Equipment equipment,Potion potion,CanvasPeek peek){this(food,attackDamage,durability,actions,equipment,potion,peek,null);}
        public Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions,Equipment equipment,Potion potion){this(food,attackDamage,durability,actions,equipment,potion,null);}
        public Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions,Equipment equipment){this(food,attackDamage,durability,actions,equipment,null);}
        public Capabilities(Food food,Double attackDamage,Durability durability,Set<String> actions){this(food,attackDamage,durability,actions,null);}
        public Capabilities(Food food){this(food,null,null,Set.of());}
        public Capabilities{if(maxStackSize!=null&&maxStackSize<1)throw new IllegalArgumentException("堆叠数量需要正整数");actions=actions==null?Set.of():Set.copyOf(actions);if(attackDamage!=null&&!Float.isFinite(attackDamage.floatValue()))throw new IllegalArgumentException("攻击伤害超出游戏可表示范围");if(potion!=null&&food!=null)throw new IllegalArgumentException("食用与药剂占用同一个使用动作，请放在不同对象阶段");if(book!=null&&(food!=null||potion!=null||equipment!=null||actions.contains("use")||actions.contains("use_air")))throw new IllegalArgumentException("书籍右键与食用、药剂、装备或右键功能冲突，请放在不同对象阶段");}
        public static Capabilities empty() { return new Capabilities(null); }
        public Capabilities withVisuals(ItemVisuals value){return new Capabilities(food,attackDamage,durability,actions,equipment,potion,peek,book,value,maxStackSize);}
        public Set<VisualAssetReference> visualAssets(){return visuals==null?Set.of():visuals.assets();}
    }
    /** Values are authored raw; Minecraft's own attributes may apply their native effective limits. */
    public record Equipment(String slot,double armor,double toughness,double knockbackResistance,boolean blocking,double reduction,double durabilityCost){
        public Equipment{if(!Set.of("head","chest","legs","feet","mainhand","offhand").contains(slot))throw new IllegalArgumentException("装备槽位无效");for(double v:new double[]{armor,toughness,knockbackResistance,reduction,durabilityCost})if(!Double.isFinite(v)||!Float.isFinite((float)v))throw new IllegalArgumentException("装备参数必须是游戏可表示的有限数值");}
        public boolean activeIn(String actualSlot){return slot.equals(actualSlot);}
        public boolean shield(){return slot.equals("offhand")&&blocking;}
    }
    public record Durability(double durability,double attackCost,double breakCost){public Durability{if(!Double.isFinite(durability)||!Double.isFinite(attackCost)||!Double.isFinite(breakCost))throw new IllegalArgumentException("耐久参数必须有限");}}
    public record Potion(String delivery,double radius,int duration,int pulseTicks){
        public Potion{if(!Set.of("drink","splash","lingering").contains(delivery))throw new IllegalArgumentException("药剂使用方式无效");if(!Double.isFinite(radius)||radius<0||radius>32)throw new IllegalArgumentException("药剂半径需要在原版云雾支持的 0–32 格内");if(duration<1||pulseTicks<1)throw new IllegalArgumentException("药剂持续时间及间隔至少为 1 tick");}
        public com.reality.core.event.EventType event(){return switch(delivery){case "drink"->com.reality.core.event.EventType.ON_POTION_DRINK;case "splash"->com.reality.core.event.EventType.ON_POTION_HIT;default->com.reality.core.event.EventType.ON_POTION_PULSE;};}
    }

    /** Saturation is a restored amount, not vanilla's hidden nutrition multiplier. */
    public record Food(int nutrition, float saturation, int useTicks, boolean alwaysEdible, boolean consumeItem) {
        public Food {
            if (!Float.isFinite(saturation)) throw new IllegalArgumentException("饱和度必须是可表示的有限小数");
            if (useTicks < 1) throw new IllegalArgumentException("食用耗时至少为 1 刻（0.05 秒）");
        }
    }

    /** Stable physical label from the entry object; no condition evaluation or gameplay activation. */
    public ObjectText baseText() {
        if (canvas != null && !canvas.nodes().isEmpty() && canvas.nodes().getFirst().text() != null)
            return canvas.nodes().getFirst().text();
        return new ObjectText(name, description);
    }

    public String eventKey() { return "reality:crafted/" + id; }

    public static ItemBlueprint create() {
        return new ItemBlueprint(UUID.randomUUID(), "新物品", "minecraft:dirt", "", Capabilities.empty());
    }
}
