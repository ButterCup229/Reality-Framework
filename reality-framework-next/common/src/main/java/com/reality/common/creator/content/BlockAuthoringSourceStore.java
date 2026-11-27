package com.reality.common.creator.content;

import com.reality.common.resource.ContentHash;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.graph.DraftFields;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalVisualAssetBindings;
import com.reality.common.creator.editor.ExternalEditorDraftStore;
import com.reality.common.creator.schema.GameplayPresentationSchema;
import com.reality.common.creator.schema.ModelAssetSchema;
import com.reality.common.creator.schema.PeekProfileSchema;
import com.reality.common.creator.schema.TimeConditionSchema;
import com.google.gson.*;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Private, bounded author sources. Never included in block/chunk player projection. */
public final class BlockAuthoringSourceStore {
    // An editable source now includes its referenced inline images, just like the world draft.
    // Keep the total store bounded; do not reject ordinary UI-sized images at the old graph-only cap.
    public static final int FORMAT=19,MAX_RECORDS=4096,MAX_RECORD_BYTES=ExternalEditorDraftStore.MAX_BYTES,MAX_TOTAL_BYTES=64_000_000;
    public record TextureBinding(AssetBundle.Reference source,VisualAssetReference asset){
        public TextureBinding{Objects.requireNonNull(source);Objects.requireNonNull(asset);if(!asset.kind("block"))throw new IllegalArgumentException("方块作者源不能包含手持或生物贴图");}
    }
    public record Source(int format,UUID item,UUID flow,String hash,String board,JsonObject document,List<TextureBinding> textures){
        public Source(int format,UUID item,UUID flow,String hash,String board,JsonObject document){this(format,item,flow,hash,board,document,null);}
        public Source{
            if(format<1||format>FORMAT||item==null||flow==null||hash==null||!hash.matches("[0-9a-f]{64}")||board==null||board.isBlank()||document==null)throw new IllegalArgumentException("实例作者源格式无效");
            document=document.deepCopy();textures=textures==null||textures.isEmpty()?null:List.copyOf(textures);
            if(format<2&&textures!=null)throw new IllegalArgumentException("方块贴图作者源需要版本 2");
            var bindings=sourceBindings(document,board,textures);
            var compiled=ExternalContentCompiler.compile(document,board,bindings);
            if(format<19&&(com.reality.common.creator.schema.AnimationLayoutSchema.item(compiled.item())||!compiled.item().areas().isEmpty()))throw new IllegalArgumentException("动画或物品影响范围需要新版存储格式");
            if(format<18&&com.reality.common.creator.schema.AudioEffectsSchema.item(compiled.item()))throw new IllegalArgumentException("语音音效需要版本 18");
            if(format<17&&com.reality.common.creator.schema.TimedAttributeSchema.item(compiled.item()))throw new IllegalArgumentException("限时属性需要版本 17");
            if(format<16&&GameplayPresentationSchema.has(compiled.item()))throw new IllegalArgumentException("游戏视听与状态展示需要方块作者源版本 16");
            if(format<15&&(ModelAssetSchema.has(compiled.item())||PeekProfileSchema.has(compiled.item())))throw new IllegalArgumentException("方块模型／窥视覆盖作者源需要版本 15");
            if(compiled.item()==null||!compiled.id().equals(item)||compiled.item().placements().size()!=1)throw new IllegalArgumentException("作者源不属于该实例模板");
            var definition=compiled.item().placements().values().iterator().next();if(!definition.id().equals(flow)||!fingerprint(definition).equals(hash))throw new IllegalArgumentException("作者源与已接受配置不一致");
            if(format<3&&(TimeConditionSchema.independentSourceWindow(document)||TimeConditionSchema.expanded(definition)))throw new IllegalArgumentException("新增时间条件需要方块作者源版本 3");
            if(format<4&&TimeConditionSchema.singlePeriodic(definition))throw new IllegalArgumentException("单周期时间窗需要方块作者源版本 4");
            if(format<13&&TimeConditionSchema.functionTime(definition))throw new IllegalArgumentException("功能出口时间要求需要版本 13");
            if(format<14&&com.reality.core.creator.script.CanvasPhysicalScripts.scripted(definition))throw new IllegalArgumentException("方块代码需要作者源版本 14");
            if(format<5&&TimeConditionSchema.reactive(definition))throw new IllegalArgumentException("变化／持续时间窗需要方块作者源版本 5");
            if(format<6&&(TimeConditionSchema.budgetSource(document)||TimeConditionSchema.budget(definition)))throw new IllegalArgumentException("计时储量需要新版本作者源");
            if(format<7&&TimeConditionSchema.periodicDelay(definition))throw new IllegalArgumentException("单周期延迟需要方块作者源版本 7");
            if(format<8&&(TimeConditionSchema.budgetDisplaySource(document)||TimeConditionSchema.budgetDisplay(definition)))throw new IllegalArgumentException("储量显示授权需要方块作者源版本 8");
            if(format<10&&TimeConditionSchema.actionInterval(definition))throw new IllegalArgumentException("动作间隔门控需要方块作者源版本 10");
            if(format<12&&TimeConditionSchema.objectPeriodicAccumulation(definition))throw new IllegalArgumentException("物理对象周期累计组合需要方块作者源版本 12");
            if(format<11&&TimeConditionSchema.objectPeriodicAny(definition))throw new IllegalArgumentException("物理对象周期任一事件需要方块作者源版本 11");
            if(format<9&&TimeConditionSchema.objectBudgetDelay(definition))throw new IllegalArgumentException("方块储量延迟需要方块作者源版本 9");
        }
        @Override public JsonObject document(){return document.deepCopy();}
        String key(){return item+"-"+hash;}
    }
    /** Keep the exact addresses accepted by the template, even when other bundle images belonged
     * to held/ground forms and are intentionally absent from this private placement-only source. */
    public static Source create(UUID item,JsonObject document,String board,BlockBlueprint accepted,
            Map<AssetBundle.Reference,VisualAssetReference> assets){
        var extracted=extract(document,board,accepted,assets);
        var selected=selectedBindings(extracted,board,assets);
        var textures=selected.entrySet().stream().sorted(Comparator.comparing(e->e.getKey().nodeId()))
            .map(e->new TextureBinding(e.getKey(),e.getValue())).toList();
        return new Source(FORMAT,item,accepted.id(),fingerprint(accepted),board,extracted,textures);
    }
    private static Map<AssetBundle.Reference,VisualAssetReference> sourceBindings(JsonObject document,String board,List<TextureBinding> textures){
        if(textures==null)return Map.of();if(textures.size()>256)throw new IllegalArgumentException("方块作者源贴图引用超过容量");
        var bindings=new LinkedHashMap<AssetBundle.Reference,VisualAssetReference>();
        for(var entry:textures)if(bindings.put(entry.source(),entry.asset())!=null)throw new IllegalArgumentException("方块作者源贴图引用重复");
        ExternalVisualAssetBindings.validate(document,board,bindings);
        var prepared=ExternalAssetCompiler.prepare(document,board);
        if(!prepared.references().keySet().equals(bindings.keySet()))throw new IllegalArgumentException("方块作者源贴图引用不完整或有额外引用");
        prepared.references().forEach((reference,hash)->{
            var actual=prepared.assetsByHash().get(hash);var saved=bindings.get(reference);
            if(!hash.equals(saved.hash())||actual.width()!=saved.width()||actual.height()!=saved.height()
                    ||!prepared.categories().get(reference).equals(saved.category()))
                throw new IllegalArgumentException("方块作者源贴图与已接受内容不一致");
        });
        return Map.copyOf(bindings);
    }
    private static Map<AssetBundle.Reference,VisualAssetReference> selectedBindings(JsonObject document,String board,
            Map<AssetBundle.Reference,VisualAssetReference> assets){
        var result=new LinkedHashMap<AssetBundle.Reference,VisualAssetReference>();
        for(var b:document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){
            if(!board.equals(b.getAsJsonObject().get("id").getAsString()))continue;
            for(var raw:b.getAsJsonObject().getAsJsonArray("nodes")){
                var node=raw.getAsJsonObject();if(!node.has("props"))continue;
                for(String property:List.of("textureAsset","modelAsset")){
                String id=DraftFields.text(node.getAsJsonObject("props"),property,"");if(id.isEmpty())continue;
                var reference=new AssetBundle.Reference(board,node.get("id").getAsString(),property,id);
                var asset=assets.get(reference);if(asset==null)throw new IllegalArgumentException("缺少已接受方块贴图引用，未猜测发布地址");result.put(reference,asset);
                }
            }
        }
        return Map.copyOf(result);
    }
    private final Path root;
    private final Map<String,Source> entries=new HashMap<>();private final Map<String,Integer> sizes=new HashMap<>();private long bytes;
    public BlockAuthoringSourceStore(Path data)throws IOException{
        root=data.toAbsolutePath().normalize().resolve("block-author-sources");safe(root);if(!Files.exists(root))return;
        try(var files=Files.newDirectoryStream(root,"*.json")){for(var file:files){safe(file);long size=Files.size(file);if(entries.size()>=MAX_RECORDS||size>MAX_RECORD_BYTES||bytes+size>MAX_TOTAL_BYTES)throw new IOException("方块作者源超过容量，原文件保留");try{var entry=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Source.class));if(!file.getFileName().toString().equals(entry.key()+".json")||entries.putIfAbsent(entry.key(),entry)!=null)throw new IllegalArgumentException("作者源身份不一致");sizes.put(entry.key(),Math.toIntExact(size));bytes+=size;}catch(RuntimeException error){throw new IOException("方块作者源损坏，原文件保留："+file,error);}}}
    }
    public Optional<Source> find(UUID item,String hash){return Optional.ofNullable(entries.get(item+"-"+hash));}
    public static String fingerprint(BlockBlueprint definition) {
        return ContentHash.sha256Utf8(CreatorJson.canonical(CreatorJson.JSON.toJsonTree(definition)).toString());
    }

    public void save(Source source)throws IOException{
        Objects.requireNonNull(source);
        if(source.format()<FORMAT)source=new Source(FORMAT,source.item(),source.flow(),source.hash(),source.board(),source.document(),source.textures());
        String key=source.key();byte[] encoded=com.reality.common.creator.schema.CreatorJson.JSON.toJson(source).getBytes(StandardCharsets.UTF_8);int old=sizes.getOrDefault(key,0);
        if(encoded.length>MAX_RECORD_BYTES||bytes-old+encoded.length>MAX_TOTAL_BYTES||!entries.containsKey(key)&&entries.size()>=MAX_RECORDS)throw new IllegalStateException("方块作者源容量已满，旧数据保留；未发布更改");
        var file=root.resolve(key+".json");safe(root);Files.createDirectories(root);safe(file);
        var previous=entries.get(key);
        if(previous!=null&&previous.format()<FORMAT&&Files.exists(file,LinkOption.NOFOLLOW_LINKS)){
            var backup=Files.createTempFile(root,"source-v"+previous.format()+"-",".backup");safe(backup);
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING,LinkOption.NOFOLLOW_LINKS);
        }
        var temporary=Files.createTempFile(root,"source-",".tmp");try{Files.write(temporary,encoded);Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temporary);}
        entries.put(key,source);sizes.put(key,encoded.length);bytes+=encoded.length-old;
    }
    private void safe(Path path)throws IOException{if(!path.normalize().startsWith(root))throw new IOException("作者源路径越界");com.reality.common.path.SafePathAncestors.validateRealAncestors(path);new com.reality.common.path.DefaultRealityPathService().validatePathSafety(path,path.equals(root)?root.getParent():root,null);if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)))throw new IOException("作者源目录不安全");if(!path.equals(root)&&Files.exists(path,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(path)||!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)))throw new IOException("作者源文件不安全");}
    /** Extract only this placement's reachable authored graph, then independently recompile and
     * compare with the accepted flow. Held textures/other flows are neither copied nor rewritten. */
    public static JsonObject extract(JsonObject document,String boardId,BlockBlueprint accepted){
        return extract(document,boardId,accepted,Map.of());
    }
    public static JsonObject extract(JsonObject document,String boardId,BlockBlueprint accepted,
            Map<AssetBundle.Reference,VisualAssetReference> assets){
        ExternalVisualAssetBindings.validate(document,boardId,assets);
        var studio=document.getAsJsonObject("privateContent").getAsJsonObject("studio");JsonObject original=null;
        for(var raw:studio.getAsJsonObject("canvas").getAsJsonArray("boards"))if(boardId.equals(raw.getAsJsonObject().get("id").getAsString())){if(original!=null)throw new IllegalArgumentException("重复作者画板");original=raw.getAsJsonObject();}
        if(original==null)throw new IllegalArgumentException("缺少原作者画板");var nodes=new LinkedHashMap<String,JsonObject>();for(var raw:original.getAsJsonArray("nodes")){var node=raw.getAsJsonObject();nodes.put(node.get("id").getAsString(),node);}
        String root=null;for(var entry:nodes.entrySet())if(UUID.nameUUIDFromBytes(("reality:placed-flow:"+boardId+":"+entry.getKey()).getBytes(StandardCharsets.UTF_8)).equals(accepted.id()))root=entry.getKey();
        if(root==null)throw new IllegalArgumentException("缺少原放置入口作者卡");var reached=new LinkedHashSet<String>();var todo=new ArrayDeque<String>();todo.add(root);
        while(!todo.isEmpty()){var id=todo.remove();if(!reached.add(id))continue;for(var edge:original.getAsJsonArray("edges"))if(id.equals(edge.getAsJsonObject().get("from").getAsString()))todo.add(edge.getAsJsonObject().get("to").getAsString());}
        var board=original.deepCopy();for(String key:List.of("ownerId","inheritBoardId","sourceBoardId","sourceRuleId","sourcePlayerRuleId"))board.remove(key);board.addProperty("kind","block");board.addProperty("form","base");board.addProperty("placementOnly",false);board.addProperty("inlineArchive",false);board.add("values",new JsonObject());
        // Keep authors' raw variable IDs. Canonical IDs in a compiled definition need not be the
        // same strings used by the database and copying them would make a valid source uneditable.
        var initial=nodes.get(root).has("values")?nodes.get(root).getAsJsonObject("values").deepCopy():new JsonObject();
        boolean standalone=original.getAsJsonArray("nodes").asList().stream().noneMatch(n->n.getAsJsonObject().has("ability")&&"place".equals(n.getAsJsonObject().get("ability").getAsString()));
        if(standalone&&original.has("values"))for(var value:original.getAsJsonObject("values").entrySet()){if(initial.has(value.getKey())&&!initial.get(value.getKey()).equals(value.getValue()))throw new IllegalArgumentException("方块作者初始数值冲突");initial.add(value.getKey(),value.getValue().deepCopy());}
        var selected=new JsonArray();for(var entry:nodes.entrySet())if(reached.contains(entry.getKey())){var node=entry.getValue().deepCopy();if(entry.getKey().equals(root)){node.addProperty("entry",true);node.addProperty("phaseStart",false);node.add("values",initial);}selected.add(node);}board.add("nodes",selected);
        var edges=new JsonArray();for(var raw:original.getAsJsonArray("edges")){var edge=raw.getAsJsonObject();if(reached.contains(edge.get("from").getAsString())&&reached.contains(edge.get("to").getAsString()))edges.add(edge.deepCopy());}board.add("edges",edges);
        var canvas=new JsonObject();var boards=new JsonArray();boards.add(board);canvas.add("boards",boards);var selectedStudio=new JsonObject();selectedStudio.add("canvas",canvas);selectedStudio.add("variables",studio.has("variables")?studio.get("variables").deepCopy():new JsonArray());var content=new JsonObject();content.add("studio",selectedStudio);var result=new JsonObject();result.add("privateContent",content);
        var bindings=selectedBindings(result,boardId,assets);
        if(!bindings.isEmpty()){
            var wanted=bindings.keySet().stream().map(AssetBundle.Reference::assetId).collect(java.util.stream.Collectors.toSet());
            var library=new JsonArray();if(studio.has("assets"))for(var raw:studio.getAsJsonArray("assets"))if(wanted.contains(raw.getAsJsonObject().get("id").getAsString()))library.add(raw.deepCopy());
            selectedStudio.add("assets",library);
            sourceBindings(result,boardId,bindings.entrySet().stream().map(e->new TextureBinding(e.getKey(),e.getValue())).toList());
        }
        var product=ExternalContentCompiler.compile(result,boardId,bindings);if(product.item()==null||product.item().placements().size()!=1||!product.item().placements().values().iterator().next().equals(accepted))throw new IllegalArgumentException("作者源与实际放置配置不一致，未保存猜测源码");return result;
    }
}
