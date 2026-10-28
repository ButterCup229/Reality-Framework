package com.reality.core.creator.appearance;

import com.reality.core.resource.ResourceId;

/** Public rendering metadata, never a collision shape, ability or download URL.
 * For models width/height describe a conservative texture allocation, not world dimensions. */
public record VisualAssetReference(String category, String resource, String hash, int width, int height,TextureAnimation animation) {
    public VisualAssetReference(String category,String resource,String hash,int width,int height){this(category,resource,hash,width,height,null);}
    public static final String ITEM_TEXTURE = "item_texture";
    /** Replaces a block model's face sprites; geometry, lighting and render layers remain native. */
    public static final String BLOCK_TEXTURE = "block_texture";
    /** Replaces the native entity model's base texture, preserving its UV, geometry and animation. */
    public static final String ENTITY_TEXTURE = "entity_texture";
    public static final String PLAYER_SKIN = "player_skin";
    public static final String ITEM_MODEL = "item_model", BLOCK_MODEL = "block_model", ENTITY_MODEL = "entity_model";
    public static boolean modelCategory(String category){return category!=null&&java.util.Set.of(ITEM_MODEL,BLOCK_MODEL,ENTITY_MODEL).contains(category);}
    public boolean model(){return modelCategory(category);}
    public boolean kind(String kind){return category.startsWith(kind+"_");}
    public static String categoryFor(String kind,boolean model){
        if(kind.equals("player")&&!model)return PLAYER_SKIN;
        if(!java.util.Set.of("item","block","entity").contains(kind))throw new IllegalArgumentException("此对象不支持自定义模型或贴图");
        return kind+(model?"_model":"_texture");
    }
    public VisualAssetReference {
        if (!ITEM_TEXTURE.equals(category) && !BLOCK_TEXTURE.equals(category) && !ENTITY_TEXTURE.equals(category) && !PLAYER_SKIN.equals(category) && !modelCategory(category))
            throw new IllegalArgumentException("仅支持普通物品、方块或生物 PNG 贴图资产");
        if (hash == null || !hash.matches("[a-f0-9]{64}") || resource == null
                || !resource.matches("reality:external/[a-f0-9]{64}/" + hash + (modelCategory(category)?"\\.json":"\\.png")))
            throw new IllegalArgumentException("素材引用不是受控发布路径或哈希不匹配");
        if (!ResourceId.parse(resource).asString().equals(resource)) throw new IllegalArgumentException("素材资源标识必须规范化");
        if (width < 1 || height < 1 || width > 4096 || height > 4096 || (long) width * height > 16_777_216L)
            throw new IllegalArgumentException("素材尺寸无效");
        if(PLAYER_SKIN.equals(category)&&(width!=64||height!=64))throw new IllegalArgumentException("自定义玩家皮肤需要 64 × 64 PNG");
        if(animation!=null){if(modelCategory(category)||PLAYER_SKIN.equals(category))throw new IllegalArgumentException("模型或玩家皮肤不能使用贴图动画参数");animation.validateSheet(width,height);}
    }
}
