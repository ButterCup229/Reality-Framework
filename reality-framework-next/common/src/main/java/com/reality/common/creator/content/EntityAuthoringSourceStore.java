package com.reality.common.creator.content;

import com.reality.common.creator.schema.CreatorJson;
import com.reality.common.creator.assets.AssetPayloads;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalVisualAssetBindings;
import com.reality.common.creator.editor.ExternalEditorDraftStore;
import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.TimeConditionSchema;
import com.google.gson.*;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.id.VariableId;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.graph.DraftFields.text;

/** Private editable source for one accepted entity definition. Never a player projection or
 * a guessed reconstruction of the compiled graph; unrelated drafts are not retained. */
public final class EntityAuthoringSourceStore {
    public static final int FORMAT=19, MAX_RECORDS = 4096,
            MAX_RECORD_BYTES = ExternalEditorDraftStore.MAX_BYTES, MAX_TOTAL_BYTES = 64_000_000;
    public record TextureBinding(AssetBundle.Reference source, VisualAssetReference asset) {
        public TextureBinding {
            Objects.requireNonNull(source); Objects.requireNonNull(asset);
            if (!asset.kind("entity"))
                throw new IllegalArgumentException("实体作者源只能包含生物贴图");
        }
    }
    public record Source(int format, UUID template, String hash, String board, JsonObject document, List<TextureBinding> textures) {
        public Source(int format, UUID template, String hash, String board, JsonObject document) {
            this(format, template, hash, board, document, List.of());
        }
        public Source {
            if (format < 1 || format > FORMAT || template == null || hash == null || !hash.matches("[0-9a-f]{64}")
                    || board == null || board.isBlank() || board.length() > 256 || document == null)
                throw new IllegalArgumentException("实体作者源格式无效");
            document = document.deepCopy(); textures = textures == null ? List.of() : List.copyOf(textures);
            validateShape(document, board);
            var bindings = sourceBindings(document, board, textures);
            var compiled = ExternalContentCompiler.compile(document, board, bindings);
            if(format<19&&(com.reality.common.creator.schema.AnimationLayoutSchema.entity(compiled.entity())))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<18&&com.reality.common.creator.schema.AudioEffectsSchema.entity(compiled.entity()))throw new IllegalArgumentException("语音音效需要版本 18");
            if(format<17&&com.reality.common.creator.schema.TimedAttributeSchema.entity(compiled.entity()))throw new IllegalArgumentException("限时属性需要版本 17");
            if(format<16&&compiled.entity()!=null&&(compiled.entity().hasSharedAbilities()||GameplayPresentationSchema.has(compiled.entity())))throw new IllegalArgumentException("共享生物属性、AI 或新版视听／状态显示作者源需要版本 16");
            if(format<14&&ModelAssetSchema.has(compiled.entity()))throw new IllegalArgumentException("生物模型作者源需要版本 14");
            if(format<15&&compiled.entity()!=null&&(compiled.entity().hasAttitude()||compiled.entity().hasPerPlayerCollision()))throw new IllegalArgumentException("生物态度或按玩家穿过作者源需要版本 15");
            if (compiled.entity() == null || !compiled.id().equals(template) || !fingerprint(compiled.entity()).equals(hash))
                throw new IllegalArgumentException("实体作者源与已接受配置不一致");
            if(format<2&&(TimeConditionSchema.independentSourceWindow(document)||TimeConditionSchema.expanded(compiled.entity())))throw new IllegalArgumentException("新增时间条件需要实体作者源版本 2");
            if(format<3&&TimeConditionSchema.singlePeriodic(compiled.entity()))throw new IllegalArgumentException("单周期时间窗需要实体作者源版本 3");
            if(format<4&&TimeConditionSchema.reactive(compiled.entity()))throw new IllegalArgumentException("变化／持续时间窗需要实体作者源版本 4");
            if(format<5&&(TimeConditionSchema.budgetSource(document)||TimeConditionSchema.budget(compiled.entity())))throw new IllegalArgumentException("计时储量需要新版本作者源");
            if(format<6&&TimeConditionSchema.periodicDelay(compiled.entity()))throw new IllegalArgumentException("单周期延迟需要实体作者源版本 6");
            if(format<7&&(TimeConditionSchema.budgetDisplaySource(document)||TimeConditionSchema.budgetDisplay(compiled.entity())))throw new IllegalArgumentException("储量显示授权需要实体作者源版本 7");
            if(format<9&&TimeConditionSchema.actionInterval(compiled.entity()))throw new IllegalArgumentException("动作间隔门控需要实体作者源版本 9");
            if(format<11&&TimeConditionSchema.objectPeriodicAccumulation(compiled.entity()))throw new IllegalArgumentException("物理对象周期累计组合需要实体作者源版本 11");
            if(format<12&&TimeConditionSchema.functionTime(compiled.entity()))throw new IllegalArgumentException("功能出口时间要求需要版本 12");
            if(format<13&&com.reality.core.creator.script.CanvasPhysicalScripts.scripted(compiled.entity()))throw new IllegalArgumentException("生物代码需要作者源版本 13");
            if(format<10&&TimeConditionSchema.objectPeriodicAny(compiled.entity()))throw new IllegalArgumentException("物理对象周期任一事件需要实体作者源版本 10");
            if(format<8&&TimeConditionSchema.objectBudgetDelay(compiled.entity()))throw new IllegalArgumentException("生物储量延迟需要实体作者源版本 8");
            var used = new HashSet<VariableId>(); compiled.definitions().forEach(d -> used.add(d.id()));
            var studio = studio(document);
            if (studio.has("variables")) for (var raw : studio.getAsJsonArray("variables"))
                if (!used.contains(VariableId.parse(text(raw.getAsJsonObject(), "id", ""))))
                    throw new IllegalArgumentException("实体作者源包含未使用的数值定义");
        }
        @Override public JsonObject document() { return document.deepCopy(); }
        String key() { return template + "-" + hash; }
    }

    public static Source create(UUID template, JsonObject document, String board, EntityBlueprint accepted,
                                Map<AssetBundle.Reference, VisualAssetReference> assets) {
        Objects.requireNonNull(accepted);
        if (!accepted.id().equals(template)) throw new IllegalArgumentException("实体作者源不能更换模板身份");
        var extracted = extract(document, board, accepted, assets);
        var selected = selectedBindings(extracted, board, assets);
        return new Source(FORMAT, template, fingerprint(accepted), board, extracted, textureBindings(selected));
    }
    public static Source create(UUID template, JsonObject document, String board, EntityBlueprint accepted) {
        return create(template, document, board, accepted, Map.of());
    }

    /** Keep the complete selected board, but not its library neighbors or unrelated variable/asset records. */
    public static JsonObject extract(JsonObject document, String boardId, EntityBlueprint accepted,
                                     Map<AssetBundle.Reference, VisualAssetReference> assets) {
        Objects.requireNonNull(accepted); ExternalVisualAssetBindings.validate(document, boardId, assets);
        var originalStudio = studio(document); JsonObject original = null;
        for (var raw : originalStudio.getAsJsonObject("canvas").getAsJsonArray("boards")) {
            var candidate = raw.getAsJsonObject();
            if (boardId.equals(text(candidate, "id", ""))) {
                if (original != null) throw new IllegalArgumentException("重复实体作者画板"); original = candidate;
            }
        }
        if (original == null) throw new IllegalArgumentException("缺少原实体作者画板");
        var board = original.deepCopy(); board.addProperty("kind", "entity");
        // These point outside the selected board. They must never reattach another object's draft.
        for (String key : List.of("ownerId", "inheritBoardId", "sourceBoardId", "sourceRuleId", "sourcePlayerRuleId")) board.remove(key);
        var boards = new JsonArray(); boards.add(board); var canvas = new JsonObject(); canvas.add("boards", boards);
        var selectedStudio = new JsonObject(); selectedStudio.add("canvas", canvas);
        selectedStudio.add("variables", originalStudio.has("variables") ? originalStudio.get("variables").deepCopy() : new JsonArray());
        var content = new JsonObject(); content.add("studio", selectedStudio); var result = new JsonObject(); result.add("privateContent", content);
        var selected = selectedBindings(result, boardId, assets);
        var wanted = new HashSet<String>(); selected.keySet().forEach(reference -> wanted.add(reference.assetId()));
        var library = new JsonArray();
        if (originalStudio.has("assets")) for (var raw : originalStudio.getAsJsonArray("assets"))
            if (wanted.contains(text(raw.getAsJsonObject(), "id", ""))) library.add(raw.deepCopy());
        selectedStudio.add("assets", library);
        var bindings = sourceBindings(result, boardId, textureBindings(selected));
        var compiled = ExternalContentCompiler.compile(result, boardId, bindings);
        if (compiled.entity() == null || !compiled.entity().equals(accepted))
            throw new IllegalArgumentException("实体作者源与实际配置不一致，未保存猜测源码");
        var used = new HashSet<VariableId>(); compiled.definitions().forEach(d -> used.add(d.id()));
        var variables = new JsonArray();
        for (var raw : selectedStudio.getAsJsonArray("variables"))
            if (used.contains(VariableId.parse(text(raw.getAsJsonObject(), "id", "")))) variables.add(raw.deepCopy());
        // Preserve raw author IDs (including default namespaces), not the normalized compiled keys.
        selectedStudio.add("variables", variables);
        if (!accepted.equals(ExternalContentCompiler.compile(result, boardId, bindings).entity()))
            throw new IllegalArgumentException("实体作者源的数值依赖不完整，未保存猜测源码");
        return result;
    }
    public static JsonObject extract(JsonObject document, String board, EntityBlueprint accepted) {
        return extract(document, board, accepted, Map.of());
    }

    private static List<TextureBinding> textureBindings(Map<AssetBundle.Reference, VisualAssetReference> bindings) {
        return bindings.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().nodeId()))
                .map(e -> new TextureBinding(e.getKey(), e.getValue())).toList();
    }
    private static Map<AssetBundle.Reference, VisualAssetReference> selectedBindings(JsonObject document, String board,
                                      Map<AssetBundle.Reference, VisualAssetReference> assets) {
        var result = new LinkedHashMap<AssetBundle.Reference, VisualAssetReference>();
        var selected = studio(document).getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        for (var raw : selected.getAsJsonArray("nodes")) {
            var node = raw.getAsJsonObject(); if (!node.has("props")) continue;
            var properties=new ArrayList<>(List.of("textureAsset","modelAsset"));for(String layer:new TreeSet<>(com.reality.core.creator.appearance.NativeEntityLayers.KEYS))properties.add("layerTexture_"+layer);
            for(String property:properties){
            String id = text(node.getAsJsonObject("props"), property, ""); if (id.isEmpty()) continue;
            var reference = new AssetBundle.Reference(board, text(node, "id", ""), property, id);
            var asset = assets.get(reference);
            if (asset == null) throw new IllegalArgumentException("缺少已接受生物贴图引用，未猜测发布地址");
            result.put(reference, asset);
            }
        }
        return Map.copyOf(result);
    }
    private static Map<AssetBundle.Reference, VisualAssetReference> sourceBindings(JsonObject document, String board,
                                                                                            List<TextureBinding> textures) {
        if (textures.size() > 256) throw new IllegalArgumentException("实体作者源贴图引用超过容量");
        var bindings = new LinkedHashMap<AssetBundle.Reference, VisualAssetReference>();
        for (var binding : textures) if (bindings.put(binding.source(), binding.asset()) != null)
            throw new IllegalArgumentException("实体作者源贴图引用重复");
        ExternalVisualAssetBindings.validate(document, board, bindings);
        var prepared = ExternalAssetCompiler.prepare(document, board);
        if (!prepared.references().keySet().equals(bindings.keySet()))
            throw new IllegalArgumentException("实体作者源贴图引用不完整或有额外引用");
        var wanted = new HashSet<String>(); prepared.references().keySet().forEach(reference -> wanted.add(reference.assetId()));
        var found = new HashSet<String>(); var studio = studio(document);
        if (studio.has("assets")) for (var raw : studio.getAsJsonArray("assets")) {
            String id = text(raw.getAsJsonObject(), "id", "");
            if (!wanted.contains(id) || !found.add(id)) throw new IllegalArgumentException("实体作者源包含无关或重复素材");
        }
        if (!found.equals(wanted)) throw new IllegalArgumentException("实体作者源缺少内嵌贴图");
        prepared.references().forEach((reference, hash) -> {
            var actual = prepared.assetsByHash().get(hash); var saved = bindings.get(reference);
            if (!hash.equals(saved.hash()) || actual.width() != saved.width() || actual.height() != saved.height()
                    || !prepared.categories().get(reference).equals(saved.category()))
                throw new IllegalArgumentException("实体作者源贴图与已接受内容不一致");
        });
        // Do not generate fresh bundle addresses here: the accepted definition owns those addresses.
        return Map.copyOf(bindings);
    }
    private static JsonObject studio(JsonObject document) {
        return document.getAsJsonObject("privateContent").getAsJsonObject("studio");
    }
    private static void validateShape(JsonObject document, String board) {
        if (!document.keySet().equals(Set.of("privateContent"))
                || !document.getAsJsonObject("privateContent").keySet().equals(Set.of("studio")))
            throw new IllegalArgumentException("实体作者源包含无关项目数据");
        var studio = studio(document);
        if (!Set.of("canvas", "variables", "assets").containsAll(studio.keySet())
                || !studio.getAsJsonObject("canvas").keySet().equals(Set.of("boards")))
            throw new IllegalArgumentException("实体作者源包含其他草稿或库内容");
        var boards = studio.getAsJsonObject("canvas").getAsJsonArray("boards");
        if (boards.size() != 1 || !board.equals(text(boards.get(0).getAsJsonObject(), "id", "")))
            throw new IllegalArgumentException("实体作者源必须且只能包含所属画板");
    }

    private final Path root;
    private final Map<String, Source> entries = new HashMap<>();
    private final Map<String, Integer> sizes = new HashMap<>();
    private long bytes;
    public EntityAuthoringSourceStore(Path data) throws IOException {
        root = data.toAbsolutePath().normalize().resolve("entity-author-sources"); safe(root); if (!Files.exists(root)) return;
        try (var files = Files.newDirectoryStream(root, "*.json")) {
            for (var file : files) {
                safe(file); long size = Files.size(file);
                if (entries.size() >= MAX_RECORDS || size > MAX_RECORD_BYTES || bytes + size > MAX_TOTAL_BYTES)
                    throw new IOException("实体作者源超过容量，原文件保留");
                try {
                    var entry = Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file), Source.class));
                    if (!file.getFileName().toString().equals(entry.key() + ".json") || entries.putIfAbsent(entry.key(), entry) != null)
                        throw new IllegalArgumentException("实体作者源文件身份不一致");
                    sizes.put(entry.key(), Math.toIntExact(size)); bytes += size;
                } catch (RuntimeException error) { throw new IOException("实体作者源损坏，原文件保留：" + file, error); }
            }
        }
    }
    public Optional<Source> find(UUID template, String hash) { return Optional.ofNullable(entries.get(template + "-" + hash)); }
    public static String fingerprint(EntityBlueprint definition) {
        return AssetPayloads.sha256(CreatorJson.canonical(com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(Objects.requireNonNull(definition)))
                .toString().getBytes(StandardCharsets.UTF_8));
    }

    public void save(Source source) throws IOException {
        Objects.requireNonNull(source);
        if(source.format()<FORMAT)source=new Source(FORMAT,source.template(),source.hash(),source.board(),source.document(),source.textures());
        String key = source.key(); byte[] encoded = com.reality.common.creator.schema.CreatorJson.JSON.toJson(source).getBytes(StandardCharsets.UTF_8); int old = sizes.getOrDefault(key, 0);
        if (encoded.length > MAX_RECORD_BYTES || bytes - old + encoded.length > MAX_TOTAL_BYTES || !entries.containsKey(key) && entries.size() >= MAX_RECORDS)
            throw new IllegalStateException("实体作者源容量已满，旧数据保留；未发布更改");
        var file = root.resolve(key + ".json"); safe(root); safe(file); Files.createDirectories(root); safe(file);
        var previous=entries.get(key);
        if(previous!=null&&previous.format()<FORMAT&&Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            var backup=Files.createTempFile(root,"source-v"+previous.format()+"-",".backup");safe(backup);
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        }
        var temporary = Files.createTempFile(root, "source-", ".tmp");
        try { Files.write(temporary, encoded); Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        finally { Files.deleteIfExists(temporary); }
        entries.put(key, source); sizes.put(key, encoded.length); bytes += encoded.length - old;
    }
    private void safe(Path path) throws IOException {
        if (!path.normalize().startsWith(root)) throw new IOException("实体作者源路径越界");
        com.reality.common.path.SafePathAncestors.validateRealAncestors(path);
        new DefaultRealityPathService().validatePathSafety(path, path.equals(root) ? root.getParent() : root, null);
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("实体作者源目录不安全");
        if (!path.equals(root) && Files.exists(path, LinkOption.NOFOLLOW_LINKS) && (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("实体作者源文件不安全");
    }
}
