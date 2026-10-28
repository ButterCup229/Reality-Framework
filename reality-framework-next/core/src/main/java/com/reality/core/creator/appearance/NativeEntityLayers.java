package com.reality.core.creator.appearance;
import java.util.*;

/** Named native UV layers, not a blanket replacement of every texture a renderer uses. */
public final class NativeEntityLayers {
    public static final Set<String> KEYS=Set.of("armorOuter","armorInner","biome","profession","badge","wool","collar","saddle","eyes");
    public static boolean property(String key){return key!=null&&key.startsWith("layerTexture_")&&KEYS.contains(key.substring(13));}
    public static String layer(String path){
        if(path.startsWith("textures/models/armor/"))return path.contains("_layer_2")?"armorInner":"armorOuter";
        if(path.startsWith("textures/entity/villager/type/")||path.startsWith("textures/entity/zombie_villager/type/"))return "biome";
        if(path.contains("/profession_level/"))return "badge";
        if(path.contains("/profession/"))return "profession";
        if(path.equals("textures/entity/sheep/sheep_fur.png"))return "wool";
        if(path.equals("textures/entity/wolf/wolf_collar.png")||path.equals("textures/entity/cat/cat_collar.png"))return "collar";
        if(path.equals("textures/entity/pig/pig_saddle.png")||path.equals("textures/entity/strider/strider_saddle.png"))return "saddle";
        if(Set.of("textures/entity/spider_eyes.png","textures/entity/enderman/enderman_eyes.png","textures/entity/phantom_eyes.png","textures/entity/enderdragon/dragon_eyes.png").contains(path))return "eyes";
        return null;
    }
    public static boolean supports(String entity,String layer){
        return switch(layer){
            case "biome","profession","badge"->Set.of("minecraft:villager","minecraft:zombie_villager").contains(entity);
            case "wool"->entity.equals("minecraft:sheep");
            case "collar"->Set.of("minecraft:cat","minecraft:wolf").contains(entity);
            case "saddle"->Set.of("minecraft:pig","minecraft:strider").contains(entity);
            case "eyes"->Set.of("minecraft:spider","minecraft:cave_spider","minecraft:enderman","minecraft:phantom","minecraft:ender_dragon").contains(entity);
            case "armorOuter","armorInner"->Set.of("minecraft:zombie","minecraft:husk","minecraft:drowned","minecraft:zombie_villager","minecraft:skeleton","minecraft:stray","minecraft:bogged","minecraft:wither_skeleton","minecraft:piglin","minecraft:piglin_brute","minecraft:zombified_piglin","minecraft:giant","minecraft:armor_stand").contains(entity);
            default->false;
        };
    }
    private NativeEntityLayers(){}
}
