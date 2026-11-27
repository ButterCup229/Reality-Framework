package com.reality.core.creator.player;

import com.reality.core.creator.effect.CanvasStatusPresentation;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Read-only decisions for the player performing a real operation. No stored grants or effects. */
public record CanvasPlayerBehavior(UUID id, String name, boolean enabled, List<Node> nodes, String playerId) {
    public enum Action {
        BREAK_BLOCK("break_block"), PICKUP_ITEM("pickup_item"),
        // Keep the original saved key, but enforce attack CONTACT, not damage immunity.
        HURT_PLAYER("hurt_player"), ENTITY_COLLISION("entity_collision"), BLOCK_CONTACT("block_contact"),
        // Append only: the permission sync bit mask uses ordinal().
        MOVE("move"), JUMP("jump"), USE_ITEM("use_item"), PLACE_BLOCK("place_block"),
        EAT_ITEM("eat_item"), DRINK_ITEM("drink_item"), DROP_ITEM("drop_item"),
        INTERACT_BLOCK("interact_block"), INTERACT_ENTITY("interact_entity"), ATTACK_ENTITY("attack_entity"),
        SPRINT("sprint"), SNEAK("sneak"), DEATH("death");
        private final String wire;
        Action(String wire) { this.wire = wire; }
        public String wire() { return wire; }
        public boolean hasTarget() { return this!=MOVE&&this!=JUMP&&this!=SPRINT&&this!=SNEAK&&this!=DEATH; }
        public boolean entityTarget() { return this==HURT_PLAYER||this==ENTITY_COLLISION||this==INTERACT_ENTITY||this==ATTACK_ENTITY; }
        public static Action parse(String value) {
            return Arrays.stream(values()).filter(a -> a.wire.equals(value)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("未知玩家行为：" + value));
        }
    }
    public CanvasPlayerBehavior(UUID id, String name, boolean enabled, List<Node> nodes) { this(id,name,enabled,nodes,""); }
    public CanvasPlayerBehavior forPlayer(String value) { return new CanvasPlayerBehavior(id,name,enabled,nodes,value); }
    public boolean matchesPlayer(UUID player, String username) { return PlayerIdentity.matches(playerId,player,username); }
    public record Node(List<CanvasItemProgram.Test> tests, boolean all, int priority,
                       CanvasRegion region, Action action, boolean allowed,
                       List<CanvasItemProgram.Edge> outputs, String key, CanvasBehaviorTargets targets,CanvasStatusPresentation presentation) {
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,CanvasRegion region,Action action,boolean allowed,List<CanvasItemProgram.Edge> outputs,String key,CanvasBehaviorTargets targets){this(tests,all,priority,region,action,allowed,outputs,key,targets,null);}
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,CanvasRegion region,Action action,boolean allowed,List<CanvasItemProgram.Edge> outputs,String key){this(tests,all,priority,region,action,allowed,outputs,key,null);}
        public Node {
            tests = List.copyOf(tests); outputs = List.copyOf(outputs);
            targets=targets==null?CanvasBehaviorTargets.NONE:targets;
            if(action!=null&&!action.hasTarget()&&targets.configured())
                throw new IllegalArgumentException("此动作没有外部目标，请在前面的检查卡设置玩家条件");
            if(targets.configured()&&action==null||(!targets.whitelist().tests().isEmpty()||!targets.blacklist().tests().isEmpty())&&(action==null||!action.entityTarget()))
                throw new IllegalArgumentException("目标玩家数值名单仅用于实体动作；方块／物品请填写目标 ID");
            if (key == null || key.isBlank() || key.length() > 256 || tests.size() > 32
                    || region != null && !tests.isEmpty()
                    || action != null && (!tests.isEmpty() || region != null || !outputs.isEmpty()))
                throw new IllegalArgumentException("玩家行为卡片配置无效");
            for (var test : tests) for (var input : List.of(test.left(), test.right()))
                for (var ref : input.references())
                    if ((ref.kind() != StudioDataInput.Kind.VARIABLE&&!PlayerIdentity.input(ref)&&!CanvasPlayerObjects.input(ref))
                            || ref.source() != VariableDomain.WORLD && (ref.source() != VariableDomain.PLAYER
                            || !Set.of(StudioDataInput.Role.DEFAULT, StudioDataInput.Role.ACTOR).contains(ref.subject().role())))
                        throw new IllegalArgumentException("玩家行为只检查实际操作玩家与世界数值，不借观看者或历史目标");
            if (region != null && (!region.subject().equals("actor")
                    || region.shape().equals("sphere") && !Set.of("actor", "fixed").contains(region.origin())))
                throw new IllegalArgumentException("玩家行为范围检查实际操作玩家的位置");
        }
    }
    public record Decision(boolean allowed, int priority, boolean conflict) {
        /** Equal-priority disagreement fails closed; higher priority can lift this Mod's own restriction. */
        public Decision merge(Decision other) {
            if (other.priority > priority) return other;
            if (other.priority < priority) return this;
            boolean clash = conflict || other.conflict || allowed != other.allowed;
            return new Decision(!clash && allowed, priority, clash);
        }
    }
    public CanvasPlayerBehavior {
        playerId = PlayerIdentity.normalize(playerId);
        Objects.requireNonNull(id); nodes = List.copyOf(nodes);
        if (name == null || name.isBlank() || name.length() > 128 || nodes.isEmpty() || nodes.size() > 256)
            throw new IllegalArgumentException("玩家行为规则身份或容量无效");
        var keys = new HashSet<String>(); boolean[] reached = new boolean[nodes.size()]; reached[0] = true;
        int edges = 0; boolean output = false;
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i); output |= node.action() != null;
            if (!reached[i] || !keys.add(node.key())) throw new IllegalArgumentException("玩家行为含重复或未连接卡片");
            var unique = new HashSet<CanvasItemProgram.Edge>();
            for (var edge : node.outputs()) {
                if (edge.target() <= i || edge.target() >= nodes.size() || !unique.add(edge) || ++edges > 1024)
                    throw new IllegalArgumentException("玩家行为连线循环或超过容量");
                reached[edge.target()] = true;
            }
        }
        if (!output) throw new IllegalArgumentException("缺少玩家行为输出");
    }
    public CanvasPlayerBehavior enabled(boolean value) { return new CanvasPlayerBehavior(id, name, value, nodes, playerId); }
    public List<StudioDataInput> references() {
        var refs = new LinkedHashSet<StudioDataInput>();
        for (var node : nodes) for (var test : node.tests()) { refs.addAll(test.left().references()); refs.addAll(test.right().references()); }
        return List.copyOf(refs);
    }
    public Optional<Decision> evaluate(Action action, StudioDataInput.Context input) {
        return evaluate(action,input,Set.of());
    }
    public record Output(Node node,int priority){
        public Decision decide(StudioDataInput.Context input,Set<String> targetIds){return new Decision(node.targets().decide(node.allowed(),targetIds,input),priority,false);}
    }
    public Optional<Decision> evaluate(Action action,StudioDataInput.Context input,Set<String> targetIds){
        Decision result=null;
        for(var output:select(action,input)){var next=output.decide(input,targetIds);result=result==null?next:result.merge(next);}
        return Optional.ofNullable(result);
    }
    /** Actor/world graph is selected once; target-specific decisions follow without rewalking it. */
    public List<Output> select(Action action,StudioDataInput.Context input){
        if (!enabled) return List.of();
        int[] priorities = new int[nodes.size()]; Arrays.fill(priorities, Integer.MIN_VALUE); priorities[0] = -1;
        var result = new ArrayList<Output>();
        for (int i = 0; i < nodes.size(); i++) {
            int priority = priorities[i]; if (priority == Integer.MIN_VALUE) continue;
            var node = nodes.get(i);
            if (node.action() != null) {
                if (node.action() == action) result.add(new Output(node,priority));
                continue;
            }
            Boolean yes = node.region() == null ? CanvasItemProgram.test(node.tests(), node.all(), input) : node.region().contains(input);
            if (yes == null) continue;
            if (node.priority() != Integer.MIN_VALUE) priority = node.priority();
            for (var edge : node.outputs()) if (edge.yes() == yes) priorities[edge.target()] = Math.max(priorities[edge.target()], priority);
        }
        return List.copyOf(result);
    }
}
