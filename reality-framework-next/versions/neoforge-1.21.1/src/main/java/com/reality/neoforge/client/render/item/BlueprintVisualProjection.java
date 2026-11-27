package com.reality.neoforge.client.render.item;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import net.minecraft.core.component.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import java.util.*;

/** Render-only native target stack. Never copy identity, variables, food or gameplay capabilities. */
public final class BlueprintVisualProjection {
    private static final ThreadLocal<ItemDisplayContext> CONTEXT=ThreadLocal.withInitial(()->ItemDisplayContext.GUI);
    private record PropertyView(ItemStack source,ItemStack visual){}
    private static final ThreadLocal<PropertyView> PROPERTY_VIEW=new ThreadLocal<>();
    public static <T> T modelProperties(ItemStack source,ItemStack visual,java.util.function.Supplier<T> query){var before=PROPERTY_VIEW.get();PROPERTY_VIEW.set(new PropertyView(source,visual));try{return query.get();}finally{if(before==null)PROPERTY_VIEW.remove();else PROPERTY_VIEW.set(before);}}
    public static ItemStack useProperty(ItemStack actual){var view=PROPERTY_VIEW.get();return view!=null&&view.source()==actual?view.visual():actual;}
    private static long renders,customRenders,armorRenders;
    public static void renderedArmor(){armorRenders++;}
    public static long armorRenders(){return armorRenders;}
    private record Cached(String appearance,int count,DataComponentPatch components,ItemStack proxy){}
    private static final Map<ItemStack,Map<String,Cached>> CACHE=new LinkedHashMap<>(16,.75f,true);
    private static long projections,hits;
    public static void clear(){CACHE.clear();}
    public static long projections(){return projections;}
    public static long hits(){return hits;}
    public static ItemDisplayContext context(){return CONTEXT.get();}
    public static com.reality.core.creator.appearance.VisualAssetReference asset(ItemBlueprint.Resolved resolved,ItemDisplayContext context){
        var variants=resolved.capabilities().visuals();if(variants==null)return resolved.visualAsset();
        boolean hand=context.firstPerson()||context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND||context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        return variants.select(hand?"hand":context==ItemDisplayContext.GROUND?"ground":"inventory",resolved.visualAsset());
    }
    public static void scoped(ItemDisplayContext context,Runnable draw){var before=CONTEXT.get();CONTEXT.set(context);try{draw.run();}finally{CONTEXT.set(before);}}
    public static ItemStack project(ItemStack source,ItemDisplayContext context){
        if(source.isEmpty()||BlueprintItem.id(source).isEmpty())return source;
        var form=context==ItemDisplayContext.GROUND?ItemBlueprint.Form.GROUND:ItemBlueprint.Form.HELD;
        var resolved=ClientBlueprintView.resolve(source,form).orElse(null);if(resolved==null)return source;
        boolean hand=context.firstPerson()||context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND||context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        var id=ResourceLocation.tryParse(hand?resolved.handAppearance():resolved.appearance());
        if(id==null||!BuiltInRegistries.ITEM.containsKey(id))return source;
        var target=BuiltInRegistries.ITEM.get(id);if(target==Items.AIR||target instanceof BlueprintItem||target==source.getItem())return source;
        var variants=CACHE.computeIfAbsent(source,k->new LinkedHashMap<>());String appearance=id.toString();var patch=source.getComponentsPatch();var previous=variants.get(appearance);
        if(previous!=null&&previous.count()==source.getCount()&&previous.components().equals(patch)){hits++;return previous.proxy();}
        var proxy=new ItemStack(target,source.getCount());
        copy(source,proxy,DataComponents.CUSTOM_MODEL_DATA);copy(source,proxy,DataComponents.DYED_COLOR);
        copy(source,proxy,DataComponents.POTION_CONTENTS);copy(source,proxy,DataComponents.PROFILE);
        copy(source,proxy,DataComponents.BANNER_PATTERNS);copy(source,proxy,DataComponents.BASE_COLOR);
        copy(source,proxy,DataComponents.TRIM);copy(source,proxy,DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
        variants.put(appearance,new Cached(appearance,source.getCount(),patch,proxy));projections++;
        if(variants.size()>4)variants.remove(variants.keySet().iterator().next());if(CACHE.size()>512)CACHE.remove(CACHE.keySet().iterator().next());
        return proxy;
    }
    private static <T> void copy(ItemStack from,ItemStack to,DataComponentType<T> type){var value=from.get(type);if(value!=null)to.set(type,value);}
    public static void rendered(boolean custom){renders++;if(custom)customRenders++;}
    public static long renders(){return renders;}
    public static long customRenders(){return customRenders;}
    private BlueprintVisualProjection(){}
}
