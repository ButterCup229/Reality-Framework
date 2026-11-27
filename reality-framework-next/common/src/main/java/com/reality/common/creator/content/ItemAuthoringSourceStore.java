package com.reality.common.creator.content;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalVisualAssetBindings;
import com.reality.common.creator.editor.ExternalEditorDraftStore;
import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PeekProfileSchema;
import com.reality.common.creator.schema.TimeConditionSchema;
import com.reality.common.creator.script.PhysicalScriptPrograms;

import com.google.gson.*;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.id.VariableId;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.graph.DraftFields.text;

/** Private, self-contained author source for one exact COW item definition. Held, inline placed
 * forms and an actual independent ground board stay together; no live template lookup is needed. */
public final class ItemAuthoringSourceStore {
    public static final int FORMAT=23, MAX_RECORDS = 4096,
            MAX_RECORD_BYTES = ExternalEditorDraftStore.MAX_BYTES, MAX_TOTAL_BYTES = 64_000_000;
    public record TextureBinding(AssetBundle.Reference source, VisualAssetReference asset) {
        public TextureBinding {
            Objects.requireNonNull(source); Objects.requireNonNull(asset);
            if (!asset.kind("item")&&!asset.kind("block"))
                throw new IllegalArgumentException("物品作者源不能包含生物贴图或模型");
        }
    }
    public record Source(int format, UUID template, String definitionHash, String board, JsonObject document, List<TextureBinding> textures) {
        public Source(int format, UUID template, String definitionHash, String board, JsonObject document) {
            this(format, template, definitionHash, board, document, List.of());
        }
        public Source {
            if (format < 1 || format > FORMAT || template == null || definitionHash == null || !definitionHash.matches("[a-f0-9]{64}")
                    || board == null || board.isBlank() || board.length() > 256 || document == null)
                throw new IllegalArgumentException("物品作者源格式无效");
            document = document.deepCopy(); textures = textures == null ? List.of() : List.copyOf(textures);
            validateShape(document, board);
            var bindings = sourceBindings(document, board, textures); var compiled = ExternalContentCompiler.compile(document, board, bindings);
            if(format<23&&(com.reality.common.creator.schema.AnimationLayoutSchema.item(compiled.item())||!compiled.item().areas().isEmpty()))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<22&&com.reality.common.creator.schema.AudioEffectsSchema.item(compiled.item()))throw new IllegalArgumentException("语音音效需要版本 22");
            if(format<21&&com.reality.common.creator.schema.TimedAttributeSchema.item(compiled.item()))throw new IllegalArgumentException("限时属性需要版本 21");
            if(format<20&&GameplayPresentationSchema.has(compiled.item()))throw new IllegalArgumentException("游戏视听与状态展示需要物品作者源版本 20");
            if(format<19&&(ModelAssetSchema.has(compiled.item())||PeekProfileSchema.has(compiled.item())))throw new IllegalArgumentException("物品模型／窥视覆盖作者源需要版本 19");
            if(format<18&&!PhysicalScriptPrograms.scripts(compiled).isEmpty())throw new IllegalArgumentException("物理代码需要作者源版本 18，旧源保留");
            if(format<16&&TimeConditionSchema.objectPeriodicAccumulation(compiled.item()))throw new IllegalArgumentException("物理对象周期累计组合需要物品作者源版本 16");
            if(format<17&&TimeConditionSchema.functionTime(compiled.item()))throw new IllegalArgumentException("功能出口时间要求需要版本 17");
            if(format<15&&TimeConditionSchema.objectPeriodicAny(compiled.item()))throw new IllegalArgumentException("物理对象周期任一事件需要物品作者源版本 15");
            if(format<14&&TimeConditionSchema.actionInterval(compiled.item()))throw new IllegalArgumentException("动作间隔门控需要物品作者源版本 14");
            if(format<13&&TimeConditionSchema.objectBudgetDelay(compiled.item()))throw new IllegalArgumentException("方块储量延迟需要物品作者源版本 13");
            if(format<12&&TimeConditionSchema.itemBudgetDelay(compiled.item()))throw new IllegalArgumentException("物品储量完成后延迟需要作者源版本 12");
            if(format<11&&(TimeConditionSchema.budgetDisplaySource(document)||TimeConditionSchema.budgetDisplay(compiled.item())))throw new IllegalArgumentException("储量显示授权需要物品作者源版本 11");
            if(format<10&&compiled.item()!=null&&TimeConditionSchema.itemBudgetVisual(compiled.item()))throw new IllegalArgumentException("物品储量外观需要作者源版本 10");
            if(format<9&&compiled.item()!=null&&!compiled.item().budgets().isEmpty())throw new IllegalArgumentException("手持物品计时储量需要作者源版本 9");
            if(format<8&&compiled.item()!=null&&TimeConditionSchema.groundDelay(compiled.item()))throw new IllegalArgumentException("地面新建延迟需要作者源版本 8");
            if(format<7&&compiled.item()!=null&&TimeConditionSchema.periodicDelay(compiled.item()))throw new IllegalArgumentException("单周期延迟需要作者源版本 7");
            if(format<6&&compiled.item()!=null&&TimeConditionSchema.itemSustained(compiled.item()))throw new IllegalArgumentException("物品持续状态需要作者源版本 6");
            if (compiled.item() == null || !template.equals(compiled.id()) || !definitionHash.equals(ItemDefinitionSnapshotStore.fingerprint(compiled.item())))
                throw new IllegalArgumentException("物品作者源与已接受快照不一致");
            if(format<2&&(TimeConditionSchema.independentSourceWindow(document)||TimeConditionSchema.expanded(compiled.item())))throw new IllegalArgumentException("新增时间条件需要物品作者源版本 2");
            if(format<3&&TimeConditionSchema.singlePeriodic(compiled.item()))throw new IllegalArgumentException("单周期时间窗需要物品作者源版本 3");
            if(format<4&&TimeConditionSchema.reactive(compiled.item()))throw new IllegalArgumentException("变化／持续时间窗需要物品作者源版本 4");
            if(format<5&&(TimeConditionSchema.budgetSource(document)||TimeConditionSchema.budget(compiled.item())))throw new IllegalArgumentException("计时储量需要新版本作者源");
            var used = new HashSet<VariableId>(); compiled.definitions().forEach(d -> used.add(d.id()));
            if (studio(document).has("variables")) for (var raw : studio(document).getAsJsonArray("variables"))
                if (!used.contains(VariableId.parse(text(raw.getAsJsonObject(), "id", "")))) throw new IllegalArgumentException("物品作者源包含未使用的数值定义");
        }
        @Override public JsonObject document() { return document.deepCopy(); }
        String key() { return template + "-" + definitionHash; }
    }
    public static Source create(UUID template, JsonObject document, String boardId, ItemBlueprint accepted,
                                Map<AssetBundle.Reference, VisualAssetReference> assets) {
        Objects.requireNonNull(accepted);
        if (!accepted.id().equals(template)) throw new IllegalArgumentException("物品作者源不能更换原模板身份");
        var extracted = extract(document, boardId, accepted, assets);
        return new Source(FORMAT, template, ItemDefinitionSnapshotStore.fingerprint(accepted), boardId, extracted,
                textureBindings(selectedBindings(extracted, assets)));
    }
    public static Source create(UUID template, JsonObject document, String boardId, ItemBlueprint accepted) {
        return create(template, document, boardId, accepted, Map.of());
    }
    public static JsonObject extract(JsonObject document, String boardId, ItemBlueprint accepted,
                                     Map<AssetBundle.Reference, VisualAssetReference> assets) {
        Objects.requireNonNull(accepted); ExternalVisualAssetBindings.validate(document, boardId, assets);
        var originalStudio = studio(document); var selectedBoards = selectBoards(document, boardId); var boards = new JsonArray();
        for (var original : selectedBoards) {
            var board = original.deepCopy();
            // ownerId is deliberately retained: it links the held board to its actual ground form.
            for (String key : List.of("sourceBoardId", "sourceRuleId", "sourcePlayerRuleId")) board.remove(key);
            if (!board.has("kind")) board.addProperty("kind", rootKind(board));
            boards.add(board);
        }
        var canvas = new JsonObject(); canvas.add("boards", boards); var selectedStudio = new JsonObject(); selectedStudio.add("canvas", canvas);
        selectedStudio.add("variables", originalStudio.has("variables") ? originalStudio.get("variables").deepCopy() : new JsonArray());
        var content = new JsonObject(); content.add("studio", selectedStudio); var result = new JsonObject(); result.add("privateContent", content);
        var selected = selectedBindings(result, assets); var wanted = new HashSet<String>(); selected.keySet().forEach(r -> wanted.add(r.assetId()));
        var library = new JsonArray();
        if (originalStudio.has("assets")) for (var raw : originalStudio.getAsJsonArray("assets"))
            if (wanted.contains(text(raw.getAsJsonObject(), "id", ""))) library.add(raw.deepCopy());
        selectedStudio.add("assets", library);
        var bindings = sourceBindings(result, boardId, textureBindings(selected)); var compiled = ExternalContentCompiler.compile(result, boardId, bindings);
        if (!accepted.equals(compiled.item())) throw new IllegalArgumentException("物品作者源无法精确重建已接受配置，未猜测其他模板");
        var used = new HashSet<VariableId>(); compiled.definitions().forEach(d -> used.add(d.id())); var variables = new JsonArray();
        for (var raw : selectedStudio.getAsJsonArray("variables"))
            if (used.contains(VariableId.parse(text(raw.getAsJsonObject(), "id", "")))) variables.add(raw.deepCopy());
        selectedStudio.add("variables", variables);
        if (!accepted.equals(ExternalContentCompiler.compile(result, boardId, bindings).item()))
            throw new IllegalArgumentException("物品作者源的数值依赖不完整");
        return result;
    }
    public static JsonObject extract(JsonObject document, String boardId, ItemBlueprint accepted) { return extract(document, boardId, accepted, Map.of()); }
    private static String rootKind(JsonObject board) {
        var incoming = new HashSet<String>(); board.getAsJsonArray("edges").forEach(e -> incoming.add(text(e.getAsJsonObject(), "to", "")));
        String kind = null;
        for (var raw : board.getAsJsonArray("nodes")) {
            var node = raw.getAsJsonObject();
            if (text(node, "type", "").equals("object") && !incoming.contains(text(node, "id", ""))) {
                if (kind != null) throw new IllegalArgumentException("物品作者源存在多个对象入口");
                kind = text(node, "kind", "");
            }
        }
        if (!Set.of("item", "block").contains(kind == null ? "" : kind)) throw new IllegalArgumentException("物品作者源没有物品或方块入口");
        return kind;
    }
    private static List<JsonObject> selectBoards(JsonObject document, String boardId) {
        var index = new LinkedHashMap<String, JsonObject>(); var boards = studio(document).getAsJsonObject("canvas").getAsJsonArray("boards");
        if (boards.size() > 4096) throw new IllegalArgumentException("物品作者画板超过容量");
        for (var raw : boards) {
            var board = raw.getAsJsonObject(); String id = text(board, "id", "");
            if (id.isBlank() || index.put(id, board) != null) throw new IllegalArgumentException("物品作者画板身份重复或为空");
        }
        var root = index.get(boardId);
        if (root == null || text(root, "form", "").equals("ground")) throw new IllegalArgumentException("缺少物品的手持作者入口");
        var result = new ArrayList<JsonObject>(); result.add(root); String owner = text(root, "ownerId", "");
        if (owner.isEmpty()) return result;
        JsonObject ground = null;
        for (var candidate : index.values()) if (owner.equals(text(candidate, "ownerId", "")) && text(candidate, "form", "").equals("ground")) {
            if (ground != null) throw new IllegalArgumentException("同一物品存在多个丢出流程"); ground = candidate;
        }
        if (ground != null) {
            String inherited = text(ground, "inheritBoardId", "");
            if (!inherited.isEmpty() && !inherited.equals(boardId)) throw new IllegalArgumentException("丢出流程借用了另一物品的手持入口");
            if (inherited.isEmpty()) result.add(ground);
        }
        return List.copyOf(result);
    }
    private static List<TextureBinding> textureBindings(Map<AssetBundle.Reference, VisualAssetReference> bindings) {
        return bindings.entrySet().stream().sorted(Comparator.comparing((Map.Entry<AssetBundle.Reference, VisualAssetReference> e) -> e.getKey().boardId()).thenComparing(e -> e.getKey().nodeId()))
                .map(e -> new TextureBinding(e.getKey(), e.getValue())).toList();
    }
    private static Map<AssetBundle.Reference, VisualAssetReference> selectedBindings(JsonObject document,
                                                       Map<AssetBundle.Reference, VisualAssetReference> supplied) {
        var selected = new LinkedHashMap<AssetBundle.Reference, VisualAssetReference>();
        for (var rawBoard : studio(document).getAsJsonObject("canvas").getAsJsonArray("boards")) {
            var board = rawBoard.getAsJsonObject();
            for (var raw : board.getAsJsonArray("nodes")) {
                var node = raw.getAsJsonObject(); if (!text(node, "type", "").equals("object") || !node.has("props")) continue;
                for(String property:List.of("textureAsset","modelAsset")){
                String id = text(node.getAsJsonObject("props"), property, ""); if (id.isEmpty()) continue;
                var reference = new AssetBundle.Reference(text(board, "id", ""), text(node, "id", ""), property, id);
                var asset = supplied.get(reference); if (asset == null) throw new IllegalArgumentException("缺少物品已接受贴图引用，未猜测资源地址");
                selected.put(reference, asset);
                }
            }
        }
        return Map.copyOf(selected);
    }
    private static Map<AssetBundle.Reference, VisualAssetReference> sourceBindings(JsonObject document, String board, List<TextureBinding> textures) {
        if (textures.size() > 512) throw new IllegalArgumentException("物品作者源贴图引用超过容量");
        var bindings = new LinkedHashMap<AssetBundle.Reference, VisualAssetReference>();
        for (var entry : textures) if (bindings.put(entry.source(), entry.asset()) != null) throw new IllegalArgumentException("物品作者源贴图引用重复");
        ExternalVisualAssetBindings.validate(document, board, bindings); var prepared = ExternalAssetCompiler.prepare(document, board);
        if (!prepared.references().keySet().equals(bindings.keySet())) throw new IllegalArgumentException("物品作者源贴图引用不完整或有额外引用");
        var wanted = new HashSet<String>(); prepared.references().keySet().forEach(r -> wanted.add(r.assetId())); var found = new HashSet<String>();
        if (studio(document).has("assets")) for (var raw : studio(document).getAsJsonArray("assets")) {
            String id = text(raw.getAsJsonObject(), "id", "");
            if (!wanted.contains(id) || !found.add(id)) throw new IllegalArgumentException("物品作者源包含无关或重复素材");
        }
        if (!wanted.equals(found)) throw new IllegalArgumentException("物品作者源缺少内嵌贴图");
        prepared.references().forEach((reference, hash) -> {
            var actual = prepared.assetsByHash().get(hash); var saved = bindings.get(reference);
            if (!hash.equals(saved.hash()) || actual.width() != saved.width() || actual.height() != saved.height() || !prepared.categories().get(reference).equals(saved.category()))
                throw new IllegalArgumentException("物品作者源素材与已接受内容不一致");
        });
        return Map.copyOf(bindings);
    }
    private static JsonObject studio(JsonObject document) { return document.getAsJsonObject("privateContent").getAsJsonObject("studio"); }
    private static void validateShape(JsonObject document, String board) {
        if (!document.keySet().equals(Set.of("privateContent")) || !document.getAsJsonObject("privateContent").keySet().equals(Set.of("studio"))
                || !Set.of("canvas", "variables", "assets").containsAll(studio(document).keySet())
                || !studio(document).getAsJsonObject("canvas").keySet().equals(Set.of("boards"))) throw new IllegalArgumentException("物品作者源包含无关项目数据");
        var actual = studio(document).getAsJsonObject("canvas").getAsJsonArray("boards"); var selected = selectBoards(document, board);
        if (actual.size() != selected.size()) throw new IllegalArgumentException("物品作者源包含未执行的其他画板");
        for (int i = 0; i < actual.size(); i++) if (!actual.get(i).equals(selected.get(i))) throw new IllegalArgumentException("物品作者源必须从手持入口开始，并保持独立丢出关联");
    }

    private final Path root;
    private final Map<String, Source> entries = new HashMap<>(); private final Map<String, Integer> sizes = new HashMap<>(); private long bytes;
    public ItemAuthoringSourceStore(Path data) throws IOException {
        root = data.toAbsolutePath().normalize().resolve("item-author-sources"); safe(root); if (!Files.exists(root)) return;
        try (var files = Files.newDirectoryStream(root, "*.json")) {
            for (var file : files) {
                safe(file); long size = Files.size(file);
                if (entries.size() >= MAX_RECORDS || size > MAX_RECORD_BYTES || bytes + size > MAX_TOTAL_BYTES) throw new IOException("物品作者源超过容量，原文件保留");
                try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                    byte[] encoded = input.readNBytes(MAX_RECORD_BYTES + 1);
                    if (encoded.length > MAX_RECORD_BYTES) throw new IOException("物品作者源过大，原文件保留");
                    var row = Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(encoded)).toString(), Source.class));
                    if (!file.getFileName().toString().equals(row.key() + ".json") || entries.putIfAbsent(row.key(), row) != null) throw new IllegalArgumentException("物品作者源文件身份不一致");
                    sizes.put(row.key(), Math.toIntExact(size)); bytes += size;
                } catch (RuntimeException invalid) { throw new IOException("物品作者源损坏，未猜测模板源码：" + file, invalid); }
            }
        }
    }
    public synchronized Optional<Source> find(UUID template, String definitionHash) {
        Objects.requireNonNull(template);
        if (definitionHash == null || !definitionHash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("物品作者源哈希无效");
        return Optional.ofNullable(entries.get(template + "-" + definitionHash));
    }
    public synchronized void save(Source source) throws IOException {
        Objects.requireNonNull(source);
        if(source.format()<FORMAT)source=new Source(FORMAT,source.template(),source.definitionHash(),source.board(),source.document(),source.textures());
        String key = source.key(); byte[] encoded = com.reality.common.creator.schema.CreatorJson.JSON.toJson(source).getBytes(StandardCharsets.UTF_8); int old = sizes.getOrDefault(key, 0);
        if (encoded.length > MAX_RECORD_BYTES || bytes - old + encoded.length > MAX_TOTAL_BYTES || !entries.containsKey(key) && entries.size() >= MAX_RECORDS)
            throw new IllegalStateException("物品作者源容量已满，旧源码保留；未应用此次修改");
        var file = root.resolve(key + ".json"); safe(root); safe(file); Files.createDirectories(root); safe(file);
        var previous=entries.get(key);
        if(previous!=null&&previous.format()<FORMAT&&Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            var backup=Files.createTempFile(root,"source-v"+previous.format()+"-",".backup");safe(backup);
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        }
        var temporary = Files.createTempFile(root, "source-", ".tmp");
        try {
            try (var output = FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                var buffer = ByteBuffer.wrap(encoded); while (buffer.hasRemaining()) output.write(buffer); output.force(true);
            }
            safe(file); safe(temporary); Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        finally { Files.deleteIfExists(temporary); }
        entries.put(key, source); sizes.put(key, encoded.length); bytes += encoded.length - old;
    }
    private void safe(Path path) throws IOException {
        if (!path.normalize().startsWith(root)) throw new IOException("物品作者源路径越界"); com.reality.common.path.SafePathAncestors.validateRealAncestors(path);
        new DefaultRealityPathService().validatePathSafety(path, path.equals(root) ? root.getParent() : root, null);
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException("物品作者源目录不安全");
        if (!path.equals(root) && Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("物品作者源文件不安全");
    }
}
