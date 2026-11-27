package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.content.ContentApplicationStore;

import com.google.gson.*;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Compiles authored content into typed game programs, never a browser simulation snapshot. */
public final class ExternalContentCompiler {
    private ExternalContentCompiler() {}
    public record Product(UUID id,String name,String kind,String appearance,ItemBlueprint item,java.util.List<com.reality.core.variable.VariableDefinition> definitions,com.reality.core.creator.content.EntityBlueprint entity) {
        public Product(UUID id,String name,String kind,String appearance,ItemBlueprint item,java.util.List<com.reality.core.variable.VariableDefinition> definitions){this(id,name,kind,appearance,item,definitions,null);}
        public Product(UUID id,String name,String kind,String appearance,ItemBlueprint item){this(id,name,kind,appearance,item,java.util.List.of());}
    }
    public static Product compile(JsonObject state,String boardId) {
        return compile(state,boardId,Map.of());
    }
    public static Product compile(JsonObject state,String boardId,Map<AssetBundle.Reference,VisualAssetReference> assets) {
        var prepared = ExternalDraftNormalizer.normalize(state);
        ExternalAppearanceModules.apply(prepared, boardId);
        var bindings = ExternalVisualAssetBindings.validateMaterialized(prepared, boardId, assets);
        var primary = compilePrimary(prepared, boardId, bindings);
        var result = ExternalGroundCompiler.attach(prepared, boardId, primary, bindings);
        if (result.item() != null) result.item().validatePhysicalItem();
        return result;
    }
    /** Build the typed node bindings from a pure store plan (or its identical committed result). */
    public static Map<AssetBundle.Reference,VisualAssetReference> assetReferences(AssetBundle prepared,PublishedAssetStore.Published published) {
        if(!prepared.assetsByHash().keySet().equals(published.assetsByHash().keySet())||!prepared.references().keySet().equals(published.references().keySet()))throw new IllegalArgumentException("素材发布计划与准备结果不一致");
        var result=new LinkedHashMap<AssetBundle.Reference,VisualAssetReference>();
        prepared.references().forEach((reference,hash)->{
            var asset=prepared.assetsByHash().get(hash);var id=published.references().get(reference);
            if(!id.equals(published.assetsByHash().get(hash)))throw new IllegalArgumentException("素材发布引用对应错误");
            result.put(reference,new VisualAssetReference(prepared.categories().get(reference),id.asString(),hash,asset.width(),asset.height(),asset.animation()));
        });return Map.copyOf(result);
    }
    private static Product compilePrimary(JsonObject state,String boardId,Map<AssetBundle.Reference,VisualAssetReference> assets) {
        var boards=state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
        JsonObject selected=null;for(var value:boards){var b=value.getAsJsonObject();if(boardId.equals(text(b,"id",""))){if(selected!=null)throw new IllegalArgumentException("画板身份重复");selected=b;}}
        if(selected!=null&&selected.has("nativeBinding"))throw new IllegalArgumentException("原生实物绑定不能生成模板物品或替换原物，请使用绑定设置入口");
        if(selected!=null&&selected.has("nodes")&&java.util.stream.StreamSupport.stream(selected.getAsJsonArray("nodes").spliterator(),false).anyMatch(n->text(n.getAsJsonObject(),"ability","").equals("place")))return ExternalPlacementCompiler.compile(state,selected,assets);
        if(selected!=null&&selected.has("nodes"))for(var n:selected.getAsJsonArray("nodes"))if(text(n.getAsJsonObject(),"type","").equals("object")&&text(n.getAsJsonObject(),"kind","").equals("item"))return ExternalCanvasCompiler.compile(state,selected,assets);
        if(selected!=null&&selected.has("nodes"))for(var n:selected.getAsJsonArray("nodes"))if(text(n.getAsJsonObject(),"type","").equals("object")&&text(n.getAsJsonObject(),"kind","").equals("block"))return ExternalPlacementCompiler.compileStandalone(state,selected,assets);
        if(selected!=null&&selected.has("nodes"))for(var n:selected.getAsJsonArray("nodes"))if(text(n.getAsJsonObject(),"type","").equals("object")&&text(n.getAsJsonObject(),"kind","").equals("entity"))return ExternalEntityCompiler.compile(state,selected,assets);
        return compileSingle(state,boardId,assets);
    }
    static Product compileSingle(JsonObject state,String boardId) {
        return compileSingle(state,boardId,Map.of());
    }
    static Product compileSingle(JsonObject state,String boardId,Map<AssetBundle.Reference,VisualAssetReference> assets) {
        var studio=state.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var boards=studio.getAsJsonObject("canvas").getAsJsonArray("boards");
        JsonObject board=null;
        for(var value:boards){var b=value.getAsJsonObject();if(boardId.equals(text(b,"id",""))){
            if(board!=null)throw new IllegalArgumentException("画板身份重复");board=b;
        }}
        if(board==null)throw new IllegalArgumentException("当前世界草稿找不到此内容，请保存后重试");
        // Compile the authored definition even while stopped. Application and hot start/stop
        // are separate operations; ContentApplicationStore owns the live activation state.
        if(flag(board,"inlineArchive",false)||flag(board,"placementOnly",false)||text(board,"form","").equals("ground"))
            throw new IllegalArgumentException("请从内容的手持入口生成；放置 / 丢出阶段不是新的独立物品");
        if(nonempty(board,"values")||!text(board,"inheritBoardId","").isEmpty())
            throw new IllegalArgumentException("本内容的自身数值或继承流程尚未接通游戏发布；未生成简化物品");
        var nodes=board.getAsJsonArray("nodes");var problems=new LinkedHashSet<String>();
        JsonObject root=null;var functions=new ArrayList<JsonObject>();
        var ids=new HashSet<String>();
        for(var value:nodes){var n=value.getAsJsonObject();
            String id=text(n,"id","");if(id.isBlank()||!ids.add(id))throw new IllegalArgumentException("卡片身份无效或重复");
            String type=text(n,"type","");
            if(type.equals("object")){
                if(root!=null)problems.add("多个对象阶段 / 手持到放置的转换");else root=n;
            }else if(type.equals("function")&&ExternalFunctions.SUPPORTED.contains(text(n,"ability",""))){
                functions.add(n);
            }else problems.add(text(n,"name",type)+"（"+text(n,"ability",type)+"）");
        }
        if(root==null)throw new IllegalArgumentException("内容没有对象主卡；规则和玩家效果不能生成为物品");
        if(!flag(root,"entry",true)||flag(root,"phaseStart",false))problems.add("此对象是后续阶段，没有独立生成入口");
        if(nonempty(root,"values")||nonempty(root,"slots"))problems.add("对象数值 / 容器内容");
        var props=root.has("props")?root.getAsJsonObject("props"):new JsonObject();
        var texture=ExternalVisualAssetBindings.texture(root,boardId,assets);var variants=ExternalVisualAssetBindings.itemVisuals(root,boardId,assets);boolean hasModel=texture!=null&&texture.model()||variants!=null&&variants.assets().stream().anyMatch(VisualAssetReference::model);
        var defaults=Map.ofEntries(Map.entry("modelAsset",""),Map.entry("textureAsset",""),Map.entry("rotationX","0"),Map.entry("rotationY","0"),Map.entry("rotationZ","0"),Map.entry("visualScale","1"),Map.entry("entityAge","adult"),Map.entry("entityBiome","plains"),Map.entry("entityProfession","none"),Map.entry("entityProfessionLevel","stone"));
        for(var e:props.entrySet()){
            if(e.getKey().equals("textureAsset")&&texture!=null)continue;
            if(hasModel&&Set.of("modelAsset","rotationX","rotationY","rotationZ","visualScale","modelAnimation","animationRate").contains(e.getKey()))continue;
            if(Set.of("appearance","handSkin","previewPlace","previewVariant").contains(e.getKey())||ExternalAppearanceModules.variant(e.getKey()))continue;
            String value=e.getValue().isJsonPrimitive()?e.getValue().getAsString():"<复杂配置>";
            if(e.getKey().startsWith("entityGear_")&&value.equals("none"))continue;
            String expected=defaults.get(e.getKey());
            if(expected!=null&&(expected.equals(value)||Set.of("rotationX","rotationY","rotationZ","visualScale").contains(e.getKey())&&Double.toString(Double.parseDouble(expected)).equals(value)))continue;
            problems.add("主卡属性 "+e.getKey());
        }
        if(root.has("sharedBody")&&!text(root.getAsJsonObject("sharedBody"),"mode","inherit").equals("inherit"))problems.add("自定义碰撞体积");
        String kind=text(root,"kind","");
        if(!Set.of("item","block","entity").contains(kind))problems.add("此内容不是可给予的物品、方块或生物");
        var mounted=new HashSet<String>();
        for(var value:board.getAsJsonArray("edges")){
            var edge=value.getAsJsonObject();
            var fn=functions.stream().filter(f->text(f,"id","").equals(text(edge,"to",""))).findFirst().orElse(null);
            if(fn==null||!kind.equals("item")||!text(fn,"parentId","").equals(text(root,"id",""))||!text(edge,"from","").equals(text(root,"id",""))||!flag(edge,"mount",false)||!text(edge,"port","").equals("next")||!mounted.add(text(fn,"id","")))problems.add("无效功能挂载或阶段连线");
        }
        if(mounted.size()!=functions.size())problems.add("功能必须具有且仅具有一条实际挂载连接");
        if(!problems.isEmpty())throw new IllegalArgumentException("尚未接通游戏发布，未生成："+String.join("；",problems));
        String appearance=text(props,"appearance","");if(!appearance.contains(":"))appearance="minecraft:"+appearance;
        String hand=text(props,"handSkin",appearance);if(!hand.contains(":"))hand="minecraft:"+hand;
        com.reality.core.rule.model.TargetKey.parse(hand);
        UUID id=UUID.nameUUIDFromBytes(("reality:external-content:"+boardId).getBytes(StandardCharsets.UTF_8));
        String name=text(board,"name",text(root,"name","新内容"));
        if(name.isBlank()||name.length()>128)throw new IllegalArgumentException("内容名称需为 1–128 字符");
        var used=new LinkedHashSet<com.reality.core.variable.VariableDefinition>();
        var definitions=ExternalCanvasCompiler.definitions(studio);
        for(var f:functions)if(text(f,"ability","").equals("peek"))ExternalPeekCompiler.validate(f,definitions,used,texture,text(props,"modelAsset",""));
        var item=kind.equals("item")?new ItemBlueprint(id,name,appearance,"",ExternalFunctions.capabilities(functions,definitions,texture,text(props,"modelAsset","")).withVisuals(ExternalVisualAssetBindings.itemVisuals(root,boardId,assets))):null;
        return new Product(id,name,kind,appearance,item,List.copyOf(used));
    }
    private static String text(JsonObject o,String key,String fallback){return o.has(key)&&!o.get(key).isJsonNull()?o.get(key).getAsString():fallback;}
    private static boolean flag(JsonObject o,String key,boolean fallback){return o.has(key)?o.get(key).getAsBoolean():fallback;}
    private static boolean nonempty(JsonObject o,String key){return o.has(key)&&!o.get(key).isJsonNull()&&!(o.get(key).isJsonObject()&&o.getAsJsonObject(key).isEmpty())&&!(o.get(key).isJsonArray()&&o.getAsJsonArray(key).isEmpty());}
}
