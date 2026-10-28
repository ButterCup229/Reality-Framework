package com.reality.core.creator.appearance;

/** Vanilla Material-based block renderers whose body UVs can use a published atlas sprite. */
public final class NativeBlockTexturePolicy {
    private NativeBlockTexturePolicy(){}
    public static String materialPrefix(String block){
        if(block==null||!block.startsWith("minecraft:"))return null;
        String name=block.substring(10);
        if(java.util.Set.of("chest","trapped_chest","ender_chest").contains(name))return "entity/chest/";
        if(name.equals("shulker_box")||name.endsWith("_shulker_box"))return "entity/shulker/";
        if(name.endsWith("_bed"))return "entity/bed/";
        if(name.endsWith("_hanging_sign"))return "entity/signs/hanging/";
        if(name.endsWith("_sign"))return "entity/signs/";
        if(name.equals("bell"))return "entity/bell/";
        return null;
    }
}
