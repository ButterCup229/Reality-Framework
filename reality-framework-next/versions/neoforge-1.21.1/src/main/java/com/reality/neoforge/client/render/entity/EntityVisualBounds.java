package com.reality.neoforge.client.render.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.client.resource.*;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** Visual culling only. Never changes the shared collision, speed, reach, or hit box. */
public final class EntityVisualBounds {
    public static AABB ordinary(Entity entity){
        var p=ClientEntityProjectionCache.get(entity);
        return p==null||!p.visible()?null:of(entity,p.disguise(),p.visual(),p.visualAsset());
    }
    public static AABB of(Entity entity,String appearance,EntityBlueprint.Visual visual,VisualAssetReference ref){
        double scale=visual==null?1:visual.scale();var base=entity.getBoundingBoxForCulling();
        var model=ClientPublishedItemAssets.model(ref);
        if(model instanceof PublishedMeshBakedModel mesh)return base.minmax(mesh.entityBounds(entity.position(),scale));
        var id=ResourceLocation.tryParse(appearance==null?"":appearance);var type=id!=null&&BuiltInRegistries.ENTITY_TYPE.containsKey(id)?BuiltInRegistries.ENTITY_TYPE.get(id):entity.getType();
        var size=type.getDimensions();double width=Math.max(size.width(),entity.getBbWidth())*scale,height=Math.max(size.height(),entity.getBbHeight())*scale;
        if(!Double.isFinite(width)||!Double.isFinite(height))return base;
        return base.minmax(new AABB(-width/2,0,-width/2,width/2,height,width/2).move(entity.position()));
    }
    private EntityVisualBounds(){}
}
