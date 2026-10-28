package com.reality.core.creator.graph;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.variable.*;
import java.util.*;
import java.util.function.Function;

/** Persisted visual graph. Coordinates are presentation-only, never execution order. */
public record CardGraph(UUID id, String name, EventType trigger, String match,
                        boolean enabled, List<Node> nodes, List<Edge> edges,TickSchedule schedule) {
    public CardGraph(UUID id,String name,EventType trigger,String match,boolean enabled,List<Node> nodes,List<Edge> edges){this(id,name,trigger,match,enabled,nodes,edges,null);}
    public enum TickLocation { INVENTORY, MAIN_HAND, OFF_HAND, EQUIPMENT, GROUND }
    public record TickSchedule(int ticks,TickLocation location){
        public TickSchedule{if(ticks<1)throw new IllegalArgumentException("周期至少为 1 tick");Objects.requireNonNull(location);}
        public boolean due(long time,TickLocation current){return location==current&&Math.floorMod(time,ticks)==0;}
    }
    public static final Set<EventType> SUPPORTED_EVENTS = StudioEventCatalog.types(false);
    public static final Set<EventType> ITEM_EVENTS = StudioEventCatalog.types(true);
    private static final String ITEM_PREFIX="reality:crafted/";
    private static final String STATE_SEPARATOR="#state/";
    /** Missing suffix is the legacy shared rule. "default" selects the fallback form. */
    public Optional<String> itemStateScope() {
        int at=match.indexOf(STATE_SEPARATOR);
        if(at<0)return Optional.empty();
        String state=match.substring(at+STATE_SEPARATOR.length());
        if(!match.startsWith(ITEM_PREFIX)||(!state.equals("default")&&!canonicalUuid(state)))
            throw new IllegalArgumentException("物品效果的形态归属损坏");
        return Optional.of(state);
    }
    private static boolean canonicalUuid(String value){try{return UUID.fromString(value).toString().equals(value);}catch(IllegalArgumentException e){return false;}}
    private String ownerMatch(){int at=match.indexOf(STATE_SEPARATOR);return at<0?match:match.substring(0,at);}
    public CardGraph withItemStateScope(String state) {
        UUID owner=itemOwner().orElseThrow(()->new IllegalArgumentException("只有物品专属效果可以绑定形态"));
        var next=new CardGraph(id,name,trigger,ITEM_PREFIX+owner+(state==null?"":STATE_SEPARATOR+state),enabled,nodes,edges,schedule);
        next.itemStateScope();return next;
    }
    /** Null eventState means unavailable, NOT the default form; fail closed for scoped rules. */
    public boolean matches(EventType type,String eventId,String eventState) {
        return enabled&&trigger==type&&(match.equals("*")||ownerMatch().equals(eventId))
                &&itemStateScope().map(s->s.equals(eventState)).orElse(true);
    }
    /** Existing v1 bindings already encode ownership; do not rewrite or guess names to migrate them. */
    public Optional<UUID> itemOwner() {
        if(!match.startsWith(ITEM_PREFIX))return Optional.empty();
        try{itemStateScope();String binding=ownerMatch();UUID owner=UUID.fromString(binding.substring(ITEM_PREFIX.length()));if(!binding.equals(ITEM_PREFIX+owner))throw new IllegalArgumentException();return Optional.of(owner);}
        catch(IllegalArgumentException e){throw new IllegalArgumentException("物品效果的归属损坏",e);}
    }
    public CardGraph withTrigger(EventType next) {
        if(itemOwner().isPresent()&&!ITEM_EVENTS.contains(next))throw new IllegalArgumentException("请选择此物品支持的使用事件");
        String target=itemOwner().isPresent()||ITEM_EVENTS.contains(trigger)&&ITEM_EVENTS.contains(next)?match:"*";
        return new CardGraph(id,name,next,target,enabled,nodes,edges,next==EventType.INTERVAL?schedule:null);
    }
    public void requireSameItemOwner(CardGraph previous) {
        if(previous!=null&&previous.itemOwner().isPresent()&&!previous.itemOwner().equals(itemOwner()))
            throw new IllegalArgumentException("物品效果不能改到其它物品或全部物品，请从对应物品添加效果");
    }
    public enum Kind { TRIGGER, COMPARE, HAS, NOT_HAS, ALL, ANY, GRANT, ADD, SET }
    public enum Subject {
        PLAYER(VariableDomain.PLAYER,"使用者"), WORLD(VariableDomain.WORLD,"当前世界"),
        ITEM(VariableDomain.ITEM,"本次物品"), ENTITY(VariableDomain.ENTITY,"目标生物");
        public final VariableDomain domain;
        public final String label;
        Subject(VariableDomain domain, String label) { this.domain=domain; this.label=label; }
    }
    public record Node(UUID id, Kind kind, Subject subject, String variable, ComparisonOperator operator,
                       double number, double x, double y,StudioDataInput lhs,StudioDataInput rhs) {
        public Node(UUID id,Kind kind,Subject subject,String variable,ComparisonOperator operator,double number,double x,double y){this(id,kind,subject,variable,operator,number,x,y,null,null);}
        public Node {
            Objects.requireNonNull(id); Objects.requireNonNull(kind); Objects.requireNonNull(subject);
            Objects.requireNonNull(variable); Objects.requireNonNull(operator);
            if (!Double.isFinite(number) || !Double.isFinite(x) || !Double.isFinite(y)
                    || Math.abs(x)>100000 || Math.abs(y)>100000) throw new IllegalArgumentException("卡片数值/坐标无效");
        }
        public Node moved(double nx,double ny) { return new Node(id,kind,subject,variable,operator,number,nx,ny,lhs,rhs); }
        public StudioDataInput leftInput(){return lhs==null?StudioDataInput.variable(subject.domain,variable):lhs;}
        public StudioDataInput rightInput(){return rhs==null?StudioDataInput.constant(number):rhs;}
        public Node withInputs(StudioDataInput left,StudioDataInput right){return new Node(id,kind,subject,variable,operator,number,x,y,left,right);}
        public List<StudioDataInput> inputReferences(){var result=new ArrayList<StudioDataInput>();if(kind==Kind.COMPARE||kind==Kind.HAS||kind==Kind.NOT_HAS)result.addAll(leftInput().references());if(kind==Kind.COMPARE||kind==Kind.ADD||kind==Kind.SET)result.addAll(rightInput().references());return result;}
        public boolean referencesVariable() { return kind==Kind.COMPARE || kind==Kind.HAS || kind==Kind.NOT_HAS || kind==Kind.GRANT || kind==Kind.ADD || kind==Kind.SET; }
    }
    public record Edge(UUID from, UUID to) { public Edge { Objects.requireNonNull(from);Objects.requireNonNull(to); } }
    public CardGraph {
        Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(trigger);
        Objects.requireNonNull(match); nodes=List.copyOf(nodes); edges=List.copyOf(edges);
        if(name.isBlank() || name.length()>128 || match.isBlank() || match.length()>256)
            throw new IllegalArgumentException("名称或匹配目标无效");
        if(!SUPPORTED_EVENTS.contains(trigger)) throw new IllegalArgumentException("此批尚未接入该触发事件");
        if(trigger==EventType.INTERVAL){if(schedule==null)schedule=new TickSchedule(20,TickLocation.MAIN_HAND);}
        else if(schedule!=null)throw new IllegalArgumentException("只有周期事件可以保存周期配置");
        if(nodes.size()>128 || edges.size()>512) throw new IllegalArgumentException("单图超过安全容量");
    }
    public static CardGraph create() {
        return new CardGraph(UUID.randomUUID(),"新规则",EventType.ON_USE_COMPLETE,"*",false,
                List.of(new Node(UUID.randomUUID(),Kind.TRIGGER,Subject.PLAYER,"",ComparisonOperator.LESS_THAN,0,30,35)),List.of());
    }
    public List<Node> ordered() {
        Map<UUID,Node> byId=new LinkedHashMap<>(); Map<UUID,Integer> degree=new HashMap<>();
        for(Node n:nodes) { if(byId.put(n.id,n)!=null) throw new IllegalArgumentException("重复卡片身份"); degree.put(n.id,0); }
        if(nodes.stream().filter(n->n.kind==Kind.TRIGGER).count()!=1) throw new IllegalArgumentException("每张图必须恰有一个触发卡");
        Set<Edge> unique=new HashSet<>();
        Map<UUID,List<UUID>> outputs=new HashMap<>();
        for(Edge e:edges) {
            if(!byId.containsKey(e.from)||!byId.containsKey(e.to)||!unique.add(e)) throw new IllegalArgumentException("无效/重复连线");
            if(byId.get(e.to).kind==Kind.TRIGGER) throw new IllegalArgumentException("触发卡不能有输入");
            degree.merge(e.to,1,Integer::sum);
            outputs.computeIfAbsent(e.from,ignored->new ArrayList<>()).add(e.to);
        }
        // Stable node-list order breaks ties. Moving a card or reordering wires cannot change effects.
        Map<UUID,Integer> index=new HashMap<>();
        for(int i=0;i<nodes.size();i++) index.put(nodes.get(i).id,i);
        PriorityQueue<UUID> queue=new PriorityQueue<>(Comparator.comparingInt(index::get));
        for(Node n:nodes) if(degree.get(n.id)==0) queue.add(n.id);
        List<Node> result=new ArrayList<>();
        while(!queue.isEmpty()) {
            UUID id=queue.remove(); result.add(byId.get(id));
            for(UUID target:outputs.getOrDefault(id,List.of()))
                if(degree.merge(target,-1,Integer::sum)==0)queue.add(target);
        }
        if(result.size()!=nodes.size()) throw new IllegalArgumentException("连线形成循环，请断开后再保存");
        return List.copyOf(result);
    }
    public void validate(Function<VariableId,Optional<VariableDefinition>> definitions) {
        itemStateScope();
        if(itemOwner().isPresent()&&!ITEM_EVENTS.contains(trigger))throw new IllegalArgumentException("物品效果不能使用无关的事件");
        if(trigger==EventType.INTERVAL&&itemOwner().isEmpty())throw new IllegalArgumentException("从物品内添加周期事件，并选择运行位置");
        ordered();
        for(Node n:nodes) {
            if(itemOwner().isPresent()&&n.referencesVariable()&&n.subject==Subject.ENTITY)throw new IllegalArgumentException("使用物品时没有目标生物，请选择使用者、世界或本次物品");
            if(n.kind==Kind.GRANT && n.subject!=Subject.PLAYER) throw new IllegalArgumentException("本批首次给予卡仅接入玩家");
            if(n.kind!=Kind.TRIGGER && edges.stream().noneMatch(e->e.to.equals(n.id)))
                throw new IllegalArgumentException("有卡片尚未连接到触发流程");
            if(n.referencesVariable()&&(!(n.kind==Kind.COMPARE||n.kind==Kind.HAS||n.kind==Kind.NOT_HAS)||n.lhs==null)) {
                VariableDefinition d=definitions.apply(VariableId.parse(n.variable)).orElseThrow(()->new IllegalArgumentException("数值不存在："+n.variable));
                if(d.domain()!=n.subject.domain&&!(n.subject==Subject.PLAYER&&d.domain()==VariableDomain.LEGACY)) throw new IllegalArgumentException("卡片来源与数值分区不符："+d.displayName());
            }
            if((n.kind==Kind.HAS||n.kind==Kind.NOT_HAS)&&n.leftInput().kind()!=StudioDataInput.Kind.VARIABLE)throw new IllegalArgumentException("拥有条件需要自定义数值");
            for(var input:n.inputReferences()){
                if(input.source()==VariableDomain.LEGACY||input.source()==VariableDomain.BLOCK)throw new IllegalArgumentException("本事件没有此输入来源");
                if(itemOwner().isPresent()&&input.source()==VariableDomain.ENTITY)throw new IllegalArgumentException("物品事件没有目标生物");
                if(input.kind()==StudioDataInput.Kind.BUILTIN){if(StudioPropertyCatalog.find(input.source(),input.key()).isEmpty())throw new IllegalArgumentException("原版属性尚未接入");}
                else{var d=definitions.apply(VariableId.parse(input.key())).orElseThrow(()->new IllegalArgumentException("输入数值不存在："+input.key()));if(d.domain()!=input.source()&&!(input.source()==VariableDomain.PLAYER&&d.domain()==VariableDomain.LEGACY))throw new IllegalArgumentException("输入来源与数值分区不符");}
            }
        }
        if(enabled && nodes.stream().noneMatch(n->n.kind==Kind.ADD||n.kind==Kind.SET||n.kind==Kind.GRANT))
            throw new IllegalArgumentException("启用的图至少需要一张效果卡");
    }
    public boolean matches(EventType type,String eventId) { return matches(type,eventId,null); }
}
