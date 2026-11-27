package com.reality.common.creator.authoring;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Select a disconnected rule without changing the author's board or its neighbours. */
public final class ExternalBoardComponents {
    public record Selection(JsonObject state,String boardId,String entryId) {}
    // 独立规则的连接关系还包括挂载和同组对象；仅沿可见连线拆分会把子卡或变化形态误当作另一条规则。
    public static List<JsonObject> split(JsonObject board) {
        return new Components(board).parts(null);
    }

    /** Membership is valid for this call only. Editors may mutate the same board object between requests. */
    private static final class Components {
        private final JsonObject board;
        private final JsonArray nodes, edges;
        private final Map<String, Integer> index = new HashMap<>();
        private final int[] parent;
        private int count;

        Components(JsonObject board) {
            this.board = board;
            nodes = board.getAsJsonArray("nodes");
            edges = board.getAsJsonArray("edges");
            count = nodes.size();
            parent = new int[count];
            Arrays.fill(parent, -1);
            for (int i = 0; i < nodes.size(); i++) {
                String id = text(nodes.get(i).getAsJsonObject(), "id");
                if (index.put(id, i) != null) throw new IllegalArgumentException("重复卡片身份");
            }
            for (var raw : edges) {
                var edge = raw.getAsJsonObject();
                link(index.get(text(edge, "from")), index.get(text(edge, "to")));
            }
            for (int i = 0; i < nodes.size(); i++) {
                var node = nodes.get(i).getAsJsonObject();
                for (String key : OWNER_FIELDS) {
                    if (node.has(key) && !node.get(key).isJsonNull()) link(i, index.get(text(node, key)));
                }
            }
            var groups = new HashMap<String, Integer>();
            for (int i = 0; i < nodes.size(); i++) {
                var node = nodes.get(i).getAsJsonObject();
                var group = text(node, "groupId");
                if (text(node, "type").equals("object") && !group.isEmpty()) {
                    var previous = groups.put(group, i);
                    if (previous != null) link(previous, i);
                }
            }
        }

        private int root(int node) {
            while (parent[node] >= 0) {
                int next = parent[node];
                if (parent[next] >= 0) parent[node] = parent[next];
                node = next;
            }
            return node;
        }

        private void link(Integer left, Integer right) {
            if (left == null || right == null) throw new IllegalArgumentException("连线或挂载指向不存在的卡片");
            int first = root(left), second = root(right);
            if (first == second) return;
            if (parent[first] > parent[second]) {
                int swap = first; first = second; second = swap;
            }
            parent[first] += parent[second];
            parent[second] = first;
            count--;
        }

        /** Scan in authoring order so that changing a union representative cannot reorder outputs. */
        List<JsonObject> parts(Integer wanted) {
            var parts = new LinkedHashMap<Integer, JsonObject>();
            for (int i = 0; i < nodes.size(); i++) {
                int id = root(i);
                if (wanted != null && id != wanted) continue;
                var part = parts.get(id);
                if (part == null) {
                    part = new JsonObject();
                    for (var field : board.entrySet()) {
                        var key = field.getKey();
                        if (!key.equals("nodes") && !key.equals("edges")) part.add(key, field.getValue().deepCopy());
                    }
                    part.add("nodes", new JsonArray());
                    part.add("edges", new JsonArray());
                    parts.put(id, part);
                }
                part.getAsJsonArray("nodes").add(nodes.get(i).deepCopy());
            }
            for (var raw : edges) {
                int id = root(index.get(text(raw.getAsJsonObject(), "from")));
                var part = parts.get(id);
                if (part != null) part.getAsJsonArray("edges").add(raw.deepCopy());
            }
            return List.copyOf(parts.values());
        }
    }

    private static final List<String> OWNER_FIELDS = List.of("parentId", "effectHostId");

    public static String entry(JsonObject part){
        var incoming=new HashSet<String>();for(var raw:part.getAsJsonArray("edges"))incoming.add(text(raw.getAsJsonObject(),"to"));
        var roots=part.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(n->!incoming.contains(text(n,"id"))&&text(n,"parentId").isEmpty()&&text(n,"effectHostId").isEmpty()).toList();
        if(roots.size()!=1||!text(roots.getFirst(),"type").equals("object")||roots.getFirst().has("entry")&&!roots.getFirst().get("entry").getAsBoolean())
            throw new IllegalArgumentException("每条独立规则需要一个对象入口；同一连通流程不能合并多个入口");
        return text(roots.getFirst(),"id");
    }
    // 主入口保留旧画板身份；其余身份由画板 ID 和入口 ID 派生，不按显示顺序编号。
    // 因此改排序或新增邻近规则不应让原内容丢失应用状态、实物身份或自身数据。
    public static String identity(JsonObject board,String entry){
        String primary=text(board,"primaryEntryId");
        if(primary.isEmpty()){
            var incoming=new HashSet<String>();for(var e:board.getAsJsonArray("edges"))incoming.add(text(e.getAsJsonObject(),"to"));
            for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(text(n,"type").equals("object")&&!incoming.contains(text(n,"id"))&&(!n.has("entry")||n.get("entry").getAsBoolean())){primary=text(n,"id");break;}}
        }
        String id=text(board,"id");return entry.equals(primary)?id:UUID.nameUUIDFromBytes(("reality:board-component:"+id+":"+entry).getBytes(StandardCharsets.UTF_8)).toString();
    }
    // 返回单组件的编译副本；不能把该副本存回作者草稿，否则会丢掉同画板上其他独立规则。
    public static Selection select(JsonObject state,String boardId,String entryId){
        var originalBoards = boards(state);
        int selectedIndex = -1;
        for (int i = 0; i < originalBoards.size(); i++) {
            if (boardId.equals(text(originalBoards.get(i).getAsJsonObject(), "id"))) {
                if (selectedIndex >= 0) throw new IllegalArgumentException("重复画板身份");
                selectedIndex = i;
            }
        }
        if (selectedIndex < 0) throw new IllegalArgumentException("画板不存在");

        var board = originalBoards.get(selectedIndex).getAsJsonObject();
        var components = new Components(board);
        int group;
        if (entryId == null || entryId.isBlank()) {
            if (components.count != 1) throw new IllegalArgumentException("此画板有多条独立规则，请先选中要操作的规则卡片");
            group = components.root(0);
        } else {
            var node = components.index.get(entryId);
            if (node == null) throw new IllegalArgumentException("独立规则入口不存在或连线已改变，请重新选择");
            group = components.root(node);
        }
        var selected = components.parts(group).getFirst();
        String rootId = entry(selected);
        if (entryId != null && !entryId.isBlank() && !rootId.equals(entryId))
            throw new IllegalArgumentException("独立规则入口不存在或连线已改变，请重新选择");
        String identity = identity(board, rootId);
        var rootNode = components.nodes.get(components.index.get(rootId)).getAsJsonObject();
        selected.addProperty("kind", text(rootNode, "kind"));
        selected.addProperty("id", identity);
        if (!identity.equals(boardId)) {
            selected.remove("ownerId"); selected.remove("inheritBoardId"); selected.remove("sourceBoardId");
            selected.add("values", new JsonObject());
        }
        if (components.count > 1) {
            selected.addProperty("name", text(board, "name") + " · " + text(rootNode, "name"));
        }

        // Copy each retained branch once. The other rules on this board never enter the compiled state.
        var outputBoards = new JsonArray(originalBoards.size());
        for (int i = 0; i < originalBoards.size(); i++)
            outputBoards.add(i == selectedIndex ? selected : originalBoards.get(i).deepCopy());
        var content = state.getAsJsonObject("privateContent");
        var studio = content.getAsJsonObject("studio");
        var canvas = replaceInCopy(studio.getAsJsonObject("canvas"), "boards", outputBoards);
        var studioCopy = replaceInCopy(studio, "canvas", canvas);
        var contentCopy = replaceInCopy(content, "studio", studioCopy);
        return new Selection(replaceInCopy(state, "privateContent", contentCopy), identity, rootId);
    }

    private static JsonObject replaceInCopy(JsonObject source, String key, JsonElement replacement) {
        var copy = new JsonObject();
        for (var field : source.entrySet())
            copy.add(field.getKey(), key.equals(field.getKey()) ? replacement : field.getValue().deepCopy());
        return copy;
    }
    static JsonArray boards(JsonObject state){return state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");}
    private static String text(JsonObject value,String key){return value.has(key)&&!value.get(key).isJsonNull()?value.get(key).getAsString():"";}
    private ExternalBoardComponents(){}
}
