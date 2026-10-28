package com.reality.core.creator.player;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** A live, read-only selection of a player's inventory bank. Never grants items or values. */
public record CanvasPlayerInventory(UUID id, String name, boolean enabled, List<Node> nodes, String playerId) {
    public static final String ORIGINAL = "reality:original";
    public static final int MAX_PROFILES = 64;
    public static String profile(String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip()) || value.length() > 64
                || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("背包方案 ID 须为 1–64 字符，不能含控制字符或首尾空白");
        return value;
    }
    /** Native inventory indexes: hotbar 0–8, storage 9–35, armor 36–39, offhand 40. */
    public CanvasPlayerInventory(UUID id, String name, boolean enabled, List<Node> nodes) { this(id,name,enabled,nodes,""); }
    public CanvasPlayerInventory forPlayer(String value) { return new CanvasPlayerInventory(id,name,enabled,nodes,value); }
    public boolean matchesPlayer(UUID player, String username) { return PlayerIdentity.matches(playerId,player,username); }
    public record Death(String mode, String scope, Set<String> profiles, Set<Integer> slots, boolean respectKeepInventory) {
        public static final Death VANILLA = new Death("vanilla", "active", Set.of(), Set.of(), true);
        public Death {
            profiles = Set.copyOf(profiles); slots = Set.copyOf(slots);
            if (!Set.of("vanilla", "keep", "selected").contains(mode) || !Set.of("active", "all", "list").contains(scope)
                    || profiles.size() > MAX_PROFILES || slots.stream().anyMatch(s -> s < 0 || s > 40))
                throw new IllegalArgumentException("背包死亡掉落设置无效");
            profiles.forEach(CanvasPlayerInventory::profile);
            if (mode.equals("selected") && (slots.isEmpty() || scope.equals("list") && profiles.isEmpty()))
                throw new IllegalArgumentException("自定义死亡掉落需要选择方案范围和栏位；全部保留请选择不掉落");
        }
        public boolean selects(String bank, String active, int slot, boolean keepInventory) {
            if (mode.equals("keep") || keepInventory && respectKeepInventory) return false;
            if (mode.equals("vanilla")) return bank.equals(active) && !keepInventory;
            return slots.contains(slot) && (scope.equals("all") || scope.equals("active") && bank.equals(active)
                    || scope.equals("list") && profiles.contains(bank));
        }
    }
    public record Selection(String profile, Death death) {
        public Selection { profile = CanvasPlayerInventory.profile(profile); Objects.requireNonNull(death); }
        public static final Selection BASE = new Selection(ORIGINAL, Death.VANILLA);
    }
    public record Node(List<CanvasItemProgram.Test> tests, boolean all, int priority, CanvasRegion region,
                       Selection selection, List<CanvasItemProgram.Edge> outputs, String key) {
        public Node {
            tests = List.copyOf(tests); outputs = List.copyOf(outputs);
            if (key == null || key.isBlank() || key.length() > 256 || tests.size() > 32
                    || region != null && !tests.isEmpty() || selection != null && (!tests.isEmpty() || region != null || !outputs.isEmpty()))
                throw new IllegalArgumentException("背包流程卡片配置无效");
            for (var test : tests) for (var input : List.of(test.left(), test.right())) for (var ref : input.references())
                if ((ref.kind() != StudioDataInput.Kind.VARIABLE&&!PlayerIdentity.input(ref)) || ref.source() != VariableDomain.WORLD
                        && (ref.source() != VariableDomain.PLAYER || !Set.of(StudioDataInput.Role.DEFAULT, StudioDataInput.Role.ACTOR).contains(ref.subject().role())))
                    throw new IllegalArgumentException("背包切换只读取该玩家与世界的普通数值");
            if (region != null && (!region.subject().equals("actor") || region.shape().equals("sphere") && !Set.of("actor", "fixed").contains(region.origin())))
                throw new IllegalArgumentException("背包范围检查该玩家的位置与维度");
        }
    }
    public record Decision(Selection selection, int priority, boolean conflict) {
        public Decision merge(Decision other) {
            if (priority != other.priority) return priority > other.priority ? this : other;
            return new Decision(selection, priority, conflict || other.conflict || !selection.equals(other.selection));
        }
    }
    public CanvasPlayerInventory {
        playerId = PlayerIdentity.normalize(playerId);
        Objects.requireNonNull(id); nodes = List.copyOf(nodes);
        if (name == null || name.isBlank() || name.length() > 128 || nodes.isEmpty() || nodes.size() > 256)
            throw new IllegalArgumentException("背包规则身份或容量无效");
        boolean[] reached = new boolean[nodes.size()]; reached[0] = true; int edges = 0;
        var keys = new HashSet<String>(); var profiles = new HashSet<String>();
        for (int i = 0; i < nodes.size(); i++) {
            var n = nodes.get(i);
            if (!reached[i] || !keys.add(n.key())) throw new IllegalArgumentException("背包流程含重复或未连接卡片");
            if (n.selection() != null) profiles.add(n.selection().profile());
            var unique = new HashSet<CanvasItemProgram.Edge>();
            for (var e : n.outputs()) {
                if (e.target() <= i || e.target() >= nodes.size() || !unique.add(e) || ++edges > 1024)
                    throw new IllegalArgumentException("背包流程连线循环或超过容量");
                reached[e.target()] = true;
            }
        }
        if (profiles.isEmpty() || profiles.size() > MAX_PROFILES) throw new IllegalArgumentException("请配置 1–64 个背包方案");
    }
    public CanvasPlayerInventory enabled(boolean value) { return new CanvasPlayerInventory(id, name, value, nodes, playerId); }
    public List<StudioDataInput> references() {
        var refs = new LinkedHashSet<StudioDataInput>();
        for (var n : nodes) for (var t : n.tests()) { refs.addAll(t.left().references()); refs.addAll(t.right().references()); }
        return List.copyOf(refs);
    }
    public Optional<Decision> evaluate(StudioDataInput.Context input) {
        if (!enabled) return Optional.empty();
        int[] priorities = new int[nodes.size()]; Arrays.fill(priorities, Integer.MIN_VALUE); priorities[0] = -1;
        Decision result = null;
        for (int i = 0; i < nodes.size(); i++) {
            int priority = priorities[i]; if (priority == Integer.MIN_VALUE) continue;
            var n = nodes.get(i);
            if (n.selection() != null) {
                var d = new Decision(n.selection(), priority, false); result = result == null ? d : result.merge(d); continue;
            }
            Boolean yes = n.region() == null ? CanvasItemProgram.test(n.tests(), n.all(), input) : n.region().contains(input);
            if (yes == null) continue;
            if (n.priority() != Integer.MIN_VALUE) priority = n.priority();
            for (var e : n.outputs()) if (e.yes() == yes) priorities[e.target()] = Math.max(priorities[e.target()], priority);
        }
        return Optional.ofNullable(result);
    }
}
